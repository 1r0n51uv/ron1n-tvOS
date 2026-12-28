package it.ron1n.tvos.home

import it.ron1n.tvos.content.UpcomingItem
import it.ron1n.tvos.iptv.EpgEntry
import it.ron1n.tvos.sport.MatchChannels
import it.ron1n.tvos.widgets.Match
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Un episodio in onda in questo momento: [program] è il suo programma nella guida TV, sul canale con id guida [channel]. */
data class LiveEpisode(val item: UpcomingItem, val channel: String, val program: EpgEntry)

/**
 * Dove sta ogni evento della home in questo momento (ADR 0048): «In arrivo» finché non è finito (in testa mentre è in corso),
 * poi sparisce; un episodio uscito e non ancora visto passa in «Nuovi episodi». Si calcola quando si mostra, non quando si scaricano
 * i dati: una copia salvata ore prima non lascia in «In arrivo» cose già passate. Puro, si prova con i test.
 */
data class HomeSchedule(
    val upcoming: List<UpcomingItem> = emptyList(),
    val upcomingMatches: List<Match> = emptyList(),
    val liveEpisodes: List<LiveEpisode> = emptyList(),
    val liveMatches: List<Match> = emptyList(),
    val newEpisodes: List<UpcomingItem> = emptyList(),
) {
    /** C'è qualcosa da mostrare in «In arrivo». */
    val hasUpcomingRow get() = upcoming.isNotEmpty() || upcomingMatches.isNotEmpty() || liveEpisodes.isNotEmpty() || liveMatches.isNotEmpty()

    companion object {
        private const val HOUR = 3_600_000L
        /** Per quanti giorni un episodio uscito è «nuovo». */
        const val NEW_DAYS = 14
        /** Quanto dura una partita di cui non arriva lo stato (due tempi, intervallo e recuperi). */
        const val MATCH_MS = 2 * HOUR
        /** Oltre, una partita ancora «in corso» è una copia vecchia (supplementari e rigori compresi). */
        const val MATCH_MAX_MS = 3 * HOUR

        /** Il giorno di [ms] (`yyyy-MM-dd`, ora della TV), spostato di [plus] giorni: come le date di TMDB si confronta da testo. */
        fun day(ms: Long, plus: Int = 0): String =
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(Calendar.getInstance().apply { timeInMillis = ms; add(Calendar.DAY_OF_YEAR, plus) }.timeInMillis))

        /**
         * [guide]: per id della serie, i programmi della guida col suo nome (canale → programma), di ieri e di oggi.
         * TMDB dà solo il giorno: l'ora di inizio e di fine di una puntata viene da lì.
         */
        fun of(items: List<UpcomingItem>, matches: List<Match>, guide: Map<Int, List<Pair<String, EpgEntry>>>, now: Long, isSeen: (UpcomingItem) -> Boolean): HomeSchedule {
            val today = day(now)
            val oldest = day(now, -NEW_DAYS)
            val later = mutableListOf<UpcomingItem>()
            val live = mutableListOf<LiveEpisode>()
            val fresh = mutableListOf<UpcomingItem>()
            items.forEach { u ->
                if (u.date > today) { later += u; return@forEach }
                // Un film o un episodio di oggi resta fino a mezzanotte; i film passati spariscono.
                if (u.season < 0) { if (u.date == today) later += u; return@forEach }
                if (u.date < oldest || isSeen(u)) return@forEach
                val programs = guide[u.title.id].orEmpty().filter { (_, p) -> day(p.startMs) == u.date }
                val running = programs.firstOrNull { (_, p) -> p.isNow(now) }
                when {
                    running != null -> live += LiveEpisode(u, running.first, running.second)
                    u.date < today || programs.any { (_, p) -> p.endMs <= now } -> fresh += u
                    // Oggi, prima dell'inizio; senza guida vale quello che dice TMDB.
                    programs.isNotEmpty() || !u.aired -> later += u
                    else -> fresh += u
                }
            }
            return HomeSchedule(
                upcoming = later.sortedBy { it.date },
                upcomingMatches = matches.filter { !it.finished && !it.live && it.startMs > now },
                liveEpisodes = live,
                liveMatches = matches.filter { isLive(it, now) },
                // Una card per serie, con l'episodio più recente.
                newEpisodes = fresh.sortedWith(compareByDescending<UpcomingItem> { it.date }.thenByDescending { it.season * 10_000 + it.episode }).distinctBy { it.title.id },
            )
        }

        /** In corso: lo dice ESPN o, se il tabellone è in ritardo, l'orario. */
        fun isLive(m: Match, now: Long): Boolean = when {
            m.finished -> false
            m.live -> now < m.startMs + MATCH_MAX_MS
            else -> now in m.startMs until m.startMs + MATCH_MS
        }

        private fun words(s: String) = MatchChannels.normalize(s).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        private val AFTER_NAME = Regex("\\d{1,2}|s\\d+.*|e\\d+|ep\\d*|st|stag|stagione|season|episodio|episode|puntata|prima|nuova|nuovi|new")

        /** Il programma è una puntata di [show]: il suo nome da solo o seguito da stagione, episodio o «prima TV» («NCIS» non è «NCIS: Los Angeles»). */
        fun isShow(program: String, show: String): Boolean {
            val p = words(program); val s = words(show)
            if (s.isEmpty() || p.size < s.size || p.subList(0, s.size) != s) return false
            return p.size == s.size || AFTER_NAME.matches(p[s.size])
        }
    }
}
