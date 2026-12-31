package it.ron1n.tvos.core.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentMagnetTest {
    @Test fun `il magnet ha l'hash in minuscolo e i tracker senza doppioni`() {
        val m = TorrentMagnet.build("ABCDEF0123456789ABCDEF0123456789ABCDEF01", listOf(TorrentMagnet.DEFAULT_TRACKERS.first(), "udp://x.org:80/announce"))
        assertTrue(m.startsWith("magnet:?xt=urn:btih:abcdef0123456789abcdef0123456789abcdef01&tr="))
        assertEquals(1, Regex("opentrackr").findAll(m).count())
        assertTrue("x.org" in m)
    }

    @Test fun `da un magnet si leggono hash e tracker`() {
        val p = TorrentMagnet.parse("magnet:?xt=urn:btih:ABCDEF0123456789ABCDEF0123456789ABCDEF01&dn=Film&tr=udp%3A%2F%2Fa.org%3A80%2Fannounce&tr.1=udp%3A%2F%2Fb.org%3A81")!!
        assertEquals("ABCDEF0123456789ABCDEF0123456789ABCDEF01", p.infoHash)
        assertEquals(listOf("udp://a.org:80/announce", "udp://b.org:81"), p.trackers)
    }

    @Test fun `un indirizzo normale o un hash sbagliato non sono un magnet`() {
        assertEquals(null, TorrentMagnet.parse("https://x.org/film.mkv"))
        assertEquals(null, TorrentMagnet.parse("magnet:?xt=urn:btih:abc"))
    }
}
