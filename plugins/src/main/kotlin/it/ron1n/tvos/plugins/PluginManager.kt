package it.ron1n.tvos.plugins

import it.ron1n.tvos.core.content.AddonStream
import it.ron1n.tvos.core.content.StreamSize
import it.ron1n.tvos.core.log.RotatingLog
import kotlinx.coroutines.CoroutineScope
import it.ron1n.tvos.core.torrent.TorrentMagnet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Un plugin di un repository (voce `scrapers` del manifest, formato Nuvio). */
@Serializable
data class ScraperInfo(
    val id: String,
    val name: String,
    val version: String = "",
    val filename: String,
    val supportedTypes: List<String> = emptyList(),
    val enabled: Boolean = true,
)

@Serializable
data class PluginRepo(val url: String, val name: String, val scrapers: List<ScraperInfo>, /** Acceso/spento a livello di repository (come su Nuvio): spento, nessun plugin del repository viene interrogato. */ val enabled: Boolean = true)

/**
 * Repository di plugin e loro esecuzione (ADR 0017): stesso formato di Nuvio, quindi gli URL di
 * ron1n-tv funzionano uguali. Il codice dei plugin si scarica una volta e si tiene su disco.
 * Ogni plugin gira con un limite di tempo: uno lento o rotto non blocca gli altri.
 */
