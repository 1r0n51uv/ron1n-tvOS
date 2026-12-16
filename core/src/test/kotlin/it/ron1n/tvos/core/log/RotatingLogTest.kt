package it.ron1n.tvos.core.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.TimeZone

class RotatingLogTest {

    @get:Rule val tmp = TemporaryFolder()

    private val day = 24L * 60 * 60 * 1000
    private var now = 1_800_000_000_000L // 2027-01-15

    init { TimeZone.setDefault(TimeZone.getTimeZone("UTC")) }

    private fun log(maxBytes: Long = 1024 * 1024) =
        RotatingLog(tmp.root, keepDays = 3, maxBytesPerDay = maxBytes, clock = { now }, runner = { it.run() })

    @Test fun `il profilo va in testa alla sessione`() {
        val log = log()
        log.start(listOf("Dispositivo: Fire OS, Amazon AFTBR92D74"))
        log.i("Home", "aperta")
        val text = log.files().single().readText()
        val lines = text.lines().filter { it.isNotBlank() }
        assertTrue(lines[0].endsWith("=== avvio ==="))
        assertTrue(lines[1].endsWith("Dispositivo: Fire OS, Amazon AFTBR92D74"))
        assertTrue(lines[2].endsWith("I/Home: aperta"))
    }

    @Test fun `tiene solo gli ultimi tre giorni`() {
        val log = log()
        repeat(5) {
            log.start(listOf("giorno $it"))
            now += day
        }
        log.start(listOf("oggi"))
        val names = log.files().map { it.name }
        assertEquals(3, names.size)
        assertEquals("ron1n-2027-01-20.log", names.first())
    }

    @Test fun `un file non supera il limite del giorno`() {
        val log = log(maxBytes = 200)
        repeat(50) { log.i("T", "riga $it") }
        assertTrue(log.files().single().length() < 300)
    }

    @Test fun `gli errori portano lo stack`() {
        val log = log()
        log.e("Updater", "download fallito", IllegalStateException("HTTP 404"))
        assertTrue(log.files().single().readText().contains("IllegalStateException: HTTP 404"))
    }
}
