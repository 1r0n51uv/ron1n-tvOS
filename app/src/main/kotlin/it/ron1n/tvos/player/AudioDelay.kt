package it.ron1n.tvos.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer

/**
 * Ritardo dell'audio, come in Nuvio: positivo = il suono arriva dopo l'immagine (si inserisce
 * silenzio), negativo = arriva prima (si scartano i primi campioni). Vale da quando il sink si
 * svuota, cioè dal prossimo salto: chi lo cambia fa un `seekTo` sulla posizione attuale.
 * Solo PCM a 16 bit; con altri formati il processore resta spento e l'audio passa intatto.
 */
@UnstableApi
class DelayAudioProcessor : BaseAudioProcessor() {
    @Volatile var delayMs = 0
    private var format = AudioFormat.NOT_SET
    private var silenceBytes = 0
    private var skipBytes = 0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioFormat.NOT_SET
        format = inputAudioFormat
        return inputAudioFormat
    }

    override fun onFlush() {
        val frames = Math.abs(delayMs).toLong() * format.sampleRate / 1000
        val bytes = (frames * format.bytesPerFrame).coerceAtMost(Int.MAX_VALUE.toLong() / 2).toInt()
        silenceBytes = if (delayMs > 0) bytes else 0
        skipBytes = if (delayMs < 0) bytes else 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        // Si copia prima l'ingresso: il buffer di uscita può essere lo stesso oggetto (ByteBuffer.put(self) lancia, e rompeva la riproduzione).
        val n = inputBuffer.remaining()
        val data = ByteArray(n).also { inputBuffer.get(it) }
        var from = 0
        if (skipBytes > 0) { val drop = minOf(skipBytes, n); from = drop; skipBytes -= drop }
        val silence = silenceBytes
        silenceBytes = 0
        val out = replaceOutputBuffer(silence + n - from)
        if (silence > 0) out.put(ByteArray(silence))
        out.put(data, from, n - from)
        out.flip()
    }
}

/**
 * Il sink audio di ExoPlayer con il nostro ritardo; il resto (ffmpeg per DTS, TrueHD…) è quello di sempre. [listener] sente l'audio
 * decodificato (ADR 0049); con [decodeAll] anche Dolby e DTS si decodificano qui, invece di passare compressi alla TV.
 */
@UnstableApi
class DelayRenderersFactory(context: Context, private val delay: DelayAudioProcessor, private val listener: ThemeListener? = null, private val decodeAll: Boolean = false) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink {
        // Senza contesto il sink non chiede alla TV quali formati compressi accetta: vale solo il PCM.
        @Suppress("DEPRECATION")
        val sink = (if (decodeAll && listener != null) DefaultAudioSink.Builder().setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES) else DefaultAudioSink.Builder(context))
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf(delay))
            .build()
        return if (listener == null) sink else ListeningAudioSink(sink, listener)
    }
}
