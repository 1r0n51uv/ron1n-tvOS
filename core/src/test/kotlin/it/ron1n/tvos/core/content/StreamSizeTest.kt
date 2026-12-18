package it.ron1n.tvos.core.content

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamSizeTest {
    @Test fun `dal dato dell'addon o dal testo`() {
        assertEquals("12,4 GB", StreamSize.label(AddonStream("a", "a", "x", sizeBytes = 12_400_000_000)))
        assertEquals("4,5 GB", StreamSize.label(AddonStream("a", "a", "Film 1080p\n💾 4,5GB ⚙️ ilCorSaRoNeRo")))
        assertEquals("850 MB", StreamSize.label(AddonStream("a", "a", "Episodio · 850 MB")))
        assertEquals("", StreamSize.label(AddonStream("a", "a", "Film 1080p ITA")))
    }
}