class PluginManager(
    filesDir: File,
    private val http: OkHttpClient,
    private val runtime: PluginRuntime,
    private val json: Json,
    private val log: RotatingLog,
    /** Fino a 60 s per plugin: le fonti compaiono man mano, e alcuni (DualSync: ~43 s per Avengers: Infinity War) rispondono tardi; prima a 20 s si perdevano. */
    private val timeoutMs: Long = 60_000,
) {
    private val dir = File(filesDir, "plugins").apply { mkdirs() }
    private val reposFile = File(dir, "repos.json")
    @Volatile private var repos: List<PluginRepo> = readRepos()

    fun repos(): List<PluginRepo> = repos

    /** Se [url] è un manifest di repository di plugin (ha `scrapers`) lo aggiunge; altrimenti fallisce. */
    suspend fun addRepo(url: String): Result<PluginRepo> = runCatching {
        val clean = url.trim()
        val repo = withContext(Dispatchers.IO) { parseManifest(clean, get(clean)) }
        repos = repos.filterNot { it.url == repo.url } + repo
        writeRepos()
        repo
    }

    /** Interruttore generale dei plugin (come in Nuvio): spento, le fonti non li chiedono. */
    @Volatile var enabled: Boolean = true

    fun setScraperEnabled(repoUrl: String, scraperId: String, on: Boolean) {
        repos = repos.map { r -> if (r.url != repoUrl) r else r.copy(scrapers = r.scrapers.map { if (it.id == scraperId) it.copy(enabled = on) else it }) }
        writeRepos()
    }

    fun setAllEnabled(repoUrl: String, on: Boolean) {
        repos = repos.map { r -> if (r.url != repoUrl) r else r.copy(scrapers = r.scrapers.map { it.copy(enabled = on) }) }
        writeRepos()
    }

    /** Ricarica un solo repository, mantenendo quali plugin erano accesi. */
    suspend fun refreshRepo(url: String): Boolean {
        val old = repos.firstOrNull { it.url == url } ?: return false
        val fresh = runCatching { withContext(Dispatchers.IO) { parseManifest(url, get(url)) } }.getOrNull() ?: return false
        val was = old.scrapers.associate { it.id to it.enabled }
        repos = repos.map { if (it.url == url) fresh.copy(enabled = old.enabled, scrapers = fresh.scrapers.map { sc -> sc.copy(enabled = was[sc.id] ?: sc.enabled) }) else it }
        writeRepos()
        return true
    }

    /** Accende o spegne un repository intero (come lo stato su Nuvio). */
    fun setRepoEnabled(url: String, on: Boolean) {
        if (repos.none { it.url == url && it.enabled != on }) return
        repos = repos.map { if (it.url == url) it.copy(enabled = on) else it }
        writeRepos()
    }

    /** Mette i repository nell'ordine dato (quelli non nominati in fondo, come stanno). */
    fun setRepoOrder(urls: List<String>) {
        val byUrl = repos.associateBy { it.url }
        val sorted = urls.mapNotNull { byUrl[it] } + repos.filter { it.url !in urls }
        if (sorted.map { it.url } == repos.map { it.url }) return
        repos = sorted
        writeRepos()
    }

    fun removeRepo(url: String) {
        repos = repos.filterNot { it.url == url }
        writeRepos()
    }

    /** Ricarica l'elenco dei plugin di ogni repository (nuove versioni, nuovi plugin). */
    suspend fun refresh() {
        val fresh = repos.map { r -> runCatching { withContext(Dispatchers.IO) { parseManifest(r.url, get(r.url)) } }.map { n -> val was = r.scrapers.associate { it.id to it.enabled }; n.copy(enabled = r.enabled, scrapers = n.scrapers.map { sc -> sc.copy(enabled = was[sc.id] ?: sc.enabled) }) }.getOrDefault(r) }
        repos = fresh
        writeRepos()
    }

    fun scrapers(): List<Pair<PluginRepo, ScraperInfo>> = if (!enabled) emptyList() else repos.filter { it.enabled }.flatMap { r -> r.scrapers.filter { it.enabled }.map { r to it } }

    /** I plugin che [streams] interroga per [mediaType]. */
    private fun askable(mediaType: String, only: String?): List<Pair<PluginRepo, ScraperInfo>> {
        val wantSeries = mediaType == "tv"
        // Con [only] (la sorgente predefinita) solo quel plugin: senza parentesi partivano tutti, e la ricerca completa subito dopo li
        // rilanciava di nuovo; col motore dei plugin carico il doppio, i più lenti scadevano senza fonti.
        return scrapers().filter { (_, s) ->
            (only == null || s.name == only) &&
                (s.supportedTypes.isEmpty() || s.supportedTypes.any { t -> if (wantSeries) t == "series" || t == "tv" else t == "movie" })
        }
    }

    /** I nomi dei plugin che [streams] interroga, nello stesso ordine. */
    fun streamProviders(mediaType: String, only: String? = null): List<String> = askable(mediaType, only).map { it.second.name }

    /**
     * Le fonti dei plugin per un film o un episodio; la lista cresce man mano che rispondono.
     * [mediaType] è `movie` o `tv`; [tmdbId] è l'identificativo TMDB. [onAnswer]: la risposta di ciascun plugin, anche vuota.
     */
    fun streams(mediaType: String, tmdbId: String, season: Int?, episode: Int?, only: String? = null, onAnswer: (String, List<AddonStream>) -> Unit = { _, _ -> }): Flow<List<AddonStream>> = callbackFlow {
        val todo = askable(mediaType, only)
        val all = mutableListOf<AddonStream>()
        if (todo.isEmpty()) { trySendBlocking(emptyList()); close(); return@callbackFlow }
        val lock = Any()
        val jobs = todo.map { (repo, scraper) ->
            launch(threads) {
                // Il tempo di ciascuno parte quando tocca a lui, non mentre è in coda.
                val found = turns.withPermit { withTimeoutOrNull(timeoutMs) {
                    try { run(repo, scraper, mediaType, tmdbId, season, episode) }
                    catch (c: kotlinx.coroutines.CancellationException) { throw c }
                    catch (e: Throwable) { log.w(TAG, "${scraper.name}: ${e.message}"); emptyList() }
                } } ?: emptyList<AddonStream>().also { log.w(TAG, "${scraper.name}: nessuna risposta in ${timeoutMs / 1000} s") }
                log.i(TAG, "${scraper.name}: ${found.size} fonti")
                onAnswer(scraper.name, found)
                val snapshot = synchronized(lock) { all += found; all.toList() }
                trySendBlocking(snapshot)
            }
        }
        launch { jobs.forEach { it.join() }; close() }
        awaitClose { jobs.forEach { it.cancel() } }
    }

    /** Quanti plugin lavorano insieme: ognuno ha il suo motore JS, e tutti in un colpo toglievano memoria e processore alla schermata. */
    private val turns = Semaphore(AT_ONCE)

    /** Thread a bassa priorità: i plugin non passano davanti all'interfaccia né al video. Si creano quando servono e si chiudono da soli. */
    private val threads = java.util.concurrent.Executors.newCachedThreadPool { r ->
        Thread({ runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }; r.run() }, "plugin").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    /** Risultati recenti per plugin e titolo: aprire due volte le stesse fonti o ricaricarle non rifà le richieste (alcuni servizi, come la mappatura di AnimeUnity, rispondono 429). */
    private val recent = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<AddonStream>>>()

    private suspend fun run(repo: PluginRepo, s: ScraperInfo, mediaType: String, tmdbId: String, season: Int?, episode: Int?): List<AddonStream> {
        val key = "${repo.url}|${s.id}|$mediaType|$tmdbId|$season|$episode"
        recent.entries.removeAll { System.currentTimeMillis() - it.value.first >= RECENT_MS }
        recent[key]?.takeIf { System.currentTimeMillis() - it.first < RECENT_MS }?.let { return it.second }
        return runUncached(repo, s, mediaType, tmdbId, season, episode).also { if (it.isNotEmpty()) recent[key] = System.currentTimeMillis() to it }
    }

    /**
     * Le righe della fonte come Nuvio: la descrizione del plugin così com'è (spesso già su più righe, con qualità e lingua dentro) e,
     * solo se non ci sono già, qualità, lingua e seeder. Prima si univano tutte e le righe uscivano doppie. Il peso va a parte.
     */
    private fun describe(r: LocalScraperResult): String {
        val base = r.title.takeIf { it != "Unknown" }.orEmpty()
        val low = base.lowercase()
        // La qualità no: è già nel badge in alto a destra.
        val extra = listOfNotNull(r.language).filter { it.isNotBlank() && !low.contains(it.lowercase()) }.joinToString(" · ")
        val seeds = r.seeders?.takeIf { it > 0 }?.let { "👤 $it" + (r.peers?.takeIf { p -> p > 0 }?.let { p -> " · $p peer" } ?: "") }
        val size = r.size?.takeIf { it.isNotBlank() && StreamSize.bytes(AddonStream("", "", it)) == 0L && !low.contains(it.lowercase()) }
        return listOf(base, extra, seeds.orEmpty(), size.orEmpty()).filter { it.isNotEmpty() }.joinToString("\n")
    }

    private suspend fun runUncached(repo: PluginRepo, s: ScraperInfo, mediaType: String, tmdbId: String, season: Int?, episode: Int?): List<AddonStream> {
        val code = code(repo, s)
        // Come in Nuvio: un plugin che dichiara `series` riceve `series` per gli episodi.
        val type = if (mediaType == "tv" && season != null && episode != null && s.supportedTypes.any { it.equals("series", true) }) "series" else mediaType
        return runtime.executePlugin(code, tmdbId, type, season, episode, s.id).map { r ->
            // Alcuni plugin danno il magnet al posto dell'indirizzo: è un torrent.
            val magnet = TorrentMagnet.parse(r.url)
            AddonStream(
                addon = s.name,
                // Il titolo della fonte è il nome del plugin (con l'icona o la bandierina che gli dà il suo autore), come in Nuvio.
                name = s.name,
                title = describe(r),
                sizeBytes = r.size?.let { sz -> StreamSize.bytes(AddonStream("", "", sz)) } ?: 0,
                url = if (magnet != null) "" else r.url, infoHash = r.infoHash.orEmpty().ifEmpty { magnet?.infoHash.orEmpty() }, trackers = magnet?.trackers.orEmpty(), headers = r.headers.orEmpty(),
                subtitleUrls = r.subtitles.map { it.url }, subtitleLangs = r.subtitles.map { it.lang },
                audioDelayMs = r.audioDelayMs ?: 0, audioDelayLanguage = r.audioDelayLanguage.orEmpty(),
            )
        }
    }

    /** Il codice JS di un plugin: dal disco se c'è già per questa versione, altrimenti lo scarica. */
    private fun code(repo: PluginRepo, s: ScraperInfo): String {
        val f = File(dir, "js/" + sha(repo.url + "|" + s.filename + "|" + s.version) + ".js")
        if (f.exists()) return f.readText()
        val url = if (s.filename.startsWith("http")) s.filename else repo.url.substringBeforeLast("/") + "/" + s.filename.trimStart('/')
        val text = get(url)
        f.parentFile?.mkdirs()
        f.writeText(text)
        return text
    }

    private fun get(url: String): String {
        http.newCall(Request.Builder().url(url).header("User-Agent", "ron1n-tvOS").build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            return r.body!!.string()
        }
    }

    private fun readRepos(): List<PluginRepo> =
        runCatching { json.decodeFromString(ListSerializer(PluginRepo.serializer()), reposFile.readText()) }.getOrDefault(emptyList())

    private fun writeRepos() { runCatching { reposFile.writeText(json.encodeToString(ListSerializer(PluginRepo.serializer()), repos)) } }

    companion object {
        private const val TAG = "Plugin"
        private const val AT_ONCE = 6
        private const val RECENT_MS = 10 * 60_000L

        fun sha(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

        /** Il manifest di un repository: `name` e `scrapers[]` con `id`, `name`, `filename`, `supportedTypes`, `enabled`. */
        fun parseManifest(url: String, text: String): PluginRepo {
            val o = Json.parseToJsonElement(text) as? JsonObject ?: throw IOException("manifest non valido")
            val scrapers = (o["scrapers"] as? JsonArray ?: throw IOException("non è un repository di plugin")).map { it.jsonObject }.mapNotNull { e ->
                val id = e["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val file = e["filename"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                ScraperInfo(
                    id = id, name = e["name"]?.jsonPrimitive?.contentOrNull ?: id, version = e["version"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    filename = file, supportedTypes = (e["supportedTypes"] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty(),
                    enabled = e["enabled"]?.jsonPrimitive?.booleanOrNull ?: true,
                )
            }
            return PluginRepo(url, o["name"]?.jsonPrimitive?.contentOrNull ?: url.substringAfter("//").substringBefore('/'), scrapers)
        }
    }
}
