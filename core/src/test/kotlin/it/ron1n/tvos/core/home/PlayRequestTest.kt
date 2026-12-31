package it.ron1n.tvos.core.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayRequestTest {
    private val request = PlayRequest()

    @Test fun `resta finché non si apre, anche se la home va e viene`() {
        assertNull(request.pending(0))
        request.ask("tt0903747", 1_000)
        assertEquals("tt0903747", request.pending(1_000))
        assertEquals("tt0903747", request.pending(60_000))
        assertTrue(request.waiting)
        request.done()
        assertNull(request.pending(60_000))
        assertFalse(request.waiting)
    }

    @Test fun `dopo un po' si lascia perdere`() {
        request.ask("tt0903747", 1_000)
        assertEquals(PlayRequest.KEEP_MS - 9_000, request.left(10_000))
        assertNull(request.pending(1_001 + PlayRequest.KEEP_MS))
        assertEquals(0, request.left(1_001 + PlayRequest.KEEP_MS))
    }

    @Test fun `una richiesta nuova prende il posto di quella di prima e riparte da capo`() {
        request.ask("tt0903747", 0)
        request.ask("tt0111161", 100_000)
        assertEquals("tt0111161", request.pending(100_000 + PlayRequest.KEEP_MS))
    }
}
