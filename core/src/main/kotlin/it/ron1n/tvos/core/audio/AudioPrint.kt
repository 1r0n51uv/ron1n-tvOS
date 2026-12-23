package it.ron1n.tvos.core.audio

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * L'impronta di un tratto d'audio (ADR 0046): un numero di 32 bit ogni [STEP_S] secondi, che resta quasi uguale se la stessa musica è
 * compressa in un altro modo o ha un altro volume. [startS]: a che punto dell'episodio comincia. [SILENCE] segna i momenti muti, che
 * si somigliano tutti e quindi non contano.
 */
class AudioPrint(val startS: Double, val codes: IntArray) {
    val endS get() = startS + codes.size * STEP_S

    fun write(out: OutputStream) = DataOutputStream(out).run { writeDouble(startS); writeInt(codes.size); codes.forEach(::writeInt); flush() }

    /**
     * Costruisce l'impronta a mano a mano che arrivano i campioni, senza tenere l'audio in memoria. Il metodo è quello di Haitsma e
     * Kalker («A Highly Robust Audio Fingerprinting System», 2002): l'energia di 33 bande tra 300 e 2000 Hz, e per ogni coppia di bande
     * vicine un bit che dice se la differenza cresce o cala rispetto a prima. Il passo è quello largo di Chromaprint.
     */
    class Builder(private val startS: Double) {
        private val window = FloatArray(FRAME)
        private var filled = 0
        private var codes = IntArray(1024)
        private var count = 0
        private var before = DoubleArray(BANDS)
        private var now = DoubleArray(BANDS)
        private val re = DoubleArray(FRAME)
        private val im = DoubleArray(FRAME)

        // Il ricampionamento a RATE: ogni campione d'uscita è la media di quelli d'ingresso che copre.
        private var rate = 0
        private var sum = 0.0
        private var weight = 0.0

        /** [n] campioni a 16 bit di [pcm], con i canali alternati. */
        fun add(pcm: ShortArray, n: Int, channels: Int, sampleRate: Int) {
            if (sampleRate != rate) { rate = sampleRate; sum = 0.0; weight = 0.0 }
            val need = sampleRate.toDouble() / RATE
            var i = 0
            while (i + channels <= n) {
                var v = 0.0
                for (c in 0 until channels) v += pcm[i + c]
                v /= channels
                i += channels
                var left = 1.0
                while (weight + left >= need) {
                    val part = need - weight
                    push(((sum + v * part) / need).toFloat())
                    left -= part; sum = 0.0; weight = 0.0
                }
                sum += v * left; weight += left
            }
        }

        fun build() = AudioPrint(startS, codes.copyOf(count))

        private fun push(x: Float) {
            window[filled++] = x
            if (filled < FRAME) return
            frame()
            System.arraycopy(window, HOP, window, 0, FRAME - HOP)
            filled = FRAME - HOP
        }

        private fun frame() {
            var energy = 0.0
            for (i in 0 until FRAME) { val x = window[i]; energy += x * x; re[i] = x * HANN[i]; im[i] = 0.0 }
            fft(re, im)
            for (b in 0 until BANDS) {
                var e = 0.0
                for (k in EDGES[b] until EDGES[b + 1]) e += re[k] * re[k] + im[k] * im[k]
                now[b] = e
            }
            var code = 0
            if (energy / FRAME >= SILENCE_RMS * SILENCE_RMS) {
                for (b in 0 until BANDS - 1) if ((now[b] - now[b + 1]) - (before[b] - before[b + 1]) > 0) code = code or (1 shl b)
                if (code == SILENCE) code = 1
            } else code = SILENCE
            if (count == codes.size) codes = codes.copyOf(count * 2)
            codes[count++] = code
            val t = before; before = now; now = t
        }
    }

