package it.ron1n.tvos.firetv

import it.ron1n.tvos.firetv.HomeWatch.Front
import it.ron1n.tvos.firetv.HomeWatch.Step
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeWatchTest {

    @Test fun `la home di sistema comparsa in ritardo torna indietro`() {
        val w = HomeWatch().apply { start(1_000, byKey = true) }
        assertEquals(Step.WAIT, w.step(front = Front.UNKNOWN, otherScreen = false, now = 2_000))
        assertEquals(Step.GO, w.step(front = Front.STOCK, otherScreen = false, now = 6_000))
        assertEquals(Step.WAIT, w.step(front = Front.STOCK, otherScreen = false, now = 7_000))
        assertEquals(Step.GO, w.step(front = Front.STOCK, otherScreen = false, now = 8_000))
    }

    @Test fun `finisce da solo`() {
        val w = HomeWatch().apply { start(1_000, byKey = true) }
        assertEquals(Step.STOP, w.step(front = Front.STOCK, otherScreen = false, now = 1_001 + HomeWatch.LENGTH_MS))
        assertEquals(false, w.running)
    }

    @Test fun `al piu tre ritorni per pressione`() {
        val w = HomeWatch().apply { start(0, byKey = true) }
        assertEquals(listOf(Step.GO, Step.GO, Step.GO, Step.STOP), listOf(1_000L, 3_000L, 5_000L, 7_000L).map { w.step(Front.STOCK, false, it) })
    }

    @Test fun `le impostazioni della TV restano aperte`() {
        val w = HomeWatch().apply { start(0, byKey = false) }
        assertEquals(Step.WAIT, w.step(front = Front.STOCK, otherScreen = true, now = 1_000))
        w.stop()
        assertEquals(Step.STOP, w.step(front = Front.STOCK, otherScreen = false, now = 2_000))
    }

    @Test fun `premendo Home si esce anche dalle altre schermate della home di sistema`() {
        val w = HomeWatch().apply { start(0, byKey = true); start(300, byKey = false) }
        assertEquals(Step.GO, w.step(front = Front.STOCK, otherScreen = true, now = 1_000))
    }

    @Test fun `dopo un ritorno si aspetta la nostra home`() {
        val w = HomeWatch().apply { start(0, byKey = true); wentHome(500) }
        assertEquals(Step.WAIT, w.step(front = Front.STOCK, otherScreen = false, now = 1_000))
        assertEquals(Step.GO, w.step(front = Front.STOCK, otherScreen = false, now = 2_600))
    }

    @Test fun `tornati alla nostra home il controllo finisce`() {
        val w = HomeWatch().apply { start(0, byKey = true) }
        assertEquals(Step.WAIT, w.step(Front.OURS, false, 700))
        assertEquals(Step.GO, w.step(Front.STOCK, false, 1_700))
        assertEquals(Step.STOP, w.step(Front.OURS, false, 2_700))
    }

    @Test fun `aprendo un'altra app il controllo finisce`() {
        val w = HomeWatch().apply { start(0, byKey = false) }
        assertEquals(Step.STOP, w.step(Front.OTHER, false, 700))
        w.start(1_000, byKey = true)
        assertEquals(Step.WAIT, w.step(Front.OTHER, false, 1_700))
    }
}
