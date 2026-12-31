package it.ron1n.tvos.content

import android.content.Context
import it.ron1n.tvos.core.content.AddonManifest
import it.ron1n.tvos.core.content.AddonStream
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.MetadataClient
import it.ron1n.tvos.core.content.StreamAggregator
import it.ron1n.tvos.core.content.StremioAddonClient
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.settings.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Gli addon Stremio (ADR 0016): Cinemeta e TMDB in italiano sempre presenti, più quelli aggiunti
 * dall'utente. I manifest si tengono su disco; le fonti si chiedono a tutti insieme (ADR 0018).
 */
class AddonRepository(
    private val appContext: Context,
    private val client: StremioAddonClient,
    private val settings: AppSettings,
    private val json: Json,
    private val log: RotatingLog,
) {
    private val file = File(appContext.filesDir, "content/addon-manifests.json")
    private val mutex = Mutex()
    @Volatile private var manifests: Map<String, AddonManifest> = readFile()

    /** L'ultimo tentativo per ogni addon: uno che non risponde non si richiede a ogni giro della home. */
    private val triedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Gli indirizzi in uso: preinstallati, poi quelli dell'utente (senza doppioni). */
    fun urls(): List<String> = ((if (linked()) emptyList() else DEFAULTS) + settings.current.addons).map(StremioAddonClient::normalize).distinct()

    /** Con l'account Nuvio collegato non ci sono addon preinstallati: tutto viene da Nuvio (e si toglie/riordina come lì). */
    private fun linked() = appContext.getSharedPreferences("nuvio", Context.MODE_PRIVATE).getString("refresh", null) != null

    fun isDefault(url: String) = !linked() && StremioAddonClient.normalize(url) in DEFAULTS.map(StremioAddonClient::normalize)

    /** Mette gli addon nell'ordine dato (quello di Nuvio); gli altri in fondo, come stanno. */
    fun setOrder(order: List<String>) {
        val want = order.map(StremioAddonClient::normalize)
        val now = settings.current.addons.map(StremioAddonClient::normalize)
        val next = (want.filter { it in now } + now.filter { it !in want }).distinct()
        if (next != now) settings.edit { it.copy(addons = next) }
    }

    /** I manifest noti, nell'ordine degli indirizzi; quelli mai scaricati mancano. */
    fun installedAll(): List<AddonManifest> = urls().mapNotNull { manifests[it] }

    /** Solo gli addon accesi: sono quelli che le fonti, i sottotitoli e i consigli interrogano. */
    fun installed(): List<AddonManifest> = installedAll().filter { it.baseUrl !in settings.current.addonsOff }

    /** L'indirizzo di ron1n Metadata, l'addon che dà tutte le schede (ADR 0050); `null` se non c'è o è spento. */
    fun metadataBase(): String? = installed().firstOrNull { it.id == MetadataClient.ADDON_ID }?.baseUrl

    /** Gli addon da cui vengono le righe e i caroselli: solo ron1n Metadata, se c'è (ADR 0053). */
    fun rowAddons(): List<AddonManifest> = MetadataClient.rowAddons(installed())

    fun isEnabled(url: String) = StremioAddonClient.normalize(url) !in settings.current.addonsOff

    fun setEnabled(url: String, on: Boolean) {
        val u = StremioAddonClient.normalize(url)
        settings.edit { it.copy(addonsOff = if (on) it.addonsOff - u else it.addonsOff + u) }
    }

    /** Sposta un addon dell'utente nell'ordine (priorità delle fonti); i preinstallati restano in cima. */
    fun move(url: String, delta: Int) {
        val u = StremioAddonClient.normalize(url)
        settings.edit { st ->
            val l = st.addons.map(StremioAddonClient::normalize).toMutableList()
            val i = l.indexOf(u); val j = i + delta
            if (i < 0 || j !in l.indices) st else { java.util.Collections.swap(l, i, j); st.copy(addons = l) }
        }
    }

    /**
     * Scarica i manifest che mancano, quelli più vecchi di [maxAgeMs] (o letti con una versione precedente) o, con [force], tutti.
     * La home e le pagine Film e Serie chiedono un'età breve: le righe accese su un addon devono comparire subito, non dopo 12 ore.
     * Prima si scaricavano una volta sola: i cataloghi nuovi o cambiati di un addon (es. Recommendr) non arrivavano mai.
     * Un addon che non risponde si salta e resta quello salvato.
     */
    suspend fun refresh(force: Boolean = false, maxAgeMs: Long = MANIFEST_MAX_AGE_MS): Boolean {
        fun todo(now: Long) = urls().filter { u ->
            val m = manifests[u]
            force || m == null || (m.stale(now, maxAgeMs) && (maxAgeMs >= MANIFEST_MAX_AGE_MS || now - (triedAt[u] ?: 0) > maxAgeMs))
        }
        // Niente da fare: non si aspetta un aggiornamento in corso (la ricerca delle fonti passa da qui).
        if (todo(System.currentTimeMillis()).isEmpty()) return false
        return mutex.withLock { download(todo(System.currentTimeMillis())) }
    }

    private suspend fun download(todo: List<String>): Boolean {
        if (todo.isEmpty()) return false
        val now = System.currentTimeMillis()
        todo.forEach { triedAt[it] = now }
        val got = withContext(Dispatchers.IO) {
            coroutineScope {
                todo.map { u -> async { runCatching { client.manifest(u) }.onFailure { log.w(TAG, "manifest ${manifests[u]?.name ?: u.substringAfter("://").substringBefore('/')}: ${it.message}") }.getOrNull() } }.awaitAll()
            }
        }
        manifests = manifests + got.filterNotNull().map { it.copy(fetchedAt = now, schema = AddonManifest.SCHEMA) }.associateBy { it.baseUrl }
        write()
        return got.any { it != null }
    }

    /** Se ogni addon risponde ora (manifest scaricato entro 8 s): per i badge dei servizi nelle impostazioni. */
    suspend fun check(): Map<String, Boolean> = withContext(Dispatchers.IO) {
        coroutineScope {
            urls().map { u -> async { u to (kotlinx.coroutines.withTimeoutOrNull(8_000) { runCatching { client.manifest(u) }.isSuccess } ?: false) } }.awaitAll().toMap()
        }
    }

    /** Aggiunge un addon dall'indirizzo: scarica il manifest per controllarlo, poi lo salva. */
    suspend fun add(url: String): Result<AddonManifest> = runCatching {
        val m = client.manifest(url).copy(fetchedAt = System.currentTimeMillis(), schema = AddonManifest.SCHEMA)
        manifests = manifests + (m.baseUrl to m)
        write()
        settings.edit { it.copy(addons = (it.addons + m.baseUrl).distinct()) }
        m
    }

    fun remove(url: String) {
        val u = StremioAddonClient.normalize(url)
        if (isDefault(u)) return
        settings.edit { it.copy(addons = it.addons.filterNot { a -> StremioAddonClient.normalize(a) == u }) }
        manifests = manifests - u
        write()
    }

    /** Sottotitoli da tutti gli addon che li danno, italiano e inglese; ci mette al massimo [timeoutMs]. */
    suspend fun subtitles(type: MediaType, videoId: String, timeoutMs: Long = 4_000): List<it.ron1n.tvos.core.content.AddonSubtitle> =
        kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
            installed().filter { it.provides("subtitles") }.map { a ->
                kotlinx.coroutines.coroutineScope { async { runCatching { client.subtitles(a, type, videoId) }.getOrDefault(emptyList()) } }
            }.awaitAll().flatten()
        }.orEmpty().filter { it.lang.lowercase().take(2) in setOf("it", "en") }.distinctBy { it.url }

    private val aggregator = StreamAggregator({ a, t, id ->
        runCatching { client.streams(a, t, id) }
            .onSuccess { log.i(TAG, "${a.name}: ${it.size} fonti") }
            .onFailure { if (it !is kotlinx.coroutines.CancellationException) log.w(TAG, "${a.name}: ${it.javaClass.simpleName}") }
            .getOrThrow()
    })

    /** I nomi degli addon che [streams] interroga. */
    fun streamProviders(type: MediaType, only: String? = null): List<String> = aggregator.askable(installed(), type).map { it.name }.filter { only == null || it == only }

    /** Le fonti di [videoId] (`tt123` o `tt123:1:2`), che arrivano man mano; [only]: solo l'addon con questo nome (per cercare in anticipo la fonte preferita). */
    fun streams(type: MediaType, videoId: String, only: String? = null, onAnswer: (String, List<AddonStream>) -> Unit = { _, _ -> }): Flow<List<AddonStream>> =
        aggregator.collect(installed().filter { only == null || it.name == only }, type, videoId, onAnswer)

    private fun readFile(): Map<String, AddonManifest> =
        runCatching { json.decodeFromString(ListSerializer(AddonManifest.serializer()), file.readText()).associateBy { it.baseUrl } }.getOrDefault(emptyMap())

    private fun write() {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(ListSerializer(AddonManifest.serializer()), manifests.values.toList()))
        }
    }

    companion object {
        private const val TAG = "Addon"
        /** Cinemeta (cataloghi e metadati) e l'addon TMDB in italiano già usato in ron1n-tv. */
        val DEFAULTS = listOf(
            "https://v3-cinemeta.strem.io",
            // Sottotitoli (ADR 0021): addon pubblico di OpenSubtitles.
            "https://opensubtitles-v3.strem.io",
            "https://tmdb.elfhosted.com/N4IgNghgdg5grhGBTEAuEBLALgWgJIAqIANCAMYRYRgD2MAzmgNqgYAmaIWAtmwEYA6LACckUNhlgkuATwAOKdNxoA3DClL0AFjQDueKAAka3RSLhIAvsVYd0PfkNHjJMaVnmKQ9JMPWNNHX0jEzNhC2tbTgdBLBo5d09OZTUNbyCDY1M0cysbTDsuXlj4xIVOHz8kAPS9TNCc8Lyo+2KBSCxqrDKvFPVpbTqQ7NRcyILoto6unorffwGM4bCIgF1NJAhhMi0AUSgIPjAkQtyQSyA",
        )
    }
}

/** Dopo quanto un manifest salvato si riscarica (in background, all'apertura della Home). */
private const val MANIFEST_MAX_AGE_MS = 12 * 3_600_000L
