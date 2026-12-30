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
import kotlinx.coroutines.launch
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
    private val positions: it.ron1n.tvos.player.PlaybackPositions,
) {
    private val prefs = context.getSharedPreferences("nuvio", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val map = MapSerializer(String.serializer(), String.serializer())

    val available get() = account.enabled
    val linked get() = prefs.getString("refresh", null) != null
    val lastSyncMs get() = prefs.getLong("last", 0L)

    /** Il profilo Nuvio da cui si legge e su cui si scrive (progressi, libreria, addon, plugin); 1 se non scelto. */
    val profile: Int get() = prefs.getInt("profilo", 1)

    /** Cambia profilo: la sincronizzazione dopo riparte da zero per quel profilo. */
    fun setProfile(index: Int) { prefs.edit().putInt("profilo", index).putLong("last", 0L).apply(); lastProgressPull = 0L }

    /** L'ultimo elenco di profili letto (indice e nome), per mostrarlo anche senza rete. */
    fun knownProfiles(): List<it.ron1n.tvos.core.nuvio.NuvioProfile> =
        prefs.getString("profili", "").orEmpty().split(';').mapNotNull { r -> r.split('|').takeIf { it.size >= 4 }?.let { p -> p[0].toIntOrNull()?.let { i -> it.ron1n.tvos.core.nuvio.NuvioProfile(i, p[1], p[2] == "1", p[3] == "1") } } }

    /** Rilegge i profili dall'account e li ricorda. */
    suspend fun refreshProfiles(): List<it.ron1n.tvos.core.nuvio.NuvioProfile> {
        val t = token() ?: return knownProfiles()
        val list = runCatching { account.profiles(t) }.onFailure { log.w(TAG, "profili: ${it.message}") }.getOrNull() ?: return knownProfiles()
        if (list.isNotEmpty()) prefs.edit().putString("profili", list.joinToString(";") { "${it.index}|${it.name.replace(';', ',').replace('|', '/')}|${if (it.usesPrimaryAddons) 1 else 0}|${if (it.usesPrimaryPlugins) 1 else 0}" }).apply()
        return list
    }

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

    /** Per confrontare gli indirizzi dei repository: senza spazi, barra finale e maiuscole. */
    private fun repoKey(url: String) = url.trim().trimEnd('/').lowercase()

    private fun managed(key: String): MutableMap<String, String> =
        runCatching { json.decodeFromString(map, prefs.getString(key, "{}").orEmpty()).toMutableMap() }.getOrDefault(mutableMapOf())

    private fun saveManaged(key: String, m: Map<String, String>) = prefs.edit().putString(key, json.encodeToString(map, m)).apply()

    /** Sincronizza se è passata più di [everyMs] dall'ultima volta. */
    suspend fun syncIfDue(everyMs: Long = 3_600_000L): Result<NuvioSyncResult>? =
        if (linked && System.currentTimeMillis() - lastSyncMs > everyMs) sync() else null

    // Fuori dal thread principale: la sincronizzazione confronta e riscrive addon, plugin, libreria e centinaia di progressi.
    suspend fun sync(): Result<NuvioSyncResult> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { syncLocked() }

    private suspend fun syncLocked(): Result<NuvioSyncResult> = lock.withLock {
        runCatching {
            val token = token() ?: error("non collegato")
            val owner = prefs.getString("owner", null) ?: account.owner(token).also { prefs.edit().putString("owner", it).apply() }
            val profiles = refreshProfiles()
            val me = profiles.firstOrNull { it.index == profile }
            val primary = profiles.firstOrNull()?.index ?: 1
            // I profili secondari possono usare gli addon/plugin del principale.
            val remoteAddons = account.addons(token, owner, if (me?.usesPrimaryAddons == true) primary else profile)
            val remotePlugins = account.plugins(token, owner, if (me?.usesPrimaryPlugins == true) primary else profile)
            val library = account.library(token, profile)
            log.i(TAG, "profilo $profile${me?.let { " «${it.name}»" }.orEmpty()} (${profiles.size} profili sull'account): ${remoteAddons.size} addon, ${remotePlugins.size} plugin, ${library.size} in libreria")

            // In ordine, accesi e spenti (solo nome e dominio: gli indirizzi contengono le chiavi).
            log.i(TAG, "addon su Nuvio: " + remoteAddons.mapIndexed { i, a -> "${i + 1}. ${a.name.ifEmpty { "?" }} [${a.url.substringAfter("//").substringBefore('/')}]${if (a.enabled) "" else " (spento)"}" }.joinToString(", "))
            // Repository di plugin: acceso/spento e ordine come su Nuvio.
            val managedRepos = managed("repos")
            val wantedRepos = remotePlugins.map { it.url.trim() }.toSet()
            wantedRepos.filter { u -> plugins.repos().none { it.url == u } }.forEach { u -> plugins.addRepo(u).onFailure { log.w(TAG, "plugin $u: ${it.message}") } }
            (managedRepos.keys - wantedRepos).forEach { plugins.removeRepo(it) }
            saveManaged("repos", wantedRepos.filter { u -> plugins.repos().any { it.url == u } }.associateWith { it })
            // La TV è lo specchio dell'account: i repository che non sono più su Nuvio si tolgono anche se erano stati aggiunti qui a mano.
            // (Se Nuvio non ne ha nessuno non si tocca nulla: meglio un resto che perdere tutto per un errore.)
            var prunedRepos = 0
            val wantedRepoKeys = wantedRepos.map(::repoKey).toSet()
            if (wantedRepoKeys.isNotEmpty()) plugins.repos().map { it.url }.filter { repoKey(it) !in wantedRepoKeys }.forEach { plugins.removeRepo(it); prunedRepos++ }
            remotePlugins.forEach { p -> plugins.repos().firstOrNull { repoKey(it.url) == repoKey(p.url) }?.let { plugins.setRepoEnabled(it.url, p.enabled) } }
            plugins.setRepoOrder(remotePlugins.mapNotNull { p -> plugins.repos().firstOrNull { repoKey(it.url) == repoKey(p.url) }?.url })

            // Addon Stremio: l'indirizzo di Nuvio e quello salvato qui (normalizzato) possono differire.
            val managedAddons = managed("addons")
            val wantedAddons = remoteAddons.map { it.url.trim() }.toSet()
            val nowAddons = managedAddons.toMutableMap()
            wantedAddons.forEach { u ->
                if (u !in nowAddons) addons.add(u).onSuccess { nowAddons[u] = it.baseUrl }.onFailure { log.w(TAG, "addon ${u.substringAfter("://").substringBefore('/')}: ${it.message}") }
            }
            (managedAddons.keys - wantedAddons).forEach { u -> managedAddons[u]?.let(addons::remove); nowAddons.remove(u) }
            saveManaged("addons", nowAddons)
            var prunedAddons = 0
            val wantedAddonKeys = wantedAddons.map(it.ron1n.tvos.core.content.StremioAddonClient::normalize).toSet()
            if (wantedAddonKeys.isNotEmpty()) addons.installedAll().map { it.baseUrl }.filter { it !in wantedAddonKeys && !addons.isDefault(it) }.forEach { addons.remove(it); prunedAddons++ }
            // Acceso/spento e ordine come su Nuvio.
            remoteAddons.forEach { a -> addons.setEnabled(a.url, a.enabled) }
            addons.setOrder(remoteAddons.map { it.url })
            if (prunedAddons + prunedRepos > 0) log.i(TAG, "specchio di Nuvio: tolti $prunedAddons addon e $prunedRepos repository di plugin che su Nuvio non ci sono più")

            val added = importLibrary(library)
            val progress = runCatching { importProgress(token) }.onFailure { log.w(TAG, "progressi: ${it.message}") }.getOrDefault(0)
            lastProgressPull = System.currentTimeMillis()
            prefs.edit().putLong("last", System.currentTimeMillis()).apply()
            log.i(TAG, "sync: ${wantedAddons.size} addon, ${wantedRepos.size} repository di plugin, ${library.size} in libreria (+$added nuovi), $progress progressi")
            NuvioSyncResult(wantedAddons.size, wantedRepos.size, added)
        }.onFailure { log.w(TAG, "sync: ${it.message}") }
    }

    /**
     * Accende o spegne un addon **su Nuvio**: legge le righe dell'account, cambia solo quella, le riscrive e poi risincronizza.
     * Ritorna solo a conferma avvenuta: finché non c'è risposta di Nuvio l'interruttore sulla TV non cambia e nulla si salva.
     */
    suspend fun setAddonEnabled(url: String, on: Boolean): Result<Unit> = lock.withLock {
        runCatching {
            val t = token() ?: error("non collegato")
            val owner = prefs.getString("owner", null) ?: account.owner(t).also { prefs.edit().putString("owner", it).apply() }
            val pid = writeProfile(primaryForAddons = true)
            val rows = account.addonRows(t, owner, pid)
            val key = it.ron1n.tvos.core.content.StremioAddonClient.normalize(url)
            if (rows.none { r -> it.ron1n.tvos.core.content.StremioAddonClient.normalize((r["url"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()) == key }) error("addon non trovato su Nuvio")
            val patched = rows.map { r ->
                if (it.ron1n.tvos.core.content.StremioAddonClient.normalize((r["url"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()) == key)
                    kotlinx.serialization.json.JsonObject(r + ("enabled" to kotlinx.serialization.json.JsonPrimitive(on))) else r
            }
            account.pushAddons(t, patched, clientId, pid)
            addons.setEnabled(url, on)
        }.onFailure { log.w(TAG, "addon ${url.substringAfter("://").substringBefore('/')} → ${if (on) "acceso" else "spento"}: ${it.message}") }
    }

    /** Come [setAddonEnabled] ma per un repository di plugin. */
    suspend fun setRepoEnabled(url: String, on: Boolean): Result<Unit> = lock.withLock {
        runCatching {
            val t = token() ?: error("non collegato")
            val owner = prefs.getString("owner", null) ?: account.owner(t).also { prefs.edit().putString("owner", it).apply() }
            val pid = writeProfile(primaryForAddons = false)
            val rows = account.pluginRows(t, owner, pid)
            val k = repoKey(url)
            if (rows.none { r -> repoKey((r["url"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()) == k }) error("repository non trovato su Nuvio")
            val patched = rows.map { r -> if (repoKey((r["url"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()) == k) kotlinx.serialization.json.JsonObject(r + ("enabled" to kotlinx.serialization.json.JsonPrimitive(on))) else r }
            account.pushPlugins(t, patched, clientId, pid)
            plugins.setRepoEnabled(url, on)
        }.onFailure { log.w(TAG, "repository $url → ${if (on) "acceso" else "spento"}: ${it.message}") }
    }

    /** Il profilo su cui si scrive: quello scelto, o il principale se quel profilo usa gli addon/plugin del principale. */
    private suspend fun writeProfile(primaryForAddons: Boolean): Int {
        val profiles = knownProfiles()
        val me = profiles.firstOrNull { it.index == profile }
        val usesPrimary = if (primaryForAddons) me?.usesPrimaryAddons == true else me?.usesPrimaryPlugins == true
        return if (usesPrimary) (profiles.firstOrNull()?.index ?: 1) else profile
    }

    /** Porta nei preferiti gli elementi della libreria di Nuvio che mancano qui; torna quanti. */
    private suspend fun importLibrary(items: List<it.ron1n.tvos.core.nuvio.NuvioLibraryItem>): Int {
        if (!content.metadata.enabled) return 0
        val have = favorites.all()
        val mine = have.mapNotNull { it.imdbId.ifEmpty { null } }.toSet()
        val add = mutableListOf<Title>()
        for (it in items.sortedByDescending { it.addedAt }) {
            if (add.size >= MAX_NEW) break
            if (!it.id.startsWith("tt") || it.id in mine) continue
            val type = when (it.type.lowercase()) { "movie" -> MediaType.MOVIE; "series", "tv" -> MediaType.SERIES; else -> continue }
            val t = runCatching { content.metadata.findByImdb(it.id, type) }.getOrNull() ?: continue
            if (have.any { h -> h.id == t.id && h.type == t.type }) continue
            add += t.copy(imdbId = it.id)
        }
        if (add.isNotEmpty()) favorites.import(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Title.serializer()), add))
        return add.size
    }

    @Volatile private var lastProgressPull = 0L

    /** Solo i progressi di visione, al più ogni [everyMs]: serve a «Continua a guardare» quando si torna sulla home. Torna quanti nuovi. */
    suspend fun syncProgressIfDue(everyMs: Long = 120_000L): Int {
        if (!linked || System.currentTimeMillis() - lastProgressPull < everyMs) return 0
        lastProgressPull = System.currentTimeMillis()
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { lock.withLock { importProgress(token() ?: return@withLock 0) } } }.onFailure { log.w(TAG, "progressi: ${it.message}") }.getOrDefault(0)
    }

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    private val lastPush = HashMap<String, Long>()

    /** L'identità con cui questa TV scrive su Nuvio (lunga 32 caratteri, come quelle di Nuvio TV). */
    private val clientId: String get() = prefs.getString("client", null) ?: ("ron1n-tvos-" + java.util.UUID.randomUUID().toString().replace("-", "")).take(40).also { prefs.edit().putString("client", it).apply() }

    /** `ttXXX` per un film, `ttXXX:1:2` per un episodio (la nostra chiave) ↔ `ttXXX` / `ttXXX_s1e2` (quella di Nuvio). */
    private fun progressKey(e: it.ron1n.tvos.player.WatchEntry) = if (e.isEpisode) "${e.key.substringBefore(':')}_s${e.season}e${e.episode}" else e.key

    /**
     * Dopo una visione la posizione va anche su Nuvio, così «Continua a guardare» è lo stesso sui due
     * dispositivi. Al più una volta ogni 25 s per titolo; solo titoli con id IMDb.
     */
    fun pushProgress(e: it.ron1n.tvos.player.WatchEntry, force: Boolean = false) {
        if (!linked || !e.key.startsWith("tt") || e.durationMs <= 1 || e.positionMs <= 1) return
        val now = System.currentTimeMillis()
        if (!force && now - (lastPush[e.key] ?: 0L) < 25_000) return
        lastPush[e.key] = now
        scope.launch {
            runCatching {
                val token = token() ?: return@launch
                val imdb = e.key.substringBefore(':')
                account.pushWatchProgress(token, listOf(it.ron1n.tvos.core.nuvio.NuvioProgress(
                    imdb, if (e.type == "SERIES") "series" else "movie", if (e.isEpisode) "$imdb:${e.season}:${e.episode}" else imdb,
                    e.season.takeIf { e.isEpisode }, e.episode.takeIf { e.isEpisode }, e.positionMs, e.durationMs, now, progressKey(e))), clientId, profile)
            }.onFailure { log.w(TAG, "progresso non inviato: ${it.message}") }
        }
    }

    /** Toglie anche da Nuvio un progresso in sospeso rimosso da «Continua a guardare» (solo quella voce, mai i «visti»). */
    fun deleteProgress(e: it.ron1n.tvos.player.WatchEntry) {
        if (!linked || !e.key.startsWith("tt")) return
        scope.launch {
            runCatching { account.deleteWatchProgress(token() ?: return@launch, listOf(progressKey(e)), clientId, profile) }
                .onFailure { log.w(TAG, "progresso non rimosso: ${it.message}") }
        }
    }

    /** Porta qui i progressi di Nuvio che mancano o sono più recenti; i titoli si abbinano a TMDB (al più [MAX_PROGRESS] per volta). */
    private suspend fun importProgress(token: String): Int {
        val all = account.watchProgress(token, profile, limit = 1000)
        val remote = all.filter { it.contentId.startsWith("tt") && it.duration > 1 }
        // Gli episodi finiti su Nuvio vanno tutti tra i «visti» (insieme senza limite, nessuna richiesta a TMDB):
        // la lista di «Continua a guardare» tiene solo 60 voci, e One Piece da solo ne ha centinaia.
        val finishedEps = remote.filter { it.season != null && it.episode != null && it.position >= it.duration * 0.9 }
        positions.markSeen(finishedEps.map { "${it.contentId}:${it.season}:${it.episode}" })
        var n = 0; var older = 0; var noMatch = 0; var sameShow = 0
        val shows = HashSet<String>()
        for (p in remote.sortedByDescending { it.lastWatched }) {
            if (n >= MAX_PROGRESS) break
            val episode = p.season != null && p.episode != null
            val finished = p.position >= p.duration * 0.9
            // Per ogni serie basta la voce più recente (serve a proporre l'episodio dopo); le altre finite sono già tra i visti.
            if (episode && finished && !shows.add(p.contentId)) { sameShow++; continue }
            if (episode && !finished) shows.add(p.contentId)
            val key = if (episode) "${p.contentId}:${p.season}:${p.episode}" else p.contentId
            val mine = positions.get(key)
            if (mine != null && mine.savedAt >= p.lastWatched - 1_000) { older++; continue }
            val type = if (p.contentType.equals("movie", true)) MediaType.MOVIE else MediaType.SERIES
            val t = runCatching { content.metadata.findByImdb(p.contentId, type) }.getOrNull() ?: run { noMatch++; null } ?: continue
            positions.saveRaw(it.ron1n.tvos.player.WatchEntry(
                key = key, title = if (episode) "${t.name} · S${p.season}E${p.episode}" else t.name, type = type.name, tmdbId = t.id,
                show = if (episode) t.name else "", season = if (episode) p.season!! else -1, episode = if (episode) p.episode!! else -1,
                positionMs = p.position, durationMs = p.duration, savedAt = p.lastWatched, backdrop = t.backdrop.ifEmpty { t.poster },
                url = mine?.url.orEmpty(), headers = mine?.headers.orEmpty(), addon = mine?.addon.orEmpty(), quality = mine?.quality.orEmpty(),
                infoHash = mine?.infoHash.orEmpty(), fileIdx = mine?.fileIdx, label = mine?.label.orEmpty(),
            ))
            n++
        }
        // Diagnostica: dove si perde qualcosa (profilo sbagliato = 0 dal server; id non IMDb = scartati; già aggiornati qui; senza corrispondenza TMDB).
        log.i(TAG, "progressi (profilo $profile): ${all.size} dal server, ${all.size - remote.size} scartati (id non IMDb o durata nulla), ${finishedEps.size} episodi finiti → visti, $n importati, $older già aggiornati qui, $sameShow finiti di serie già coperte, $noMatch senza corrispondenza TMDB")
        return n
    }

    private companion object {
        const val TAG = "Nuvio"
        const val MAX_PROGRESS = 40
        /** Per non fare centinaia di richieste a TMDB in una volta: il resto arriva alla sincronizzazione dopo. */
        const val MAX_NEW = 80
    }
}
