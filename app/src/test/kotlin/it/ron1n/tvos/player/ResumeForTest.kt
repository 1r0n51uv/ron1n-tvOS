package it.ron1n.tvos.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Un titolo chiesto dal pannello di casa: da dove riprende. */
class ResumeForTest {
    private fun entry(key: String, fraction: Float) = WatchEntry(key, key, positionMs = (fraction * 1_000_000).toLong(), durationMs = 1_000_000)

    @Test fun `riprende l'ultima visione di quel titolo`() {
        val all = listOf(entry("tt2", 0.5f), entry("tt1:1:3", 0.4f), entry("tt1:1:2", 0.2f))
        assertEquals("tt1:1:3", PlaybackPositions.resumeFor("tt1", all)?.key)
        assertEquals("tt2", PlaybackPositions.resumeFor("tt2", all)?.key)
    }

    @Test fun `anche se è appena iniziato`() {
        assertEquals("tt1", PlaybackPositions.resumeFor("tt1", listOf(entry("tt1", 0.001f)))?.key)
    }

    @Test fun `se l'ultimo episodio è finito non torna a uno vecchio lasciato a metà`() {
        assertNull(PlaybackPositions.resumeFor("tt1", listOf(entry("tt1:1:3", 1f), entry("tt1:1:1", 0.4f))))
    }

    @Test fun `un titolo mai visto qui non si riprende`() {
        assertNull(PlaybackPositions.resumeFor("tt3", listOf(entry("tt33", 0.5f))))
    }
}
