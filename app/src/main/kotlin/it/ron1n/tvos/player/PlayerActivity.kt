package it.ron1n.tvos.player

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.SubtitleView
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.label
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.koin.android.ext.android.inject
import java.util.Locale

/**
 * Il player (ADR 0019): ExoPlayer con il decoder audio ffmpeg. Controlli col telecomando:
 * OK = pausa, ←/→ = ∓10 s, ↑ = barra con audio e sottotitoli, Indietro = esce.
 * Audio in italiano se c'è; altrimenti l'originale con i sottotitoli italiani (ADR 0021).
 */
class PlayerActivity : Activity() {

    private val http: OkHttpClient by inject()
    private val log: RotatingLog by inject()
    private val positions: PlaybackPositions by lazy { PlaybackPositions(this) }
    private val scope = MainScope()
    private var player: ExoPlayer? = null
    private lateinit var surface: SurfaceView
    private lateinit var subtitles: SubtitleView
    private lateinit var controls: LinearLayout
    private lateinit var progress: View
    private lateinit var progressBg: FrameLayout
    private lateinit var timeText: TextView
    private lateinit var stateText: TextView
    private var key = ""
    private var title = ""
    private var hideAt = 0L
    private var autoSubsDone = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        key = intent.getStringExtra(EXTRA_KEY).orEmpty()
        title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        buildViews()
        start(intent.getStringExtra(EXTRA_URL).orEmpty())
        scope.launch {
            var saved = 0
            while (isActive) {
                delay(500)
                tick()
                if (++saved % 20 == 0) savePosition()
            }
        }
    }

    private fun buildViews() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        surface = SurfaceView(this)
        root.addView(surface, FrameLayout.LayoutParams(MATCH, MATCH))
        subtitles = SubtitleView(this).apply { setUserDefaultStyle(); setUserDefaultTextSize(); setBottomPaddingFraction(0.12f) }
        root.addView(subtitles, FrameLayout.LayoutParams(MATCH, MATCH))
        stateText = label("", 28f, bold = true).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        root.addView(stateText, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))

        val dm = resources.displayMetrics
        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xE6000000.toInt()))
            setPadding((dm.widthPixels * 90 / 1920f).toInt(), dp(40), (dm.widthPixels * 90 / 1920f).toInt(), (dm.heightPixels * 60 / 1080f).toInt())
            clipChildren = false
            clipToPadding = false
        }
        controls.addView(label(title, 24f, bold = true).apply { maxLines = 1 })
        progressBg = FrameLayout(this).apply { background = GradientDrawable().apply { cornerRadius = dp(3f).toFloat(); setColor(0x44FFFFFF) } }
        progress = View(this).apply { background = GradientDrawable().apply { cornerRadius = dp(3f).toFloat(); setColor(Color.WHITE) } }
        progressBg.addView(progress, FrameLayout.LayoutParams(0, MATCH))
        controls.addView(progressBg, LinearLayout.LayoutParams(MATCH, dp(6)).apply { topMargin = dp(14) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false; setPadding(dp(4), dp(10), dp(4), dp(4)) }
        timeText = label("", 16f, color = Palette.TEXT_DIM)
        row.addView(timeText, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(pill(R.string.player_audio) { chooseTrack(C.TRACK_TYPE_AUDIO) })
        row.addView(pill(R.string.player_subtitles) { chooseTrack(C.TRACK_TYPE_TEXT) }, LinearLayout.LayoutParams(WRAP, dp(40)).apply { leftMargin = dp(12) })
        controls.addView(row)
        root.addView(controls, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        setContentView(root)
        controls.visibility = View.GONE
    }

    private fun pill(text: Int, onClick: () -> Unit): View {
        val v = label(getString(text), 15f, bold = true).apply { gravity = Gravity.CENTER; setPadding(dp(20), 0, dp(20), 0); setSingleLine() }
        fun bg(f: Boolean) = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setColor(if (f) 0xFFECECEC.toInt() else 0xA6707070.toInt()) }
        v.background = bg(false)
        v.focusScale(1.1f)
        val prev = v.onFocusChangeListener
        v.setOnFocusChangeListener { x, has -> prev?.onFocusChange(x, has); x.background = bg(has); (x as TextView).setTextColor(if (has) 0xFF101218.toInt() else Palette.TEXT) }
        v.setOnClickListener { onClick(); extend() }
        v.layoutParams = LinearLayout.LayoutParams(WRAP, dp(40))
        return v
    }

    private fun start(url: String) {
        if (url.isEmpty()) { finish(); return }
        // Audio: ffmpeg in aiuto al decoder di sistema per DTS, TrueHD, E-AC3 (ADR 0019).
        val renderers = DefaultRenderersFactory(this).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        @Suppress("UNCHECKED_CAST")
        val headers = (intent.getSerializableExtra(EXTRA_HEADERS) as? HashMap<String, String>).orEmpty()
        val data = DefaultDataSource.Factory(this, OkHttpDataSource.Factory(http).setUserAgent(headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: "ron1n-tvOS")
            .setDefaultRequestProperties(headers.filterKeys { !it.equals("User-Agent", true) }))
        val p = ExoPlayer.Builder(this, renderers).setMediaSourceFactory(DefaultMediaSourceFactory(data)).build()
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguages("it", "ita")
            .setPreferredTextLanguages("it", "ita")
            // I sottotitoli si accendono da soli solo se l'audio non è italiano (vedi [onTracks]).
            .setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT or C.SELECTION_FLAG_FORCED)
            .build()
        p.setVideoSurfaceView(surface)
        p.addListener(object : Player.Listener {
            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) { subtitles.setCues(cueGroup.cues) }
            override fun onTracksChanged(tracks: Tracks) = onTracks(tracks)
            override fun onPlaybackStateChanged(state: Int) {
                stateText.visibility = if (state == Player.STATE_BUFFERING) View.VISIBLE else View.GONE
                stateText.text = getString(R.string.detail_loading)
                if (state == Player.STATE_ENDED) { positions.save(key, title, p.duration, p.duration); finish() }
            }
            override fun onPlayerError(e: PlaybackException) {
                log.w(TAG, "errore di riproduzione: ${e.errorCodeName} ${e.message}")
                stateText.visibility = View.VISIBLE
                stateText.text = getString(R.string.player_error)
            }
        })
        p.setMediaItem(MediaItem.fromUri(Uri.parse(url)))
        positions.get(key)?.takeIf { PlaybackPositions.resumable(it) }?.let { p.seekTo(it.positionMs) }
        p.prepare()
        p.playWhenReady = true
        player = p
        log.i(TAG, "avvio: ${Uri.parse(url).host}")
    }

    /** Audio non italiano: accende i sottotitoli italiani se ci sono (ADR 0021). Una volta sola. */
    private fun onTracks(tracks: Tracks) {
        val p = player ?: return
        if (autoSubsDone) return
        val audio = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected } ?: return
        autoSubsDone = true
        val lang = audio.mediaTrackGroup.getFormat(0).language.orEmpty()
        if (lang.startsWith("it")) return
        val sub = tracks.groups.firstOrNull { g -> g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { g.mediaTrackGroup.getFormat(it).language.orEmpty().startsWith("it") } } ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .addOverride(androidx.media3.common.TrackSelectionOverride(sub.mediaTrackGroup, listOf(0))).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
    }

    private fun chooseTrack(type: Int) {
        val p = player ?: return
        val groups = p.currentTracks.groups.filter { it.type == type }
        val names = groups.mapIndexed { i, g ->
            val f = g.mediaTrackGroup.getFormat(0)
            val lang = f.language?.let { Locale(it).displayLanguage.replaceFirstChar { c -> c.titlecase() } } ?: getString(R.string.player_track, i + 1)
            listOfNotNull(lang, f.label?.takeIf { it != lang }, f.channelCount.takeIf { it > 2 }?.let { "${it}ch" }).joinToString(" · ")
        }.toMutableList()
        if (type == C.TRACK_TYPE_TEXT) names += getString(R.string.player_off)
        val sel = groups.indexOfFirst { it.isSelected }.let { if (it < 0 && type == C.TRACK_TYPE_TEXT) names.lastIndex else it }
        AlertDialog.Builder(this).setTitle(if (type == C.TRACK_TYPE_AUDIO) R.string.player_audio else R.string.player_subtitles)
            .setSingleChoiceItems(names.toTypedArray(), sel) { d, which ->
                val b = p.trackSelectionParameters.buildUpon().clearOverridesOfType(type)
                if (which >= groups.size) b.setTrackTypeDisabled(type, true)
                else b.setTrackTypeDisabled(type, false).addOverride(androidx.media3.common.TrackSelectionOverride(groups[which].mediaTrackGroup, listOf(0)))
                p.trackSelectionParameters = b.build()
                d.dismiss()
            }.show()
    }

    private fun tick() {
        val p = player ?: return
        val dur = p.duration.takeIf { it > 0 } ?: return
        val pos = p.currentPosition
        timeText.text = "${fmt(pos)} / ${fmt(dur)}"
        progress.layoutParams = (progress.layoutParams as FrameLayout.LayoutParams).apply { width = (progressBg.width * (pos.toFloat() / dur)).toInt() }
        progress.requestLayout()
        if (controls.visibility == View.VISIBLE && System.currentTimeMillis() > hideAt && !controls.hasFocus()) controls.visibility = View.GONE
    }

    private fun fmt(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    private fun extend() { controls.visibility = View.VISIBLE; hideAt = System.currentTimeMillis() + 5_000 }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val p = player
        if (p != null && e.action == KeyEvent.ACTION_DOWN && !(controls.visibility == View.VISIBLE && controls.hasFocus())) {
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { p.playWhenReady = !p.playWhenReady; extend(); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { p.playWhenReady = true; return true }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> { p.playWhenReady = false; extend(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { p.seekTo(p.currentPosition + 10_000); extend(); return true }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> { p.seekTo((p.currentPosition - 10_000).coerceAtLeast(0)); extend(); return true }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU -> {
                    extend()
                    (controls.getChildAt(2) as? LinearLayout)?.getChildAt(1)?.requestFocus()
                    return true
                }
            }
        }
        if (e.action == KeyEvent.ACTION_DOWN && e.keyCode == KeyEvent.KEYCODE_BACK && controls.visibility == View.VISIBLE && controls.hasFocus()) {
            controls.clearFocus(); controls.visibility = View.GONE; return true
        }
        extend().takeIf { controls.hasFocus() }
        return super.dispatchKeyEvent(e)
    }

    private fun savePosition() {
        val p = player ?: return
        if (p.duration > 0) positions.save(key, title, p.currentPosition, p.duration)
    }

    override fun onPause() {
        savePosition()
        player?.playWhenReady = false
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        player?.release()
        player = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
        const val EXTRA_KEY = "key"
        const val EXTRA_HEADERS = "headers"
        private const val TAG = "Player"
    }
}
