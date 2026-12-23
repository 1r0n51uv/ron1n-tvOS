package it.ron1n.tvos.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import it.ron1n.tvos.core.audio.AudioMatch
import it.ron1n.tvos.core.audio.AudioPrint
import it.ron1n.tvos.core.log.RotatingLog
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Prova (ADR 0046): dove cominciano e finiscono la sigla e i titoli di coda, trovati confrontando l'audio di questo episodio con quello
 * del prossimo e degli altri già letti della serie. Solo HLS. Un thread a bassa priorità che scarica un pezzo per volta, mentre il
 * player ha un buon margine; le impronte (pochi KB) restano nella cache. I risultati si mostrano e basta: non toccano i salti.
 */
class SoundTimes(context: Context, private val log: RotatingLog, series: String, private val current: Episode, private val onChange: (State) -> Unit) {
    /** Un episodio da leggere; [label] distingue le fonti, che possono avere montaggi diversi. */
    class Episode(val season: Int, val number: Int, val label: String, val pieces: HlsPieces)

    enum class Phase { READING, WAITING, READING_NEXT, DONE, FAILED }

    /** [percent] del tratto che si sta leggendo; [bytes] scaricati e [workMs] di lavoro in tutto. [against]: gli episodi confrontati. */
    data class State(val phase: Phase, val percent: Int = 0, val intro: AudioMatch? = null, val outro: AudioMatch? = null, val against: Int = 0, val bytes: Long = 0, val workMs: Long = 0, val why: String = "")

