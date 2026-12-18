package it.ron1n.tvos.sport

import it.ron1n.tvos.widgets.Match
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Le giornate (o i turni) di una competizione ricavate dalle date (ADR 0040): ESPN non dice a quale giornata appartiene una
 * partita. Una giornata nuova comincia quando una squadra compare di nuovo (ogni squadra gioca una volta per giornata) o dopo
 * più di 4 giorni senza partite. Vale per i campionati e per la Champions (fase a girone, andata e ritorno dei turni).
 */
object Rounds {
    private const val DAY = 86_400_000L

    fun split(matches: List<Match>): List<List<Match>> {
        val out = mutableListOf<MutableList<Match>>()
        val teams = HashSet<String>()
        var last = Long.MIN_VALUE
        matches.sortedBy { it.startMs }.forEach { m ->
            val cur = out.lastOrNull()
            if (cur == null || m.home in teams || m.away in teams || m.startMs - last > 4 * DAY) {
                out += mutableListOf(m); teams.clear()
            } else cur += m
            teams += m.home; teams += m.away
            last = m.startMs
        }
        return out
    }

    /**
     * La giornata da mostrare: quella in corso, altrimenti la prima con partite ancora da giocare (non quelle rinviate rimaste
     * «da giocare» con una data passata), altrimenti l'ultima giocata.
     */
    fun current(rounds: List<List<Match>>, now: Long = System.currentTimeMillis()): Int =
        rounds.indexOfFirst { r -> r.any { it.live } }.takeIf { it >= 0 }
            ?: rounds.indexOfFirst { r -> r.any { !it.finished && it.startMs >= now - 6 * 3_600_000L } }.takeIf { it >= 0 }
            ?: rounds.indexOfLast { r -> r.any { it.startMs <= now } }.takeIf { it >= 0 }
            ?: 0

    /** «dom 20 dic» o «sab 19 – lun 21 dic». */
    fun label(round: List<Match>): String {
        if (round.isEmpty()) return ""
        val day = SimpleDateFormat("EEE d MMM", Locale.getDefault())
        val short = SimpleDateFormat("EEE d", Locale.getDefault())
        val a = Date(round.minOf { it.startMs }); val b = Date(round.maxOf { it.startMs })
        val key = SimpleDateFormat("yyyyMMdd", Locale.US)
        return if (key.format(a) == key.format(b)) day.format(a) else "${short.format(a)} – ${day.format(b)}"
    }
}
