package it.ron1n.tvos.player

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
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
    private val positions: PlaybackPositions by inject()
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
    private val live get() = intent.getBooleanExtra(EXTRA_LIVE, false)
    private val iptv: it.ron1n.tvos.iptv.IptvRepository by inject()
    private val prefs: it.ron1n.tvos.settings.AppSettings by inject()
    private val torrent: it.ron1n.tvos.core.torrent.TorrentEngine by inject()
    private var zapped = false
    private val addons: it.ron1n.tvos.content.AddonRepository by inject()
    private val sources: it.ron1n.tvos.content.SourcesRepository by inject()
    private val content: it.ron1n.tvos.content.ContentRepository by inject()
    private val introDb: it.ron1n.tvos.core.content.IntroDbClient by inject()
    private val aniSkip: it.ron1n.tvos.core.content.AniSkipClient by inject()
    private lateinit var skipButton: TextView
    private lateinit var nextCard: LinearLayout
    private lateinit var nextText: TextView
    private var segments: List<it.ron1n.tvos.core.content.SkipSegment> = emptyList()
    private var skipTarget: it.ron1n.tvos.core.content.SkipSegment? = null
    private var next: Pair<Int, Int>? = null          // prossimo episodio (stagione, episodio)
    private var nextStream: it.ron1n.tvos.core.content.AddonStream? = null
    private var nextCountdownAt = 0L
    private var nextCancelled = false
    private var nextStarted = false
    private val mediaType get() = runCatching { it.ron1n.tvos.core.content.MediaType.valueOf(intent.getStringExtra(EXTRA_TYPE).orEmpty()) }.getOrDefault(it.ron1n.tvos.core.content.MediaType.MOVIE)
    private val season get() = intent.getIntExtra(EXTRA_SEASON, -1).takeIf { it >= 0 }
    private val episode get() = intent.getIntExtra(EXTRA_EPISODE, -1).takeIf { it >= 0 }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        key = intent.getStringExtra(EXTRA_KEY).orEmpty()
        title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val ch = if (live) it.ron1n.tvos.iptv.LiveSession.current() else null
        if (ch != null) title = ch.name
        buildViews()
        start(ch?.url ?: intent.getStringExtra(EXTRA_URL).orEmpty())
        if (ch != null) showChannelInfo(ch)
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
        // «Salta»: compare sopra la barra quando si è dentro un'intro o nei titoli; OK lo preme.
        skipButton = label(getString(R.string.player_skip), 18f, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(28), 0, dp(28), 0)
            background = GradientDrawable().apply { cornerRadius = dp(14f).toFloat(); setColor(0xE6ECECEC.toInt()) }
            setTextColor(0xFF101218.toInt())
            setShadowLayer(0f, 0f, 0f, 0)
            visibility = View.GONE
        }
        root.addView(skipButton, FrameLayout.LayoutParams(WRAP, dp(48), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, (dm.widthPixels * 90 / 1920f).toInt(), (dm.heightPixels * 60 / 1080f).toInt() + dp(110)) })
        // Scheda del prossimo episodio: parte da sola dopo 10 s, Indietro annulla.
        nextText = label("", 18f, bold = true)
        nextCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(16))
            background = GradientDrawable().apply { cornerRadius = dp(18f).toFloat(); setColor(0xE61A1E28.toInt()); setStroke(dp(1), 0x40FFFFFF) }
            addView(nextText)
            addView(label(getString(R.string.player_next_hint), 13f, color = Palette.TEXT_DIM), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) })
            visibility = View.GONE
        }
        root.addView(nextCard, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, (dm.widthPixels * 90 / 1920f).toInt(), (dm.heightPixels * 60 / 1080f).toInt() + dp(110)) })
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
                if (state == Player.STATE_ENDED) { saveEntry(p.duration, p.duration); if (next != null && nextStream != null && prefs.current.autoNext && !nextCancelled) startNext() else finish() }
            }
            override fun onPlayerError(e: PlaybackException) {
                log.w(TAG, "errore di riproduzione: ${e.errorCodeName} ${e.message}")
                stateText.visibility = View.VISIBLE
                stateText.text = getString(R.string.player_error)
            }
        })
        val subs = intent.getStringArrayListExtra(EXTRA_SUBTITLES).orEmpty().map { subtitle(it, "it") }
        p.setMediaItem(item(url))
        positions.get(key)?.takeIf { PlaybackPositions.resumable(it) }?.let { p.seekTo(it.positionMs) }
        p.prepare()
        p.playWhenReady = true
        player = p
        log.i(TAG, "avvio: ${if (url.startsWith("data:")) "data-uri" else Uri.parse(url).host} (${mimeFor(url) ?: "auto"})")
        if (!live) loadExtras(p, url, subs)
    }

    /** Il tipo di flusso, quando l'indirizzo lo dice: i plugin danno spesso playlist HLS come `data:` o senza estensione. */
    private fun mimeFor(url: String): String? {
        val u = url.lowercase()
        return when {
            u.startsWith("data:application/vnd.apple.mpegurl") || u.startsWith("data:application/x-mpegurl") -> androidx.media3.common.MimeTypes.APPLICATION_M3U8
            u.substringBefore('?').endsWith(".m3u8") || ".m3u8" in u -> androidx.media3.common.MimeTypes.APPLICATION_M3U8
            u.substringBefore('?').endsWith(".mpd") -> androidx.media3.common.MimeTypes.APPLICATION_MPD
            else -> null
        }
    }

    private fun item(url: String, subs: List<MediaItem.SubtitleConfiguration> = emptyList()) =
        MediaItem.Builder().setUri(Uri.parse(url)).setMimeType(mimeFor(url)).setSubtitleConfigurations(subs).build()

    private fun subtitle(url: String, lang: String) = MediaItem.SubtitleConfiguration.Builder(Uri.parse(url))
        .setMimeType(if (url.substringBefore('?').endsWith(".vtt", true)) androidx.media3.common.MimeTypes.TEXT_VTT else androidx.media3.common.MimeTypes.APPLICATION_SUBRIP)
        .setLanguage(lang).setLabel(if (lang == "it") "Italiano" else "English").build()

    /** In parallelo alla partenza: sottotitoli dagli addon, segmenti da saltare, prossimo episodio. */
    private fun loadExtras(p: ExoPlayer, url: String, own: List<MediaItem.SubtitleConfiguration>) {
        val imdb = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty().substringBefore(':')
        val videoId = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty()
        scope.launch {
            val fromAddons = runCatching { addons.subtitles(mediaType, videoId) }.getOrDefault(emptyList())
                .map { subtitle(it.url, if (it.lang.lowercase().startsWith("it")) "it" else "en") }
            val all = (own + fromAddons).distinctBy { it.uri }
            if (all.isNotEmpty() && player === p) {
                // Aggiunge le tracce senza ricominciare: nuovo MediaItem sulla stessa posizione.
                val pos = p.currentPosition
                val play = p.playWhenReady
                p.setMediaItem(item(url, all), pos)
                p.prepare(); p.playWhenReady = play
                autoSubsDone = false
                log.i(TAG, "sottotitoli: ${all.size}")
            }
        }
        if (imdb.isNotEmpty()) scope.launch {
            val movie = mediaType == it.ron1n.tvos.core.content.MediaType.MOVIE
            segments = introDb.segments(imdb, season, episode, movie)
            // Anime: AniSkip riempie intro, riassunto e sigla finale che IntroDB non ha.
            val s = season; val e = episode
            if (!movie && s != null && e != null && segments.none { it.kind == "intro" } ) {
                segments = it.ron1n.tvos.core.content.AniSkipClient.merge(segments, aniSkip.segments(imdb, s, e))
            }
            log.i(TAG, "salti: ${segments.map { s -> "${s.kind}@${s.start.toInt()}" }}")
        }
        val tmdb = intent.getIntExtra(EXTRA_TMDB_ID, 0)
        val s = season; val e = episode
        if (mediaType == it.ron1n.tvos.core.content.MediaType.SERIES && tmdb > 0 && s != null && e != null) scope.launch {
            val seasons = runCatching { content.detail(mediaType, tmdb).seasons }.getOrDefault(emptyList())
            next = it.ron1n.tvos.core.content.NextEpisode.after(s, e, seasons)
            log.i(TAG, "prossimo: $next")
            next?.let { (ns, ne) -> prepareNext(imdb, tmdb, ns, ne) }
        }
    }

    /** Cerca in anticipo la fonte del prossimo episodio (stesso addon e qualità, se c'è). */
    private suspend fun prepareNext(imdb: String, tmdb: Int, ns: Int, ne: Int) {
        val quality = runCatching { it.ron1n.tvos.core.content.StreamRank.Quality.valueOf(intent.getStringExtra(EXTRA_QUALITY).orEmpty()) }.getOrDefault(it.ron1n.tvos.core.content.StreamRank.Quality.UNKNOWN)
        val addon = intent.getStringExtra(EXTRA_ADDON).orEmpty()
        var last = emptyList<it.ron1n.tvos.core.content.AddonStream>()
        kotlinx.coroutines.withTimeoutOrNull(25_000) {
            sources.streams(mediaType, "$imdb:$ns:$ne", tmdb, ns, ne).collect { last = it }
        }
        nextStream = it.ron1n.tvos.core.content.NextEpisode.pick(last, addon, quality)
        log.i(TAG, "fonte del prossimo: ${nextStream?.addon}")
    }

    /** Diretta: nome del canale e programma in onda per qualche secondo. */
    private fun showChannelInfo(ch: it.ron1n.tvos.iptv.IptvChannel) {
        title = ch.name
        (controls.getChildAt(0) as? TextView)?.text = ch.name
        extend()
        scope.launch {
            val e = iptv.nowNext(ch)
            val now = System.currentTimeMillis()
            val cur = e.firstOrNull { it.isNow(now) }
            val nxt = e.firstOrNull { it.startMs >= (cur?.endMs ?: now) }
            timeText.text = listOfNotNull(cur?.title, nxt?.let { "→ ${it.title}" }).joinToString("   ")
            if (cur != null) progress.layoutParams = (progress.layoutParams as FrameLayout.LayoutParams).apply { width = (progressBg.width * ((now - cur.startMs).toFloat() / (cur.endMs - cur.startMs)).coerceIn(0f, 1f)).toInt() }
        }
    }

    /** Su e giù cambiano canale (tra quelli della lista aperta). */
    private fun zap(delta: Int) {
        val ch = it.ron1n.tvos.iptv.LiveSession.step(delta) ?: return
        val p = player ?: return
        zapped = true
        p.setMediaItem(item(ch.url))
        p.prepare()
        p.playWhenReady = true
        showChannelInfo(ch)
    }

    private fun startNext() {
        val (ns, ne) = next ?: return
        val st = nextStream ?: return
        if (nextStarted) return
        nextStarted = true
        savePosition()
        val show = intent.getStringExtra(EXTRA_SHOW).orEmpty()
        val imdb = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty().substringBefore(':')
        val label = "$show · S${ns}E$ne"
        startActivity(Intent(this, PlayerActivity::class.java).putExtras(intent)
            .putExtra(EXTRA_URL, st.url).putExtra(EXTRA_TITLE, label).putExtra(EXTRA_KEY, "$imdb:$ns:$ne").putExtra(EXTRA_VIDEO_ID, "$imdb:$ns:$ne")
            .putExtra(EXTRA_SEASON, ns).putExtra(EXTRA_EPISODE, ne).putExtra(EXTRA_ADDON, st.addon).putExtra(EXTRA_HEADERS, HashMap(st.headers))
            .putStringArrayListExtra(EXTRA_SUBTITLES, ArrayList(st.subtitleUrls)))
        finish()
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
        if (live) {
            if (controls.visibility == View.VISIBLE && System.currentTimeMillis() > hideAt && !controls.hasFocus()) controls.visibility = View.GONE
            return
        }
        val dur = p.duration.takeIf { it > 0 } ?: return
        val pos = p.currentPosition
        timeText.text = "${fmt(pos)} / ${fmt(dur)}"
        progress.layoutParams = (progress.layoutParams as FrameLayout.LayoutParams).apply { width = (progressBg.width * (pos.toFloat() / dur)).toInt() }
        progress.requestLayout()
        val posS = pos / 1000.0
        val seg = segments.firstOrNull { posS >= it.start && posS < it.end - 1 }
        skipTarget = seg
        // Salto automatico (Impostazioni → Player): entra nel tratto e salta da solo.
        if (seg != null && prefs.current.autoSkip && seg.kind != "post-credits") { p.seekTo((seg.end * 1000).toLong()); skipTarget = null; return }
        skipButton.text = getString(if (seg?.isCredits == true || seg?.kind == "post-credits") R.string.player_skip_credits else R.string.player_skip)
        skipButton.visibility = if (seg != null && nextCard.visibility != View.VISIBLE) View.VISIBLE else View.GONE
        // Prossimo episodio: negli ultimi 25 s o quando iniziano i titoli.
        val credits = segments.firstOrNull { it.isCredits }
        val nearEnd = dur - pos < 25_000 || (credits != null && posS >= credits.start)
        if (next != null && nextStream != null && nearEnd && prefs.current.autoNext && !nextCancelled && nextCard.visibility != View.VISIBLE) {
            nextCard.visibility = View.VISIBLE
            nextCountdownAt = System.currentTimeMillis() + 10_000
        }
        if (nextCard.visibility == View.VISIBLE) {
            val left = ((nextCountdownAt - System.currentTimeMillis()) / 1000).toInt() + 1
            nextText.text = getString(R.string.player_next, next?.first ?: 0, next?.second ?: 0, left.coerceAtLeast(0))
            if (left <= 0) startNext()
        }
        if (controls.visibility == View.VISIBLE && System.currentTimeMillis() > hideAt && !controls.hasFocus()) controls.visibility = View.GONE
    }

    private fun fmt(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    private fun extend() { controls.visibility = View.VISIBLE; hideAt = System.currentTimeMillis() + 5_000 }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val p = player
        if (live && p != null && e.action == KeyEvent.ACTION_DOWN && !(controls.visibility == View.VISIBLE && controls.hasFocus())) {
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> { zap(-1); return true }
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(1); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { it.ron1n.tvos.iptv.LiveSession.current()?.let(::showChannelInfo); return true }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> return true
            }
        }
        if (p != null && e.action == KeyEvent.ACTION_DOWN && !(controls.visibility == View.VISIBLE && controls.hasFocus())) {
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (nextCard.visibility == View.VISIBLE) { startNext(); return true }
                    skipTarget?.let { p.seekTo((it.end * 1000).toLong()); skipButton.visibility = View.GONE; return true }
                    p.playWhenReady = !p.playWhenReady; extend(); return true
                }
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
        if (e.action == KeyEvent.ACTION_DOWN && e.keyCode == KeyEvent.KEYCODE_BACK && nextCard.visibility == View.VISIBLE) {
            nextCancelled = true; nextCard.visibility = View.GONE; return true
        }
        if (e.action == KeyEvent.ACTION_DOWN && e.keyCode == KeyEvent.KEYCODE_BACK && controls.visibility == View.VISIBLE && controls.hasFocus()) {
            controls.clearFocus(); controls.visibility = View.GONE; return true
        }
        extend().takeIf { controls.hasFocus() }
        return super.dispatchKeyEvent(e)
    }

    /** Salva dove sei arrivato con tutto il necessario per riprendere (ADR 0024). */
    private fun saveEntry(pos: Long, dur: Long) {
        @Suppress("UNCHECKED_CAST")
        val headers = (intent.getSerializableExtra(EXTRA_HEADERS) as? HashMap<String, String>).orEmpty()
        positions.save(WatchEntry(
            key = key, title = title, type = intent.getStringExtra(EXTRA_TYPE) ?: "MOVIE", tmdbId = intent.getIntExtra(EXTRA_TMDB_ID, 0),
            show = intent.getStringExtra(EXTRA_SHOW).orEmpty(), season = season ?: -1, episode = episode ?: -1, positionMs = pos, durationMs = dur,
            backdrop = intent.getStringExtra(EXTRA_BACKDROP).orEmpty(), url = intent.getStringExtra(EXTRA_URL).orEmpty(), headers = headers,
            addon = intent.getStringExtra(EXTRA_ADDON).orEmpty(), quality = intent.getStringExtra(EXTRA_QUALITY).orEmpty(),
        ))
    }

    private fun savePosition() {
        val p = player ?: return
        if (p.duration > 0 && !live) saveEntry(p.currentPosition, p.duration)
    }

    override fun onPause() {
        savePosition()
        player?.playWhenReady = false
        super.onPause()
    }

    override fun onDestroy() {
        // Uscendo dal player la sessione torrent si chiude e la cache si svuota (ADR 0022). Se parte il prossimo
        // episodio il nuovo player riavvia il motore da capo, quindi si pulisce solo se non sta partendo un altro.
        if (intent.getBooleanExtra(EXTRA_TORRENT, false) && !nextStarted) {
            kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { torrent.stopAndClear() } }
        }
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
        const val EXTRA_LIVE = "live"
        const val EXTRA_TORRENT = "torrent"
        const val EXTRA_BACKDROP = "backdrop"
        const val EXTRA_VIDEO_ID = "videoId"
        const val EXTRA_TYPE = "type"
        const val EXTRA_TMDB_ID = "tmdbId"
        const val EXTRA_SEASON = "season"
        const val EXTRA_EPISODE = "episode"
        const val EXTRA_SHOW = "show"
        const val EXTRA_ADDON = "addon"
        const val EXTRA_QUALITY = "quality"
        const val EXTRA_SUBTITLES = "subtitles"
        private const val TAG = "Player"
    }
}
