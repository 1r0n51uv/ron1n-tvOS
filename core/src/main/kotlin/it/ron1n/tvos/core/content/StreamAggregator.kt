package it.ron1n.tvos.core.content

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Le fonti di un titolo (ADR 0018): si chiedono a tutti gli addon insieme, con un limite di tempo
 * ciascuno; la lista si riempie man mano che rispondono. Un addon lento o rotto non blocca gli altri.
 */
class StreamAggregator(
    private val fetch: suspend (AddonManifest, MediaType, String) -> List<AddonStream>,
    private val timeoutMs: Long = 10_000,
) {
    /** Gli addon che danno fonti per [type]: gli unici interrogati. */
    fun askable(addons: List<AddonManifest>, type: MediaType) = addons.filter { it.provides("stream") && (it.types.isEmpty() || type.stremio in it.types) }

    /** Emette la lista completa aggiornata a ogni risposta; termina quando tutti hanno risposto o scaduto. [onAnswer]: la risposta di ciascuno, anche vuota. */
    fun collect(addons: List<AddonManifest>, type: MediaType, videoId: String, onAnswer: (String, List<AddonStream>) -> Unit = { _, _ -> }): Flow<List<AddonStream>> = callbackFlow {
        val askable = askable(addons, type)
        val all = mutableListOf<AddonStream>()
        if (askable.isEmpty()) { trySendBlocking(emptyList()); close(); return@callbackFlow }
        val lock = Any()
        val jobs = askable.map { addon ->
            launch(Dispatchers.IO) {
                val found = withTimeoutOrNull(timeoutMs) { runCatching { fetch(addon, type, videoId) }.getOrDefault(emptyList()) } ?: emptyList()
                onAnswer(addon.name, found)
                val snapshot = synchronized(lock) { all += found; all.toList() }
                trySendBlocking(snapshot)
            }
        }
        launch { jobs.forEach { it.join() }; close() }
        awaitClose { jobs.forEach { it.cancel() } }
    }
}

/** Qualità e lingua di una fonte, ricavate dal testo (le fonti non le dichiarano in modo uniforme). */
object StreamRank {
    enum class Quality(val label: String) { UHD("4K"), FHD("1080p"), HD("720p"), SD("SD"), UNKNOWN("") }

    // Preparate una volta: si usano su centinaia di fonti a ogni ricerca.
    private val UHD = Regex("""\b(2160p?|4k|uhd)\b""")
    private val FHD = Regex("""\b1080p?\b""")
    private val HD = Regex("""\b720p?\b""")
    private val SD = Regex("""\b(480p?|576p?|sd|dvdrip)\b""")
    private val ITA = Regex("""\b(ita|italiano|italian)\b|🇮🇹""", RegexOption.IGNORE_CASE)

    fun quality(s: AddonStream): Quality {
        val t = "${s.name} ${s.title}".lowercase()
        return when {
            UHD.containsMatchIn(t) -> Quality.UHD
            FHD.containsMatchIn(t) -> Quality.FHD
            HD.containsMatchIn(t) -> Quality.HD
            SD.containsMatchIn(t) -> Quality.SD
            else -> Quality.UNKNOWN
        }
    }

    fun italian(s: AddonStream): Boolean =
        ITA.containsMatchIn("${s.name} ${s.title}")

    fun isTorrent(s: AddonStream) = s.url.isEmpty() && s.infoHash.isNotEmpty()

    /** Un link diretto o un torrent (il motore della Fase 6 lo trasforma in un link locale). */
    fun playable(s: AddonStream) = s.url.isNotEmpty() || s.infoHash.isNotEmpty()

    /**
     * La fonte da far partire da sola (solo IPTV On Demand): un link diretto, la risoluzione più alta (4K, 1080p, 720p, SD, poi
     * quelle senza risoluzione) e a parità la più grande; null se nessuna si può avviare.
     */
    fun best(list: List<AddonStream>): AddonStream? =
        list.filter { it.url.isNotEmpty() }.sortedWith(compareBy<AddonStream> { quality(it).ordinal }.thenByDescending { it.sizeBytes }).firstOrNull()

    /** Ordine (ADR 0022): italiano, poi qualità, poi i link diretti prima dei torrent; chi non si può avviare in fondo. */
    fun sorted(list: List<AddonStream>): List<AddonStream> =
        list.sortedWith(
            compareByDescending<AddonStream> { playable(it) }
                .thenByDescending { italian(it) }
                .thenBy { quality(it).ordinal }
                .thenBy { isTorrent(it) },
        )
}
