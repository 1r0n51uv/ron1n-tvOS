package it.ron1n.tvos.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveRetryTest {
    @Test fun `attese crescenti, poi ci si arrende, e da capo cambiando canale`() {
        val r = LiveRetry()
        assertEquals(listOf(2_000L, 4_000L, 6_000L, 8_000L, 10_000L, 10_000L, 10_000L, 10_000L), List(LiveRetry.MAX) { r.next() })
        assertNull(r.next())
        r.reset()
        assertEquals(2_000L, r.next())
    }
}
