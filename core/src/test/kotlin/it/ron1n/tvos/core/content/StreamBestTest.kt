package it.ron1n.tvos.core.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** La fonte On Demand che parte da sola: la risoluzione più alta. */
class StreamBestTest {
    private fun s(title: String, url: String = "http://x/$title", size: Long = 0) = AddonStream("On Demand", "On Demand", title, url = url, sizeBytes = size)

    @Test fun `con più fonti vince la risoluzione più alta`() {
        val list = listOf(s("Film\n720p · MKV"), s("Film\n4K 3840×2160 · HEVC"), s("Film\n1080p · MKV"), s("Film senza risoluzione"))
        assertEquals("Film\n4K 3840×2160 · HEVC", StreamRank.best(list)!!.title)
    }

    @Test fun `una fonte sola è quella, a parità di risoluzione la più grande`() {
        assertEquals("Unica", StreamRank.best(listOf(s("Unica")))!!.title)
        assertEquals("b", StreamRank.best(listOf(s("a 1080p", size = 1), s("b 1080p", size = 9)))!!.title.take(1))
    }

    @Test fun `senza link diretti non parte nulla`() {
        assertNull(StreamRank.best(emptyList()))
        assertNull(StreamRank.best(listOf(AddonStream("t", "t", "torrent 4K", infoHash = "abc"))))
    }
}
