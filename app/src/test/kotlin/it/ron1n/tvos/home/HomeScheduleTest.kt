package it.ron1n.tvos.home

import it.ron1n.tvos.content.UpcomingItem
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.Title
import it.ron1n.tvos.iptv.EpgEntry
import it.ron1n.tvos.widgets.Match
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class HomeScheduleTest {
    private val hour = 3_600_000L
    /** 28 dicembre 2026, ora della macchina che prova. */
    private fun at(h: Int, m: Int = 0, day: Int = 28) = Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, day, h, m) }.timeInMillis
    private fun episode(date: String, aired: Boolean = false, id: Int = 1, number: Int = 5) = UpcomingItem(Title(id, MediaType.SERIES, "Serie $id"), 2, number, date, aired)
    private fun film(date: String) = UpcomingItem(Title(9, MediaType.MOVIE, "Film"), -1, -1, date, false)
    private fun match(start: Long, state: String = "pre") = Match("1", "Serie A", "Napoli", "Milan", state = state, startMs = start)
    private fun of(items: List<UpcomingItem> = emptyList(), matches: List<Match> = emptyList(), guide: List<EpgEntry> = emptyList(), now: Long = at(21), seen: Boolean = false) =
        HomeSchedule.of(items, matches, mapOf(1 to guide.map { "rai1" to it }), now) { seen }

    @Test fun `un film o un episodio resta in arrivo fino alla fine del suo giorno`() {
        val items = listOf(film("2026-12-28"), episode("2026-12-28"))
        assertEquals(2, of(items, now = at(23, 59)).upcoming.size)
        val after = of(items, now = at(0, 1, day = 29))
        assertTrue(after.upcoming.isEmpty())
        // Il film sparisce, l'episodio uscito e non visto è nuovo anche se TMDB non l'ha ancora segnato.
        assertEquals(listOf(items[1]), after.newEpisodes)
    }

    @Test fun `un episodio uscito è nuovo finché non lo vedi, per due settimane, mai in arrivo`() {
        val e = episode("2026-12-20", aired = true)
        assertEquals(listOf(e), of(listOf(e)).newEpisodes)
        assertTrue(of(listOf(e)).upcoming.isEmpty())
        assertEquals(HomeSchedule(), of(listOf(e), seen = true))
        assertEquals(HomeSchedule(), of(listOf(episode("2026-12-13", aired = true))))
    }

    @Test fun `una card per serie, con l'episodio più recente, le uscite più recenti per prime`() {
        val a4 = episode("2026-12-20", true, 1, 4); val a5 = episode("2026-12-27", false, 1, 5); val b = episode("2026-12-24", true, 2, 1)
        assertEquals(listOf(a5, b), of(listOf(a4, a5, b)).newEpisodes)
    }

    @Test fun `con la guida un episodio di oggi è in arrivo, poi in onda, poi nuovo`() {
        val e = episode("2026-12-28", aired = true)
        val guide = listOf(EpgEntry("Serie 1", at(21), at(22)))
        assertEquals(listOf(e), of(listOf(e), guide = guide, now = at(20, 59)).upcoming)
        val live = of(listOf(e), guide = guide, now = at(21))
        assertEquals("rai1", live.liveEpisodes.single().channel)
        assertTrue(live.upcoming.isEmpty() && live.newEpisodes.isEmpty())
        val after = of(listOf(e), guide = guide, now = at(22))
        assertEquals(listOf(e), after.newEpisodes)
        assertTrue(after.liveEpisodes.isEmpty() && after.upcoming.isEmpty())
    }

    @Test fun `una puntata a cavallo della mezzanotte resta in onda, una replica di un altro giorno no`() {
        val e = episode("2026-12-28")
        val late = listOf(EpgEntry("Serie 1", at(23, 30), at(0, 30, day = 29)))
        assertEquals(1, of(listOf(e), guide = late, now = at(0, 10, day = 29)).liveEpisodes.size)
        val rerun = listOf(EpgEntry("Serie 1", at(10, day = 29), at(11, day = 29)))
        assertTrue(of(listOf(e), guide = rerun, now = at(10, 30, day = 29)).liveEpisodes.isEmpty())
    }

    @Test fun `una partita è in arrivo, in onda mentre si gioca, poi sparisce`() {
        val start = at(20, 45)
        assertEquals(1, of(matches = listOf(match(start)), now = start - 1).upcomingMatches.size)
        val live = of(matches = listOf(match(start, "in")), now = start + hour)
        assertEquals(1, live.liveMatches.size); assertTrue(live.upcomingMatches.isEmpty())
        assertEquals(HomeSchedule(), of(matches = listOf(match(start, "post")), now = start + 2 * hour))
    }

    @Test fun `con il tabellone fermo contano gli orari`() {
        val start = at(18)
        assertEquals(1, of(matches = listOf(match(start)), now = start + hour).liveMatches.size)
        assertEquals(HomeSchedule(), of(matches = listOf(match(start)), now = start + 2 * hour))
        // Ai supplementari ESPN dice ancora «in corso»; una copia di ieri no.
        assertEquals(1, of(matches = listOf(match(start, "in")), now = start + 2 * hour + hour / 2).liveMatches.size)
        assertEquals(HomeSchedule(), of(matches = listOf(match(start, "in")), now = start + 3 * hour))
    }

    @Test fun `il programma della guida deve essere proprio quella serie`() {
        listOf("NCIS", "ncis 21", "NCIS - S21 E4", "NCIS S21E4", "NCIS - Stagione 21 Ep. 4", "NCIS - 1^ TV", "NCIS Prima TV").forEach { assertTrue(it, HomeSchedule.isShow(it, "NCIS")) }
        listOf("NCIS: Los Angeles", "CSI NCIS", "NCISS").forEach { assertFalse(it, HomeSchedule.isShow(it, "NCIS")) }
        assertTrue(HomeSchedule.isShow("Un Posto Al Sole - Puntata 6700", "Un posto al sole"))
        assertFalse(HomeSchedule.isShow("Qualcosa", "進撃"))
    }
}
