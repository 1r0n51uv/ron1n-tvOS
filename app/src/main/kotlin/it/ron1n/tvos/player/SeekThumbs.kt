package it.ron1n.tvos.player

// Adattato da NuvioPlusIPTV (homelessbrian/NuvioPlusIPTV@2c61e92, GPL-3.0, app/src/main/java/com/nuvio/tv/livetv/thumbs/:
// SeekThumbs.kt e SeekThumbDecoders.kt), a sua volta dall'idea di Nuvio Arc (ysosrs123/NuvioTV-Fork, GPL-3.0). Qui solo i video
// via HTTP (file unico o HLS) e solo col lettore di Android.

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.LruCache
import it.ron1n.tvos.core.log.RotatingLog
import java.io.File
import java.security.MessageDigest

/**
 * Le anteprime della barra di avanzamento (ADR 0044): piccole immagini del video ([W]×[H]) fatte sulla TV leggendo il file a parte,
 * mentre il player ha già un buon margine di buffer. Un thread solo a bassa priorità; le immagini stanno in una cartella della cache
 * (al più [DISK_BYTES]) e poche in memoria. Con [hls] i video HLS si leggono un pezzo alla volta. Se la memoria scarseggia si ferma; se il video non si presta smette e basta.
 */
class SeekThumbs(context: Context, private val log: RotatingLog, private val url: String, private val headers: Map<String, String>, key: String, private val durationMs: Long, private val hls: HlsPieces? = null, private val onReady: () -> Unit) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val step = stepFor(durationMs)
    private val count = (durationMs / step + 1).toInt()
    /** 0 da fare, 1 salvata, 2 provata senza risultato. */
    private val state = ByteArray(count)
    private val root = File(app.cacheDir, "anteprime")
    private val dir = File(root, sha1("$key|$durationMs|$step"))
    private val memory = object : LruCache<Int, Bitmap>(MEMORY_BYTES) { override fun sizeOf(key: Int, value: Bitmap) = value.byteCount }
    private val lock = Object()
    @Volatile private var alive = true
    @Volatile private var target = -1
    @Volatile private var targetAt = 0L
    @Volatile private var position = 0
    @Volatile private var idle = false
    /** Quante volte di fila l'inizio di un pezzo HLS non è bastato: dopo tre si prendono interi. */
    private var headMisses = 0
    private val thread = Thread({ run() }, "anteprime").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }

    fun start() = thread.start()

    fun close() { alive = false; wake() }

    private fun wake() = synchronized(lock) { lock.notifyAll() }

    private fun index(ms: Long) = ((ms + step / 2) / step).toInt().coerceIn(0, count - 1)

    /** Ogni mezzo secondo dal player: dove siamo e se c'è margine per lavorare (in pausa, o con abbastanza buffer davanti). */
    fun update(positionMs: Long, loading: Boolean, playing: Boolean, aheadMs: Long) {
        position = index(positionMs)
        idle = !loading && (!playing || aheadMs >= AHEAD_MS)
    }

    /** Ci si sta spostando a [ms]: si fanno prima le immagini lì attorno. Torna quella che c'è già (o la più vicina), senza aspettare. */
    fun at(ms: Long): Bitmap? {
        val i = index(ms)
        target = i; targetAt = SystemClock.elapsedRealtime(); wake()
        return memory.get(i) ?: (1..NEAR).firstNotNullOfOrNull { d -> memory.get(i - d) ?: memory.get(i + d) }
    }

    private fun seeking() = target >= 0 && SystemClock.elapsedRealtime() - targetAt < SEEK_MS

    private fun run() {
        val r = MediaMetadataRetriever()
        try {
            dir.mkdirs(); dir.setLastModified(System.currentTimeMillis())
            dir.listFiles()?.forEach { f -> f.name.removeSuffix(".jpg").toIntOrNull()?.takeIf { it in 0 until count }?.let { state[it] = 1 } }
            trim(root, dir)
            var opened = false; var made = 0; var misses = 0; var spent = 0L; var urgent = false
            while (alive) {
                // Mentre si cerca l'immagine serve subito; altrimenti il lavoro resta dietro a tutto il resto.
                if (seeking() != urgent) {
                    urgent = !urgent
                    Process.setThreadPriority(if (urgent) Process.THREAD_PRIORITY_DEFAULT else Process.THREAD_PRIORITY_LOWEST)
                }
                // Le immagini già su disco attorno al punto cercato si caricano subito.
                if (seeking() && load(target)) continue
                val i = next(state, if (seeking()) target else position, seeking())
                // Senza margine si fa solo il punto cercato e i suoi vicini: la rete serve prima al video.
                val allowed = idle || (seeking() && kotlin.math.abs(i - target) <= 3)
                if (i < 0 || !allowed || tight()) { pause(if (i < 0) 5_000 else 1_000); continue }
                val at = (i * step).coerceIn(1_000L, (durationMs - 1_000L).coerceAtLeast(1_000L))
                val began = SystemClock.elapsedRealtime()
                val b = if (hls != null) piece(hls, at) else {
                    if (!opened) { r.setDataSource(url, headers); opened = true }
                    grab(r, at)
                }
                if (!alive) return
                if (b == null) {
                    state[i] = 2
                    if (++misses >= 5 && made == 0) { log.i(TAG, "questo video non dà immagini"); return }
                    continue
                }
                save(i, b); made++
                spent += SystemClock.elapsedRealtime() - began
                if (made == 10 || made % 50 == 0) log.i(TAG, "$made fatte, in media ${spent / made} ms")
                if (made % 50 == 0) trim(root, dir)
                // Tra una e l'altra si lascia respirare la rete e il processore, tranne dove si sta cercando.
                // Il primo giro, quello largo, va più svelto: dà presto un'immagine vicina a ogni punto.
                if (!seeking()) pause(if (i % COARSE == 0) 300 else 1_000)
            }
        } catch (e: Throwable) {
            log.i(TAG, "ferme: ${e.javaClass.simpleName}" + if (e is HlsPieces.Unsupported) " (${e.message})" else "")
        } finally {
            runCatching { r.release() }
        }
    }

    /** Porta in memoria la prima immagine salvata attorno a [t]; falso se ci sono già tutte. */
    private fun load(t: Int): Boolean {
        val i = around(t).firstOrNull { it in 0 until count && state[it] == 1.toByte() && memory.get(it) == null } ?: return false
        val b = BitmapFactory.decodeFile(File(dir, "$i.jpg").path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })
        if (b == null) state[i] = 0 else { memory.put(i, b); main.post { if (alive) onReady() } }
        return true
    }

    private fun save(i: Int, b: Bitmap) {
        val tmp = File(dir, "$i.tmp")
        val ok = runCatching { tmp.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 78, it) } && tmp.renameTo(File(dir, "$i.jpg")) }.getOrDefault(false)
        state[i] = if (ok) 1 else 2
        memory.put(i, b)
        main.post { if (alive) onReady() }
    }

    /**
     * L'immagine di un video HLS a [ms]: si scarica solo l'inizio del pezzo che la contiene e, se non basta, il pezzo intero.
     * Un pezzo che non arriva è un'immagine in meno.
     */
    private fun piece(hls: HlsPieces, ms: Long): Bitmap? {
        val short = headMisses < 3
        if (short) fromPiece(hls, ms, head = true)?.let { headMisses = 0; return it }
        val b = if (alive) fromPiece(hls, ms, head = false) else null
        // Conta solo se il pezzo intero è servito: con la rete giù falliscono tutti e due.
        if (short && b != null) headMisses++
        return b
    }

    private fun fromPiece(hls: HlsPieces, ms: Long, head: Boolean): Bitmap? {
        val f = File(dir, "pezzo.tmp")
        val r = MediaMetadataRetriever()
        return try {
            val within = hls.pieceAt(ms, f, head) ?: return null
            r.setDataSource(f.path)
            // Dentro un pezzo il lettore di Android spesso non trova l'immagine più vicina: resta la prima.
            (if (within > FAR_MS) grab(r, within) else null) ?: grab(r, 0)
        } catch (e: HlsPieces.Unsupported) {
            throw e
        } catch (e: Exception) {
            log.i(TAG, "pezzo saltato: ${e.javaClass.simpleName}")
            null
        } finally {
            runCatching { r.release() }
            f.delete()
        }
    }

    private fun grab(r: MediaMetadataRetriever, ms: Long): Bitmap? {
        val o = MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        val b = if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(ms * 1000, o, W, H) else r.getFrameAtTime(ms * 1000, o)
        b ?: return null
        val k = minOf(W.toFloat() / b.width, H.toFloat() / b.height, 1f)
        val out = Bitmap.createBitmap((b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), Bitmap.Config.RGB_565)
        android.graphics.Canvas(out).drawBitmap(b, null, android.graphics.Rect(0, 0, out.width, out.height), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        b.recycle()
        return out
    }

    private fun pause(ms: Long) = synchronized(lock) { if (alive) lock.wait(ms) }

    private fun tight(): Boolean {
        val rt = Runtime.getRuntime()
        if (rt.maxMemory() - (rt.totalMemory() - rt.freeMemory()) < 24L * MB) return true
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        return ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.lowMemory
    }

    companion object {
        const val W = 240
        const val H = 135
        private const val TAG = "Anteprime"
        private const val MB = 1024L * 1024L
        private const val MEMORY_BYTES = 3 * 1024 * 1024
        private const val DISK_BYTES = 60L * MB
        private const val SEEK_MS = 8_000L
        private const val AHEAD_MS = 20_000L
        /** Prima una ogni tante, così presto ce n'è una vicina a qualunque punto della barra. */
        private const val COARSE = 6
        /** Fin dove si prende un'immagine vicina mentre arriva quella giusta: col primo giro fatto ce n'è sempre una. */
        private const val NEAR = COARSE / 2
        /** Oltre questa distanza dall'inizio di un pezzo HLS intero si cerca un'immagine più vicina. */
        private const val FAR_MS = 15_000L

        /** [t] e i suoi vicini fino a [NEAR], dal più vicino. */
        fun around(t: Int): List<Int> = listOf(t) + (1..NEAR).flatMap { listOf(it + t, t - it) }

        /** Circa 300 immagini per video, da una ogni 10 secondi a una al minuto. */
        fun stepFor(durationMs: Long): Long = (durationMs / 300 / 1000).coerceIn(10, 60) * 1000

        /**
         * La prossima da fare, o -1. [seeking]: solo attorno a [from], dove ci si sta spostando; altrimenti allargandosi da [from],
         * prima una ogni [COARSE] e poi tutte.
         */
        fun next(state: ByteArray, from: Int, seeking: Boolean): Int {
            fun todo(i: Int) = i in state.indices && state[i] == 0.toByte()
            if (seeking) for (d in 0..3) { if (todo(from + d)) return from + d; if (todo(from - d)) return from - d }
            for (every in intArrayOf(COARSE, 1)) for (d in state.indices) for (i in intArrayOf(from + d, from - d)) if (i % every == 0 && todo(i)) return i
            return -1
        }

        /** Oltre [DISK_BYTES] se ne vanno i video guardati meno di recente. */
        private fun trim(root: File, keep: File) {
            val dirs = root.listFiles()?.filter { it.isDirectory }?.map { it to it.listFiles().orEmpty().sumOf { f -> f.length() } }?.sortedBy { it.first.lastModified() } ?: return
            var total = dirs.sumOf { it.second }
            for ((d, size) in dirs) { if (total <= DISK_BYTES) return; if (d != keep) { d.deleteRecursively(); total -= size } }
        }

        private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

        /** File unici e HLS via HTTP (o con la playlist nell'indirizzo), non DASH. */
        fun supported(url: String, mime: String?): Boolean =
            (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("data:") && isHls(url, mime)) && mime?.contains("dash", true) != true && !url.substringBefore('?').endsWith(".mpd", true)

        fun isHls(url: String, mime: String?): Boolean = mime?.contains("mpegurl", true) == true || url.substringBefore('?').endsWith(".m3u8", true)

        /**
         * Se si può leggere il video una seconda volta senza togliere il decoder al player: c'è un decoder software, o quello hardware
         * ne regge due. Il 4K e i 10 bit sono esclusi prima (troppo pesanti).
         */
        fun decoderToSpare(mime: String, width: Int, height: Int): Boolean = runCatching {
            val all = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { c -> !c.isEncoder && c.supportedTypes.any { it.equals(mime, true) } }
            fun fits(c: MediaCodecInfo) = runCatching { c.getCapabilitiesForType(mime).videoCapabilities.isSizeSupported(width, height) }.getOrDefault(true)
            fun software(c: MediaCodecInfo) = if (Build.VERSION.SDK_INT >= 29) c.isSoftwareOnly else c.name.lowercase().let { it.startsWith("omx.google.") || it.startsWith("c2.android.") }
            all.any { fits(it) && (software(it) || runCatching { it.getCapabilitiesForType(mime).maxSupportedInstances }.getOrDefault(1) >= 2) }
        }.getOrDefault(false)
    }
}
