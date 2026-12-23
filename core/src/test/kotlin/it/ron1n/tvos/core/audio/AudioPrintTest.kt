package it.ron1n.tvos.core.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

class AudioPrintTest {
    private val rate = 22_050

    /** Musica finta: note a caso su tre voci, diverse per ogni [seed]. */
    private fun music(seconds: Double, seed: Long): DoubleArray {
        val r = Random(seed); val out = DoubleArray((seconds * rate).toInt())
        repeat(3) {
            var at = 0
            while (at < out.size) {
                val len = ((0.12 + r.nextDouble() * 0.4) * rate).toInt(); val hz = 220 * 2.0.pow(r.nextInt(36) / 12.0)
                for (i in 0 until minOf(len, out.size - at)) {
                    val t = i.toDouble() / rate; val env = exp(-3 * t)
                    out[at + i] += 3000 * env * (sin(2 * PI * hz * t) + 0.5 * sin(4 * PI * hz * t) + 0.25 * sin(6 * PI * hz * t))
                }
                at += len
            }
        }
        return out
    }

    private fun silence(seconds: Double) = DoubleArray((seconds * rate).toInt())

    /** L'impronta di un episodio fatto di [parts], con volume e rumore suoi (come un'altra compressione). */
    private fun print(vararg parts: DoubleArray, startS: Double = 0.0, gain: Double = 1.0, noise: Double = 0.0): AudioPrint {
        val r = Random(99 + parts.size.toLong()); val b = AudioPrint.Builder(startS)
        for (p in parts) for (from in p.indices step 5000) {
            val n = minOf(5000, p.size - from)
            // Stereo: i due canali uguali, alternati.
            val pcm = ShortArray(n * 2) { i -> (p[from + i / 2] * gain + r.nextGaussian() * noise).toInt().coerceIn(-32768, 32767).toShort() }
            b.add(pcm, pcm.size, 2, rate)
        }
        return b.build()
    }

    @Test fun `trova la sigla dove comincia in ciascun episodio`() {
        val theme = music(90.0, 1)
        val a = print(music(47.3, 2), theme, music(120.0, 3))
        val b = print(music(12.0, 4), theme, music(150.0, 5), gain = 0.5, noise = 150.0)
        val m = AudioMatch.find(a, b)!!
        assertEquals(47.3, m.start, 0.6)
        assertEquals(137.3, m.end, 0.6)
        assertEquals(12.0, m.otherStart, 0.6)
        assertTrue("errori ${m.errors}", m.errors < 8)
    }

    @Test fun `i tempi contano da dove comincia l'impronta`() {
        val theme = music(60.0, 1)
        val m = AudioMatch.find(print(music(30.0, 2), theme, startS = 1_000.0), print(music(5.0, 3), theme, startS = 1_100.0))!!
        assertEquals(1_030.0, m.start, 0.6)
        assertEquals(1_105.0, m.otherStart, 0.6)
    }

    @Test fun `senza niente in comune non trova nulla`() {
        assertNull(AudioMatch.find(print(music(200.0, 1)), print(music(200.0, 2))))
    }

    @Test fun `il silenzio e i pezzi corti non sono una sigla`() {
        assertNull(AudioMatch.find(print(music(20.0, 1), silence(60.0)), print(music(40.0, 2), silence(60.0))))
        val jingle = music(8.0, 7)
        assertNull(AudioMatch.find(print(music(40.0, 1), jingle, music(40.0, 2)), print(music(20.0, 3), jingle, music(60.0, 4))))
    }

    @Test fun `lo stesso episodio due volte non è una sigla`() {
        val e = music(300.0, 1)
        assertNull(AudioMatch.find(print(e), print(e, noise = 100.0)))
    }

    @Test fun `si salva e si rilegge`() {
        val p = print(music(20.0, 1), startS = 12.5)
        val out = ByteArrayOutputStream().also(p::write)
        val q = AudioPrint.read(ByteArrayInputStream(out.toByteArray()))
        assertNotNull(q)
        assertEquals(12.5, q.startS, 0.0)
        assertArrayEquals(p.codes, q.codes)
    }
}
