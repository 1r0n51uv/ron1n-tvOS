package it.ron1n.tvos.content

import it.ron1n.tvos.core.content.AddonStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoPickTest {
    private fun direct(addon: String, name: String) = AddonStream(addon, name, "", url = "https://h/$name")
    private fun torrent(addon: String, name: String) = AddonStream(addon, name, "", infoHash = "abc$name")

    @Test fun `una predefinita di soli torrent parte col migliore`() =
        assertEquals("primo", SourcesSearch.autoPick(listOf(direct("altro", "x"), torrent("T", "primo"), torrent("T", "secondo")), "T")?.name)

    @Test fun `un indirizzo diretto viene prima dei torrent`() =
        assertEquals("diretto", SourcesSearch.autoPick(listOf(torrent("T", "primo"), direct("T", "diretto")), "T")?.name)

    @Test fun `le fonti degli altri non contano`() = assertNull(SourcesSearch.autoPick(listOf(direct("altro", "x"), torrent("altro", "y")), "T"))
}
