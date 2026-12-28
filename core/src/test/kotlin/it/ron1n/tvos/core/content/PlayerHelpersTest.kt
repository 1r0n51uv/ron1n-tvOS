package it.ron1n.tvos.core.content

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerHelpersTest {
    private fun parse(s: String, movie: Boolean) = IntroDbClient.parse(Json.parseToJsonElement(s), movie)

    @Test fun `intro, recap e titoli di una serie`() {
        val l = parse("""{"intro":{"start_sec":10.5,"end_sec":70},"recap":{"start_ms":0,"end_ms":9000},"outro":{"start_sec":1300,"end_sec":1400}}""", false)
        assertEquals(listOf("intro", "recap", "outro"), l.map { it.kind })
        assertEquals(9.0, l[1].end, 0.0)
    }

    @Test fun `i titoli non coprono la scena dopo i titoli`() {
        val l = parse("""{"outro":{"start_sec":100,"end_sec":200},"post_credits":{"start_sec":150,"end_sec":190}}""", true)
        assertEquals(listOf("movie-credits", "post-credits"), l.map { it.kind })
        assertEquals(150.0, l[0].end, 0.0)
    }

    @Test fun `segmenti non validi si scartano`() {
        assertEquals(0, parse("""{"intro":{"start_sec":50,"end_sec":40},"outro":{"start_sec":-1,"end_sec":5}}""", false).size)
    }

    @Test fun `prossimo episodio, anche a cavallo di stagione`() {
        val seasons = listOf(Season(1, "1", 3), Season(2, "2", 2))
        assertEquals(1 to 3, NextEpisode.after(1, 2, seasons))
        assertEquals(2 to 1, NextEpisode.after(1, 3, seasons))
        assertNull(NextEpisode.after(2, 2, seasons))
    }

    @Test fun `la fonte del prossimo episodio è dello stesso addon e qualità`() {
        val s = listOf(
            AddonStream("a", "a", "Film 720p", url = "u1"),
            AddonStream("b", "b", "Film 1080p ITA", url = "u2"),
            AddonStream("b", "b", "Film 720p", url = "u3"),
        )
        assertEquals("u3", NextEpisode.pick(s, "b", StreamRank.Quality.HD)?.url)
        assertEquals("u2", NextEpisode.pick(s, "zzz", StreamRank.Quality.HD)?.url)
    }

    @Test fun `prossimo episodio dall'inizio dei titoli di coda`() {
        val segs = listOf(SkipSegment(0.0, 50.0, "recap"), SkipSegment(2_600.0, 2_700.0, "outro"))
        val dur = 2_760_000L
        assertFalse(NextEpisode.inEndWindow(segs, 2_590_000, dur))
        assertTrue(NextEpisode.inEndWindow(segs, 2_600_000, dur))
        // Mezzo secondo prima: il tick del player è ogni 500 ms, il pulsante non arriva in ritardo.
        assertTrue(NextEpisode.inEndWindow(segs, 2_599_600, dur))
    }

    @Test fun `titoli di un'altra versione oltre la fine o nella prima metà non contano`() {
        val dur = 2_400_000L
        val beyond = listOf(SkipSegment(2_500.0, 2_600.0, "outro"))
        assertFalse(NextEpisode.inEndWindow(beyond, 2_200_000, dur))
        assertTrue(NextEpisode.inEndWindow(beyond, 2_320_000, dur))   // ultimi 90 s
        val early = listOf(SkipSegment(100.0, 160.0, "outro"))
        assertFalse(NextEpisode.inEndWindow(early, 120_000, dur))
    }

    @Test fun `senza titoli negli ultimi 90 secondi o nell'ultimo 6 per cento`() {
        assertFalse(NextEpisode.inEndWindow(emptyList(), 0, 0))
        assertTrue(NextEpisode.inEndWindow(emptyList(), 1_311_000, 1_400_000))
        assertFalse(NextEpisode.inEndWindow(emptyList(), 1_300_000, 1_400_000))
        assertTrue(NextEpisode.inEndWindow(emptyList(), 3_400_000, 3_600_000))  // 6% di 60 min = 216 s
    }

    @Test fun `ogni salto ha il suo ritardo`() {
        val segs = listOf(SkipSegment(1.0, 91.0, "intro"), SkipSegment(91.0, 150.0, "recap"), SkipSegment(1_300.0, 1_390.0, "outro"))
        assertEquals(listOf(SkipSegment(6.0, 96.0, "intro"), SkipSegment(81.0, 140.0, "recap"), SkipSegment(1_320.0, 1_410.0, "outro")), SkipDelays(5, -10, 20).shift(segs))
        assertEquals(segs, SkipDelays().shift(segs))
        assertEquals(emptyList<SkipSegment>(), SkipDelays(intro = -30).shift(listOf(SkipSegment(0.0, 31.0, "intro"))))
    }

    @Test fun `i ritardi non toccano i tempi segnati su un video lungo uguale`() {
        val segs = listOf(SkipSegment(9.0, 96.0, "intro", 1415.0), SkipSegment(96.0, 130.0, "recap", 1440.0), SkipSegment(1290.0, 1350.0, "outro", 1415.0), SkipSegment(1350.0, 1400.0, "post-credits"))
        val d = SkipDelays(3, 3, -20)
        assertEquals(listOf(9.0, 99.0, 1290.0, 1350.0), d.shift(segs, 1416.0).map { it.start })
        // Durata non ancora nota: tutti incerti.
        assertEquals(listOf(12.0, 99.0, 1270.0, 1330.0), d.shift(segs).map { it.start })
    }

    @Test fun `le correzioni del player valgono solo per la stessa versione`() {
        val segs = listOf(SkipSegment(0.0, 171.0, "intro"), SkipSegment(1200.0, 1290.0, "outro"))
        val fix = SkipFixes.moved(SkipSegment(12.0, 171.0, "intro"), -69.0, 1415.0)!!
        assertEquals(0.0, fix.start, 0.0)
        assertEquals(102.0, fix.end, 0.0)
        assertEquals(102.0, SkipFixes.apply(segs, listOf(fix), 1415.5).single { it.kind == "intro" }.end, 0.0)
        assertEquals(171.0, SkipFixes.apply(segs, listOf(fix), 1440.0).single { it.kind == "intro" }.end, 0.0)
        // Corretto è sicuro: i ritardi della serie non lo spostano più.
        assertTrue(fix.sameCut(1415.0))
    }

    @Test fun `titoli corretti da un punto del video`() {
        assertNull(SkipFixes.creditsFrom(300.0, null, 1415.0))
        assertEquals(1415.0, SkipFixes.creditsFrom(1290.0, null, 1415.0)!!.end, 0.0)
        assertEquals(1380.0, SkipFixes.creditsFrom(1290.0, SkipSegment(1270.0, 1380.0, "outro"), 1415.0)!!.end, 0.0)
        // La scena dopo i titoli non si copre.
        val scene = listOf(SkipSegment(1350.0, 1400.0, "post-credits"))
        assertEquals(1350.0, SkipFixes.apply(scene, listOf(SkipFixes.creditsFrom(1290.0, null, 1415.0)!!), 1415.0).single { it.kind == "outro" }.end, 0.0)
    }

    @Test fun `il ritardo del prossimo episodio vale anche senza titoli di coda`() {
        val dur = 1_400_000L
        assertFalse(NextEpisode.inEndWindow(emptyList(), 1_320_000, dur, delayS = 20))
        assertTrue(NextEpisode.inEndWindow(emptyList(), 1_331_000, dur, delayS = 20))
        assertTrue(NextEpisode.inEndWindow(emptyList(), 1_300_000, dur, delayS = -20))
        // Titoli vicini alla fine: il ritardo non si perde negli ultimi 25 secondi.
        val late = listOf(SkipSegment(1_390.0, 1_400.0, "outro"))
        assertFalse(NextEpisode.inEndWindow(late, 1_380_000, dur, delayS = 20))
        assertTrue(NextEpisode.inEndWindow(late, 1_390_000, dur, delayS = 20))
    }
}
