package it.ron1n.tvos.nuvio

import android.content.Context
import it.ron1n.tvos.content.AddonRepository
import it.ron1n.tvos.content.ContentRepository
import it.ron1n.tvos.content.FavoritesRepository
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.Title
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.core.nuvio.NuvioAccount
import it.ron1n.tvos.plugins.PluginManager
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Cosa ha fatto l'ultima sincronizzazione. */
data class NuvioSyncResult(val addons: Int, val plugins: Int, val library: Int)

/**
 * L'account Nuvio collegato (ADR 0033): tiene la sessione sulla TV e, a ogni sincronizzazione,
 * porta qui addon, repository di plugin e libreria dell'account. Sola lettura: le modifiche si
 * fanno in Nuvio. Quello che l'utente ha aggiunto a mano qui resta; quello che viene da Nuvio e
 * lì viene tolto, qui si toglie alla sincronizzazione dopo.
 */
class NuvioLink(
    context: Context,
    val account: NuvioAccount,
    private val addons: AddonRepository,
    private val plugins: PluginManager,
    private val favorites: FavoritesRepository,
    private val content: ContentRepository,
    private val json: Json,
    private val log: RotatingLog,
) {
    private val prefs = context.getSharedPreferences("nuvio", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val map = MapSerializer(String.serializer(), String.serializer())

    val available get() = account.enabled
    val linked get() = prefs.getString("refresh", null) != null
    val lastSyncMs get() = prefs.getLong("last", 0L)

    /** Salva una sessione appena ottenuta dal login. */
    fun save(s: it.ron1n.tvos.core.nuvio.NuvioSession) {
        prefs.edit().putString("access", s.accessToken).putString("refresh", s.refreshToken).putLong("expires", s.expiresAtMs).remove("owner").apply()
    }

    fun logout() { prefs.edit().clear().apply() }

    /** Un token di accesso valido (rinnovato se sta per scadere), o `null` se non si può. */
    private suspend fun token(): String? {
        val refresh = prefs.getString("refresh", null) ?: return null
        val access = prefs.getString("access", null)
        if (access != null && System.currentTimeMillis() < prefs.getLong("expires", 0L) - 60_000) return access
        val s = account.refresh(refresh).getOrElse {
            log.w(TAG, "rinnovo sessione: ${it.message}")
            // Sessione rifiutata davvero (HTTP 400/401): si esce; un errore di rete invece non toglie nulla.
            if (it.message.orEmpty().let { m -> m.contains("HTTP 400") || m.contains("HTTP 401") }) logout()
            return null
        }
        save(s.copy(refreshToken = s.refreshToken))
        return s.accessToken
    }

    private fun managed(key: String): MutableMap<String, String> =
        runCatching { json.decodeFromString(map, prefs.getString(key, "{}").orEmpty()).toMutableMap() }.getOrDefault(mutableMapOf())

    private fun saveManaged(key: String, m: Map<String, String>) = prefs.edit().putString(key, json.encodeToString(map, m)).apply()

    /** Sincronizza se è passata più di [everyMs] dall'ultima volta. */
    suspend fun syncIfDue(everyMs: Long = 3_600_000L): Result<NuvioSyncResult>? =
        if (linked && System.currentTimeMillis() - lastSyncMs > everyMs) sync() else null

    suspend fun sync(): Result<NuvioSyncResult> = lock.withLock {
        runCatching {
            val token = token() ?: error("non collegato")
            val owner = prefs.getString("owner", null) ?: account.owner(token).also { prefs.edit().putString("owner", it).apply() }
            val remoteAddons = account.addons(token, owner).filter { it.enabled }
            val remotePlugins = account.plugins(token, owner).filter { it.enabled }
            val library = account.library(token)

            // Repository di plugin.
            val managedRepos = managed("repos")
            val wantedRepos = remotePlugins.map { it.url.trim() }.toSet()
            wantedRepos.filter { u -> plugins.repos().none { it.url == u } }.forEach { u -> plugins.addRepo(u).onFailure { log.w(TAG, "plugin $u: ${it.message}") } }
            (managedRepos.keys - wantedRepos).forEach { plugins.removeRepo(it) }
            saveManaged("repos", wantedRepos.filter { u -> plugins.repos().any { it.url == u } }.associateWith { it })

            // Addon Stremio: l'indirizzo di Nuvio e quello salvato qui (normalizzato) possono differire.
            val managedAddons = managed("addons")
            val wantedAddons = remoteAddons.map { it.url.trim() }.toSet()
            val nowAddons = managedAddons.toMutableMap()
            wantedAddons.forEach { u ->
                if (u !in nowAddons) addons.add(u).onSuccess { nowAddons[u] = it.baseUrl }.onFailure { log.w(TAG, "addon $u: ${it.message}") }
            }
            (managedAddons.keys - wantedAddons).forEach { u -> managedAddons[u]?.let(addons::remove); nowAddons.remove(u) }
            saveManaged("addons", nowAddons)

            val added = importLibrary(library)
            prefs.edit().putLong("last", System.currentTimeMillis()).apply()
            log.i(TAG, "sync: ${wantedAddons.size} addon, ${wantedRepos.size} repository di plugin, ${library.size} in libreria (+$added nuovi)")
            NuvioSyncResult(wantedAddons.size, wantedRepos.size, added)
        }.onFailure { log.w(TAG, "sync: ${it.message}") }
    }

    /** Porta nei preferiti gli elementi della libreria di Nuvio che mancano qui; torna quanti. */
    private suspend fun importLibrary(items: List<it.ron1n.tvos.core.nuvio.NuvioLibraryItem>): Int {
        if (!content.tmdb.enabled) return 0
        val have = favorites.all()
        val mine = have.mapNotNull { it.imdbId.ifEmpty { null } }.toSet()
        val add = mutableListOf<Title>()
        for (it in items.sortedByDescending { it.addedAt }) {
            if (add.size >= MAX_NEW) break
            if (!it.id.startsWith("tt") || it.id in mine) continue
            val type = when (it.type.lowercase()) { "movie" -> MediaType.MOVIE; "series", "tv" -> MediaType.SERIES; else -> continue }
            val t = runCatching { content.tmdb.findByImdb(it.id, type) }.getOrNull() ?: continue
            if (have.any { h -> h.id == t.id && h.type == t.type }) continue
            add += t.copy(imdbId = it.id)
        }
        if (add.isNotEmpty()) favorites.import(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Title.serializer()), add))
        return add.size
    }

    private companion object {
        const val TAG = "Nuvio"
        /** Per non fare centinaia di richieste a TMDB in una volta: il resto arriva alla sincronizzazione dopo. */
        const val MAX_NEW = 80
    }
}
