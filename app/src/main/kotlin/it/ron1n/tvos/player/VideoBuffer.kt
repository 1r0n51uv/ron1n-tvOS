package it.ron1n.tvos.player

import android.app.ActivityManager
import android.content.Context
import androidx.media3.exoplayer.DefaultLoadControl

/**
 * Quanta memoria può usare il video già scaricato. Quella normale di Media3 arriva a circa 138 MB: con un 4K, da sola, più di metà di
 * quella che la TV concede all'app (ADR 0001), e il sistema chiudeva le app dietro o rallentava tutto. Il limite segue la TV.
 */
object VideoBuffer {
    private const val MIB = 1024 * 1024

    /** Un terzo della memoria dell'app, tra 48 e 80 MB: a 60 Mbit/s sono 6-10 secondi, molti di più con i flussi normali. */
    fun playerBytes(memoryClassMb: Int): Int = (memoryClassMb / 3).coerceIn(48, 80) * MIB

    fun player(c: Context): DefaultLoadControl =
        build(playerBytes(c.getSystemService(ActivityManager::class.java)?.memoryClass ?: 192), 50_000)

    /** Trailer e anteprime nella Home: durano poco e stanno insieme alle immagini. */
    fun preview(): DefaultLoadControl = build(24 * MIB, 20_000)

    private fun build(bytes: Int, ms: Int) = DefaultLoadControl.Builder()
        .setTargetBufferBytes(bytes)
        .setBufferDurationsMs(ms, ms, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
        .build()
}
