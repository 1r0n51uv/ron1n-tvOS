package it.ron1n.tvos.player

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import it.ron1n.tvos.core.audio.AudioPrint
import java.io.Closeable
import java.io.File
import java.io.IOException

/**
 * L'audio dei pezzi di un video, uno dopo l'altro, dentro un'impronta (ADR 0046). Il decoder è uno solo per tutto il tratto: riaprirlo a
 * ogni pezzo lascerebbe un vuoto a ogni giunta.
 */
class SoundReader(private val into: AudioPrint.Builder) : Closeable {
    private var codec: MediaCodec? = null
    private var pcm = ShortArray(0)
    private var rate = 0
    private var channels = 0
    private var fed = 0L
    private val info = MediaCodec.BufferInfo()

    fun add(file: File) {
        val x = MediaExtractor()
        try {
            x.setDataSource(file.path)
            val track = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: throw HlsPieces.Unsupported("pezzo senza audio")
            x.selectTrack(track)
            val c = codec ?: open(x.getTrackFormat(track)).also { codec = it }
            var last = SystemClock.elapsedRealtime()
            while (true) {
                val i = c.dequeueInputBuffer(WAIT_US)
                if (i >= 0) {
                    last = SystemClock.elapsedRealtime()
                    val n = x.readSampleData(c.getInputBuffer(i)!!, 0)
                    // Il buffer si restituisce vuoto: il prossimo pezzo continua da qui.
                    if (n < 0) { c.queueInputBuffer(i, 0, 0, fed, 0); drain(c, 0); return }
                    // I tempi veri non servono, basta che crescano.
                    c.queueInputBuffer(i, 0, n, fed, 0); fed += 20_000
                    x.advance()
                } else if (SystemClock.elapsedRealtime() - last > STUCK_MS) throw IOException("decoder fermo")
                drain(c, 0)
            }
        } finally {
            x.release()
        }
    }

    /** Fa uscire gli ultimi campioni rimasti nel decoder. */
    fun finish() {
        val c = codec ?: return
        val until = SystemClock.elapsedRealtime() + STUCK_MS
        var i = -1
        while (i < 0 && SystemClock.elapsedRealtime() < until) { i = c.dequeueInputBuffer(WAIT_US); drain(c, 0) }
        if (i < 0) return
        c.queueInputBuffer(i, 0, 0, fed, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        while (SystemClock.elapsedRealtime() < until && !drain(c, WAIT_US)) Unit
    }

    override fun close() {
        codec?.let { c -> runCatching { c.stop() }; runCatching { c.release() } }
        codec = null
    }

    private fun open(f: MediaFormat): MediaCodec {
        val c = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
        try { c.configure(f, null, null, 0); c.start() } catch (e: RuntimeException) { c.release(); throw e }
        return c
    }

    /** Passa all'impronta quello che il decoder ha pronto; vero quando ha finito del tutto. */
    private fun drain(c: MediaCodec, firstWaitUs: Long): Boolean {
        var wait = firstWaitUs
        while (true) {
            val o = c.dequeueOutputBuffer(info, wait)
            wait = 0
            when {
                o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> format(c.outputFormat)
                o >= 0 -> {
                    if (info.size > 0) {
                        if (rate == 0) format(c.outputFormat)
                        val n = info.size / 2
                        if (pcm.size < n) pcm = ShortArray(n)
                        val b = c.getOutputBuffer(o)!!
                        b.position(info.offset); b.limit(info.offset + info.size)
                        b.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().get(pcm, 0, n)
                        into.add(pcm, n, channels, rate)
                    }
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
                }
                o == MediaCodec.INFO_TRY_AGAIN_LATER -> return false
            }
        }
    }

    private fun format(f: MediaFormat) {
        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    }

    private companion object {
        const val WAIT_US = 10_000L
        const val STUCK_MS = 5_000L
    }
}
