package it.ron1n.tvos.core.torrent

import kotlinx.coroutines.flow.StateFlow
import java.net.URLDecoder
import java.net.URLEncoder

/** Quello che l'overlay mostra mentre un torrent si prepara e si guarda (ADR 0022). */
data class TorrentStats(
    val downloadBps: Long = 0,
    val uploadBps: Long = 0,
    val peers: Int = 0,
    val seeds: Int = 0,
    val downloadedBytes: Long = 0,
    /** 0..1: quanto del file è già scaricato. */
    val progress: Float = 0f,
)

/**
 * Il motore torrent dietro un'interfaccia nostra (ADR 0022): [start] scarica i pezzi del file
 * scelto in ordine e torna un indirizzo http locale che ExoPlayer legge come un link normale.
 * L'implementazione sta nel modulo `torrent`; si può cambiare senza toccare il resto dell'app.
 */
interface TorrentEngine {
    val stats: StateFlow<TorrentStats>

    /** Avvia lo streaming; si cancella con la coroutine. Torna l'indirizzo locale da riprodurre. */
    suspend fun start(infoHash: String, fileIdx: Int?, filename: String?, trackers: List<String> = emptyList()): String

    /** Ferma lo streaming e svuota la cache su disco (si chiama uscendo dal player). */
    suspend fun stopAndClear()
}

object TorrentMagnet {
    data class Parts(val infoHash: String, val trackers: List<String>)

    private val HASH = Regex("""xt=urn:btih:([0-9a-fA-F]{40}|[A-Za-z2-7]{32})(?=&|$)""")

    /** Hash e tracker di un magnet; `null` se [url] non lo è. */
    fun parse(url: String): Parts? {
        if (!url.startsWith("magnet:", true)) return null
        val hash = HASH.find(url)?.groupValues?.get(1) ?: return null
        val tr = Regex("[?&]tr(?:\\.\\d+)?=([^&]+)").findAll(url).mapNotNull { m -> runCatching { URLDecoder.decode(m.groupValues[1], "UTF-8") }.getOrNull() }.toList()
        return Parts(hash, tr)
    }

    /** Tracker pubblici aggiunti a ogni magnet (stessi di ron1n-tv). */
    val DEFAULT_TRACKERS = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.demonii.com:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://tracker.tryhackx.org:6969/announce",
        "udp://udp.tracker.projectk.org:23333/announce",
    )

    /** `magnet:?xt=urn:btih:<hash>&tr=…`; l'hash va in minuscolo (40 caratteri esadecimali). */
    fun build(infoHash: String, trackers: List<String> = emptyList()): String {
        val hash = infoHash.trim().lowercase()
        val tr = (DEFAULT_TRACKERS + trackers).filter { it.isNotBlank() }.distinct().joinToString("") { "&tr=" + URLEncoder.encode(it, "UTF-8") }
        return "magnet:?xt=urn:btih:$hash$tr"
    }
}
