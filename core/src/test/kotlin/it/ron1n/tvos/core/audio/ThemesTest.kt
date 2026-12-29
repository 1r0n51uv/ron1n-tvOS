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

class ThemesTest {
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

    /** Ascolta [parts] di fila, con volume e rumore suoi (come un'altra compressione); [each] dopo ogni pezzetto. */
    private fun listen(vararg parts: DoubleArray, gain: Double = 1.0, noise: Double = 0.0, each: (HeardAudio) -> Unit = {}): HeardAudio {
        val r = Random(99 + parts.size.toLong()); val h = HeardAudio()
        h.startAt(0.0)
        for (p in parts) for (from in p.indices step 5000) {
            val n = minOf(5000, p.size - from)
            h.add(FloatArray(n) { (p[from + it] * gain + r.nextGaussian() * noise).toFloat() }, n, rate)
            each(h)
        }
        return h
    }

    private fun HeardAudio.all() = codes.copyOf(end)

    private val theme = music(80.0, 1)
    private fun learned() = Theme.cut(listen(music(30.3, 2), theme, music(20.0, 3)).all(), 30.3, 110.3, "tt1:1:1", true)!!

    @Test fun `riconosce la sigla in un altro punto, pochi secondi dopo il suo inizio`() {
        val t = learned()
        for (care in Care.entries) {
            var spot: Spot? = null; var when_ = 0.0
            listen(music(57.77, 4), theme, music(20.0, 5), gain = 0.4, noise = 100.0) { h ->
                if (spot == null) Themes.spot(h.codes, h.end, listOf(t), care)?.let { spot = it; when_ = h.end * HeardAudio.STEP_S }
            }
            val s = spot!!
            assertEquals(57.77, s.start, 0.3)
            assertEquals(137.77, s.end, 0.3)
            assertTrue("$care dopo ${when_ - 57.77}", when_ - 57.77 < 10)
        }
    }

    @Test fun `la riconosce anche entrando a metà`() {
        val t = learned(); val h = HeardAudio(); val from = 30.0
        // Un salto porta dentro la sigla, che in questo episodio inizia al secondo 10.
        h.startAt(10 + from)
        val half = theme.copyOfRange((from * rate).toInt(), theme.size)
        h.add(FloatArray(12 * rate) { half[it].toFloat() }, 12 * rate, rate)
        val s = Themes.spot(h.codes, h.end, listOf(t), Care.NORMAL)!!
        assertEquals(10.0, s.start, 0.3)
        assertEquals(90.0, s.end, 0.3)
    }

    @Test fun `altra musica e silenzio non sono la sigla`() {
        val t = learned()
        listen(music(150.0, 6), silence(20.0), music(150.0, 7)) { h ->
            for (c in Care.entries) assertNull(Themes.spot(h.codes, h.end, listOf(t), c))
        }
    }

    @Test fun `con un pezzo che si ripete aspetta di sapere a che punto si trova`() {
        val chorus = music(12.0, 20); val verse = music(15.0, 21)
        val song = chorus + verse + chorus + music(20.0, 22)
        val t = Theme.cut(listen(music(5.0, 2), song, music(10.0, 3)).all(), 5.0, 5.0 + song.size.toDouble() / rate, "a", true)!!
        val starts = ArrayList<Double>()
        listen(music(40.0, 4), song, music(10.0, 5)) { h -> Themes.spot(h.codes, h.end, listOf(t), Care.NORMAL)?.let { starts += it.start } }
        assertTrue(starts.isNotEmpty())
        starts.forEach { assertEquals(40.0, it, 0.3) }
    }

    @Test fun `non impara una sigla che non ha sentito`() {
        val h = HeardAudio(); h.startAt(0.0)
        val m = music(20.0, 2); h.add(FloatArray(m.size) { m[it].toFloat() }, m.size, rate)
        h.startAt(100.0); h.add(FloatArray(m.size) { m[it].toFloat() }, m.size, rate)
        assertNull(Theme.cut(h.codes, 20.0, 100.0, "a", true))
        assertNotNull(Theme.cut(h.codes, 5.0, 100.0, "a", true))
        assertNull(Theme.cut(h.codes, 5.0, 6.0, "a", true))
        assertNull(Theme.cut(h.codes, 1_000.0, 1_090.0, "a", true))
    }

    @Test fun `trova da sola il tratto uguale in due episodi, solo alla fine`() {
        val first = listen(music(47.3, 2), theme, music(60.0, 3)).all()
        var found: Pair<Double, Double>? = null; var at = 0.0; var next = 0
        listen(music(12.0, 4), theme, music(60.0, 5), gain = 0.5, noise = 100.0) { h ->
            if (found == null && h.end >= next) { next = h.end + 80; Repeat.justEnded(h.codes, h.end, first)?.let { found = it; at = h.end * HeardAudio.STEP_S } }
        }
        val (start, end) = found!!
        assertEquals(12.0, start, 0.7)
        assertEquals(92.0, end, 0.7)
        assertTrue("trovata a $at", at > 92)
    }

    @Test fun `senza la fine sentita, o nello stesso episodio, non trova niente`() {
        val cut = listen(music(47.3, 2), theme.copyOf(theme.size / 2)).all()
        val whole = listen(music(12.0, 4), theme, music(30.0, 5))
        assertNull(Repeat.justEnded(whole.codes, whole.end, cut))
        val e = listen(music(260.0, 1)).all()
        assertNull(Repeat.justEnded(e, e.size, e))
        assertNull(Repeat.justEnded(whole.codes, whole.end, listen(music(200.0, 8)).all()))
    }

    @Test fun `le sigle si salvano, si rileggono e si confrontano`() {
        val a = learned(); val b = Theme("tt1:1:2", false, 0.05, 80.0, listen(theme, noise = 100.0).all())
        val out = ByteArrayOutputStream().also { Theme.write(listOf(a, b), it) }
        val (x, y) = Theme.read(ByteArrayInputStream(out.toByteArray()))
        assertArrayEquals(a.codes, x.codes); assertEquals(a.lead, x.lead, 0.0); assertEquals(a.length, x.length, 0.0)
        assertEquals("tt1:1:2", y.origin); assertTrue(x.marked && !y.marked)
        assertTrue(Themes.same(a, b))
        val other = Theme("c", false, 0.0, 60.0, listen(music(60.0, 9)).all())
        assertTrue(!Themes.same(a, other))
    }

    @Test fun `gli istanti diversi di due ascolti non contano`() {
        val t = learned()
        for (k in 0 until 10) {
            val lead = 20.0 + k * HeardAudio.STEP_S / 10
            val h = listen(music(lead, 4), theme.copyOf(rate * 25))
            val s = Themes.spot(h.codes, h.end, listOf(t), Care.NORMAL)!!
            assertEquals(lead, s.start, 0.1)
            assertTrue("sfasamento $k: ${s.errors}", s.errors < 5)
        }
    }
}
