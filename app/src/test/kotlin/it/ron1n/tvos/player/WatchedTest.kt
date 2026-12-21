package it.ron1n.tvos.player

import it.ron1n.tvos.core.content.NextEpisode
import it.ron1n.tvos.core.content.SkipSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quando un episodio conta come visto (prima solo oltre il 90%). */
class WatchedTest {
    private fun entry(pos: Long, dur: Long) = WatchEntry(key = "tt1:1:2", title = "S1E2", positionMs = pos, durationMs = dur)

    @Test fun `ai titoli di coda di un anime l'episodio è visto anche sotto il 90 per cento`() {
        // 24 minuti, sigla finale e anteprima dal minuto 21 (87%): passando al prossimo lì prima restava «da vedere».
        val dur = 1_440_000L
        val segs = listOf(SkipSegment(1_260.0, 1_440.0, "outro"))
        val pos = 1_265_000L
        assertFalse(PlaybackPositions.finished(entry(pos, dur)))
        val saved = PlaybackPositions.savedPosition(pos, dur, NextEpisode.inEndWindow(segs, pos, dur))
        assertEquals(dur, saved)
        assertTrue(PlaybackPositions.finished(entry(saved, dur)))
        assertFalse(PlaybackPositions.resumable(entry(saved, dur)))
    }

    @Test fun `senza titoli noti contano gli ultimi minuti`() {
        val dur = 2_700_000L
        assertEquals(dur, PlaybackPositions.savedPosition(2_650_000L, dur, NextEpisode.inEndWindow(emptyList(), 2_650_000L, dur)))
    }

    @Test fun `a metà episodio si salva il punto vero`() {
        val dur = 2_700_000L
        assertEquals(1_000_000L, PlaybackPositions.savedPosition(1_000_000L, dur, NextEpisode.inEndWindow(emptyList(), 1_000_000L, dur)))
        assertTrue(PlaybackPositions.resumable(entry(1_000_000L, dur)))
        assertEquals(0L, PlaybackPositions.savedPosition(0L, 0L, true))
    }
}
