package it.ron1n.tvos.core.audio

import it.ron1n.tvos.core.audio.HeardAudio.Companion.STEP_S
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.ceil

/**
 * Una sigla imparata (ADR 0049): i numeri di [HeardAudio] dentro il tratto, anche con dei buchi. [lead]: quanti secondi passano
 * dall'inizio della sigla al primo numero; [length]: quanto dura. [origin]: l'episodio in cui è stata imparata; [marked]: indicata da chi
 * guarda, non trovata dall'app.
 */
class Theme(val origin: String, val marked: Boolean, val lead: Double, val length: Double, val codes: IntArray) {
    /** Quanti numeri servono a riconoscerla. */
    val useful get() = codes.count(HeardAudio::counts)

    companion object {
        /** Con meno di 12 secondi sentiti non la si impara. */
        val MIN_USEFUL = (12 / STEP_S).toInt()
        const val MIN_S = 10.0
        const val MAX_S = 240.0
        private const val VERSION = 1

        /** La sigla tra [startS] e [endS] dell'episodio ascoltato in [heard]; null se se n'è sentita troppo poca. */
        fun cut(heard: IntArray, startS: Double, endS: Double, origin: String, marked: Boolean): Theme? {
            if (endS - startS !in MIN_S..MAX_S) return null
            val from = ceil(startS.coerceAtLeast(0.0) / STEP_S).toInt()
            val to = ((endS - HeardAudio.FRAME_S) / STEP_S).toInt()
            if (to <= from) return null
            val codes = IntArray(to - from + 1) { heard.getOrElse(from + it) { HeardAudio.UNHEARD } }
            // Una sigla corta va sentita quasi tutta, una lunga basta in parte.
            return Theme(origin, marked, from * STEP_S - startS, endS - startS, codes).takeIf { it.useful >= minOf(MIN_USEFUL, codes.size * 4 / 5) }
        }

        fun write(themes: List<Theme>, out: OutputStream) = DataOutputStream(out).run {
            writeInt(VERSION); writeInt(themes.size)
            themes.forEach { t -> writeUTF(t.origin); writeBoolean(t.marked); writeDouble(t.lead); writeDouble(t.length); writeCodes(t.codes, t.codes.size, this) }
            flush()
        }

        fun read(input: InputStream): List<Theme> = DataInputStream(input).run {
            require(readInt() == VERSION)
            List(readInt().also { require(it in 0..100) }) { Theme(readUTF(), readBoolean(), readDouble(), readDouble(), readCodes(this)) }
        }

        fun writeCodes(codes: IntArray, n: Int, out: DataOutputStream) { out.writeInt(n); for (i in 0 until n) out.writeInt(codes[i]) }
        fun readCodes(input: DataInputStream) = IntArray(input.readInt().also { require(it in 0..200_000) }) { input.readInt() }
    }
}

/** Quanto essere sicuri prima di dire «è la sigla»: quanti numeri uguali di fila servono, e quanti bit su 32 possono essere diversi. */
enum class Care(val codes: Int, val errors: Double) { SAFE(128, 8.5), NORMAL(96, 9.5), QUICK(72, 10.0) }

/** Una sigla riconosciuta: dove inizia e finisce in questo episodio. [errors]: bit diversi in media (a caso sono 16). */
class Spot(val theme: Theme, val start: Double, val end: Double, val errors: Double)

object Themes {
    /** Se la parte più lunga è ambigua (un ritornello che torna) si aspetta di averne sentita di più, fino a circa 20 secondi. */
    private val WINDOWS = listOf(1, 2, 3)
    /** Due punti si confondono sotto questa differenza: lo sfasamento tra i passi, da solo, può spostare di qualche bit. */
    private const val CLEAR = 4.0
    /** I punti entro un secondo si somigliano sempre un po', perché le note durano: non sono un altro punto. */
    private const val BESIDE = 16

    /** La sigla che si sta sentendo: confronta gli ultimi numeri di [heard] (fino a [end], escluso) con ogni punto di ogni sigla. */
    fun spot(heard: IntArray, end: Int, themes: List<Theme>, care: Care): Spot? {
        for (w in WINDOWS) {
            val window = care.codes * w
            var best: Theme? = null; var bestAt = 0; var bestErr = 33.0
            val near = ArrayList<Triple<Theme, Int, Double>>()
            for (t in themes) for (at in care.codes / 2..t.codes.size) {
                // Anche i punti appena dopo l'inizio, dove è presto per decidere: se no un ritornello sembrava la sua ripetizione.
                val e = errors(heard, end, t.codes, at, window, minOf(at, care.codes))
                if (e > care.errors + CLEAR) continue
                near += Triple(t, at, e)
                if (e < bestErr) { best = t; bestAt = at; bestErr = e }
            }
            val t = best ?: return null
            if (bestErr > care.errors || bestAt < care.codes) return null
            if (near.any { (o, at, e) -> o === t && kotlin.math.abs(at - bestAt) > BESIDE && e < bestErr + CLEAR }) continue
            val start = (end - bestAt) * STEP_S - t.lead
            return Spot(t, start, start + t.length, bestErr)
        }
        return null
    }

