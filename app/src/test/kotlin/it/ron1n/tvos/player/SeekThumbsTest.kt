package it.ron1n.tvos.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekThumbsTest {
    @Test fun `una ogni 10 secondi per un episodio, al più una al minuto`() {
        assertEquals(10_000L, SeekThumbs.stepFor(45 * 60_000L))
        assertEquals(24_000L, SeekThumbs.stepFor(120 * 60_000L))
        assertEquals(60_000L, SeekThumbs.stepFor(10 * 3_600_000L))
    }

    @Test fun `spostandosi si parte da lì, altrimenti prima una ogni sei`() {
        val s = ByteArray(20)
        assertEquals(7, SeekThumbs.next(s, 7, seeking = true))
        s[7] = 1
        assertEquals(8, SeekThumbs.next(s, 7, seeking = true))
        assertEquals(6, SeekThumbs.next(s, 7, seeking = false))
        listOf(0, 6, 12, 18).forEach { s[it] = 1 }
        assertEquals(8, SeekThumbs.next(s, 7, seeking = false))
        assertEquals(-1, SeekThumbs.next(ByteArray(20) { 2 }, 7, seeking = true))
    }

    @Test fun `file unici e HLS, non DASH`() {
        assertTrue(SeekThumbs.supported("https://x.com/film.mkv?token=1", null))
        assertTrue(SeekThumbs.supported("https://x.com/film.m3u8?token=1", null))
        assertFalse(SeekThumbs.supported("https://x.com/film.mpd", null))
        assertFalse(SeekThumbs.supported("https://x.com/film", "application/dash+xml"))
        assertTrue(SeekThumbs.isHls("https://x.com/playlist/12", "application/x-mpegURL"))
        assertTrue(SeekThumbs.isHls("https://x.com/film.m3u8?token=1", null))
        assertFalse(SeekThumbs.isHls("https://x.com/film.mkv", null))
        assertFalse(SeekThumbs.supported("data:text/plain,x", null))
    }
}
