package it.ron1n.tvos.iptv

import android.content.Context
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.widgets.CachedData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/**
 * Canali live e preferiti (ADR 0023). Le credenziali stanno solo in questo file di preferenze della
 * TV: non passano da `Settings`, quindi non finiscono mai nel file di sync (Fase 5).
 */
class IptvRepository(
    context: Context,
    private val xtream: XtreamClient,
    private val http: OkHttpClient,
    json: Json,
    private val log: RotatingLog,
) {
    private val prefs = context.getSharedPreferences("iptv", Context.MODE_PRIVATE)
    val channels = CachedData(File(context.filesDir, "iptv/canali.json"), ListSerializer(IptvChannel.serializer()), json)
    private val epgCache = HashMap<String, Pair<Long, List<EpgEntry>>>()

    fun account(): XtreamAccount? {
        val h = prefs.getString("host", null) ?: return null
        return XtreamAccount(h, prefs.getString("user", "").orEmpty(), prefs.getString("pass", "").orEmpty())
    }

    fun m3uUrl(): String? = prefs.getString("m3u", null)
    fun configured() = account() != null || m3uUrl() != null

    /** Controlla l'account e lo salva; torna `false` se le credenziali non vanno. */
    suspend fun setXtream(a: XtreamAccount): Boolean {
        val ok = runCatching { xtream.login(a) }.onFailure { log.w("IPTV", "login: ${it.message?.take(80)}") }.getOrDefault(false)
        if (ok) { prefs.edit().putString("host", a.host).putString("user", a.user).putString("pass", a.password).remove("m3u").apply(); channels.clear() }
        return ok
    }

    suspend fun setM3u(url: String): Boolean {
        val list = runCatching { fetchM3u(url) }.getOrDefault(emptyList())
        if (list.isEmpty()) return false
        prefs.edit().putString("m3u", url.trim()).remove("host").remove("user").remove("pass").apply()
        channels.clear()
        return true
    }

    fun clear() { prefs.edit().clear().apply(); channels.clear() }

    private suspend fun fetchM3u(url: String): List<IptvChannel> = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url.trim()).build()).execute().use { r ->
            if (!r.isSuccessful) emptyList() else M3uParser.parse(r.body!!.string())
        }
    }

    /** Rinfresca l'elenco canali (ogni 12 ore, o subito con [force]). */
    suspend fun refresh(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (!configured()) return@withContext false
        channels.refreshIfOlder(if (force) 0 else 12 * 3_600_000L) {
            val a = account()
            val list = if (a != null) xtream.channels(a) else fetchM3u(m3uUrl()!!)
            log.i("IPTV", "canali: ${list.size}")
            list
        }
    }

    fun all(): List<IptvChannel> = channels.state.value?.data.orEmpty()

    // ------------------------------------------------------------------ preferiti

    fun favoriteIds(): Set<String> = prefs.getStringSet("fav", emptySet()).orEmpty()
    fun isFavorite(id: String) = id in favoriteIds()

    /** Aggiunge o toglie dai preferiti; torna `true` se ora è un preferito. */
    fun toggleFavorite(id: String): Boolean {
        val s = favoriteIds().toMutableSet()
        val now = if (id in s) { s -= id; false } else { s += id; true }
        prefs.edit().putStringSet("fav", s).apply()
        return now
    }

    fun favorites(): List<IptvChannel> { val f = favoriteIds(); return all().filter { it.id in f } }

    // ------------------------------------------------------------------ guida

    /** Ora e dopo (copia di 5 minuti). Per M3U non c'è guida in questa versione. */
    suspend fun nowNext(ch: IptvChannel): List<EpgEntry> {
        val a = account() ?: return emptyList()
        val hit = epgCache[ch.id]
        if (hit != null && System.currentTimeMillis() - hit.first < 5 * 60_000) return hit.second
        val list = runCatching { xtream.shortEpg(a, ch.epgId.ifEmpty { ch.id }) }.getOrDefault(emptyList())
        epgCache[ch.id] = System.currentTimeMillis() to list
        return list
    }

    // ------------------------------------------------------------------ VOD

    suspend fun vod(tmdbId: Int, title: String, year: String, series: Boolean, season: Int?, episode: Int?) =
        account()?.let { a -> runCatching { xtream.vodStreams(a, tmdbId, title, year, series, season, episode) }.onFailure { log.w("IPTV", "vod: ${it.message?.take(80)}") }.getOrDefault(emptyList()) }.orEmpty()
}

/** I canali della lista aperta nel player live, per cambiare canale con su e giù. */
object LiveSession {
    var channels: List<IptvChannel> = emptyList()
    var index = 0
    fun current(): IptvChannel? = channels.getOrNull(index)
    fun step(delta: Int): IptvChannel? {
        if (channels.isEmpty()) return null
        index = (index + delta).mod(channels.size)
        return current()
    }
}
