package it.ron1n.tvos.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import it.ron1n.tvos.core.audio.Care
import it.ron1n.tvos.core.audio.HeardAudio
import it.ron1n.tvos.core.audio.Repeat
import it.ron1n.tvos.core.audio.Theme
import it.ron1n.tvos.core.audio.Themes
import it.ron1n.tvos.core.log.RotatingLog
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/** Le sigle imparate (ADR 0049), un file per serie. Quelle indicate a mano restano; quelle trovate dall'app lasciano il posto alle nuove. */
class ThemeStore(context: Context) {
    private val dir = File(context.filesDir, "sigle")
    private val heard = File(context.cacheDir, "sigle")

    fun load(series: Int): List<Theme> = runCatching { File(dir, "$series.bin").inputStream().buffered().use(Theme::read) }.getOrDefault(emptyList())

    fun save(series: Int, themes: List<Theme>) {
        val f = File(dir, "$series.bin")
        if (themes.isEmpty()) { f.delete(); return }
        dir.mkdirs()
        val tmp = File(dir, "$series.tmp")
        tmp.outputStream().buffered().use { Theme.write(themes.sortedByDescending { it.marked }.take(MAX_THEMES), it) }
        tmp.renameTo(f)
    }

    /** Di quante serie si conosce la sigla. */
    fun count() = dir.listFiles { f -> f.extension == "bin" }?.size ?: 0
    fun clear() { dir.deleteRecursively(); heard.deleteRecursively() }
    fun forget(series: Int) { File(dir, "$series.bin").delete(); File(heard, "$series").deleteRecursively() }

    /** L'audio (solo i numeri) degli ultimi episodi ascoltati di una serie, tranne [episode]: serve alla ricerca automatica. */
    fun episodes(series: Int, episode: String): List<IntArray> = File(heard, "$series").listFiles().orEmpty().filter { it.name != name(episode) }
        .sortedByDescending { it.lastModified() }.take(MAX_EPISODES)
        .mapNotNull { f -> runCatching { DataInputStream(f.inputStream().buffered()).use(Theme::readCodes) }.getOrNull() }

    fun saveEpisode(series: Int, episode: String, codes: IntArray, n: Int) {
        val d = File(heard, "$series").apply { mkdirs() }
        val tmp = File(d.parentFile, "$series.tmp")
        DataOutputStream(tmp.outputStream().buffered()).use { Theme.writeCodes(codes, n, it) }
        tmp.renameTo(File(d, name(episode)))
        d.setLastModified(System.currentTimeMillis())
        d.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(MAX_EPISODES + 1).forEach { it.delete() }
        heard.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(MAX_SERIES).forEach { it.deleteRecursively() }
    }

    private fun name(episode: String) = episode.replace(Regex("[^A-Za-z0-9]"), "_")

    private companion object { const val MAX_THEMES = 8; const val MAX_EPISODES = 3; const val MAX_SERIES = 20 }
}

/**
 * Ascolta l'audio che il player sta già riproducendo, senza scaricare niente (ADR 0049): impara la sigla indicata dal pannello «Salti»
 * ([mark]), la riconosce negli altri episodi ([onSpot]) e, con [auto], cerca da sola il tratto che si ripete da un episodio all'altro.
 * Tutto il lavoro sta su un suo thread a bassa priorità; le risposte arrivano sul thread principale.
 */