    private class Prints(val head: AudioPrint, val tail: AudioPrint)

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val root = File(app.cacheDir, "impronte")
    private val dir = File(root, sha1(series))
    private val lock = Object()
    @Volatile private var alive = true
    @Volatile private var idle = false
    @Volatile private var next: Episode? = null
    @Volatile private var nextKnown = false
    @Volatile private var state = State(Phase.READING)
    private var bytes = 0L
    private var workMs = 0L
    private val thread = Thread({ run() }, "tempi-audio").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }

    fun start() = thread.start()

    fun close() { alive = false; synchronized(lock) { lock.notifyAll() } }

    /** Ogni mezzo secondo dal player: se c'è margine per scaricare altro. */
    fun update(loading: Boolean, playing: Boolean, aheadMs: Long) { idle = !loading && (!playing || aheadMs >= AHEAD_MS) }

    /** Il prossimo episodio, appena se ne conosce la fonte; null se non c'è o non si può leggere. */
    fun next(e: Episode?) { next = e; nextKnown = true; synchronized(lock) { lock.notifyAll() } }

    private fun show(s: State) {
        state = s.copy(bytes = bytes, workMs = workMs)
        val now = state
        main.post { if (alive) onChange(now) }
    }

    private fun run() {
        try {
            dir.mkdirs(); dir.setLastModified(System.currentTimeMillis())
            trim()
            val mine = prints(current, Phase.READING) ?: return
            val others = known().mapNotNullTo(ArrayList()) { read(it) }
            compare(mine, others, Phase.WAITING)
            val began = SystemClock.elapsedRealtime()
            while (alive && !nextKnown && SystemClock.elapsedRealtime() - began < NEXT_WAIT_MS) pause(1_000)
            val n = next
            var why = if (n == null) "prossimo episodio non leggibile" else ""
            if (n != null) try {
                val p = prints(n, Phase.READING_NEXT) ?: return
                // Se il prossimo era già tra quelli letti c'è già: due volte non cambia niente.
                others.add(0, p)
            } catch (e: Exception) {
                why = reason(e); log.w(TAG, "prossimo episodio non letto", e)
            }
            if (others.isEmpty()) { log.i(TAG, "niente con cui confrontare"); show(State(Phase.FAILED, why = why)); return }
            compare(mine, others, Phase.DONE)
            val s = state
            log.i(TAG, "sigla ${text(s.intro)}, coda ${text(s.outro)}, ${others.size} episodi, ${bytes / 1_000_000} MB, ${workMs / 1000} s di lavoro")
        } catch (e: Throwable) {
            log.w(TAG, "fermo", e)
            show(state.copy(phase = Phase.FAILED, why = reason(e)))
        }
    }

    private fun reason(e: Throwable) = if (e is IOException && e.message != null) e.message!! else e.javaClass.simpleName

    private fun text(m: AudioMatch?) = if (m == null) "no" else "%.1f–%.1f (errori %.1f)".format(java.util.Locale.ROOT, m.start, m.end, m.errors)

    private fun compare(mine: Prints, others: List<Prints>, phase: Phase) {
        val began = SystemClock.elapsedRealtime()
        // Il tratto più lungo: se la sigla è cambiata, con gli episodi vecchi non esce niente.
        val intro = others.mapNotNull { AudioMatch.find(mine.head, it.head) }.maxByOrNull { it.length }
        val outro = others.mapNotNull { AudioMatch.find(mine.tail, it.tail) }.maxByOrNull { it.length }
        workMs += SystemClock.elapsedRealtime() - began
        show(State(phase, intro = intro, outro = outro, against = others.size))
    }

    /** Le impronte dell'inizio e della fine di un episodio, dalla cache o leggendolo; null se nel frattempo si è chiuso il player. */
    private fun prints(e: Episode, phase: Phase): Prints? {
        val f = File(dir, "${e.season}_${e.number}_${sha1(e.label).take(8)}")
        read(f)?.let { return it }
        val dur = e.pieces.durationMs()
        val headTo = minOf(HEAD_MS, dur * 45 / 100); val tailFrom = maxOf(dur - TAIL_MS, dur * 55 / 100)
        val before = state
        val total = headTo + dur - tailFrom
        // L'inizio si salva appena letto: chiudendo il player a metà resta da leggere solo la fine.
        val half = File(dir, "inizio-${f.name}")
        val head = readOne(half) ?: piece(e, 0, headTo) { show(before.copy(phase = phase, percent = (it * 100 / total).toInt())) }?.also { save(half) { o -> it.write(o) } } ?: return null
        val tail = piece(e, tailFrom, dur) { show(before.copy(phase = phase, percent = ((headTo + it) * 100 / total).toInt().coerceAtMost(100))) } ?: return null
        save(f) { head.write(it); tail.write(it) }
        half.delete()
        return Prints(head, tail)
    }

    private fun save(f: File, write: (OutputStream) -> Unit) {
        val tmp = File(dir, "tmp")
        runCatching { tmp.outputStream().buffered().use(write); tmp.renameTo(f) }
    }

    private fun readOne(f: File): AudioPrint? = if (!f.exists()) null else runCatching { f.inputStream().buffered().use(AudioPrint::read) }.getOrNull()

    private fun piece(e: Episode, from: Long, to: Long, progress: (Long) -> Unit): AudioPrint? {
        val list = e.pieces.between(from, to)
        val start = list.firstOrNull()?.startMs ?: throw IOException("nessun pezzo")
        val tmp = File(dir, "pezzo")
        try {
            SoundReader(File(dir, "audio")).use { r ->
                for (s in list) {
                    while (alive && !idle) pause(500)
                    if (!alive) return null
                    val began = SystemClock.elapsedRealtime()
                    download(e.pieces, s, tmp)
                    bytes += tmp.length()
                    r.add(tmp)
                    workMs += SystemClock.elapsedRealtime() - began
                    progress(s.startMs + s.durMs - start)
                }
                val began = SystemClock.elapsedRealtime()
                val print = r.decode(start / 1000.0) { alive }
                val took = SystemClock.elapsedRealtime() - began
                workMs += took
                log.i(TAG, "S${e.season}E${e.number} da ${start / 1000} s: ${list.size} pezzi, ${r.decoder} in $took ms")
                return print
            }
        } finally {
            tmp.delete()
        }
    }

    /** Un pezzo mancante sfaserebbe tutti i tempi dopo: si riprova, e se non arriva si rinuncia. */
    private fun download(from: HlsPieces, s: HlsPieces.Segment, into: File) {
        var tries = 0
        while (true) try { from.save(s, into); return } catch (e: IOException) {
            if (e is HlsPieces.Unsupported || ++tries >= 3 || !alive) throw e
            pause(2_000)
        }
    }

    /** Gli episodi della serie già letti, dal più vicino a questo. */
    private fun known(): List<File> {
        fun at(s: Int, e: Int) = s * 1000 + e
        val here = at(current.season, current.number)
        return dir.listFiles().orEmpty().mapNotNull { f ->
            val p = f.name.split('_').takeIf { it.size == 3 } ?: return@mapNotNull null
            f to at(p[0].toIntOrNull() ?: return@mapNotNull null, p[1].toIntOrNull() ?: return@mapNotNull null)
        }.filter { it.second != here }.sortedBy { kotlin.math.abs(it.second - here) }.take(NEAR).map { it.first }
    }

    private fun read(f: File): Prints? = if (!f.exists()) null else runCatching { f.inputStream().buffered().use { Prints(AudioPrint.read(it), AudioPrint.read(it)) } }.getOrNull()

    /** Restano le serie guardate più di recente. */
    private fun trim() {
        root.listFiles().orEmpty().filter { it != dir }.sortedByDescending { it.lastModified() }.drop(SERIES - 1).forEach { it.deleteRecursively() }
        dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(EPISODES).forEach { it.delete() }
    }

    private fun pause(ms: Long) = synchronized(lock) { if (alive) lock.wait(ms) }

    private companion object {
        const val TAG = "TempiAudio"
        const val AHEAD_MS = 20_000L
        const val HEAD_MS = 8 * 60_000L
        const val TAIL_MS = 6 * 60_000L
        const val NEXT_WAIT_MS = 120_000L
        const val NEAR = 4
        const val SERIES = 20
        const val EPISODES = 40

        fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
    }
}
