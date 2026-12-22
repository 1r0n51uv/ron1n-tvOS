package it.ron1n.tvos.clips

import it.ron1n.tvos.widgets.Match
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipsTest {
    private val hour = 3_600_000L
    private val day = 24 * hour
    private val start = 1_790_000_000_000L
    private val m = Match("7", "Serie A", "Internazionale", "Napoli", homeScore = "2", awayScore = "1", state = "post", startMs = start, code = "ita.1")
    private fun clip(title: String, at: Long = start + 5 * hour, slack: Long = 0, id: String = title, official: Boolean = false) = Clip(id, title, "c", "x", "", at, slack, official = official)

    @Test fun `il feed dà i video senza gli Shorts`() {
        val xml = """<feed><entry><yt:videoId>aaaaaaaaaaa</yt:videoId><title>Inter-Napoli 2-1 | Gol &amp; Highlights</title><link rel="alternate" href="https://www.youtube.com/watch?v=aaaaaaaaaaa"/>
            <published>2026-12-20T22:00:00+00:00</published><media:group><media:thumbnail url="https://i/a.jpg" width="480"/></media:group></entry>
            <entry><yt:videoId>bbbbbbbbbbb</yt:videoId><title>Che gol</title><link rel="alternate" href="https://www.youtube.com/shorts/bbbbbbbbbbb"/><published>2026-12-20T22:00:00+00:00</published></entry></feed>"""
        val c = YouTubeClips.parseFeed(xml, "id", "Serie A").single()
        assertEquals("Inter-Napoli 2-1 | Gol & Highlights", c.title)
        assertEquals("https://i/a.jpg", c.thumb)
        assertEquals(1_797_804_000_000L, c.publishedMs)
        assertTrue(c.official)
    }

    @Test fun `la ricerca legge titolo, canale, durata ed età`() {
        val json = """{"contents":[{"itemSectionRenderer":{"contents":[
            {"videoRenderer":{"videoId":"aaaaaaaaaaa","title":{"runs":[{"text":"Inter-Napoli "},{"text":"2-1"}]},"lengthText":{"simpleText":"3:05"},"publishedTimeText":{"simpleText":"2 giorni fa"},
              "ownerText":{"runs":[{"text":"Serie A","navigationEndpoint":{"browseEndpoint":{"browseId":"UCBJeMCIeLQos7wacox4hmLQ"}}}]}}},
            {"videoRenderer":{"videoId":"live","title":{"runs":[{"text":"In diretta"}]}}},{"adSlotRenderer":{}}]}}]}"""
        val c = YouTubeClips.parseSearch(Json.parseToJsonElement(json), start).single()
        assertEquals("Inter-Napoli 2-1", c.title)
        assertEquals(185, c.seconds)
        assertEquals(start - 2 * day, c.publishedMs)
        assertEquals(day, c.slackMs)
        assertTrue(c.official)
    }

    @Test fun `le età in italiano e in inglese`() {
        assertEquals(5L to hour, YouTubeClips.age("5 ore fa"))
        assertEquals(1L to hour, YouTubeClips.age("1 ora fa"))
        assertEquals(3L to 7 * day, YouTubeClips.age("Streamed 3 weeks ago"))
        assertEquals(2L to 31 * day, YouTubeClips.age("2 mesi fa"))
        assertEquals(null, YouTubeClips.age(""))
    }

    @Test fun `sono della partita con le due squadre, la data e il risultato giusti`() {
        assertTrue(ClipMatch.fits(m, clip("INTER-NAPOLI 2-1 | HIGHLIGHTS | SERIE A 2026/27")))
        assertTrue(ClipMatch.fits(m, clip("Napoli vs Inter highlights")))
        assertFalse("altro risultato", ClipMatch.fits(m, clip("Inter-Napoli 0-0 | Highlights")))
        assertFalse("manca una squadra", ClipMatch.fits(m, clip("Inter-Roma 2-1 | Highlights")))
        assertFalse("prima della partita", ClipMatch.fits(m, clip("Inter-Napoli highlights", start - day)))
        assertFalse("troppo dopo", ClipMatch.fits(m, clip("Inter-Napoli highlights", start + 10 * day)))
        assertTrue("età approssimata", ClipMatch.fits(m, clip("Inter-Napoli highlights", start + 7 * day, 7 * day)))
        assertFalse("videogioco", ClipMatch.fits(m, clip("Inter-Napoli highlights FC 26 gameplay")))
        assertFalse("non è un riassunto", ClipMatch.fits(m, clip("Inter-Napoli, le parole di Conte")))
    }

    @Test fun `Real Madrid e Real Sociedad non si confondono`() {
        assertTrue(ClipMatch.namesTeam("Real Madrid 3-0 Getafe", "Real Madrid"))
        assertFalse(ClipMatch.namesTeam("Real Sociedad 3-0 Getafe", "Real Madrid"))
        assertTrue(ClipMatch.namesTeam("Man United v Arsenal", "Manchester United"))
        assertFalse(ClipMatch.namesTeam("Man City v Arsenal", "Manchester United"))
    }

    private class Fake(val feed: List<Clip>, val found: List<Clip>) : ClipSource {
        val searches = ArrayList<String>()
        override val name = "Finta"
        override suspend fun latest(code: String) = feed
        override suspend fun search(query: String): List<Clip> { searches += query; return found }
        override suspend fun open(id: String): ClipStream? = null
    }

    @Test fun `la ricerca parte solo se il canale ufficiale non ha la partita`() = runBlocking {
        val good = clip("Inter-Napoli 2-1 highlights")
        val a = Fake(listOf(good), emptyList())
        assertEquals(listOf(good), ClipsRepository(a).forMatch(m))
        assertEquals(emptyList<String>(), a.searches)
        val b = Fake(emptyList(), listOf(clip("Inter-Roma highlights"), clip("Inter Napoli highlights", id = "1"), clip("Inter Napoli highlights", id = "2", official = true)))
        assertEquals(listOf("2", "1"), ClipsRepository(b).forMatch(m).map { it.id })
        assertEquals(listOf("Internazionale Napoli highlights"), b.searches)
    }

    @Test fun `gli ultimi video mettono prima la squadra preferita`() = runBlocking {
        val s = Fake(listOf(clip("Roma-Lazio highlights", start + 9), clip("Milan-Napoli highlights", start), clip("Torino preview", start + 99)), emptyList())
        assertEquals(listOf("Milan-Napoli highlights", "Roma-Lazio highlights"), ClipsRepository(s).latest(listOf("ita.1"), listOf("Napoli"), 8).map { it.title })
    }
}
