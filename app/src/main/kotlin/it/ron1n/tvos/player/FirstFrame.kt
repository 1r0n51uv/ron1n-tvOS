package it.ron1n.tvos.player

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock

/**
 * La prima immagine di un pezzo di video, piccola, con un decoder che resta aperto da un pezzo all'altro (ADR 0044): il
 * `MediaMetadataRetriever` ne apre e chiude due per ogni immagine, e sulla TV è quasi metà del tempo. Da un thread solo; se qualcosa non
 * va torna null, e chi chiama usa il lettore di Android.
 */
class FirstFrame(private val maxW: Int, private val maxH: Int) {
    private var codec: MediaCodec? = null
    private var opened = ""

    fun grab(path: String): Bitmap? {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(path)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/") } ?: return null
            ex.selectTrack(track)
            while (ex.sampleTime >= 0 && ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC == 0) if (!ex.advance()) return null
            if (ex.sampleTime < 0) return null
            decode(open(ex.getTrackFormat(track)), ex)
        } catch (e: Exception) {
            close()
            null
        } finally {
            ex.release()
        }
    }

    fun close() {
        codec?.let { c -> runCatching { c.stop() }; runCatching { c.release() } }
        codec = null; opened = ""
    }

    /** Il decoder già aperto se il video è fatto allo stesso modo, altrimenti uno nuovo. */
    private fun open(f: MediaFormat): MediaCodec {
        val mime = f.getString(MediaFormat.KEY_MIME)!!
        val key = "$mime ${f.getInteger(MediaFormat.KEY_WIDTH)}×${f.getInteger(MediaFormat.KEY_HEIGHT)}"
        codec?.let { if (key == opened) return it }
        close()
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_INPUT)
        val c = MediaCodec.createDecoderByType(mime)
        codec = c
        c.configure(f, null, null, 0)
        c.start()
        opened = key
        return c
    }

    private fun decode(c: MediaCodec, ex: MediaExtractor): Bitmap? {
        val until = SystemClock.elapsedRealtime() + WAIT_MS
        val i = c.dequeueInputBuffer(WAIT_MS * 1000)
        check(i >= 0) { "decoder occupato" }
        val size = ex.readSampleData(c.getInputBuffer(i)!!, 0)
        // Un'immagine sola e poi la fine: il decoder la dà subito, senza aspettare le successive.
        c.queueInputBuffer(i, 0, size.coerceAtLeast(0), 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        val info = MediaCodec.BufferInfo()
        while (SystemClock.elapsedRealtime() < until) {
            val o = c.dequeueOutputBuffer(info, 20_000)
            if (o < 0) continue
            val b = if (info.size > 0) c.getOutputImage(o)?.use(::small) else null
            c.releaseOutputBuffer(o, false)
            if (b != null || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { c.flush(); return b }
        }
        error("nessuna immagine")
    }

    /** L'immagine rimpicciolita leggendo solo i punti che servono: quattro di luce e uno di colore per ognuno dei suoi. */
    private fun small(img: Image): Bitmap {
        val crop = img.cropRect
        val k = minOf(maxW.toFloat() / crop.width(), maxH.toFloat() / crop.height(), 1f)
        val w = (crop.width() * k).toInt().coerceAtLeast(1); val h = (crop.height() * k).toInt().coerceAtLeast(1)
        val (py, pu, pv) = img.planes
        val by = py.buffer; val bu = pu.buffer; val bv = pv.buffer
        val hd = crop.height() >= 720
        val out = IntArray(w * h)
        fun x(i: Int, quarter: Int) = crop.left + ((i * 4 + quarter) * crop.width() / (w * 4))
        fun y(j: Int, quarter: Int) = crop.top + ((j * 4 + quarter) * crop.height() / (h * 4))
        for (j in 0 until h) {
            val y1 = y(j, 1) * py.rowStride; val y2 = y(j, 3) * py.rowStride
            val cy = y(j, 2) / 2
            for (i in 0 until w) {
                val x1 = x(i, 1) * py.pixelStride; val x2 = x(i, 3) * py.pixelStride
                val cx = x(i, 2) / 2
                val light = ((by.get(y1 + x1).toInt() and 255) + (by.get(y1 + x2).toInt() and 255) +
                    (by.get(y2 + x1).toInt() and 255) + (by.get(y2 + x2).toInt() and 255)) / 4
                out[j * w + i] = rgb(light, bu.get(cy * pu.rowStride + cx * pu.pixelStride).toInt() and 255,
                    bv.get(cy * pv.rowStride + cx * pv.pixelStride).toInt() and 255, hd)
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.RGB_565)
    }

    companion object {
        private const val MAX_INPUT = 2 * 1024 * 1024
        private const val WAIT_MS = 1_500L

        /** Da YUV a colore: BT.709 per l'alta definizione ([hd]), BT.601 per il resto. */
        fun rgb(y: Int, u: Int, v: Int, hd: Boolean): Int {
            val l = 1192 * (y - 16).coerceAtLeast(0); val d = u - 128; val e = v - 128
            val r = l + (if (hd) 1836 else 1634) * e
            val g = l - (if (hd) 218 * d + 546 * e else 401 * d + 832 * e)
            val b = l + (if (hd) 2163 else 2066) * d
            fun c(n: Int) = (n + 512 shr 10).coerceIn(0, 255)
            return (0xFF shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
        }
    }
}
