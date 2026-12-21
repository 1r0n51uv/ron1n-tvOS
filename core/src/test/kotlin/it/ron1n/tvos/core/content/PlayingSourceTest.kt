package it.ron1n.tvos.core.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** La fonte in uso si ritrova nell'elenco cercato di nuovo dal player. */
class PlayingSourceTest {
    private fun s(addon: String, title: String, url: String = "", hash: String = "", idx: Int? = null) = AddonStream(addon, addon, title, url = url, infoHash = hash, fileIdx = idx)

    @Test fun `stesso indirizzo`() {
        val a = s("On Demand", "4K", "http://x/1.mkv"); val b = s("On Demand", "1080p", "http://x/2.mkv")
        assertEquals(b, PlayingSource("On Demand", "http://x/2.mkv").find(listOf(a, b)))
    }

    @Test fun `il plugin dà un token nuovo a ogni ricerca`() {
        val a = s("Plugin", "1080p", "https://cdn/a.m3u8?token=nuovo"); val b = s("Plugin", "720p", "https://cdn/b.m3u8?token=nuovo")
        assertEquals(a, PlayingSource("Plugin", "https://cdn/a.m3u8?token=vecchio").find(listOf(b, a)))
    }

    @Test fun `indirizzo del tutto diverso si guarda nome e descrizione`() {
        val a = s("Plugin", "1080p", "https://cdn/zz1"); val b = s("Plugin", "720p", "https://cdn/zz2")
        assertEquals(b, PlayingSource("Plugin", "https://cdn/old", label = PlayingSource.labelOf(b)).find(listOf(a, b)))
        // Due righe uguali: nel dubbio non se ne segna nessuna.
        assertNull(PlayingSource("Plugin", "https://cdn/old", label = PlayingSource.labelOf(b)).find(listOf(b, b.copy(url = "https://cdn/zz3"))))
    }

    @Test fun `torrent dall'hash e dal file`() {
        val a = s("T", "s1e1", hash = "ABC", idx = 0); val b = s("T", "s1e2", hash = "abc", idx = 1)
        assertEquals(b, PlayingSource("T", "http://127.0.0.1:9/x", "abc", 1).find(listOf(a, b)))
        assertNull(PlayingSource("T", "http://127.0.0.1:9/x", "def").find(listOf(a, b)))
    }

    @Test fun `stesso indirizzo senza parametri in un altro fornitore non vale`() =
        assertNull(PlayingSource("A", "https://cdn/a?x=1").find(listOf(s("B", "t", "https://cdn/a?x=2"))))
}
