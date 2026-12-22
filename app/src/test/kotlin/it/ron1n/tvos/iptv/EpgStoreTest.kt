package it.ron1n.tvos.iptv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpgStoreTest {
    @Test fun `una guida completa sostituisce sempre quella di prima`() = assertTrue(EpgStore.keepNew(10, 5000, complete = true))

    @Test fun `una guida interrotta non fa perdere programmi`() {
        assertFalse(EpgStore.keepNew(1200, 5000, complete = false))
        // La prima volta, o quando quella vecchia sta finendo, è meglio di niente.
        assertTrue(EpgStore.keepNew(1200, 0, complete = false))
        assertTrue(EpgStore.keepNew(1200, 900, complete = false))
    }

    @Test fun `una guida vuota non sostituisce niente`() {
        assertFalse(EpgStore.keepNew(0, 0, complete = true))
        assertFalse(EpgStore.keepNew(0, 5000, complete = false))
    }
}