    companion object {
        const val RATE = 11_025
        private const val FRAME = 4096
        private const val HOP = 1365
        const val STEP_S = HOP.toDouble() / RATE
        /** Quanto dura il tratto su cui si calcola un numero. */
        const val FRAME_S = FRAME.toDouble() / RATE
        const val SILENCE = 0
        private const val SILENCE_RMS = 30.0
        private const val BANDS = 33

        private val HANN = DoubleArray(FRAME) { 0.5 - 0.5 * cos(2 * PI * it / (FRAME - 1)) }
        private val EDGES = IntArray(BANDS + 1) { (300.0 * (2000.0 / 300.0).pow(it.toDouble() / BANDS) * FRAME / RATE).toInt() }
        private val BITS = Integer.numberOfTrailingZeros(FRAME)
        private val COS = DoubleArray(FRAME / 2) { cos(-2 * PI * it / FRAME) }
        private val SIN = DoubleArray(FRAME / 2) { sin(-2 * PI * it / FRAME) }

        fun read(input: InputStream): AudioPrint = DataInputStream(input).run { AudioPrint(readDouble(), IntArray(readInt().also { require(it in 0..100_000) }) { readInt() }) }

        /** Trasformata di Fourier veloce, sul posto. */
        private fun fft(re: DoubleArray, im: DoubleArray) {
            for (i in 0 until FRAME) {
                val j = Integer.reverse(i) ushr (32 - BITS)
                if (j > i) { val a = re[i]; re[i] = re[j]; re[j] = a; val b = im[i]; im[i] = im[j]; im[j] = b }
            }
            var size = 2
            while (size <= FRAME) {
                val half = size / 2; val stride = FRAME / size
                var i = 0
                while (i < FRAME) {
                    for (k in 0 until half) {
                        val c = COS[k * stride]; val s = SIN[k * stride]
                        val a = i + k; val b = a + half
                        val x = re[b] * c - im[b] * s; val y = re[b] * s + im[b] * c
                        re[b] = re[a] - x; im[b] = im[a] - y
                        re[a] += x; im[a] += y
                    }
                    i += size
                }
                size *= 2
            }
        }
    }
}

/**
 * Il tratto uguale in due episodi (ADR 0046): in secondi nel primo ([start]–[end]) e nel secondo ([otherStart]). [errors]: quanti bit su
 * 32 sono diversi in media; due audio senza niente in comune ne hanno circa 16.
 */
data class AudioMatch(val start: Double, val end: Double, val otherStart: Double, val errors: Double) {
    val length get() = end - start

    companion object {
        /** Una sigla dura tra 20 secondi e tre minuti e mezzo. Più lungo vuol dire che i due video sono lo stesso episodio. */
        const val MIN_S = 20.0
        const val MAX_S = 210.0
        /** Sotto questi bit diversi un punto vale a favore, sopra a sfavore. */
        private const val EVEN = 12
        private const val MUTE = -2
        /** Quanto può calare il punteggio dal suo massimo prima di dire che il tratto è finito (circa 2 secondi di audio diverso). */
        private const val DROP = 64
        private const val GOOD = 10.0

        /**
         * Il tratto comune più forte tra [a] e [b], o null. Si prova ogni sfasamento tra i due, e in ognuno si cerca il pezzo in cui le
         * impronte si somigliano di più.
         */
        fun find(a: AudioPrint, b: AudioPrint, minS: Double = MIN_S, maxS: Double = MAX_S): AudioMatch? {
            val x = a.codes; val y = b.codes
            val minLen = (minS / AudioPrint.STEP_S).toInt()
            var best = 0; var from = 0; var to = 0; var shift = 0
            for (d in -(x.size - minLen)..(y.size - minLen)) {
                var score = 0; var top = 0; var begin = maxOf(0, -d); var topAt = begin
                for (i in maxOf(0, -d) until minOf(x.size, y.size - d)) {
                    val p = x[i]; val q = y[i + d]
                    score += if (p == AudioPrint.SILENCE || q == AudioPrint.SILENCE) MUTE else EVEN - Integer.bitCount(p xor q)
                    if (score > top) {
                        top = score; topAt = i
                        if (top > best && topAt - begin + 1 >= minLen) { best = top; from = begin; to = topAt; shift = d }
                    }
                    if (score <= 0 || score < top - DROP) { score = 0; top = 0; begin = i + 1; topAt = begin }
                }
            }
            if (best == 0) return null
            var bits = 0; var n = 0
            for (i in from..to) { val p = x[i]; val q = y[i + shift]; if (p != AudioPrint.SILENCE && q != AudioPrint.SILENCE) { bits += Integer.bitCount(p xor q); n++ } }
            val errors = if (n == 0) 32.0 else bits.toDouble() / n
            // Ogni numero guarda un tratto un po' più lungo del passo: il punto di confine è a metà.
            val half = AudioPrint.FRAME_S / 2
            val start = a.startS + from * AudioPrint.STEP_S + half; val end = a.startS + to * AudioPrint.STEP_S + half
            return AudioMatch(start, end, start + b.startS - a.startS + shift * AudioPrint.STEP_S, errors)
                .takeIf { errors <= GOOD && it.length <= maxS }
        }
    }
}