    /**
     * I bit diversi in media tra la fine di [a] e i numeri di [b] prima di [bEnd], nella metà che va peggio: se no bastava una metà uguale
     * per far passare anche l'altra. 33 se i numeri buoni sono meno di [need].
     */
    private fun errors(a: IntArray, aEnd: Int, b: IntArray, bEnd: Int, window: Int, need: Int): Double {
        val len = minOf(window, aEnd, bEnd)
        var bits = 0; var n = 0; var lateBits = 0; var late = 0
        for (j in 1..len) {
            val p = a[aEnd - j]; val q = b[bEnd - j]
            if (p == HeardAudio.UNHEARD) break
            if (HeardAudio.counts(p) && HeardAudio.counts(q)) { bits += Integer.bitCount(p xor q); n++ }
            if (j == len / 2) { lateBits = bits; late = n }
        }
        // Qualche pausa muta nella sigla è normale.
        if (n < need * 3 / 4 || late == 0 || n == late) return 33.0
        return maxOf(lateBits.toDouble() / late, (bits - lateBits).toDouble() / (n - late))
    }

    /** Le due sigle hanno la stessa musica. */
    fun same(a: Theme, b: Theme) = Repeat.find(a.codes, 0, a.codes.size, b.codes, Theme.MIN_S, Theme.MAX_S + 1) != null
}

/** Un tratto uguale in due episodi: i numeri da [from] a [to] del primo stanno [shift] posti più avanti nel secondo. */
class Repeat(val from: Int, val to: Int, val shift: Int, val errors: Double) {
    companion object {
        /** Trovata dall'app, una sigla dura tra 20 secondi e tre minuti e mezzo. Più lungo vuol dire che è lo stesso episodio. */
        const val MIN_S = 20.0
        const val MAX_S = 210.0
        /** Sotto questi bit diversi un numero vale a favore, sopra a sfavore. */
        private const val EVEN = 12
        private const val MUTE = -2
        /** Quanto può calare il punteggio dal suo massimo prima di dire che il tratto è finito (circa 2 secondi di audio diverso). */
        private const val DROP = 64
        private const val GOOD = 10.0

        /** Il tratto comune più forte tra [x] (da [xFrom] a [xTo], escluso) e [y], o null: si prova ogni sfasamento tra i due. */
        fun find(x: IntArray, xFrom: Int, xTo: Int, y: IntArray, minS: Double = MIN_S, maxS: Double = MAX_S): Repeat? {
            val minLen = (minS / STEP_S).toInt()
            var best = 0; var from = 0; var to = 0; var shift = 0
            for (d in minLen - xTo..y.size - minLen - xFrom) {
                val first = maxOf(xFrom, -d)
                var score = 0; var top = 0; var begin = first; var topAt = begin
                // Un numero sì e uno no: il passo è fitto per gli sfasamenti, che qui si provano comunque tutti.
                for (i in first until minOf(xTo, y.size - d) step 2) {
                    val p = x[i]; val q = y[i + d]
                    if (p == HeardAudio.UNHEARD || q == HeardAudio.UNHEARD) { score = 0; top = 0; begin = i + 2; topAt = begin; continue }
                    score += if (p == HeardAudio.SILENCE || q == HeardAudio.SILENCE) MUTE else EVEN - Integer.bitCount(p xor q)
                    if (score > top) {
                        top = score; topAt = i
                        if (top > best && topAt - begin + 1 >= minLen) { best = top; from = begin; to = topAt; shift = d }
                    }
                    if (score <= 0 || score < top - DROP) { score = 0; top = 0; begin = i + 2; topAt = begin }
                }
            }
            if (best == 0) return null
            var bits = 0; var n = 0
            for (i in from..to) { val p = x[i]; val q = y[i + shift]; if (HeardAudio.counts(p) && HeardAudio.counts(q)) { bits += Integer.bitCount(p xor q); n++ } }
            val errors = if (n == 0) 32.0 else bits.toDouble() / n
            return Repeat(from, to, shift, errors).takeIf { errors <= GOOD && (to - from) * STEP_S <= maxS }
        }

        /**
         * La sigla che si è appena finita di sentire in [heard] (fino a [end]) e che c'era anche in [other], un altro episodio: inizio e
         * fine in secondi. Vale solo se in tutti e due si è sentito anche quello che viene dopo: se no non si sa dove finisce.
         */
        fun justEnded(heard: IntArray, end: Int, other: IntArray): Pair<Double, Double>? {
            val after = (3 / STEP_S).toInt()
            val r = find(heard, maxOf(0, end - ((MAX_S + 60) / STEP_S).toInt()), end, other) ?: return null
            fun goesOn(c: IntArray, last: Int, n: Int) = last + after < n && (last + 1..last + after).all { c[it] != HeardAudio.UNHEARD }
            if (!goesOn(heard, r.to, end) || !goesOn(other, r.to + r.shift, other.size)) return null
            // Ogni numero guarda un tratto un po' più lungo del passo: il confine è a metà.
            val half = HeardAudio.FRAME_S / 2
            return r.from * STEP_S + half to r.to * STEP_S + half
        }
    }
}
