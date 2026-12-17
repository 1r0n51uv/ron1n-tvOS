package it.ron1n.tvos.player

import java.nio.charset.Charset

/** Una battuta di sottotitolo, con tempi in millisecondi. */
data class SubCue(val startMs: Long, val endMs: Long, val text: String)

/**
 * Sottotitoli esterni (SRT e WebVTT) letti da noi, non da ExoPlayer: così il ritardo si può
 * regolare in avanti e indietro e la dimensione cambiare al volo, come in Nuvio.
 */
object SubParser {
    private val TIME = Regex("""(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{1,3})\s*-->\s*(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{1,3})""")
    private val TAGS = Regex("""<[^>]+>|\{\\[^}]*\}""")

    fun decode(bytes: ByteArray): String {
        val utf8 = String(bytes, Charsets.UTF_8)
        if (utf8.count { it == '�' } <= 2) return utf8.removePrefix("﻿")
        return String(bytes, Charset.forName("windows-1252"))
    }

    fun parse(raw: String): List<SubCue> {
        val out = ArrayList<SubCue>()
        // Un blocco per battuta, separato da una riga vuota.
        raw.replace("\r\n", "\n").replace('\r', '\n').split(Regex("\n{2,}")).forEach { block ->
            val lines = block.lines()
            val i = lines.indexOfFirst { TIME.containsMatchIn(it) }
            if (i < 0) return@forEach
            val m = TIME.find(lines[i])!!.groupValues
            fun ms(h: String, mi: String, s: String, f: String) =
                (h.toLongOrNull() ?: 0L) * 3_600_000 + mi.toLong() * 60_000 + s.toLong() * 1000 + f.padEnd(3, '0').take(3).toLong()
            val text = lines.drop(i + 1).joinToString("\n") { it.replace(TAGS, "") }.trim()
            if (text.isNotEmpty()) out += SubCue(ms(m[1], m[2], m[3], m[4]), ms(m[5], m[6], m[7], m[8]), text)
        }
        return out.sortedBy { it.startMs }
    }

    /** Le battute attive al tempo [ms] (di norma una, a volte due che si sovrappongono). */
    fun at(cues: List<SubCue>, ms: Long): List<SubCue> {
        // Ricerca binaria sull'inizio, poi si guarda indietro di qualche battuta per le sovrapposizioni.
        var lo = 0; var hi = cues.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (cues[mid].startMs <= ms) lo = mid + 1 else hi = mid }
        val res = ArrayList<SubCue>(2)
        var k = lo - 1
        while (k >= 0 && k >= lo - 4) { if (cues[k].endMs > ms) res += cues[k]; k-- }
        return res.reversed()
    }
}
