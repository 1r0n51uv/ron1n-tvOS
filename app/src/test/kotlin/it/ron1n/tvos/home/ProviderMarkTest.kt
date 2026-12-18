package it.ron1n.tvos.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderMarkTest {
    @Test fun `l'emoji all'inizio del nome è il segno del fornitore`() = assertEquals("🏮", HomeRowsAdapter.providerMark("🏮 AnimeUnity"))
    @Test fun `senza emoji le iniziali`() { assertEquals("TO", HomeRowsAdapter.providerMark("Torrentio")); assertEquals("SC", HomeRowsAdapter.providerMark("Stremio Community")) }
    @Test fun `senza nome niente segno`() = assertNull(HomeRowsAdapter.providerMark(" "))
}
