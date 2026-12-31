package it.ron1n.tvos.firetv

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeKeeperTest {
    private val me = "it.ron1n.tvos/it.ron1n.tvos.firetv.HomeFixService"
    private val other = "com.altra.app/com.altra.app.Servizio"

    @Test fun `elenco vuoto o mancante`() {
        assertEquals(me, ServiceList.with(null, me))
        assertEquals(me, ServiceList.with("", me))
        assertEquals(me, ServiceList.with("null", me))
        assertEquals(false, ServiceList.has(null, me))
    }

    @Test fun `gli altri servizi restano`() {
        assertEquals("$other:$me", ServiceList.with(other, me))
        assertEquals(other, ServiceList.without("$me:$other", me))
    }

    @Test fun `la forma breve e la stessa, senza doppioni`() {
        val short = "it.ron1n.tvos/.firetv.HomeFixService"
        assertEquals(true, ServiceList.has("$other:$short", me))
        assertEquals("$other:$me", ServiceList.with("$short:$other", me))
    }

    @Test fun `al piu quattro tentativi ogni dieci minuti`() {
        val l = RestoreLimit()
        assertEquals(listOf(true, true, true, true, false), (0L..4L).map { l.tryAt(it * 1_000) })
        assertEquals(true, l.tryAt(10 * 60_000L))
    }
}
