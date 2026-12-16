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
}
