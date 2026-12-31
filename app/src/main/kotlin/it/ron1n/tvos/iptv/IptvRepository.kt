package it.ron1n.tvos.iptv

import android.content.Context
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.core.net.HostFailover
import it.ron1n.tvos.widgets.CachedData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    val epg: EpgStore,
    private val failover: HostFailover,
) {
    private val prefs = context.getSharedPreferences("iptv", Context.MODE_PRIVATE)
    val channels = CachedData(File(context.filesDir, "iptv/canali-v2.json"), ListSerializer(IptvChannel.serializer()), json)
    private val epgCache = HashMap<String, Pair<Long, List<EpgEntry>>>()

    init {
        // Un link M3U di Xtream salvato prima (get.php?username=…&password=…) diventa l'account Xtream: la password esce dal link (e dal file di sync).
        prefs.getString("m3u", null)?.let(XtreamAccount::fromLink)?.takeIf { prefs.getString("host", null) == null }?.let { a ->
            prefs.edit().putString("host", a.host).putString("user", a.user).putString("pass", a.password).remove("m3u").apply()
        }
        applyBackups()
    }

    /** I server di riserva dell'account Xtream (ADR 0043): stesse credenziali, altro indirizzo. */
    fun backupHosts(): List<String> = account()?.let { XtreamAccount.backups(prefs.getString("riserve", "").orEmpty(), it.base) }.orEmpty()

    fun setBackupHosts(text: String) { prefs.edit().putString("riserve", text.trim()).apply(); applyBackups() }

    private fun applyBackups() {
        val a = account()
        if (a == null) failover.clear() else failover.update(a.user, a.password, listOf(a.base) + backupHosts())
    }

    fun account(): XtreamAccount? {
        val h = prefs.getString("host", null) ?: return null
        return XtreamAccount(h, prefs.getString("user", "").orEmpty(), prefs.getString("pass", "").orEmpty())
    }

    fun m3uUrl(): String? = prefs.getString("m3u", null)
    fun configured() = account() != null || m3uUrl() != null

    /** Controlla l'account e lo salva; torna `false` se le credenziali non vanno. */
    suspend fun setXtream(a: XtreamAccount): Boolean {
        val ok = runCatching { xtream.login(a) }.onFailure { log.w("IPTV", "login: ${it.message?.take(80)}") }.getOrDefault(false)
        if (ok) {
            // Le riserve valgono per quell'account: con un altro utente si buttano.
            val same = account()?.let { it.user == a.user && it.password == a.password } == true
            prefs.edit().putString("host", a.host).putString("user", a.user).putString("pass", a.password).remove("m3u").apply { if (!same) remove("riserve") }.apply()
            applyBackups(); channels.clear()
        }
        return ok
    }

    suspend fun setM3u(url: String): Boolean {
        // Un link M3U di un server Xtream (get.php?username=…&password=…) si configura come Xtream: guida, film e serie compresi.
        XtreamAccount.fromLink(url)?.let { if (setXtream(it)) return true }
        val list = runCatching { fetchM3u(url) }.getOrDefault(emptyList())
        if (list.isEmpty()) return false
        prefs.edit().putString("m3u", url.trim()).remove("host").remove("user").remove("pass").remove("riserve").apply()
        applyBackups()
        channels.clear()
        return true
    }

    fun clear() { prefs.edit().clear().apply(); applyBackups(); channels.clear() }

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

    /** L'ultimo elenco dei preferiti, con i canali e gli id da cui viene: i canali sono migliaia e la Home lo chiede a ogni rientro. */
    @Volatile private var favCache: Triple<List<IptvChannel>, Set<String>, List<IptvChannel>>? = null

    fun favorites(): List<IptvChannel> {
        val f = favoriteIds()
        if (f.isEmpty()) return emptyList()
        val all = all()
        favCache?.let { (a, ids, list) -> if (a === all && ids == f) return list }
        return all.filter { it.id in f }.also { favCache = Triple(all, f.toSet(), it) }
    }

    // ------------------------------------------------------------------ guida

    /** Un indirizzo XMLTV in più (opzionale), oltre a quello del provider. */
    fun extraXmltv(): String? = prefs.getString("xmltv", null)
    fun setExtraXmltv(url: String?) { prefs.edit().apply { if (url.isNullOrBlank()) remove("xmltv") else putString("xmltv", url.trim()) }.apply() }

    /**
     * Scarica la guida XMLTV (provider più indirizzo extra) e la scrive a flusso nel database: solo i
     * canali della lista e solo i prossimi 7 giorni. Si rifà ogni 12 ore, o subito con [force]. Torna i programmi salvati, -1 se
     * non è arrivato niente di buono e resta la guida di prima.
     *
     * Uno scaricamento alla volta: uscendo dalla Home quello in corso arriva comunque in fondo, e prima ogni rientro (es. passando da un
     * HDMI all'altro) ne metteva in coda un altro intero. Chi aspetta ricontrolla la data e trova la guida già fresca.
     */
    suspend fun refreshGuide(force: Boolean = false): Int = withContext(Dispatchers.IO) { guideLock.withLock { downloadGuide(force) } }

    private val guideLock = Mutex()

    private fun downloadGuide(force: Boolean): Int {
        val urls = listOfNotNull(account()?.let { xtream.xmltvUrl(it) }, extraXmltv())
        if (urls.isEmpty()) return 0
        val last = prefs.getLong("guida_ts", 0)
        if (!force && System.currentTimeMillis() - last < GUIDE_EVERY_MS && epg.hasPrograms()) return 0
        val wanted = all().map { it.epgId }.filter { it.isNotEmpty() }.toHashSet()
        val now = System.currentTimeMillis()
        val horizon = now + 7 * 24 * 3_600_000L
        // Ogni guida sostituisce solo i suoi programmi, e solo se è arrivata intera: un indirizzo che non risponde o si interrompe
        // non toglie né quelli degli altri né quelli che lui stesso aveva dato prima (ADR 0043).
        val got = urls.map { u ->
            val host = u.substringAfter("//").substringBefore('/')
            var complete = false
            val n = runCatching {
                epg.replace(sourceKey(u), now) { insert ->
                    runCatching {
                        http.newCall(Request.Builder().url(u).header("User-Agent", "ron1n-tvOS").build()).execute().use { r ->
                            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                            var seen = 0; var kept = 0
                            complete = XmltvParser.parse(r.body!!.byteStream(), { ch, a, b -> seen++; (b > now && a < horizon && (wanted.isEmpty() || ch in wanted)) }) { kept++; insert(it.channel, it.info ?: EpgEntry(it.title, it.startMs, it.stopMs)) }
                            log.i("IPTV", "guida ($host): letti $seen, tenuti $kept${if (complete) "" else ", interrotta"}")
                        }
                    }.onFailure { log.w("IPTV", "guida ($host): ${it.message?.take(60)}") }
                    complete
                }
            }.onFailure { log.w("IPTV", "guida ($host): ${it.message?.take(80)}") }.getOrDefault(-1)
            if (n < 0) log.w("IPTV", "guida ($host): si tiene quella di prima")
            n to complete
        }
        val n = if (got.all { it.first < 0 }) -1 else got.sumOf { it.first.coerceAtLeast(0) }
        if (n > 0) {
            runCatching { epg.keepOnly(urls.map(::sourceKey)) }
            log.i("IPTV", "guida: $n programmi")
        }
        // Tutto a posto: si rifà tra 12 ore. Se qualcosa non è arrivato si riprova tra mezz'ora, non a ogni ritorno sulla home.
        prefs.edit().putLong("guida_ts", if (got.all { it.second }) now else now - GUIDE_EVERY_MS + GUIDE_RETRY_MS).apply()
        return n
    }

    /** Il nome di una guida nel database: non l'indirizzo, che ha dentro la password. */
    private fun sourceKey(url: String) = Integer.toHexString(url.hashCode())

    /** In onda ora per molti canali (dal database della guida). */
    fun nowFor(channels: List<IptvChannel>): Map<String, EpgEntry> = epg.nowFor(channels.map { it.epgId.ifEmpty { it.id } }.distinct())

    /** I programmi di un canale tra [from] e [to] (ms) per la guida: dal database; senza, la guida breve del provider. */
    suspend fun programs(ch: IptvChannel, from: Long, to: Long): List<EpgEntry> {
        val fromDb = epg.window(ch.epgId.ifEmpty { ch.id }, from, to)
        return fromDb.ifEmpty { nowNext(ch) }
    }

    /** Ora e dopo: prima dal database della guida, poi dalla guida breve del provider (copia di 5 minuti). */
    suspend fun nowNext(ch: IptvChannel): List<EpgEntry> {
        val fromDb = epg.nowNext(ch.epgId.ifEmpty { ch.id })
        if (fromDb.isNotEmpty()) return fromDb
        val a = account() ?: return emptyList()
        val hit = epgCache[ch.id]
        if (hit != null && System.currentTimeMillis() - hit.first < 5 * 60_000) return hit.second
        val list = runCatching { xtream.shortEpg(a, ch.id) }.getOrDefault(emptyList())
        epgCache[ch.id] = System.currentTimeMillis() to list
        return list
    }

    // ------------------------------------------------------------------ VOD

    /** Se [url] si può leggere una seconda volta mentre va: i flussi del provider contano nel limite dell'abbonamento, gli altri no. */
    suspend fun secondStreamAllowed(url: String): Boolean {
        val a = account() ?: return true
        if ((listOf(a.base) + backupHosts()).none { url.startsWith("$it/") }) return true
        return runCatching { xtream.maxConnections(a) }.getOrDefault(0) >= 2
    }

    /** Prepara gli elenchi On Demand del provider (una volta al giorno), così «Riproduci» e le fonti non li aspettano. */
    suspend fun warmVod() { account()?.let { a -> runCatching { xtream.warmIndex(a) }.onFailure { log.w("IPTV", "elenco on demand: ${it.message?.take(80)}") } } }

    suspend fun vod(tmdbId: Int, title: String, year: String, series: Boolean, season: Int?, episode: Int?, absolute: Int? = null) =
        account()?.let { a -> runCatching { xtream.vodStreams(a, tmdbId, title, year, series, season, episode, absolute) }.onFailure { log.w("IPTV", "vod: ${it.message?.take(80)}") }.getOrDefault(emptyList()) }.orEmpty()
}

/** I canali della lista aperta nel player live, per cambiare canale con su e giù. */
object LiveSession {
    var channels: List<IptvChannel> = emptyList()
        private set
    var index = 0
        private set
    /** Se l'elenco è quello di una partita, sotto quali nomi ricordare il canale che si guarda ([it.ron1n.tvos.sport.MatchMemory]). */
    var matchKeys: List<String> = emptyList()
        private set

    fun open(list: List<IptvChannel>, at: Int, matchKeys: List<String> = emptyList()) { channels = list; index = at; this.matchKeys = matchKeys }

    fun current(): IptvChannel? = channels.getOrNull(index)
    fun step(delta: Int): IptvChannel? {
        if (channels.isEmpty()) return null
        index = (index + delta).mod(channels.size)
        return current()
    }
}

private const val GUIDE_EVERY_MS = 12 * 3_600_000L
private const val GUIDE_RETRY_MS = 30 * 60_000L