@UnstableApi
class ThemeListener(
    private val store: ThemeStore, private val log: RotatingLog, private val series: Int, private val episode: String,
    private val auto: Boolean, private val care: Care,
    private val onSpot: (startS: Double, endS: Double) -> Unit, private val onNews: (News) -> Unit,
) {
    enum class News { LEARNED, FOUND, NOT_HEARD }

    /** L'audio va alla TV ancora compresso (Dolby, DTS): qui non c'è niente da ascoltare. */
    @Volatile var compressed = false; private set
    @Volatile var knows = false; private set

    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newSingleThreadExecutor { r -> Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "sigla") }
    private val waiting = AtomicInteger()
    @Volatile private var closed = false

    // Solo sul thread di lavoro.
    private val heard = HeardAudio()
    private var themes = emptyList<Theme>()
    private var others = emptyList<IntArray>()
    private var spotted: Theme? = null
    private var mark: Pair<Double, Double>? = null
    private var told = false
    private var nextSpot = 0
    private var nextSearch = 0
    private var nextSave = SAVE_EVERY
    /** Quanto dura l'episodio: la ricerca automatica guarda solo la prima metà, dove sta la sigla. */
    @Volatile var durationS = 0.0

    init {
        run {
            themes = store.load(series); knows = themes.isNotEmpty()
            if (auto) others = store.episodes(series, episode)
            log.i(TAG, "in ascolto: ${themes.size} sigle, ${others.size} episodi da confrontare, precisione $care")
        }
    }

    private fun run(job: () -> Unit) {
        if (closed) return
        runCatching { work.execute { try { job() } catch (e: Exception) { log.w(TAG, "errore: $e") } } }
    }

    // ------------------------------------------------------------------ dal player (thread della riproduzione)

    private var pcm = C.ENCODING_INVALID
    private var channels = 0
    private var rate = 0
    private var expectedUs = C.TIME_UNSET
    private var offsetUs = 0L

    internal fun onFormat(f: Format) {
        compressed = f.sampleMimeType != MimeTypes.AUDIO_RAW
        pcm = if (compressed) C.ENCODING_INVALID else f.pcmEncoding
        channels = f.channelCount; rate = f.sampleRate
        expectedUs = C.TIME_UNSET
        val known = pcm == C.ENCODING_PCM_16BIT || pcm == C.ENCODING_PCM_FLOAT
        log.i(TAG, "audio: ${f.sampleMimeType} $channels canali $rate Hz" + if (known) "" else ", non si può ascoltare")
    }

    internal fun onOffset(us: Long) { offsetUs = us }
    internal fun onGap() { expectedUs = C.TIME_UNSET }

    internal fun onAudio(buffer: ByteBuffer, timeUs: Long) {
        val size = when (pcm) { C.ENCODING_PCM_16BIT -> 2; C.ENCODING_PCM_FLOAT -> 4; else -> return }
        if (closed || channels <= 0 || rate <= 0) return
        val n = buffer.remaining() / (size * channels)
        if (n == 0) return
        // Se la TV non sta dietro si lascia un buco, non si accumula.
        if (waiting.get() > MAX_WAITING) { expectedUs = C.TIME_UNSET; return }
        val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val mono = FloatArray(n)
        val ch = channels
        if (size == 2) { val s = b.asShortBuffer(); for (i in 0 until n) { var v = 0f; for (c in 0 until ch) v += s.get(); mono[i] = v / ch } }
        else { val s = b.asFloatBuffer(); for (i in 0 until n) { var v = 0f; for (c in 0 until ch) v += s.get(); mono[i] = v / ch * 32767f } }
        val restart = expectedUs == C.TIME_UNSET || abs(timeUs - expectedUs) > GAP_US
        // Il tempo atteso segue quello vero: piccoli scarti non si sommano.
        expectedUs = timeUs + n * 1_000_000L / rate
        val atS = (timeUs - offsetUs) / 1e6
        val hz = rate
        waiting.incrementAndGet()
        run {
            waiting.decrementAndGet()
            if (restart) { heard.startAt(atS); nextSpot = 0; nextSearch = heard.end + SEARCH_EVERY }
            heard.add(mono, n, hz)
            step()
        }
    }

    // ------------------------------------------------------------------ sul thread di lavoro

    private fun step() {
        if (heard.end < nextSpot) return
        nextSpot = heard.end + SPOT_EVERY
        learnMark(false)
        if (spotted == null && themes.isNotEmpty()) Themes.spot(heard.codes, heard.end, themes, care)?.let { s ->
            spotted = s.theme
            log.i(TAG, "riconosciuta a ${(heard.end * HeardAudio.STEP_S).toInt()} s: %.1f–%.1f s, %.1f bit diversi".format(java.util.Locale.ROOT, s.start, s.end, s.errors))
            main.post { if (!closed) onSpot(s.start, s.end) }
        }
        if (!auto) return
        val half = (durationS / 2 / HeardAudio.STEP_S).toInt()
        if (half <= 0) return
        if (heard.end in nextSearch..half) {
            nextSearch = heard.end + SEARCH_EVERY
            if (spotted == null) search()
        }
        if (heard.end >= nextSave && nextSave < half + SAVE_EVERY) { nextSave = heard.end + SAVE_EVERY; keep(half) }
    }

    private fun search() {
        for (o in others) {
            val (start, end) = Repeat.justEnded(heard.codes, heard.end, o) ?: continue
            val t = Theme.cut(heard.codes, start, end, episode, false) ?: continue
            log.i(TAG, "trovata da sola: %.1f–%.1f s".format(java.util.Locale.ROOT, start, end))
            learn(t)
            main.post { if (!closed) { onSpot(start, end); onNews(News.FOUND) } }
            return
        }
    }

    private fun learn(t: Theme) {
        // La stessa musica una volta sola: vale l'ultima indicazione.
        themes = listOf(t) + themes.filter { it.origin != t.origin && it !== spotted && !Themes.same(it, t) }
        spotted = t; knows = true
        store.save(series, themes)
    }

    /** Impara il tratto indicato appena se n'è sentito abbastanza, e meglio se poi si sente anche il resto. */
    private fun learnMark(asked: Boolean) {
        val (start, end) = mark ?: return
        val old = themes.firstOrNull { it.origin == episode && it.marked }
        val t = Theme.cut(heard.codes, start, end, episode, true)
        if (t == null) { if (asked && !told) { told = true; main.post { if (!closed) onNews(News.NOT_HEARD) } }; return }
        val same = old != null && old.length == t.length && old.lead == t.lead
        // Mentre la si sente non si riscrive il file ogni secondo: si aspetta che sia finita.
        if (!asked && heard.end * HeardAudio.STEP_S in start..end) return
        if (same && t.useful <= old!!.useful) return
        learn(t)
        log.i(TAG, "imparata: %.1f–%.1f s, %d numeri su %d".format(java.util.Locale.ROOT, start, end, t.useful, t.codes.size))
        if (old == null) main.post { if (!closed) onNews(News.LEARNED) }
    }

    private fun keep(half: Int) {
        val n = minOf(half, heard.codes.size)
        if ((0 until n).count { HeardAudio.counts(heard.codes[it]) } > Theme.MIN_USEFUL * 2) store.saveEpisode(series, episode, heard.codes, n)
    }

    // ------------------------------------------------------------------ dal pannello «Salti»

    /** In questo episodio la sigla va da [startS] a [endS]. */
    fun mark(startS: Double, endS: Double, asked: Boolean = true) = run {
        mark = startS to endS
        learnMark(asked)
    }

    /** L'indicazione per questo episodio non vale più. */
    fun unmark() = run {
        mark = null; told = false
        if (themes.any { it.origin == episode && it.marked }) { themes = themes.filterNot { it.origin == episode && it.marked }; knows = themes.isNotEmpty(); store.save(series, themes) }
    }

    fun forget() = run { mark = null; themes = emptyList(); others = emptyList(); spotted = null; knows = false; store.forget(series) }

    fun close() {
        if (closed) return
        run {
            val half = (durationS / 2 / HeardAudio.STEP_S).toInt()
            if (auto && half > 0) keep(half)
        }
        closed = true
        work.shutdown()
    }

    private companion object {
        const val TAG = "Sigla"
        const val GAP_US = 60_000L
        /** Pezzetti d'audio in attesa: circa 5 secondi. */
        const val MAX_WAITING = 250
        val SPOT_EVERY = (1 / HeardAudio.STEP_S).toInt()
        val SEARCH_EVERY = (30 / HeardAudio.STEP_S).toInt()
        val SAVE_EVERY = (60 / HeardAudio.STEP_S).toInt()
    }
}

/** Il sink di sempre, che fa sentire a [listener] ogni pezzo d'audio decodificato con il suo tempo. */
@UnstableApi
class ListeningAudioSink(sink: AudioSink, private val listener: ThemeListener) : ForwardingAudioSink(sink) {
    /** Lo stesso pezzo torna finché il sink non l'ha preso tutto: si ascolta una volta sola. */
    private var fresh = true

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        listener.onFormat(inputFormat)
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) { listener.onOffset(outputStreamOffsetUs); super.setOutputStreamOffsetUs(outputStreamOffsetUs) }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (fresh) listener.onAudio(buffer, presentationTimeUs)
        fresh = false
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount).also { fresh = it }
    }

    override fun flush() { fresh = true; listener.onGap(); super.flush() }
    override fun reset() { fresh = true; listener.onGap(); super.reset() }
}
