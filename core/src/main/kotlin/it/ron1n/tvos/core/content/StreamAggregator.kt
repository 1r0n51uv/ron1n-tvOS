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
    /** Emette la lista completa aggiornata a ogni risposta; termina quando tutti hanno risposto o scaduto. */
    fun collect(addons: List<AddonManifest>, type: MediaType, videoId: String): Flow<List<AddonStream>> = callbackFlow {
        val askable = addons.filter { it.provides("stream") && (it.types.isEmpty() || type.stremio in it.types) }
        val all = mutableListOf<AddonStream>()
        if (askable.isEmpty()) { trySendBlocking(emptyList()); close(); return@callbackFlow }
        val lock = Any()
        val jobs = askable.map { addon ->
            launch(Dispatchers.IO) {
                val found = withTimeoutOrNull(timeoutMs) { runCatching { fetch(addon, type, videoId) }.getOrDefault(emptyList()) } ?: emptyList()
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

    fun quality(s: AddonStream): Quality {
        val t = "${s.name} ${s.title}".lowercase()
        return when {
            Regex("""\b(2160p?|4k|uhd)\b""").containsMatchIn(t) -> Quality.UHD
            Regex("""\b1080p?\b""").containsMatchIn(t) -> Quality.FHD
            Regex("""\b720p?\b""").containsMatchIn(t) -> Quality.HD
            Regex("""\b(480p?|576p?|sd|dvdrip)\b""").containsMatchIn(t) -> Quality.SD
            else -> Quality.UNKNOWN
        }
    }

    fun italian(s: AddonStream): Boolean =
        Regex("""\b(ita|italiano|italian)\b|🇮🇹""", RegexOption.IGNORE_CASE).containsMatchIn("${s.name} ${s.title}")

    /** I torrent hanno bisogno del motore della Fase 6: per ora si vedono ma non si possono avviare. */
    fun playable(s: AddonStream) = s.url.isNotEmpty()

    /** Ordine: riproducibili prima, poi italiano, poi qualità. */
    fun sorted(list: List<AddonStream>): List<AddonStream> =
        list.sortedWith(
            compareByDescending<AddonStream> { playable(it) }
                .thenByDescending { italian(it) }
                .thenBy { quality(it).ordinal },
        )
}
