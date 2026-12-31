package it.ron1n.tvos.widgets

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CachedDataTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun cache(now: Long = 1_000) = CachedData(tmp.root.resolve("a/dato.json"), String.serializer(), Json) { now }

    @Test fun `il file si legge quando serve, non alla creazione`() = runBlocking {
        val early = cache()
        assertTrue(cache().refreshIfOlder(0) { "uno" })
        // Creata prima che il file ci fosse: lo trova lo stesso, perché non l'aveva ancora letto.
        assertEquals("uno", early.state.value?.data)
    }

    @Test fun `una copia fresca non si riscarica e svuotarla toglie il file`() = runBlocking {
        val c = cache()
        c.refreshIfOlder(0) { "uno" }
        assertFalse(c.refreshIfOlder(500) { "due" })
        c.clear()
        assertNull(cache().apply { preload() }.state.value)
    }
}
