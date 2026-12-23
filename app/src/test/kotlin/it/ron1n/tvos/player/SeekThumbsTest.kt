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

    @Test fun `col primo giro fatto c'è un'immagine vicina a ogni punto`() {
        assertEquals(listOf(9, 10, 8, 11, 7, 12, 6), SeekThumbs.around(9))
        for (t in 0..100) assertTrue(SeekThumbs.around(t).any { it % 6 == 0 })
    }

    @Test fun `quelle già in lavorazione non si rifanno`() {
        assertEquals(8, SeekThumbs.next(ByteArray(20), 7, seeking = true) { it == 7 })
        assertEquals(-1, SeekThumbs.next(ByteArray(3), 1, seeking = false) { true })
    }

    @Test fun `i colori del video diventano quelli giusti`() {
        for (hd in listOf(true, false)) {
            assertEquals(0xFF000000.toInt(), FirstFrame.rgb(16, 128, 128, hd))
            assertEquals(0xFFFFFFFF.toInt(), FirstFrame.rgb(235, 128, 128, hd))
        }
        val red = FirstFrame.rgb(63, 102, 240, hd = true)
        assertTrue((red shr 16 and 255) > 250 && (red shr 8 and 255) < 6 && (red and 255) < 6)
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
