package it.ron1n.tvos.clips

import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.player.SeekHud
import it.ron1n.tvos.player.SpinnerView
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * Il player dei video brevi (ADR 0045), a parte da quello dei film: niente «Continua a guardare», fonti, sottotitoli o episodi.
 * OK mette in pausa, ← e → saltano di 10 secondi, Indietro chiude.
 */
@UnstableApi
class ClipPlayerActivity : Activity() {
    private val clips: ClipsRepository by inject()
    private val scope = MainScope()
    private var player: ExoPlayer? = null
    private lateinit var view: PlayerView
    private lateinit var spinner: SpinnerView
    private lateinit var hud: SeekHud
    private lateinit var heading: View
    private lateinit var message: TextView
    private val hideHeading = Runnable { heading.animate().alpha(0f).setDuration(300).start() }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val dm = resources.displayMetrics
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()); isFocusable = true }
        view = PlayerView(this).apply { useController = false; isFocusable = false; descendantFocusability = FrameLayout.FOCUS_BLOCK_DESCENDANTS; setShutterBackgroundColor(0xFF000000.toInt()) }
        root.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
        val side = (dm.widthPixels * 130 / 1920f).toInt()
        heading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xCC000000.toInt(), 0))
            setPadding(side, (dm.heightPixels * 60 / 1080f).toInt(), side, dp(40))
            addView(label(intent.getStringExtra(EXTRA_TITLE).orEmpty(), 24f, bold = true).apply { maxLines = 2 })
            addView(label(listOf(intent.getStringExtra(EXTRA_CHANNEL).orEmpty(), clips.sourceName).filter { it.isNotEmpty() }.distinct().joinToString("  ·  "), 15f, color = Palette.TEXT_DIM))
        }
        root.addView(heading, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        hud = SeekHud(this)
        root.addView(hud, FrameLayout.LayoutParams(MATCH, MATCH))
        spinner = SpinnerView(this)
        root.addView(spinner, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))
        message = label("", 18f).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        root.addView(message, FrameLayout.LayoutParams(dp(560), WRAP, Gravity.CENTER))
        setContentView(root)
        root.requestFocus()
        scope.launch { load(intent.getStringExtra(EXTRA_ID).orEmpty()) }
    }

    private suspend fun load(id: String) {
        val s = try { clips.open(id) } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "W/Highlights: ${e.message}"); null }
        if (s == null) { fail("nessun flusso"); return }
        val factory = DefaultMediaSourceFactory(s.data)
        val video = factory.createMediaSource(MediaItem.fromUri(s.videoUrl))
        val media = s.audioUrl?.let { MergingMediaSource(video, ProgressiveMediaSource.Factory(s.data).createMediaSource(MediaItem.fromUri(it))) } ?: video
        val p = ExoPlayer.Builder(this).build()
        player = p
        p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        p.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { Log.i(TAG, "I/Highlights: in riproduzione"); showHeading(HEADING_MS) }
            override fun onPlaybackStateChanged(state: Int) {
                spinner.visibility = if (state == Player.STATE_BUFFERING) View.VISIBLE else View.GONE
                if (state == Player.STATE_ENDED) finish()
            }
            override fun onPlayerError(e: PlaybackException) = fail(e.errorCodeName)
        })
        view.player = p
        p.setMediaSource(media)
        p.prepare()
        p.playWhenReady = true
    }

    private fun fail(why: String) {
        Log.w(TAG, "W/Highlights: $why")
        spinner.visibility = View.GONE
        message.text = getString(R.string.clips_play_error)
        message.visibility = View.VISIBLE
        showHeading(0)
    }

    /** Titolo e canale in alto per [ms] (0 = finché non cambia qualcosa, es. in pausa). */
    private fun showHeading(ms: Long) {
        heading.removeCallbacks(hideHeading)
        heading.animate().cancel(); heading.alpha = 1f
        if (ms > 0) heading.postDelayed(hideHeading, ms)
    }

    private fun toggle(play: Boolean? = null) {
        val p = player ?: return
        p.playWhenReady = play ?: !p.playWhenReady
        showHeading(if (p.playWhenReady) 1_000 else 0)
    }

    private fun seek(ms: Long) {
        val p = player ?: return
        val dur = p.duration.takeIf { it > 0 } ?: return
        val to = (p.currentPosition + ms).coerceIn(0, (dur - 1_000).coerceAtLeast(0))
        p.seekTo(to)
        hud.flash(ms, to, dur, p.bufferedPosition)
    }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (event.repeatCount == 0) toggle()
            KeyEvent.KEYCODE_MEDIA_PLAY -> toggle(true)
            KeyEvent.KEYCODE_MEDIA_PAUSE -> toggle(false)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> seek(-SEEK_MS)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> seek(SEEK_MS)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> showHeading(if (player?.playWhenReady == true) HEADING_MS else 0)
            else -> return super.onKeyDown(code, event)
        }
        return true
    }

    override fun onStop() { player?.playWhenReady = false; super.onStop() }

    override fun onDestroy() {
        scope.cancel()
        view.player = null
        player?.release(); player = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_CHANNEL = "channel"
        private const val TAG = "ron1n"
        private const val SEEK_MS = 10_000L
        private const val HEADING_MS = 4_000L
    }
}
