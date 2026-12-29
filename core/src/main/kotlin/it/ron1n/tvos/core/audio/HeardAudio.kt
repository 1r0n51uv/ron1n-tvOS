package it.ron1n.tvos.core.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * L'impronta dell'audio di un episodio, scritta mentre lo si ascolta (ADR 0049): un numero di 32 bit ogni [STEP_S] secondi, che resta
 * quasi uguale se la stessa musica è compressa in un altro modo o ha un altro volume. Il numero `i` parte dal secondo `i * STEP_S`
 * dell'episodio; quello che non si è sentito (perché saltato) resta [UNHEARD], i momenti muti sono [SILENCE]: nessuno dei due conta.
 *
 * Il metodo è quello di Haitsma e Kalker («A Highly Robust Audio Fingerprinting System», 2002): l'energia di 33 bande tra 300 e 2000 Hz,
 * e per ogni coppia di bande vicine un bit che dice se la differenza cresce o cala rispetto a [BACK] passi prima. Il passo è fitto perché due
 * ascolti non cadono mai negli stessi istanti: con un passo doppio, nel caso peggiore, i bit diversi passavano da 0 a 7 su 32.
 */
class HeardAudio {
    var codes = IntArray(4096) { UNHEARD }
        private set
    /** Dove andrà il prossimo numero: subito dopo l'ultimo sentito. */
    var end = 0
        private set

    private val window = FloatArray(FRAME)
    private var filled = 0
    /** Quanti numeri dall'ultimo salto: i primi [BACK] non hanno un «prima» con cui confrontarsi. */
    private var since = 0
    private val bands = Array(BACK + 1) { DoubleArray(BANDS) }
    private val re = DoubleArray(FRAME)
    private val im = DoubleArray(FRAME)

    // Il ricampionamento a RATE: ogni campione d'uscita è la media di quelli d'ingresso che copre.
    private var rate = 0
    private var sum = 0.0
    private var weight = 0.0

    /** L'audio che arriva da adesso parte dal secondo [atS] (inizio, o dopo un salto). */
    fun startAt(atS: Double) {
        end = (atS / STEP_S).roundToInt().coerceAtLeast(0)
        filled = 0; since = 0; sum = 0.0; weight = 0.0
    }

    /** I primi [n] campioni di [mono], già a un canale solo e nella scala dei 16 bit. */
    fun add(mono: FloatArray, n: Int, sampleRate: Int) {
        if (sampleRate != rate) { rate = sampleRate; sum = 0.0; weight = 0.0 }
        val need = sampleRate.toDouble() / RATE
        for (i in 0 until n) {
            val v = mono[i].toDouble()
            var left = 1.0
            while (weight + left >= need) {
                val part = need - weight
                push(((sum + v * part) / need).toFloat())
                left -= part; sum = 0.0; weight = 0.0
            }
            sum += v * left; weight += left
        }
    }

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
        val now = bands[since % bands.size]; val before = bands[(since + 1) % bands.size]
        for (b in 0 until BANDS) {
            var e = 0.0
            for (k in EDGES[b] until EDGES[b + 1]) e += re[k] * re[k] + im[k] * im[k]
            now[b] = e
        }
        var code = 0
        if (since < BACK || energy / FRAME < SILENCE_RMS * SILENCE_RMS) code = SILENCE
        else {
            for (b in 0 until BANDS - 1) if ((now[b] - now[b + 1]) - (before[b] - before[b + 1]) > 0) code = code or (1 shl b)
            if (code == SILENCE || code == UNHEARD) code = code xor 1
        }
        since++
        if (end >= codes.size) { val old = codes; codes = IntArray(maxOf(end + 1, old.size * 2)) { if (it < old.size) old[it] else UNHEARD } }
        codes[end++] = code
    }

    companion object {
        const val RATE = 11_025
        private const val FRAME = 4096
        private const val HOP = 683
        /** Quanti passi indietro si guarda per dire se una differenza cresce o cala (circa 0,12 s). */
        private const val BACK = 2
        const val STEP_S = HOP.toDouble() / RATE
        /** Quanto dura il tratto su cui si calcola un numero. */
        const val FRAME_S = FRAME.toDouble() / RATE
        const val SILENCE = 0
        const val UNHEARD = Int.MIN_VALUE
        private const val SILENCE_RMS = 30.0
        private const val BANDS = 33

        /** Il numero dice qualcosa: è stato sentito e non era un momento muto. */
        fun counts(code: Int) = code != SILENCE && code != UNHEARD

        private val HANN = DoubleArray(FRAME) { 0.5 - 0.5 * cos(2 * PI * it / (FRAME - 1)) }
        private val EDGES = IntArray(BANDS + 1) { (300.0 * (2000.0 / 300.0).pow(it.toDouble() / BANDS) * FRAME / RATE).toInt() }
        private val BITS = Integer.numberOfTrailingZeros(FRAME)
        private val COS = DoubleArray(FRAME / 2) { cos(-2 * PI * it / FRAME) }
        private val SIN = DoubleArray(FRAME / 2) { sin(-2 * PI * it / FRAME) }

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
