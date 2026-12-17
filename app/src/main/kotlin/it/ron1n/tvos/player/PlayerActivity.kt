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
import it.ron1n.tvos.ui.setPillText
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
class PlayerActivity : Activity(), PlayerControls {

    private val http: OkHttpClient by inject()
    private val log: RotatingLog by inject()
    private val positions: PlaybackPositions by inject()
    private val scope = MainScope()
    private var player: ExoPlayer? = null
    private lateinit var surface: SurfaceView
    private lateinit var subtitles: SubtitleView
    private lateinit var overlay: PlayerOverlay
    private lateinit var stateText: TextView
    private var lastKeyAt = 0L
    private var pausedAt = 0L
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
    private lateinit var skipButton: it.ron1n.tvos.ui.GlassButton
    private lateinit var nextCard: GlassFrameCard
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

        // I comandi nello stile scelto (ADR 0032): Nuvio con capsula di vetro o Apple TV.
        overlay = PlayerOverlay(this, prefs.current.playerStyle, this)
        overlay.bar.onSeek = { seekBy(it) }
        overlay.bar.onOk = { playPause() }
        overlay.onShown = { on -> subtitles.setBottomPaddingFraction(if (!on) 0.12f else if (prefs.current.playerStyle == it.ron1n.tvos.settings.PlayerStyle.APPLE) 0.34f else 0.30f) }
        overlay.setTitle(title, subtitleLine())
        overlay.setLive(live)
        overlay.setSourcesVisible(intent.getBooleanExtra(EXTRA_FROM_SOURCES, false))
        overlay.setEpisodesVisible(!live && season != null && episode != null && intent.getIntExtra(EXTRA_TMDB_ID, 0) > 0)
        root.addView(overlay.root, FrameLayout.LayoutParams(MATCH, MATCH))

