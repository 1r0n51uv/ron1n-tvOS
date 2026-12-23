package it.ron1n.tvos.player

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import it.ron1n.tvos.core.audio.AudioPrint
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/**
 * L'audio dei pezzi di un video dentro un'impronta (ADR 0046). In due tempi: [add] mette da parte in [spool] solo l'audio, ancora
 * compresso, di ogni pezzo scaricato; [decode] lo decodifica tutto di fila. Tenendo il decoder aperto durante i download, Android 11 lo
 * crede bloccato dopo 3 secondi con dell'audio in sospeso e lo chiude; aprirne uno per pezzo lascerebbe un vuoto a ogni giunta.
 */
class SoundReader(private val spool: File) : Closeable {
    private val out = DataOutputStream(spool.outputStream().buffered())
    private var format: MediaFormat? = null
    private var sample = ByteBuffer.allocate(64 * 1024)
    /** Il decoder usato, per il log. */
    var decoder = ""; private set

    fun add(file: File) {
        val x = MediaExtractor()
        try {
            x.setDataSource(file.path)
            val track = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: throw HlsPieces.Unsupported("pezzo senza audio")
            x.selectTrack(track)
            val f = x.getTrackFormat(track)
            if (format == null) format = f
            if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).let { if (it > sample.capacity()) sample = ByteBuffer.allocate(it) }
            while (x.sampleTrackIndex >= 0) {
                val n = x.readSampleData(sample, 0)
                if (n > 0) { out.writeInt(n); out.write(sample.array(), sample.arrayOffset(), n) }
                x.advance()
            }
        } finally {
            x.release()
        }
    }

    /** L'impronta di tutto quello che si è messo da parte, che comincia a [startS] secondi. [alive] falso: si smette, e torna null. */
    fun decode(startS: Double, alive: () -> Boolean): AudioPrint? {
        out.flush()
        val f = format ?: throw IOException("nessun audio")
        val mime = f.getString(MediaFormat.KEY_MIME)!!
        // Prima quello software: quello del produttore può essere uno solo, e serve al film.
        val c = software(mime)?.let { runCatching { MediaCodec.createByCodecName(it) }.getOrNull() } ?: MediaCodec.createDecoderByType(mime)
        try {
            decoder = c.name
            c.configure(f, null, null, 0)
            c.start()
            return DataInputStream(spool.inputStream().buffered()).use { Run(c, AudioPrint.Builder(startS)).all(it, alive) }
        } finally {
            runCatching { c.stop() }
            c.release()
        }
    }

    override fun close() { runCatching { out.close() }; spool.delete() }

    private class Run(private val c: MediaCodec, private val into: AudioPrint.Builder) {
        private val info = MediaCodec.BufferInfo()
        private var pcm = ShortArray(0)
        private var bytes = ByteArray(0)
        private var rate = 0
        private var channels = 0

        fun all(input: DataInputStream, alive: () -> Boolean): AudioPrint? {
            var time = 0L; var fed = false
            var last = SystemClock.elapsedRealtime()
            while (true) {
                if (!alive()) return null
                val i = if (fed) -1 else c.dequeueInputBuffer(WAIT_US)
                if (i >= 0) {
                    val n = next(input)
                    // I tempi veri non servono, basta che crescano.
                    if (n < 0) { c.queueInputBuffer(i, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                    else { c.getInputBuffer(i)!!.put(bytes, 0, n); c.queueInputBuffer(i, 0, n, time, 0); time += 20_000 }
                    last = SystemClock.elapsedRealtime()
                }
                val o = c.dequeueOutputBuffer(info, if (fed) WAIT_US else 0)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) format(c.outputFormat)
                if (o >= 0) {
                    if (info.size > 0) take(c.getOutputBuffer(o)!!)
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return into.build()
                    last = SystemClock.elapsedRealtime()
                }
                if (SystemClock.elapsedRealtime() - last > STUCK_MS) throw IOException("decoder fermo")
            }
        }

        /** Il prossimo campione compresso in [bytes]: quanti byte, o -1 se sono finiti. */
        private fun next(input: DataInputStream): Int {
            val n = try { input.readInt() } catch (e: EOFException) { return -1 }
            if (bytes.size < n) bytes = ByteArray(n)
            input.readFully(bytes, 0, n)
            return n
        }

        private fun take(b: ByteBuffer) {
            if (rate == 0) format(c.outputFormat)
            val n = info.size / 2
            if (pcm.size < n) pcm = ShortArray(n)
            b.position(info.offset); b.limit(info.offset + info.size)
            b.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().get(pcm, 0, n)
            into.add(pcm, n, channels, rate)
        }

        private fun format(f: MediaFormat) {
            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        }
    }

    private companion object {
        const val WAIT_US = 10_000L
        const val STUCK_MS = 10_000L

        fun software(mime: String): String? = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .firstOrNull { c -> !c.isEncoder && c.supportedTypes.any { it.equals(mime, true) } && c.name.lowercase().let { it.startsWith("omx.google.") || it.startsWith("c2.android.") } }?.name
    }
}
