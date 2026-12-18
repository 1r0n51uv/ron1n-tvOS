package it.ron1n.tvos.widgets

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FootballTest {
    private val sample = """
        {"leagues":[{"abbreviation":"Serie A","name":"Italian Serie A"}],
         "events":[
          {"id":"1","date":"2026-12-16T19:45Z",
           "competitions":[{"competitors":[
             {"homeAway":"home","score":"2","team":{"shortDisplayName":"Napoli","logo":"https://a/nap.png"}},
             {"homeAway":"away","score":"1","team":{"shortDisplayName":"Inter","logo":"https://a/int.png"}}],
             "status":{"type":{"state":"in","shortDetail":"67'"}}}]},
          {"id":"2","date":"2026-12-17T20:00Z",
           "competitions":[{"competitors":[
             {"homeAway":"home","team":{"shortDisplayName":"Roma"}},
             {"homeAway":"away","team":{"shortDisplayName":"Lazio"}}],
             "status":{"type":{"state":"pre","shortDetail":"12/17 - 9:00 PM"}}}]}
         ]}
    """

    @Test fun `legge il tabellone di ESPN`() {
        val list = FootballRepository.parseScoreboard(Json.parseToJsonElement(sample), "ita.1")
        assertEquals(2, list.size)
        val live = list[0]
        assertEquals("Napoli", live.home)
        assertEquals("Inter", live.away)
        assertEquals("2", live.homeScore)
        assertTrue(live.live)
        assertEquals("67'", live.detail)
        assertEquals("Serie A", live.league)
        assertEquals(1_797_450_300_000L, live.startMs)
    }

    @Test fun `prima le partite in corso, poi le preferite, poi le prossime`() {
        val now = 1_797_450_300_000L
        fun m(id: String, home: String, state: String, start: Long) = Match(id, "A", home, "X", state = state, startMs = start)
        val all = listOf(
            m("next", "Roma", "pre", now + 3_600_000),
            m("fav", "Napoli", "pre", now + 86_400_000),
            m("live", "Milan", "in", now - 1_800_000),
            m("old", "Torino", "post", now - 2 * 86_400_000L),
        )
        val picked = FootballRepository.pick(all, listOf("Napoli"), 3, now)
        assertEquals(listOf("live", "fav", "next"), picked.map { it.id })
    }

    @Test fun `ESPN si chiede per mese, il precedente, il corrente e il successivo (anche a cavallo d'anno)`() {
        val dec18 = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse("2026-12-18")!!.time
        val urls = FootballRepository.scoreboardUrls("ita.1", dec18)
        assertEquals(listOf("dates=202611", "dates=202612", "dates=202701"), urls.map { it.substringAfter("&") })
    }

    @Test fun `legge la classifica di ESPN`() {
        val table = """{"children":[{"standings":{"entries":[
          {"team":{"shortDisplayName":"Napoli","logos":[{"href":"https://a/n.png"}]},"stats":[{"name":"rank","displayValue":"2"},{"name":"points","displayValue":"30"},{"name":"pointDifferential","displayValue":"+9"}]},
          {"team":{"displayName":"Lazio"},"stats":[{"name":"rank","displayValue":"1"},{"name":"points","displayValue":"39"},{"name":"gamesPlayed","displayValue":"15"}]}]}}]}"""
        val rows = FootballRepository.parseStandings(Json.parseToJsonElement(table))
        assertEquals(listOf("Lazio", "Napoli"), rows.map { it.team })
        assertEquals(39, rows[0].points); assertEquals(15, rows[0].played); assertEquals("+9", rows[1].diff); assertEquals("https://a/n.png", rows[1].logo)
    }
}
