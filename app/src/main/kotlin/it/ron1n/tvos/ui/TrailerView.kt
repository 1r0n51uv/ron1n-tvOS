package it.ron1n.tvos.ui

import android.content.Context
import android.graphics.Color
import android.view.TextureView
import android.widget.FrameLayout
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import it.ron1n.tvos.trailer.InAppYouTubeExtractor
import it.ron1n.tvos.trailer.YoutubeChunkedDataSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Il trailer nello sfondo della home dopo qualche secondo di focus fermo su un titolo (come Nuvio).
 * L'indirizzo del video lo estrae lo stesso codice di Nuvio ([InAppYouTubeExtractor], poi ExoPlayer
 * lo riproduce su una TextureView: video e audio separati si uniscono). Il player nasce quando serve e si
 * rilascia appena finisce; parte muto (salvo impostazione) e compare in dissolvenza solo al primo fotogramma.
 */
@UnstableApi
class TrailerView(context: Context) : FadedFrameLayout(context) {
    private var player: ExoPlayer? = null
    private var texture: TextureView? = null
    private var scope: CoroutineScope? = null
    private var job: Job? = null
    private var videoId = ""

    init { alpha = 0f; isClickable = false; isFocusable = false; descendantFocusability = FOCUS_BLOCK_DESCENDANTS }

    val active get() = videoId.isNotEmpty()

    fun play(id: String, sound: Boolean, onFail: () -> Unit = {}, onPlaying: () -> Unit = {}) {
        if (id == videoId) return
        stop(immediate = true)
        videoId = id
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scope = it }
        android.util.Log.i("ron1n", "I/Trailer: avvio $id")
        job = s.launch {
            val source = runCatching { extractor.extractPlaybackSource("https://www.youtube.com/watch?v=$id", maxVideoHeight = 1080) }
                .onFailure { android.util.Log.w("ron1n", "W/Trailer: estrazione: ${it.message}") }.getOrNull()
            if (videoId != id) return@launch
            if (source == null) { android.util.Log.w("ron1n", "W/Trailer: nessun flusso (limite YouTube o video non disponibile)"); videoId = ""; onFail(); return@launch }
            val data = YoutubeChunkedDataSourceFactory()
            val factory = DefaultMediaSourceFactory(data)
            val video = factory.createMediaSource(MediaItem.fromUri(source.videoUrl))
            val media = if (source.audioUrl != null) MergingMediaSource(video, ProgressiveMediaSource.Factory(data).createMediaSource(MediaItem.fromUri(source.audioUrl!!))) else video
            val p = ExoPlayer.Builder(context).build()
            val tv = TextureView(context)
            addView(tv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            p.setVideoTextureView(tv)
            p.addListener(object : Player.Listener {
                override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) { if (size.height > 0) cover(tv, size.width * size.pixelWidthHeightRatio / size.height) }
            })
            p.volume = if (sound) 0.35f else 0f
            p.repeatMode = Player.REPEAT_MODE_OFF
            p.addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() { android.util.Log.i("ron1n", "I/Trailer: in riproduzione"); animate().alpha(1f).setDuration(700).start(); onPlaying() }
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) stop() }
                override fun onPlayerError(e: androidx.media3.common.PlaybackException) { android.util.Log.w("ron1n", "W/Trailer: ${e.errorCodeName}"); stop(); onFail() }
            })
            p.setMediaSource(media)
            p.prepare()
            p.playWhenReady = true
            player = p; texture = tv
        }
    }

    /**
     * Al posto del trailer, riprende lo streaming di «Continua a guardare» qualche secondo prima del punto in cui eri, senza audio
     * (o con quello del trailer). Se non parte (indirizzo scaduto, formato non riconosciuto) chiama [onFail].
     */
    fun playStream(url: String, headers: Map<String, String>, startMs: Long, sound: Boolean, onFail: () -> Unit = {}, onPlaying: () -> Unit = {}) {
        val id = "stream:$url"
        if (id == videoId) return
        stop(immediate = true)
        videoId = id
        android.util.Log.i("ron1n", "I/Trailer: anteprima dello streaming dal secondo ${startMs / 1000}")
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setUserAgent(headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: "ron1n-tvOS")
            .setDefaultRequestProperties(headers.filterKeys { !it.equals("User-Agent", true) })
        val p = ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(http)).build()
        val tv = TextureView(context)
        addView(tv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        p.setVideoTextureView(tv)
        p.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) { if (size.height > 0) cover(tv, size.width * size.pixelWidthHeightRatio / size.height) }
            override fun onRenderedFirstFrame() { animate().alpha(1f).setDuration(700).start(); onPlaying() }
            override fun onPlayerError(e: androidx.media3.common.PlaybackException) { android.util.Log.w("ron1n", "W/Trailer: anteprima: ${e.errorCodeName}"); stop(); onFail() }
        })
        p.volume = if (sound) 0.35f else 0f
        val item = MediaItem.Builder().setUri(url).apply { if (url.contains(".m3u8")) setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8) }.build()
        p.setMediaItem(item, startMs.coerceAtLeast(0))
        p.prepare()
        p.playWhenReady = true
        player = p; texture = tv
    }

    /** Copia l'immagine attuale del video (ridotta alla misura di [dst]); falso se il video non è ancora pronto. */
    fun grab(dst: android.graphics.Bitmap): Boolean = runCatching { texture?.takeIf { it.isAvailable }?.getBitmap(dst) != null }.getOrDefault(false)

    /** Il video riempie il riquadro tagliando i bordi (come «Ritaglia»), senza deformarsi. */
    private fun cover(tv: TextureView, ratio: Float) {
        val w = width; val h = height
        if (w <= 0 || h <= 0) { post { cover(tv, ratio) }; return }
        val (tw, th) = if (w.toFloat() / h > ratio) w to (w / ratio).toInt() else (h * ratio).toInt() to h
        tv.layoutParams = LayoutParams(tw, th, android.view.Gravity.CENTER)
    }

    fun stop(immediate: Boolean = false) {
        if (videoId.isEmpty() && player == null) return
        videoId = ""
        job?.cancel(); scope?.cancel(); scope = null
        val p = player; val tv = texture
        player = null; texture = null
        val done = Runnable { runCatching { p?.release(); tv?.let { removeView(it) } } }
        if (immediate || p == null) { alpha = 0f; done.run() } else animate().alpha(0f).setDuration(350).withEndAction(done).start()
    }

    private companion object { val extractor by lazy { InAppYouTubeExtractor() } }
}