        val dm = resources.displayMetrics
        val sideX = (dm.widthPixels * 90 / 1920f).toInt()
        val above = (dm.heightPixels * 60 / 1080f).toInt() + dp(150)
        // «Salta»: compare sopra i comandi quando si è dentro un'intro o nei titoli; OK lo preme.
        skipButton = playerPill(getString(R.string.player_skip)) { skipTarget?.let { player?.seekTo((it.end * 1000).toLong()) } }.apply { visibility = View.GONE; isFocusable = false }
        root.addView(skipButton, FrameLayout.LayoutParams(WRAP, dp(48), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, sideX, above) })
        // Scheda del prossimo episodio, in vetro: parte da sola dopo 10 s, Indietro annulla.
        nextText = label("", 18f, bold = true)
        nextCard = GlassFrameCard(this).apply {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(16), dp(24), dp(16))
                addView(nextText)
                addView(label(getString(R.string.player_next_hint), 13f, color = Palette.TEXT_DIM), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) })
            })
            visibility = View.GONE
        }
        root.addView(nextCard, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, sideX, above) })
        setContentView(root)
        loadPauseInfo()
    }

    /** La seconda riga sotto il titolo: «S1 E2» per gli episodi, l'anno per i film. */
    private fun subtitleLine(): String {
        val s = season; val e = episode
        return if (s != null && e != null) "S$s E$e" else intent.getStringExtra(EXTRA_YEAR).orEmpty()
    }

    /** Logo, dati e trama per «Stai guardando» (dalla cache dei dettagli, o da TMDB). */
    private fun loadPauseInfo() {
        val tmdb = intent.getIntExtra(EXTRA_TMDB_ID, 0)
        val show = intent.getStringExtra(EXTRA_SHOW).orEmpty().ifEmpty { title }
        overlay.setPauseInfo(show, subtitleLine(), "", intent.getStringExtra(EXTRA_LOGO).orEmpty())
        if (tmdb <= 0 || live) return
        scope.launch {
            val d = runCatching { content.detail(mediaType, tmdb) }.getOrNull() ?: return@launch
            val meta = listOfNotNull(subtitleLine().ifEmpty { null }, d.title.year.ifEmpty { null }.takeIf { season == null },
                d.genres.take(2).joinToString(", ").ifEmpty { null }).joinToString("  ·  ")
            overlay.setPauseInfo(d.title.name, meta, d.title.overview, d.logo.ifEmpty { intent.getStringExtra(EXTRA_LOGO).orEmpty() })
        }
    }

    // ------------------------------------------------------------------ comandi (PlayerControls)

    override fun playPause() {
        val p = player ?: return
        p.playWhenReady = !p.playWhenReady
        if (!p.playWhenReady) pausedAt = System.currentTimeMillis()
        extend()
    }

    override fun seekBy(ms: Long) {
        val p = player ?: return
        p.seekTo((p.currentPosition + ms).coerceIn(0, (p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE)))
        extend()
        tick()
    }

    override fun audio() = chooseTrack(C.TRACK_TYPE_AUDIO)
    override fun subtitles() = chooseTrack(C.TRACK_TYPE_TEXT)
    /** Torna all'elenco delle fonti da cui si è partiti. */
    override fun sources() { savePosition(); finish() }
    override fun nextEpisode() { if (nextStream != null) startNext() }

    /** Gli episodi della stagione in un pannello: sceglierne uno apre le sue fonti (come Nuvio). */
    override fun episodes() {
        val s = season ?: return
        val tmdb = intent.getIntExtra(EXTRA_TMDB_ID, 0)
        scope.launch {
            val eps = runCatching { content.episodes(tmdb, s) }.getOrDefault(emptyList())
            if (eps.isEmpty()) return@launch
            val names = eps.map { "${it.number}. ${it.name}" }
            overlay.choose(getString(R.string.detail_season, s), names, eps.indexOfFirst { it.number == episode }.coerceAtLeast(0)) { i ->
                val e = eps[i]
                if (e.number == episode) return@choose
                savePosition()
                val show = intent.getStringExtra(EXTRA_SHOW).orEmpty()
                val imdb = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty().substringBefore(':')
                startActivity(Intent(this@PlayerActivity, it.ron1n.tvos.content.SourcesActivity::class.java)
                    .putExtra(it.ron1n.tvos.content.SourcesActivity.EXTRA_TYPE, mediaType.name)
                    .putExtra(it.ron1n.tvos.content.SourcesActivity.EXTRA_TITLE, "$show · S${e.season}E${e.number}")
                    .putExtra(it.ron1n.tvos.content.SourcesActivity.EXTRA_VIDEO_ID, "$imdb:${e.season}:${e.number}")
                    .putExtra(it.ron1n.tvos.content.SourcesActivity.EXTRA_TMDB_ID, tmdb)
                    .putExtra(it.ron1n.tvos.content.SourcesActivity.EXTRA_SEASON, e.season).putExtra(it.ron1n.tvos.content.SourcesActivity.EXTRA_EPISODE, e.number)
                    .putExtra(it.ron1n.tvos.content.SourcesActivity.EXTRA_SHOW, show)
                    .putExtra(it.ron1n.tvos.content.SourcesActivity.EXTRA_BACKDROP, e.stillLarge.ifEmpty { intent.getStringExtra(EXTRA_BACKDROP).orEmpty() })
                    .putExtra(it.ron1n.tvos.content.SourcesActivity.EXTRA_LOGO, intent.getStringExtra(EXTRA_LOGO).orEmpty()))
                finish()
            }
        }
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
        overlay.setTitle(ch.name, "")
        extend()
        scope.launch {
            val e = iptv.nowNext(ch)
            val now = System.currentTimeMillis()
            val cur = e.firstOrNull { it.isNow(now) }
            val nxt = e.firstOrNull { it.startMs >= (cur?.endMs ?: now) }
            overlay.setTitle(ch.name, listOfNotNull(cur?.title, nxt?.let { "→ ${it.title}" }).joinToString("   "))
            if (cur != null) overlay.updateLive(((now - cur.startMs).toFloat() / (cur.endMs - cur.startMs)).coerceIn(0f, 1f))
        }
    }

    /** La lista dei canali aperta, in un pannello di vetro: nome, programma in onda e quello dopo. */
    private fun showChannelList() {
        val list = it.ron1n.tvos.iptv.LiveSession.channels
        if (list.isEmpty()) return
        scope.launch {
            val now = System.currentTimeMillis()
            val hm = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
            // In blocco dalla guida salvata il programma in onda; «dopo» solo per i canali vicini a quello aperto.
            val onAir = runCatching { iptv.nowFor(list) }.getOrDefault(emptyMap())
            val here = it.ron1n.tvos.iptv.LiveSession.index
            val names = list.mapIndexed { i, ch ->
                val cur = onAir[ch.epgId.ifEmpty { ch.id }]
                val nxt = if (kotlin.math.abs(i - here) <= 6) runCatching { iptv.nowNext(ch) }.getOrDefault(emptyList())
                    .firstOrNull { it.startMs >= (cur?.endMs ?: now) } else null
                listOfNotNull(ch.name, cur?.title?.let { getString(R.string.live_now, it) }, nxt?.let { getString(R.string.live_next, hm.format(java.util.Date(it.startMs)), it.title) }).joinToString("\n")
            }
            overlay.choose(getString(R.string.nav_tv), names, it.ron1n.tvos.iptv.LiveSession.index.coerceIn(0, list.lastIndex)) { i ->
                zap(i - it.ron1n.tvos.iptv.LiveSession.index)
            }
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
        overlay.choose(getString(if (type == C.TRACK_TYPE_AUDIO) R.string.player_audio else R.string.player_subtitles), names, sel) { which ->
            val b = p.trackSelectionParameters.buildUpon().clearOverridesOfType(type)
            if (which >= groups.size) b.setTrackTypeDisabled(type, true)
            else b.setTrackTypeDisabled(type, false).addOverride(androidx.media3.common.TrackSelectionOverride(groups[which].mediaTrackGroup, listOf(0)))
            p.trackSelectionParameters = b.build()
            extend()
        }
    }

    private fun tick() {
        val p = player ?: return
        val now = System.currentTimeMillis()
        val idle = now - lastKeyAt > HIDE_MS
        if (live) {
            if (overlay.visible && idle && now > hideAt) overlay.hide()
            return
        }
        val dur = p.duration.takeIf { it > 0 } ?: return
        val pos = p.currentPosition
        overlay.update(pos, dur, p.bufferedPosition, p.playWhenReady)
        overlay.setNextVisible(next != null && nextStream != null)
        val posS = pos / 1000.0
        val seg = segments.firstOrNull { posS >= it.start && posS < it.end - 1 }
        skipTarget = seg
        // Salto automatico (Impostazioni → Player): entra nel tratto e salta da solo.
        if (seg != null && prefs.current.autoSkip && seg.kind != "post-credits") { p.seekTo((seg.end * 1000).toLong()); skipTarget = null; return }
        skipButton.setPillText(getString(if (seg?.isCredits == true || seg?.kind == "post-credits") R.string.player_skip_credits else R.string.player_skip))
        skipButton.visibility = if (seg != null && nextCard.visibility != View.VISIBLE && !overlay.panelOpen) View.VISIBLE else View.GONE
        // Prossimo episodio: negli ultimi 25 s o quando iniziano i titoli.
        val credits = segments.firstOrNull { it.isCredits }
        val nearEnd = dur - pos < 25_000 || (credits != null && posS >= credits.start)
        if (next != null && nextStream != null && nearEnd && prefs.current.autoNext && !nextCancelled && nextCard.visibility != View.VISIBLE) {
            nextCard.visibility = View.VISIBLE
            nextCountdownAt = now + 10_000
        }
        if (nextCard.visibility == View.VISIBLE) {
            val left = ((nextCountdownAt - now) / 1000).toInt() + 1
            nextText.text = getString(R.string.player_next, next?.first ?: 0, next?.second ?: 0, left.coerceAtLeast(0))
            if (left <= 0) startNext()
        }
        // I comandi spariscono da soli mentre il video va; in pausa resta tutto finché non si preme un tasto.
        if (overlay.visible && p.playWhenReady && idle && now > hideAt) overlay.hide()
        // In pausa, dopo qualche secondo senza tasti: «Stai guardando» (come Nuvio).
        if (!p.playWhenReady && !overlay.pauseShown && !overlay.panelOpen && now - maxOf(lastKeyAt, pausedAt) > PAUSE_INFO_MS) overlay.showPause()
    }

    private fun fmt(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    private fun extend(focus: Boolean = false) {
        if (!overlay.panelOpen) overlay.show(focus)
        hideAt = System.currentTimeMillis() + HIDE_MS
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val p = player
        if (e.action == KeyEvent.ACTION_DOWN) lastKeyAt = System.currentTimeMillis()
        // Qualsiasi tasto toglie «Stai guardando» e rimostra i comandi.
        if (e.action == KeyEvent.ACTION_DOWN && overlay.pauseShown && e.keyCode != KeyEvent.KEYCODE_BACK) {
            overlay.hidePause(); extend(focus = true); return true
        }
        if (e.action == KeyEvent.ACTION_DOWN && e.keyCode == KeyEvent.KEYCODE_BACK) {
            when {
                overlay.panelOpen -> { overlay.closePanel(); extend(focus = true); return true }
                overlay.pauseShown -> { overlay.hidePause(); return true }
                nextCard.visibility == View.VISIBLE -> { nextCancelled = true; nextCard.visibility = View.GONE; return true }
                overlay.visible -> { overlay.hide(); return true }
            }
        }
        if (overlay.panelOpen) return super.dispatchKeyEvent(e)
        val controlsFocused = overlay.visible && overlay.focused
        if (live && p != null && e.action == KeyEvent.ACTION_DOWN && !controlsFocused) {
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> { zap(-1); return true }
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(1); return true }
                // OK: la lista dei canali con il programma in onda e quello dopo (Fase 4).
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { showChannelList(); return true }
                KeyEvent.KEYCODE_MENU -> { extend(focus = true); return true }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> return true
            }
        }
        if (p != null && e.action == KeyEvent.ACTION_DOWN && !controlsFocused) {
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (nextCard.visibility == View.VISIBLE) { startNext(); return true }
                    skipTarget?.let { p.seekTo((it.end * 1000).toLong()); skipButton.visibility = View.GONE; return true }
                    playPause(); extend(focus = true); return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { p.playWhenReady = true; return true }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> { p.playWhenReady = false; pausedAt = System.currentTimeMillis(); extend(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(10_000); return true }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-10_000); return true }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU -> { extend(focus = true); return true }
            }
        }
        if (controlsFocused && e.action == KeyEvent.ACTION_DOWN) extend()
        if (controlsFocused && e.action == KeyEvent.ACTION_DOWN && e.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) { playPause(); return true }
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
        const val EXTRA_FROM_SOURCES = "fromSources"
        const val EXTRA_LOGO = "logo"
        const val EXTRA_YEAR = "year"
        private const val HIDE_MS = 5_000L
        private const val PAUSE_INFO_MS = 6_000L
        private const val TAG = "Player"
    }
}
