package it.ron1n.tvos.player

import android.app.Activity
import it.ron1n.tvos.ui.GlassDialog
import android.app.Dialog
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
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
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
import it.ron1n.tvos.ui.Blur
import it.ron1n.tvos.ui.Surfaces
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.setPillText
import it.ron1n.tvos.ui.label
import coil3.load
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.firstOrNull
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
    private lateinit var loading: LoadingView
    private lateinit var videoFrame: FrameLayout
    /** Proporzioni del video (larghezza/altezza con il pixel ratio); 0 finché non si sa. */
    private var videoRatio = 0f
    private var resizeMode = 0
    private lateinit var spinner: SpinnerView
    private lateinit var seekHud: SeekHud
    private lateinit var seekPreview: SeekPreview
    private var thumbs: SeekThumbs? = null
    /** Le anteprime hanno messo in crisi il decoder: spente finché questo player è aperto. */
    private val thumbsOff get() = intent.getBooleanExtra(EXTRA_THUMBS_OFF, false)
    /** Dove ci si è appena spostati (ms) e quando: l'immagine può arrivare un attimo dopo. */
    private var previewAt = -1L
    private var previewUntil = 0L
    private var firstFrame = false
    private val startMs by lazy { intent.getLongExtra(EXTRA_START_MS, -1L) }
    /** Da dove riprendere dopo un cambio di fonte (ms), al posto del punto salvato; -1 = no. */
    private val resumeMs by lazy { intent.getLongExtra(EXTRA_RESUME_MS, -1L) }
    private var handoff: ImageView? = null

    private fun dropHandoff() { handoff?.let { h -> handoff = null; h.animate().alpha(0f).setDuration(250).withEndAction { (h.parent as? ViewGroup)?.removeView(h) }.start() } }
    private val delayProc = DelayAudioProcessor()
    private val devicePrefs by lazy { getSharedPreferences("player", MODE_PRIVATE) }
    /** Ritardo audio scelto dall'utente per questa TV, che si somma a quello chiesto dalla fonte. */
    private var deviceAudioDelay = 0
    private var sourceAudioDelay = 0
    private var audioSeekJob: kotlinx.coroutines.Job? = null
    // Sottotitoli esterni (addon e plugin), letti da noi per regolarne ritardo e dimensione.
    private class ExtSub(val label: String, val lang: String, val url: String, var cues: List<SubCue>? = null)
    private var externals: List<ExtSub> = emptyList()
    private var activeExternal: ExtSub? = null
    private var lastExternalText: List<String> = emptyList()
    private var subDelayMs = 0
    private var embeddedCues: List<androidx.media3.common.text.Cue> = emptyList()
    private var embeddedDelayJob: kotlinx.coroutines.Job? = null
    private var subtitleChosen = false
    private var tracksReady: Tracks? = null
    private var autoExtDone = false
    private var lastGrab = 0L
    /** Sfocatura live: pausa tra una copia e l'altra; sale se il video perde fotogrammi, scende piano quando va liscio. */
    @Volatile private var liveEveryMs = 150L
    @Volatile private var grabbing = false
    private var lastDropAt = 0L
    private val blurBmp = android.graphics.Bitmap.createBitmap(192, 108, android.graphics.Bitmap.Config.ARGB_8888)
    private val grabThread by lazy { android.os.HandlerThread("blur").also { it.start() } }
    private var startBackdrop: android.graphics.Bitmap? = null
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
    /** Diretta: i tentativi di riconnessione (ADR 0043), quello in attesa e da quando il canale va senza intoppi. */
    private val liveRetry = LiveRetry()
    private var retryJob: kotlinx.coroutines.Job? = null
    private var livePlayingSince = 0L
    private var liveSaved = false
    private val addons: it.ron1n.tvos.content.AddonRepository by inject()
    private val sources: it.ron1n.tvos.content.SourcesRepository by inject()
    private val defaultSources by lazy { it.ron1n.tvos.content.DefaultSources(this) }
    private val content: it.ron1n.tvos.content.ContentRepository by inject()
    private val introDb: it.ron1n.tvos.core.content.IntroDbClient by inject()
    private val theIntroDb: it.ron1n.tvos.core.content.TheIntroDbClient by inject()
    private val aniSkip: it.ron1n.tvos.core.content.AniSkipClient by inject()
    private val cinemeta: it.ron1n.tvos.core.content.Cinemeta by inject()
    private val nuvio: it.ron1n.tvos.nuvio.NuvioLink by inject()
    private val homePanel: it.ron1n.tvos.homepanel.HomePanelLink by inject()
    private lateinit var skipButton: it.ron1n.tvos.ui.GlassButton
    private lateinit var nextCard: it.ron1n.tvos.ui.GlassButton
    private var segments: List<it.ron1n.tvos.core.content.SkipSegment> = emptyList()
    /** I ritardi dei salti scelti per questa serie (menu di «Riproduci»). */
    private var skipDelays = it.ron1n.tvos.core.content.SkipDelays()
    /** I tempi come li danno le fonti, prima dei ritardi e delle correzioni; [segments] sono quelli che si usano. */
    private var sourceSegments: List<it.ron1n.tvos.core.content.SkipSegment> = emptyList()
    /** Chi riconosce la sigla dall'audio (ADR 0049); null se è spento o non è un episodio. */
    private var themes: ThemeListener? = null
    /** La sigla riconosciuta in questo episodio: prende il posto di quella delle fonti. */
    private var heardIntro: it.ron1n.tvos.core.content.SkipSegment? = null
    /** «La sigla inizia qui», in attesa di «finisce qui» (secondi). */
    private var themeFrom: Double? = null
    /** Il ritardo della fine che conta ancora: con titoli sicuri o corretti, nessuno. */
    private var endDelay = 0
    /** Il salto automatico scelto per questo titolo, per tipo di tratto; quello che manca segue le impostazioni. */
    private var ownAutoSkip: Map<String, Boolean> = emptyMap()
    /** Il prossimo episodio parte da solo: la scelta di questa serie, o quella delle impostazioni. */
    private val autoNext get() = prefs.current.startsNext(ownAutoSkip["outro"])
    private var skipTarget: it.ron1n.tvos.core.content.SkipSegment? = null
    private var skipSeg: it.ron1n.tvos.core.content.SkipSegment? = null
    /** Il pulsante si sta riempiendo per il salto automatico: alla fine salta, Indietro lo annulla. */
    private var skipAuto = false
    /** I tratti in cui il salto automatico è stato annullato: rientrandoci torna solo il pulsante. */
    private val skipCancelled = HashSet<String>()
    /** Il tratto annullato in cui si è ancora: niente pulsante finché non se ne esce. */
    private var skipHidden: String? = null
    private var next: Pair<Int, Int>? = null          // prossimo episodio (stagione, episodio)
    /** Titolo e anteprima del prossimo episodio (TMDB), per il pulsante esteso. */
    private var nextInfo: Pair<String, String>? = null
    /** I pezzi del pulsante esteso, fatti una volta sola. */
    private var nextExt: Triple<android.widget.ImageView, android.widget.TextView, android.widget.TextView>? = null
    /** L'episodio prima di questo (stessa stagione o ultimo della precedente), per il tasto ⏮. */
    private var prev: Pair<Int, Int>? = null
    private var nextStream: it.ron1n.tvos.core.content.AddonStream? = null
    private var nextCountdownAt = 0L
    private var nextCancelled = false
    private var lastSkipLabel = ""
    /** Il conto alla rovescia automatico del prossimo episodio è in corso (il pulsante si sta riempiendo). */
    private var nextCountdown = false
    private var nextStarted = false
    /** Indietro ha nascosto «Prossimo episodio» (a comandi chiusi): torna con i comandi aperti o rientrando nel finale. */
    private var nextHidden = false
    /** Si sta passando al prossimo episodio in questa stessa Activity: la posizione è già salvata, onPause non la riscrive. */
    private var switching = false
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
        lastVideoId = intent.getStringExtra(EXTRA_VIDEO_ID)
        startBackdrop = Surfaces.backdrop
        deviceAudioDelay = devicePrefs.getInt("audioDelay", 0)
        sourceAudioDelay = intent.getIntExtra(EXTRA_AUDIO_DELAY, 0)
        delayProc.delayMs = deviceAudioDelay + sourceAudioDelay
        val ch = if (live) it.ron1n.tvos.iptv.LiveSession.current() else null
        if (ch != null) title = ch.name
        buildViews()
        val firstUrl = ch?.url ?: intent.getStringExtra(EXTRA_URL).orEmpty()
        val resolveName = intent.getStringExtra(EXTRA_RESOLVE)
        // Senza indirizzo ma con la fonte predefinita: caricamento subito (questa schermata), si cerca solo lì e parte; se non va, la lista delle fonti.
        if (firstUrl.isEmpty() && !resolveName.isNullOrEmpty()) resolveAndStart(resolveName) else start(firstUrl)
        if (ch != null) showChannelInfo(ch)
        scope.launch {
            var saved = 0
            while (isActive) {
                delay(500)
                tick()
                if (++saved % 20 == 0) savePosition()
            }
        }
        // Sfocatura live: mentre i comandi o i pannelli sono aperti il fondale segue il video; la pausa si adatta (vedi liveEveryMs).
        scope.launch {
            var clean = 0
            while (isActive) {
                val pl = player
                val active = overlay.visible || overlay.panelOpen || overlay.pauseShown
                if (prefs.current.liveBlur && active && pl != null && pl.isPlaying) {
                    grabBackdrop()
                    delay(liveEveryMs)
                    // Dieci secondi senza perdite: si prova ad andare un po' più veloce.
                    if (System.currentTimeMillis() - lastDropAt > 10_000 && ++clean >= 20) { liveEveryMs = (liveEveryMs * 3 / 4).coerceAtLeast(150L); clean = 0 }
                } else delay(250)
            }
        }
        // I sottotitoli esterni si aggiornano più spesso del resto: una battuta dura pochi secondi.
        scope.launch { while (isActive) { delay(120); updateExternalCues() } }
    }

    private fun buildViews() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        // Come in Nuvio: il video sta in un riquadro che ne rispetta le proporzioni (Adatta, Riempi, Ritaglia, Larghezza, Altezza).
        surface = SurfaceView(this)
        videoFrame = FrameLayout(this)
        resizeMode = devicePrefs.getInt("resizeMode", 0)
        videoFrame.addView(surface, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        videoFrame.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyResize() }
        root.addView(videoFrame, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        subtitles = SubtitleView(this).apply { setUserDefaultTextSize(); setBottomPaddingFraction(0.12f) }
        applySubtitleStyle()
        root.addView(subtitles, FrameLayout.LayoutParams(MATCH, MATCH))
        stateText = label("", 28f, bold = true).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        root.addView(stateText, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))

        // I comandi in stile Nuvio con capsula di Liquid Glass (ADR 0032): l'unico stile.
        overlay = PlayerOverlay(this, this, prefs.current.playerLayout)
        overlay.bar.onSeek = { seekBy(it) }
        overlay.bar.stepMs = seekStepMs()
        overlay.bar.onOk = { playPause() }
        overlay.onShown = { on ->
            subtitles.setBottomPaddingFraction(if (on) 0.30f else 0.12f)
            // «Salta»: a comandi chiusi sta in basso a sinistra (col focus); a comandi aperti sale sopra il titolo, non lo copre.
            root.post {
                // Col pannello aperto i pulsanti non ci sono (e non devono prendergli il focus).
                if (overlay.panelOpen) { skipButton.visibility = View.GONE; nextCard.visibility = View.GONE }
                placePills()
                if (!on && !overlay.panelOpen) focusPill()
            }
        }
        // Per gli episodi il titolo è la serie e sotto «S1 E2» (prima «Serie · S1E2» e di nuovo «S1 E2»).
        overlay.setTitle(if (season != null && episode != null) intent.getStringExtra(EXTRA_SHOW).orEmpty().ifEmpty { title.substringBefore(" · S") } else title, subtitleLine())
        overlay.setLive(live)
        overlay.setSourcesVisible(intent.getBooleanExtra(EXTRA_FROM_SOURCES, false))
        overlay.setEpisodesVisible(!live && season != null && episode != null && intent.getIntExtra(EXTRA_TMDB_ID, 0) > 0)
        overlay.setSkipsVisible(canFixSkips)
        root.addView(overlay.root, FrameLayout.LayoutParams(MATCH, MATCH))

        val dm = resources.displayMetrics
        val sideX = (dm.widthPixels * 130 / 1920f).toInt()
        val above = pillBottom
        // «Salta»: compare sopra i comandi quando si è dentro un'intro o nei titoli; OK lo preme, tenuto premuto apre la correzione.
        skipButton = playerPill(getString(R.string.player_skip)) { skipTarget?.let { skipTo(it); skipButton.visibility = View.GONE } }  .apply { visibility = View.GONE; isFocusable = true; fullFill = true; holdFilledOnFocus = true; if (canFixSkips) setOnLongClickListener { skips(); true } }
        // A sinistra, come in Nuvio: lo sfondo si riempie di bianco in pochi secondi (il testo si scurisce sopra la parte coperta); il pulsante resta per tutto il tratto.
        root.addView(skipButton, FrameLayout.LayoutParams(WRAP, dp(48), Gravity.BOTTOM or Gravity.START).apply { setMargins(sideX, 0, 0, above) })
        // Prossimo episodio: un pulsante come «Salta» (stesso stile e stessa quota sopra i comandi), a destra; si riempie in 10 s e parte, OK lo avvia subito, Indietro annulla.
        // Click: va al prossimo episodio; tenuto premuto: la selezione fonte del prossimo; Indietro lo nasconde (con i comandi aperti c'è sempre).
        // Niente holdFilledOnFocus: col focus il riempimento finito restava bianco senza mai far partire il prossimo episodio.
        nextCard = playerPill(getString(R.string.player_next_episode)) { startNext() }.apply { visibility = View.GONE; isFocusable = true; fullFill = true; setOnLongClickListener { openNextSources(); true } }
        root.addView(nextCard, FrameLayout.LayoutParams(WRAP, dp(48), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, sideX, above) })
        // Col focus si ingrandiscono verso l'interno (dal bordo a cui sono allineati), senza uscire dai margini dello schermo.
        skipButton.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.pivotX = 0f; v.pivotY = v.height / 2f }
        nextCard.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.pivotX = v.width.toFloat(); v.pivotY = v.height / 2f }
        seekHud = SeekHud(this).apply { onBar = { placePills() } }
        root.addView(seekHud, FrameLayout.LayoutParams(MATCH, MATCH))
        seekPreview = SeekPreview(this)
        root.addView(seekPreview, FrameLayout.LayoutParams(MATCH, MATCH))
        spinner = SpinnerView(this).apply { visibility = View.GONE }
        root.addView(spinner, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER))
        // Prima del primo fotogramma: sfondo del titolo e logo che pulsa (come Nuvio), mai la scritta «Caricamento».
        loading = LoadingView(this)
        val liveLogo = if (live) it.ron1n.tvos.iptv.LiveSession.current()?.logo.orEmpty() else ""
        loading.setArt(intent.getStringExtra(EXTRA_BACKDROP).orEmpty(), intent.getStringExtra(EXTRA_LOGO).orEmpty().ifEmpty { liveLogo }, intent.getStringExtra(EXTRA_SHOW).orEmpty().ifEmpty { title })
        root.addView(loading, FrameLayout.LayoutParams(MATCH, MATCH))
        // Torrent: la stessa schermata della selezione fonti, col logo già colorato fin dove era arrivato; il resto si colora col buffer.
        if (intent.getBooleanExtra(EXTRA_TORRENT, false)) {
            loading.setFillMode(true); loading.setProgress(it.ron1n.tvos.content.TorrentFill.READY)
            scope.launch { torrent.stats.collect { st -> if (!firstFrame) loading.setStatus(getString(R.string.torrent_loading, st.peers, st.downloadBps / 1024)) } }
        }
        // Dall'anteprima dell'hero: niente logo che pulsa, resta l'ultimo fotogramma dell'anteprima (o il nero) con il cerchio finché parte il video.
        if (startMs >= 0) {
            loading.visibility = View.GONE
            handoff = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFF000000.toInt()); PreviewHandoff.take()?.let(::setImageBitmap) }
            root.addView(handoff, root.indexOfChild(loading), FrameLayout.LayoutParams(MATCH, MATCH))
            spinner.bringToFront(); spinner.visibility = View.VISIBLE
        }
        setContentView(root)
        loadPauseInfo()
    }

    /** Distanza dal fondo di «Salta» e «Prossimo episodio» quando non c'è niente sotto. */
    private val pillBottom by lazy { (resources.displayMetrics.heightPixels * 72 / 1080f).toInt() + dp(40) }

    /** «Salta» e «Prossimo episodio» stanno sopra i comandi aperti, o sopra la barra che compare spostandosi a comandi chiusi; se no in basso. */
    private fun placePills() {
        val up = when {
            overlay.visible -> overlay.blockHeight() - dp(26)
            seekHud.barShown -> seekHud.barTop + dp(14) - pillBottom
            else -> 0
        }.coerceAtLeast(0)
        listOf(skipButton, nextCard).forEach { it.animate().translationY(-up.toFloat()).setDuration(180).start() }
    }

    /** La seconda riga sotto il titolo: «S1 E2» per gli episodi, l'anno per i film. */
    private fun subtitleLine(): String {
        val s = season; val e = episode
        return if (s != null && e != null) "S$s E$e" else intent.getStringExtra(EXTRA_YEAR).orEmpty()
    }

    /** Logo, dati, voti e trama per «Stai guardando» (dalla cache dei dettagli, o da TMDB). */
    private fun loadPauseInfo() {
        val tmdb = intent.getIntExtra(EXTRA_TMDB_ID, 0)
        val show = intent.getStringExtra(EXTRA_SHOW).orEmpty().ifEmpty { title }
        overlay.setPauseInfo(show, listOfNotNull(subtitleLine().ifEmpty { null }), "", intent.getStringExtra(EXTRA_LOGO).orEmpty())
        if (tmdb <= 0 || live) return
        scope.launch {
            val d = runCatching { content.detail(mediaType, tmdb) }.getOrNull() ?: return@launch
            val parts = listOf(
                getString(if (mediaType == it.ron1n.tvos.core.content.MediaType.MOVIE) R.string.kind_movie else R.string.kind_series),
                subtitleLine(), d.genres.take(2).joinToString(", "), it.ron1n.tvos.ui.prettyRuntime(d.runtimeMin),
                it.ron1n.tvos.ui.prettyDate(d.releaseDate).ifEmpty { d.title.year },
            ).filter { it.isNotEmpty() }
            val logo = d.logo.ifEmpty { intent.getStringExtra(EXTRA_LOGO).orEmpty() }
            val backdrop = intent.getStringExtra(EXTRA_BACKDROP).orEmpty().ifEmpty { d.title.backdrop }
            overlay.setPauseInfo(d.title.name, parts, d.title.overview, logo, cinemeta.cached(d.imdbId).orEmpty(), d.title.rating, d.certification)
            if (!firstFrame) loading.setArt(backdrop, logo, d.title.name)
            if (d.imdbId.isNotEmpty() && cinemeta.cached(d.imdbId) == null) {
                val r = cinemeta.imdbRating(mediaType, d.imdbId)
                if (r.isNotEmpty()) overlay.setPauseInfo(d.title.name, parts, d.title.overview, logo, r, d.title.rating, d.certification)
            }
        }
    }

    // ------------------------------------------------------------------ comandi (PlayerControls)

    override fun playPause() {
        val p = player ?: return
        p.playWhenReady = !p.playWhenReady
        if (!p.playWhenReady) pausedAt = System.currentTimeMillis()
        extend()
    }

    /**
     * «Prossimo episodio» esteso (Impostazioni → Player): a sinistra l'anteprima dell'episodio, a destra «Prossimo episodio · S1E2» e il
     * titolo. Il conto alla rovescia è lo stesso riempimento bianco della pillola semplice, con le scritte che si scuriscono.
     */
    private fun extendNextCard(heading: String, name: String, still: String) {
        val parts = nextExt ?: run {
            nextCard.removeAllViews()
            val img = android.widget.ImageView(this).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0x33FFFFFF); outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(12f).toFloat()) } }; clipToOutline = true }
            val top = label("", 13f, color = Palette.TEXT_DIM).apply { setSingleLine(); setShadowLayer(0f, 0f, 0f, 0) }
            val title = label("", 18f, bold = true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setShadowLayer(0f, 0f, 0f, 0); maxWidth = dp(300) }
            nextCard.addView(android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(10), dp(24), dp(10))
                addView(img, android.widget.LinearLayout.LayoutParams(dp(128), dp(72)))
                // WRAP anche sopra: senza, la riga non contava nella larghezza e con un titolo corto si leggeva «Prossimo epis».
                addView(android.widget.LinearLayout(context).apply { orientation = android.widget.LinearLayout.VERTICAL; addView(top, android.widget.LinearLayout.LayoutParams(WRAP, WRAP)); addView(title, android.widget.LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(3) }) },
                    android.widget.LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(14) })
            }, FrameLayout.LayoutParams(WRAP, WRAP))
            nextCard.layoutParams = (nextCard.layoutParams as FrameLayout.LayoutParams).apply { height = WRAP }
            // Col focus il vetro diventa bianco: le scritte si scuriscono.
            val prev = nextCard.onFocusChangeListener
            nextCard.setOnFocusChangeListener { v, has -> prev?.onFocusChange(v, has); title.setTextColor(it.ron1n.tvos.ui.Tv.ink(has)); top.setTextColor(if (has) 0x99111114.toInt() else Palette.TEXT_DIM) }
            Triple(img, top, title).also { nextExt = it }
        }
        parts.second.text = heading
        parts.third.text = name.ifEmpty { intent.getStringExtra(EXTRA_SHOW).orEmpty() }
        parts.first.visibility = if (still.isEmpty()) View.GONE else View.VISIBLE
        if (still.isNotEmpty()) parts.first.load(still)
        nextCard.contentDescription = "$heading · $name"
    }

    /** Quanto dura il riempimento di «Salta» e «Prossimo episodio» (Impostazioni → Player → «Durata dei pulsanti di salto»). */
    private fun pillFillMs(): Long = prefs.current.skipFillSeconds.coerceIn(3, 60) * 1000L

    /**
     * L'anteprima del punto in cui ci si è appena spostati, sopra la barra che si vede (dei comandi o quella dei salti). Se l'immagine
     * non c'è ancora compare il riquadro col tempo, e si riempie quando è pronta ([arrived]).
     */
    private fun showPreview(arrived: Boolean = false) {
        val dur = player?.duration?.takeIf { it > 0 } ?: return
        if (previewAt < 0 || System.currentTimeMillis() > previewUntil || overlay.panelOpen || overlay.pauseShown) return
        val b = (thumbs ?: return).at(previewAt)
        if (b == null && arrived) return
        val ms = if (b == null) SeekPreview.WAIT_MS else SeekPreview.SHOW_MS
        // A comandi chiusi l'anteprima vive con la barra dei salti: la trattiene, e se è già sparita non compare da sola.
        if (!overlay.visible && !seekHud.hold(ms)) return
        seekPreview.show(b, fmt(previewAt), if (overlay.visible) overlay.bar else seekHud.bar, previewAt.toFloat() / dur, ms)
    }

    /**
     * Le anteprime della barra (ADR 0044): film ed episodi in un file unico o HLS, fino al Full HD e senza HDR, se la TV ha un decoder
     * da parte e, per l'On Demand del provider, se l'abbonamento permette due flussi insieme. Partono un po' dopo il video.
     */
    private fun startThumbs(p: ExoPlayer) {
        val url = p.currentMediaItem?.localConfiguration?.uri?.toString() ?: return
        if (live || thumbs != null || thumbsOff || !prefs.current.seekThumbs) return
        if (intent.getBooleanExtra(EXTRA_TORRENT, false) || !SeekThumbs.supported(url, mimeFor(url))) { log.i(TAG, "anteprime: non per i torrent o per questo tipo di flusso"); return }
        scope.launch {
            delay(4_000)
            val f = p.videoFormat ?: return@launch
            val dur = p.duration
            val hdr = f.colorInfo?.colorTransfer.let { it == C.COLOR_TRANSFER_ST2084 || it == C.COLOR_TRANSFER_HLG } || f.sampleMimeType == androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION
            if (player !== p || thumbs != null || dur < 60_000 || p.isCurrentMediaItemLive) return@launch
            if (hdr || f.height > 1088 || f.width > 1920) { log.i(TAG, "anteprime: non per 4K e HDR"); return@launch }
            val ok = withContext(Dispatchers.IO) { SeekThumbs.decoderToSpare(f.sampleMimeType.orEmpty(), f.width, f.height) && iptv.secondStreamAllowed(url) }
            if (!ok) { log.i(TAG, "anteprime: non per questo video (un solo flusso o nessun decoder da parte)"); return@launch }
            if (player !== p || thumbs != null) return@launch
            @Suppress("UNCHECKED_CAST")
            val headers = (intent.getSerializableExtra(EXTRA_HEADERS) as? HashMap<String, String>).orEmpty().let { h -> if (h.keys.any { it.equals("User-Agent", true) }) h else h + ("User-Agent" to "ron1n-tvOS") }
            val hls = if (SeekThumbs.isHls(url, mimeFor(url))) HlsPieces(http, url, headers) else null
            // La chiave non ha dentro l'indirizzo (cambia a ogni ricerca, e può avere delle credenziali).
            thumbs = SeekThumbs(this@PlayerActivity, log, url, headers, key + "|" + intent.getStringExtra(EXTRA_SOURCE_LABEL).orEmpty(), dur, hls) { showPreview(arrived = true) }.also { it.start() }
            log.i(TAG, "anteprime: attive" + if (hls != null) " (HLS)" else "")
        }
    }

    /** Un salto con ← → e coi tasti avanti / indietro: 10 s. */
    private fun seekStepMs(): Long = SEEK_MS

    override fun seekBy(ms: Long) {
        val p = player ?: return
        p.seekTo((p.currentPosition + ms).coerceIn(0, (p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE)))
        // Con i comandi chiusi compare solo l'icona del salto (⏪ / ⏩ con i secondi), come Nuvio; con i comandi aperti si allungano i tempi.
        if (overlay.visible || overlay.panelOpen) extend() else seekHud.flash(ms, p.currentPosition, p.duration.coerceAtLeast(0), p.bufferedPosition)
        // Spostandosi il conto del salto automatico ricomincia: si può rivedere anche un pezzo della sigla.
        if (skipAuto) { skipSeg = null; skipAuto = false; skipButton.stopFill() }
        if (thumbs != null) { previewAt = p.currentPosition; previewUntil = System.currentTimeMillis() + SeekPreview.WAIT_MS; showPreview() }
        tick()
    }

    /**
     * Disegna il video secondo la modalità, come in Nuvio: 0 Adatta, 1 Riempi (deforma), 2 Ritaglia (riempie tagliando),
     * 3 Larghezza (adatta alla larghezza), 4 Altezza (adatta all'altezza). Si dimensiona la SurfaceView a mano.
     */
    private fun applyResize() {
        val w = videoFrame.width; val h = videoFrame.height
        if (w <= 0 || h <= 0 || videoRatio <= 0f) return
        val (tw, th) = when (resizeMode) {
            1 -> w to h
            2 -> if (w.toFloat() / h > videoRatio) w to (w / videoRatio).toInt() else (h * videoRatio).toInt() to h
            3 -> w to (w / videoRatio).toInt()
            4 -> (h * videoRatio).toInt() to h
            else -> if (w.toFloat() / h > videoRatio) (h * videoRatio).toInt() to h else w to (w / videoRatio).toInt()
        }
        val lp = surface.layoutParams as FrameLayout.LayoutParams
        if (lp.width != tw || lp.height != th) { lp.width = tw; lp.height = th; lp.gravity = Gravity.CENTER; surface.layoutParams = lp }
    }

    /** Cambia le proporzioni del video: Adatta → Riempi → Ritaglia → Larghezza → Altezza, e le ricorda. */
    override fun aspect() {
        resizeMode = (resizeMode + 1) % 5
        devicePrefs.edit().putInt("resizeMode", resizeMode).apply()
        applyResize()
        val label = when (resizeMode) {
            1 -> R.string.player_aspect_stretch
            2 -> R.string.player_aspect_crop
            3 -> R.string.player_aspect_fit_width
            4 -> R.string.player_aspect_fit_height
            else -> R.string.player_aspect_fit
        }
        android.widget.Toast.makeText(this, label, android.widget.Toast.LENGTH_SHORT).show()
        extend()
    }

    override fun audio() = audioPanel()
    override fun subtitles() = subtitlePanel()

    private val search by lazy { it.ron1n.tvos.content.SourcesSearch(addons, sources, content) }
    private val torrents by lazy { it.ron1n.tvos.content.TorrentStarter(this, scope, torrent) }
    private var inForeground = false

    private fun query() = it.ron1n.tvos.content.SourcesQuery(mediaType, intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty(), intent.getIntExtra(EXTRA_TMDB_ID, 0), season, episode,
        intent.getStringExtra(EXTRA_SHOW).orEmpty().ifEmpty { title.substringBefore(" · S") }, intent.getStringExtra(EXTRA_YEAR).orEmpty())

    private fun playing() = it.ron1n.tvos.core.content.PlayingSource(
        addon = intent.getStringExtra(EXTRA_ADDON).orEmpty(), url = intent.getStringExtra(EXTRA_URL).orEmpty(),
        infoHash = if (intent.getBooleanExtra(EXTRA_TORRENT, false)) intent.getStringExtra(EXTRA_INFO_HASH).orEmpty() else "",
        fileIdx = intent.getIntExtra(EXTRA_FILE_IDX, -1).takeIf { it >= 0 }, label = intent.getStringExtra(EXTRA_SOURCE_LABEL).orEmpty())

    /** Le fonti in un pannello sopra il video, che continua: la ricerca è la stessa della selezione fonti e si ferma chiudendo il pannello. */
    override fun sources() {
        var job: kotlinx.coroutines.Job? = null
        val panel = overlay.openSources(getString(R.string.player_sources)) { job?.cancel() }
        job = scope.launch {
            var found = emptyList<it.ron1n.tvos.core.content.AddonStream>()
            fun show(done: Boolean) {
                val S = it.ron1n.tvos.content.SourcesSearch
                val list = S.defaultFirst(found, defaultSources.get(mediaType, intent.getIntExtra(EXTRA_TMDB_ID, 0))).distinctBy { S.keyOf(it) }
                val current = playing().find(list)
                panel.set(list.map { s ->
                    PlayerOverlay.SourceItem(S.keyOf(s), s.name.ifEmpty { s.addon }, listOf(S.badges(this@PlayerActivity, s), S.size(s)).filter { it.isNotEmpty() }.joinToString("  ·  "),
                        listOf(S.details(s), s.addon.takeIf { it != s.name }.orEmpty()).filter { it.isNotEmpty() }.joinToString("\n"),
                        it.ron1n.tvos.core.content.StreamRank.playable(s), s === current) { pickSource(s, s === current) }
                }, done)
            }
            // Le fonti arrivano a raffica: si ridisegna al più ogni mezzo secondo, sempre con l'ultimo elenco.
            search.streams(query()).conflate().catch { e -> log.w(TAG, "fonti: ${e.message}") }.collect { found = it; show(false); delay(500) }
            show(true)
        }
    }

    private fun pickSource(s: it.ron1n.tvos.core.content.AddonStream, current: Boolean) {
        val failed = stateText.visibility == View.VISIBLE
        // Quella che sta già andando: si torna ai comandi e basta.
        if (current && !failed) { extend(); return }
        val p = player
        val at = p?.currentPosition ?: 0L
        savePosition(force = true)
        if (!it.ron1n.tvos.core.content.StreamRank.isTorrent(s)) { switchTo(s, s.url, false, at); return }
        // Torrent: il video si ferma mentre si prepara. Il motore ne tiene uno solo: se anche quella in uso è un torrent, da qui in poi non c'è più.
        val was = playing().takeIf { it.infoHash.isNotEmpty() }
        val wasPlaying = p?.playWhenReady == true
        overlay.hide()
        if (was != null) p?.stop() else p?.playWhenReady = false
        prepareTorrent(s, at) { failedToStart ->
            if (failedToStart) android.widget.Toast.makeText(this, R.string.torrent_failed, android.widget.Toast.LENGTH_LONG).show()
            when {
                was == null -> { if (inForeground && !failed) player?.playWhenReady = wasPlaying; pausedAt = System.currentTimeMillis() }
                !inForeground -> finish()
                // Annullato o fallito: si riprende il torrent di prima.
                else -> prepareTorrent(it.ron1n.tvos.core.content.AddonStream(was.addon, was.label.substringBefore('|'), was.label.substringAfter('|', ""), infoHash = was.infoHash, fileIdx = was.fileIdx), at) { finish() }
            }
        }
    }

    private fun prepareTorrent(s: it.ron1n.tvos.core.content.AddonStream, at: Long, onEnd: (Boolean) -> Unit) = torrents.start(s, intent.getStringExtra(EXTRA_BACKDROP).orEmpty(),
        intent.getStringExtra(EXTRA_LOGO).orEmpty(), intent.getStringExtra(EXTRA_SHOW).orEmpty().ifEmpty { title }, onReady = { url -> switchTo(s, url, true, at) }, onEnd = onEnd)

    /** Passa a un'altra fonte dello stesso contenuto, dallo stesso punto. Scelta a mano: se non parte resta l'errore a schermo, e da «Fonti» se ne prende un'altra. */
    private fun switchTo(s: it.ron1n.tvos.core.content.AddonStream, url: String, isTorrent: Boolean, at: Long) {
        val go = Intent(intent).putExtra(EXTRA_DEFAULT_TRY, false).putExtra(EXTRA_SAVED_SOURCE, false).putExtra(EXTRA_RESUME_MS, at)
        go.removeExtra(EXTRA_RESOLVE); go.removeExtra(EXTRA_START_MS); go.removeExtra(EXTRA_LAST)
        restartWith(putSource(go, s, url, isTorrent))
    }

    /**
     * Salta alla fine del tratto. Il seek normale può cadere sul fotogramma chiave PRIMA del punto (es. 123,5 s invece di 125): si restava dentro
     * l'intro e il riassunto che segue (che parte proprio a 125 s) non compariva mai. Si va al primo fotogramma chiave dopo, qualche decimo oltre la fine.
     */
    private fun skipTo(seg: it.ron1n.tvos.core.content.SkipSegment) {
        val p = player ?: return
        // Se subito dopo parte un altro tratto (intro → riassunto), il fotogramma chiave dopo potrebbe scavalcarlo tutto:
        // lì il salto è preciso (EXACT non finisce mai prima del punto chiesto), così «Salta riassunto» compare.
        // Sempre preciso (EXACT non finisce mai prima del punto chiesto): col fotogramma chiave successivo (NEXT_SYNC) si atterrava
        // anche diversi secondi dopo la fine del riassunto (One Piece S7) o si scavalcava il tratto che segue.
        // Titoli seguiti da una scena: si va all'inizio della scena.
        val scene = sceneAfter(seg, p.duration)
        p.setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT)
        p.seekTo(((scene?.start ?: (seg.end + 0.3)) * 1000).toLong())
        skipButton.postDelayed({ player?.setSeekParameters(androidx.media3.exoplayer.SeekParameters.DEFAULT) }, 2000)
    }

    /** Il pulsante si è riempito col salto automatico acceso. */
    private fun autoSkipNow() {
        val seg = skipSeg ?: return
        skipSeg = null; skipAuto = false
        skipButton.visibility = View.GONE
        skipTo(seg)
    }

    /** Indietro mentre il salto automatico sta per partire: il pulsante sparisce e il tratto si guarda. */
    private fun cancelAutoSkip() {
        skipSeg?.let { skipCancelled += it.kind; skipHidden = it.kind }
        skipSeg = null; skipAuto = false; skipTarget = null
        skipButton.stopFill(); skipButton.visibility = View.GONE
    }

    /** Si correggono i salti degli episodi: i film hanno solo i titoli e una scena dopo, che resta com'è. */
    private val canFixSkips get() = !live && mediaType == it.ron1n.tvos.core.content.MediaType.SERIES && season != null && episode != null && intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty().isNotEmpty()
    private fun durationS() = (player?.duration?.takeIf { it > 0 } ?: 0L) / 1000.0

    /** I tempi da usare: quelli delle fonti coi ritardi della serie (solo sugli incerti), poi le correzioni fatte dal player. */
    private fun useSegments(fromSources: List<it.ron1n.tvos.core.content.SkipSegment>) {
        sourceSegments = fromSources
        val durS = durationS()
        val fixes = if (canFixSkips) defaultSources.skipFixes(intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty()) else emptyList()
        val shifted = skipDelays.shift(fromSources, durS)
        val withTheme = heardIntro?.let { h -> shifted.filter { it.kind != "intro" } + h } ?: shifted
        segments = it.ron1n.tvos.core.content.SkipFixes.apply(withTheme, fixes, durS)
        endDelay = if (segments.any { it.isCredits && it.sameCut(durS) }) 0 else skipDelays.end
    }

    /** L'ascolto della sigla per questo episodio, se è acceso nelle impostazioni. */
    private fun listenForTheme(): ThemeListener? {
        val s = prefs.current
        val tmdb = intent.getIntExtra(EXTRA_TMDB_ID, 0)
        if (!s.themeListen || !canFixSkips || tmdb <= 0) return null
        val videoId = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty()
        val cares = it.ron1n.tvos.core.audio.Care.entries
        return ThemeListener(ThemeStore(this), log, tmdb, videoId, s.themeAuto, cares[s.themeCare.coerceIn(cares.indices)], onSpot = { start, end ->
            val durS = durationS()
            if (durS > 0) {
                heardIntro = it.ron1n.tvos.core.content.SkipSegment(start.coerceAtLeast(0.0), minOf(end, durS), "intro", durS).takeIf { it.end - it.start >= 3 }
                useSegments(sourceSegments)
            }
        }, onNews = { news ->
            android.widget.Toast.makeText(this, when (news) {
                ThemeListener.News.LEARNED -> R.string.theme_learned
                ThemeListener.News.FOUND -> R.string.theme_found
                ThemeListener.News.NOT_HEARD -> R.string.theme_not_heard
            }, android.widget.Toast.LENGTH_LONG).show()
        })
    }

    /**
     * Correzione dei salti di questo episodio, a video fermo o mentre va: «finisce qui» / «iniziano qui» usano il punto in cui si è
     * aperto il pannello; sotto, ogni tratto si sposta di un secondo con ←/→ e OK lo riporta ai tempi delle fonti.
     */
    override fun skips() {
        val p = player ?: return
        val durS = durationS()
        if (!canFixSkips || durS <= 0) return
        val fixes = it.ron1n.tvos.core.content.SkipFixes
        val videoId = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty()
        val at = p.currentPosition / 1000.0
        val here = fmt(p.currentPosition)
        fun of(kind: String) = segments.filter { it.kind == kind }.minByOrNull { it.start }
        fun save(kind: String, fix: it.ron1n.tvos.core.content.SkipSegment?) {
            defaultSources.setSkipFix(videoId, kind, fix); useSegments(sourceSegments)
            // La sigla corretta qui è anche quella da riconoscere negli altri episodi.
            if (kind == "intro") themes?.let { t -> if (fix == null) t.unmark() else if (!t.compressed) t.mark(fix.start, fix.end) }
        }
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        // Con il riconoscimento acceso la sigla si segna anche dove le fonti non ce l'hanno: prima l'inizio, poi la fine.
        val marked = themeFrom?.takeIf { from -> at - from in it.ron1n.tvos.core.audio.Theme.MIN_S..it.ron1n.tvos.core.audio.Theme.MAX_S }
        if (marked != null) actions += getString(R.string.skips_intro_ends, here) to { themeFrom = null; save("intro", it.ron1n.tvos.core.content.SkipSegment(marked, at, "intro", durS)) }
        var starting = -1
        if (themes != null && at < durS / 2) { starting = actions.size; actions += getString(R.string.theme_starts, here) to { themeFrom = at } }
        // Vicino al tratto: da un altro punto dell'episodio «finisce qui» lo porterebbe lontano per sbaglio.
        listOf("intro" to R.string.skips_intro_ends, "recap" to R.string.skips_recap_ends).forEach { (kind, text) ->
            val s = of(kind) ?: return@forEach
            if (kind == "intro" && marked != null) return@forEach
            if (kotlin.math.abs(at - s.end) <= 180) fixes.moved(s, at - s.end, durS)?.let { f -> actions += getString(text, here) to { save(kind, f) } }
        }
        fixes.creditsFrom(at, of("outro"), durS)?.let { f -> actions += getString(R.string.skips_credits_start, here) to { save("outro", f) } }
        if (defaultSources.skipFixes(videoId).isNotEmpty())
            actions += getString(R.string.skips_clear) to { it.ron1n.tvos.content.DefaultSources.FIX_KINDS.forEach { k -> save(k, null) } }
        var forget = -1
        if (themes?.knows == true) { forget = actions.size; actions += getString(R.string.theme_forget) to { themes?.forget(); heardIntro = null; useSegments(sourceSegments) } }
        val rows = listOf("intro" to R.string.set_skip_start, "recap" to R.string.set_skip_recap, "outro" to R.string.set_skip_end).filter { of(it.first) != null }.map { (kind, label) ->
            OverlayAdjuster(getString(label), { of(kind)?.let { s -> fmt((s.start * 1000).toLong()) + " – " + fmt((s.end * 1000).toLong()) }.orEmpty() },
                { dir -> of(kind)?.let { s -> fixes.moved(s, dir.toDouble(), durS) }?.let { save(kind, it) } }, { save(kind, null) })
        }
        if (actions.isEmpty() && rows.isEmpty()) { android.widget.Toast.makeText(this, R.string.skips_none, android.widget.Toast.LENGTH_LONG).show(); return }
        overlay.choose(getString(R.string.player_skips), actions.map { it.first }, -1, rows) { i ->
            actions[i].second()
            val compressed = themes?.compressed == true
            android.widget.Toast.makeText(this, when (i) {
                starting -> if (compressed) R.string.theme_compressed else R.string.theme_started
                forget -> R.string.theme_forgotten
                else -> R.string.skips_saved
            }, if (i == starting) android.widget.Toast.LENGTH_LONG else android.widget.Toast.LENGTH_SHORT).show()
            extend()
        }
    }

    override fun nextEpisode() { if (next != null) startNext() }

    /** L'episodio prima: della stessa stagione o l'ultimo della precedente; parte con la fonte predefinita o apre le fonti. */
    override fun previousEpisode() {
        val (ps, pe) = prev ?: return
        scope.launch {
            val e = runCatching { content.episodes(intent.getIntExtra(EXTRA_TMDB_ID, 0), ps).firstOrNull { it.number == pe } }.getOrNull()
            openSourcesFor(ps, pe, e?.name.orEmpty(), e?.stillLarge.orEmpty(), manual = false)
        }
    }

    /** La scena dopo i titoli di coda [seg], se IntroDB la conosce e cade dentro questo file (come in ron1n-tv). */
    private fun sceneAfter(seg: it.ron1n.tvos.core.content.SkipSegment, durMs: Long) =
        if (!seg.isCredits) null else segments.filter { it.kind == "post-credits" && it.start >= seg.end - 1 && (durMs <= 0 || it.start * 1000 < durMs) }.minByOrNull { it.start }

    /** Gli episodi della stagione in un pannello: sceglierne uno apre le sue fonti (come Nuvio). */
    override fun episodes() {
        val s = season ?: return
        val tmdb = intent.getIntExtra(EXTRA_TMDB_ID, 0)
        scope.launch {
            val eps = runCatching { content.episodes(tmdb, s) }.getOrDefault(emptyList())
            if (eps.isEmpty()) return@launch
            val names = eps.map { it.name.ifEmpty { getString(R.string.detail_episode_n, it.number) } }
            val imdb = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty().substringBefore(':')
            val thumbs = eps.map { e -> PlayerOverlay.Thumb(e.still.ifEmpty { e.stillLarge }, e.number, prefs.current.blurUnseen && !positions.isWatched("$imdb:${e.season}:${e.number}")) }
            overlay.choose(getString(R.string.detail_season, s), names, eps.indexOfFirst { it.number == episode }.coerceAtLeast(0), thumbs = thumbs) { i ->
                val e = eps[i]
                if (e.number == episode) { extend(); return@choose }
                openSourcesFor(e.season, e.number, e.name, e.stillLarge)
            }
        }
    }

    /** Apre direttamente la selezione fonte di un episodio (senza passare dalla home) e chiude il player. */
    private fun openSourcesFor(ns: Int, ne: Int, epTitle: String, still: String, manual: Boolean = true, pre: it.ron1n.tvos.core.content.AddonStream? = null) {
        savePosition()
        val tmdb = intent.getIntExtra(EXTRA_TMDB_ID, 0)
        val show = intent.getStringExtra(EXTRA_SHOW).orEmpty()
        val imdb = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty().substringBefore(':')
        val S = it.ron1n.tvos.content.SourcesActivity
        // Subito lo sfondo con il logo che pulsa: niente dissolvenza tra le due schermate.
        overridePendingTransition(0, 0)
        startActivity(Intent(this, it.ron1n.tvos.content.SourcesActivity::class.java)
            .putExtra(S.EXTRA_TYPE, mediaType.name)
            .putExtra(S.EXTRA_TITLE, "$show · S${ns}E$ne")
            .putExtra(S.EXTRA_VIDEO_ID, "$imdb:$ns:$ne")
            .putExtra(S.EXTRA_TMDB_ID, tmdb)
            .putExtra(S.EXTRA_SEASON, ns).putExtra(S.EXTRA_EPISODE, ne)
            .putExtra(S.EXTRA_SHOW, show).putExtra(S.EXTRA_EPISODE_TITLE, epTitle)
            .putExtra(S.EXTRA_BACKDROP, still.ifEmpty { intent.getStringExtra(EXTRA_BACKDROP).orEmpty() })
            .putExtra(S.EXTRA_LOGO, intent.getStringExtra(EXTRA_LOGO).orEmpty())
            .putExtra(S.EXTRA_MANUAL, manual)
            // CLEAR_TOP: la selezione fonte dell'episodio di prima viene sostituita da quella del prossimo (Indietro non torna a quella vecchia).
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .apply {
                if (pre != null) {
                    putExtra(S.EXTRA_PRE_URL, pre.url).putExtra(S.EXTRA_PRE_ADDON, pre.addon).putExtra(S.EXTRA_PRE_HEADERS, HashMap(pre.headers))
                    putStringArrayListExtra(S.EXTRA_PRE_SUBS, ArrayList(pre.subtitleUrls)); putStringArrayListExtra(S.EXTRA_PRE_SUBLANGS, ArrayList(pre.subtitleLangs)); putExtra(S.EXTRA_PRE_DELAY, pre.audioDelayMs)
                }
            })
        // Subito lo sfondo con il logo che pulsa: niente dissolvenza tra le due schermate.
        overridePendingTransition(0, 0)
        finish()
    }

    /** L'ultima fonte riprodotta di questo titolo, quando si arriva da «Continua a guardare». */
    private fun lastSource() = WatchEntry.fromText(intent.getStringExtra(EXTRA_LAST))?.takeIf { it.addon.isNotEmpty() }

    private fun sourceFailedText() = if (defaultSources.get(mediaType, intent.getIntExtra(EXTRA_TMDB_ID, 0)) == null && lastSource() != null) R.string.last_source_failed else R.string.default_source_failed

    /**
     * Cerca solo in [provider] (la fonte predefinita o, senza, quella dell'ultima visione) e fa partire l'ultima fonte riprodotta se è sua,
     * altrimenti la prima riproducibile; se non c'è, apre la selezione fonti.
     */
    private fun resolveAndStart(provider: String) {
        val last = lastSource()?.takeIf { it.addon == provider }
        scope.launch {
            var pick: it.ron1n.tvos.core.content.AddonStream? = null
            kotlinx.coroutines.withTimeoutOrNull(30_000) {
                // Si ferma alla prima fonte riproducibile della predefinita. Non `first`: se nessuna va bene lancia un'eccezione e l'app si chiudeva.
                search.streams(query(), only = provider).firstOrNull { found ->
                    pick = it.ron1n.tvos.content.SourcesSearch.run { if (last != null) lastPick(found, last) else autoPick(found, provider) }
                    pick != null
                }
            }
            val st = pick
            if (st == null) {
                android.widget.Toast.makeText(this@PlayerActivity, sourceFailedText(), android.widget.Toast.LENGTH_LONG).show()
                openSourcesCurrent(); return@launch
            }
            if (it.ron1n.tvos.core.content.StreamRank.isTorrent(st)) {
                // Usciti dall'app durante la ricerca: un torrent non si prepara a schermo spento.
                if (!inForeground) { finish(); return@launch }
                log.i(TAG, "${if (last != null) "ultima fonte" else "predefinita"} $provider: torrent")
                // Riprende dal punto salvato (-1). Annullato o fallito: la lista delle fonti.
                prepareTorrent(st, -1L) { failed ->
                    if (failed) android.widget.Toast.makeText(this@PlayerActivity, R.string.torrent_failed, android.widget.Toast.LENGTH_LONG).show()
                    if (inForeground) openSourcesCurrent() else finish()
                }
                return@launch
            }
            putSource(intent, st, st.url, false).putExtra(EXTRA_DEFAULT_TRY, true)
            sourceAudioDelay = st.audioDelayMs
            delayProc.delayMs = deviceAudioDelay + sourceAudioDelay
            start(st.url)
        }
    }

    /** La selezione fonti dell'episodio (o film) che sta andando, al posto di quella eventualmente rimasta sotto. */
    private fun openSourcesCurrent() {
        savePosition()
        val S = it.ron1n.tvos.content.SourcesActivity
        startActivity(Intent(this, it.ron1n.tvos.content.SourcesActivity::class.java)
            .putExtra(S.EXTRA_TYPE, mediaType.name).putExtra(S.EXTRA_TITLE, title)
            .putExtra(S.EXTRA_VIDEO_ID, intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty()).putExtra(S.EXTRA_TMDB_ID, intent.getIntExtra(EXTRA_TMDB_ID, 0))
            .putExtra(S.EXTRA_SEASON, season ?: -1).putExtra(S.EXTRA_EPISODE, episode ?: -1)
            .putExtra(S.EXTRA_SHOW, intent.getStringExtra(EXTRA_SHOW).orEmpty()).putExtra(S.EXTRA_YEAR, intent.getStringExtra(EXTRA_YEAR).orEmpty())
            .putExtra(S.EXTRA_BACKDROP, intent.getStringExtra(EXTRA_BACKDROP).orEmpty()).putExtra(S.EXTRA_LOGO, intent.getStringExtra(EXTRA_LOGO).orEmpty())
            .putExtra(S.EXTRA_MANUAL, true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    private fun start(url: String) {
        if (url.isEmpty()) { finish(); return }
        // Audio: ffmpeg in aiuto al decoder di sistema per DTS, TrueHD, E-AC3 (ADR 0019).
        val renderers = DelayRenderersFactory(this, delayProc, listenForTheme().also { themes?.close(); themes = it }, prefs.current.themeDolby).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        @Suppress("UNCHECKED_CAST")
        val headers = (intent.getSerializableExtra(EXTRA_HEADERS) as? HashMap<String, String>).orEmpty()
        val fromTorrent = intent.getBooleanExtra(EXTRA_TORRENT, false)
        // Torrent: il server locale risponde solo quando il pezzo chiesto è arrivato tutto. Nei file grandi un pezzo è di 8-32 MB, e
        // l'indice degli MKV sta in fondo al file: con i 15 s normali la lettura scadeva e il film non partiva, anche con tanti peer.
        val source = if (fromTorrent) http.newBuilder().readTimeout(TORRENT_READ_S, java.util.concurrent.TimeUnit.SECONDS).build() else http
        val data = DefaultDataSource.Factory(this, OkHttpDataSource.Factory(source).setUserAgent(headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: "ron1n-tvOS")
            .setDefaultRequestProperties(headers.filterKeys { !it.equals("User-Agent", true) }))
        val media = DefaultMediaSourceFactory(data)
        if (fromTorrent) media.setLoadErrorHandlingPolicy(androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(TORRENT_RETRIES))
        val p = ExoPlayer.Builder(this, renderers).setMediaSourceFactory(media).setLoadControl(VideoBuffer.player(this)).build()
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguages("it", "ita")
            .setPreferredTextLanguages("it", "ita")
            // I sottotitoli si accendono da soli solo se l'audio non è italiano (vedi [onTracks]).
            .setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT or C.SELECTION_FLAG_FORCED)
            .build()
        // Spenti a mano per questo titolo: restano spenti finché non se ne sceglie uno dal pannello.
        if (!live && defaultSources.subtitlesOff(mediaType, intent.getIntExtra(EXTRA_TMDB_ID, 0))) {
            autoSubsDone = true; subtitleChosen = true
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        }
        p.setVideoSurfaceView(surface)
        p.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onDroppedVideoFrames(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                // Il video perde fotogrammi: la sfocatura rallenta (fino a una copia ogni 3 s).
                if (droppedFrames >= 3) { liveEveryMs = (liveEveryMs * 2).coerceAtMost(3000L); lastDropAt = System.currentTimeMillis() }
            }
        })
        p.addListener(object : Player.Listener {
            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) = onEmbeddedCues(cueGroup.cues)
            override fun onTracksChanged(tracks: Tracks) = onTracks(tracks)
            override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                if (size.height > 0) { videoRatio = size.width * size.pixelWidthHeightRatio / size.height; applyResize() }
            }
            override fun onRenderedFirstFrame() {
                // Il punto di partenza dato è servito: non deve valere anche per il prossimo episodio.
                intent.removeExtra(EXTRA_START_MS); intent.removeExtra(EXTRA_RESUME_MS)
                startThumbs(p)
                firstFrame = true; loading.setProgress(1f); loading.dismiss(); dropHandoff(); spinner.visibility = View.GONE
            }
            override fun onPlaybackStateChanged(state: Int) {
                // Dopo il primo fotogramma, se si ferma a caricare compare solo un cerchio che gira, senza testo; mentre la diretta si
                // riconnette c'è già la scritta, nello stesso punto.
                val reconnecting = live && stateText.visibility == View.VISIBLE
                spinner.visibility = if (state == Player.STATE_BUFFERING && firstFrame && !reconnecting || handoff != null) View.VISIBLE else View.GONE
                if (state == Player.STATE_READY && !live && !firstFrame) { /* l'audio parte prima del video: il fotogramma chiude il caricamento */ }
                // Una diretta non finisce: il server ha chiuso il flusso.
                if (state == Player.STATE_ENDED && live) { liveDropped("flusso chiuso"); return }
                if (state == Player.STATE_ENDED) { saveEntry(p.duration, p.duration); if (next != null && autoNext && !nextCancelled) startNext() else finish() }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!live) return
                livePlayingSince = if (isPlaying) System.currentTimeMillis() else 0L
                if (isPlaying) stateText.visibility = View.GONE
            }
            override fun onPlayerError(e: PlaybackException) {
                log.w(TAG, "errore di riproduzione: ${e.errorCodeName} ${e.message}")
                loading.dismiss(); dropHandoff()
                if (live) { liveDropped(e.errorCodeName); return }
                // Il servizio dei codec è uno solo per tutta la TV: se cade mentre si fanno le anteprime porta giù anche il film. Si
                // smette con le anteprime e si riprende da dov'era; se non basta, vale l'errore di sempre.
                if (thumbs != null && e.errorCode in PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_FAILED) {
                    log.w(TAG, "anteprime spente per questo video: si riprende")
                    thumbs?.close(); thumbs = null
                    spinner.visibility = View.VISIBLE
                    // Il player si rifà da capo: quello di prima resta attaccato ai decoder caduti e non riparte più.
                    val at = p.currentPosition
                    savePosition(force = true)
                    scope.launch {
                        delay(1_000)
                        if (player !== p) return@launch
                        if (inForeground) restartWith(Intent(intent).putExtra(EXTRA_THUMBS_OFF, true).putExtra(EXTRA_RESUME_MS, at)) else finish()
                    }
                    return
                }
                spinner.visibility = View.GONE
                stateText.visibility = View.VISIBLE
                stateText.text = getString(R.string.player_error)
                // La sorgente predefinita non parte: si torna alla lista per sceglierne un'altra (ripiego, come in Nuvio).
                if (intent.getBooleanExtra(EXTRA_DEFAULT_TRY, false)) {
                    // La fonte salvata di «Continua a guardare» non va più (indirizzo scaduto): si cerca nella predefinita o, senza, di nuovo nella stessa, in questa schermata.
                    val def = defaultSources.get(mediaType, intent.getIntExtra(EXTRA_TMDB_ID, 0)) ?: lastSource()?.addon
                    if (intent.getBooleanExtra(EXTRA_SAVED_SOURCE, false) && def != null) {
                        log.i(TAG, "fonte salvata non valida: si cerca in $def")
                        savePosition(force = true)
                        restartWith(Intent(intent).putExtra(EXTRA_URL, "").putExtra(EXTRA_RESOLVE, def).putExtra(EXTRA_SAVED_SOURCE, false))
                        return
                    }
                    android.widget.Toast.makeText(this@PlayerActivity, sourceFailedText(), android.widget.Toast.LENGTH_LONG).show()
                    openSourcesCurrent()
                }
            }
        })
        val langs = intent.getStringArrayListExtra(EXTRA_SUBTITLE_LANGS).orEmpty()
        val own = intent.getStringArrayListExtra(EXTRA_SUBTITLES).orEmpty().mapIndexed { i, u ->
            val l = langs.getOrNull(i).orEmpty().ifEmpty { "it" }
            ExtSub(langName(l), if (l.lowercase().startsWith("it")) "it" else l.lowercase().take(2), u)
        }
        player = p
        fun begin() {
            if (player !== p) return
            p.setMediaItem(item(url))
            if (startMs >= 0 && url == intent.getStringExtra(EXTRA_URL)) p.seekTo(startMs)
            else if (resumeMs >= 0) p.seekTo(resumeMs)
            else positions.get(key)?.takeIf { PlaybackPositions.resumable(it) }?.let { p.seekTo(it.positionMs) }
            p.prepare()
            p.playWhenReady = true
            // Una correzione fatta quando il riconoscimento era spento: la sigla si impara riascoltandola.
            if (themes != null) defaultSources.skipFixes(intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty()).firstOrNull { it.kind == "intro" }?.let { themes?.mark(it.start, it.end, asked = false) }
            log.i(TAG, "avvio: ${if (url.startsWith("data:")) "data-uri" else Uri.parse(url).host} (${mimeFor(url) ?: "auto"})")
            if (!live) loadExtras(p, url, own)
        }
        // Come Nuvio: se l'indirizzo non dice che flusso è (es. le playlist HLS di VixCloud senza .m3u8) si chiede al server
        // (Content-Type, poi i primi byte «#EXTM3U») prima di partire; senza questo ExoPlayer non riconosce il contenitore.
        // Un torrent no: è sempre un file, e la domanda aspettava il primo pezzo prima ancora di partire.
        if (!fromTorrent && mimeFor(url) == null && (url.startsWith("http://") || url.startsWith("https://"))) {
            scope.launch {
                withContext(Dispatchers.IO) { probeMime(url, headers) }?.let { probed[url] = it }
                begin()
            }
        } else begin()
    }

    private val probed = HashMap<String, String>()

    private fun probeMime(url: String, headers: Map<String, String>): String? = StreamMime.probe(http, url, headers)

    /** Il tipo di flusso, quando l'indirizzo lo dice: i plugin danno spesso playlist HLS come `data:` o senza estensione. */
    private fun mimeFor(url: String): String? = probed[url] ?: StreamMime.fromUrl(url)

    private fun item(url: String, subs: List<MediaItem.SubtitleConfiguration> = emptyList()) =
        MediaItem.Builder().setUri(Uri.parse(url)).setMimeType(mimeFor(url)).setSubtitleConfigurations(subs).build()

    private fun subtitle(url: String, lang: String) = MediaItem.SubtitleConfiguration.Builder(Uri.parse(url))
        .setMimeType(if (url.substringBefore('?').endsWith(".vtt", true)) androidx.media3.common.MimeTypes.TEXT_VTT else androidx.media3.common.MimeTypes.APPLICATION_SUBRIP)
        .setLanguage(lang).setLabel(if (lang == "it") "Italiano" else "English").build()

    /** In parallelo alla partenza: sottotitoli dagli addon, segmenti da saltare, prossimo episodio. */
    private fun loadExtras(p: ExoPlayer, url: String, own: List<ExtSub>) {
        val imdb = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty().substringBefore(':')
        val videoId = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty()
        externals = own
        scope.launch {
            val fromAddons = runCatching { addons.subtitles(mediaType, videoId) }.getOrDefault(emptyList())
                .map { a -> ExtSub(langName(a.lang), if (a.lang.lowercase().startsWith("it")) "it" else "en", a.url) }
            // Italiano per primo, poi inglese, poi le altre lingue; le lingue ripetute si numerano («Italiano 2»).
            val sorted = (own + fromAddons).distinctBy { it.url }.sortedBy { when (it.lang) { "it" -> 0; "en" -> 1; else -> 2 } }
            val seen = HashMap<String, Int>()
            externals = sorted.map { e -> val n = seen.merge(e.label, 1, Int::plus)!!; if (n > 1) ExtSub(e.label + " $n", e.lang, e.url) else e }
            log.i(TAG, "sottotitoli esterni: ${externals.size}")
            autoExternal()
        }
        if (imdb.isNotEmpty()) scope.launch {
            val movie = mediaType == it.ron1n.tvos.core.content.MediaType.MOVIE
            // Il ritardo scelto per la serie (menu di «Riproduci») c'è già sui primi tempi: aspettando AniSkip, il salto automatico
            // partiva su quelli senza ritardo.
            val tmdbId = intent.getIntExtra(EXTRA_TMDB_ID, 0)
            fun delay(part: Int) = if (movie) 0 else defaultSources.skipDelay(mediaType, tmdbId, part)
            skipDelays = it.ron1n.tvos.content.DefaultSources.let { d -> it.ron1n.tvos.core.content.SkipDelays(delay(d.START), delay(d.RECAP), delay(d.END)) }
            ownAutoSkip = it.ron1n.tvos.content.DefaultSources.let { d -> listOf("intro" to d.START, "recap" to d.RECAP, "outro" to d.END, "movie-credits" to d.END) }
                .mapNotNull { (kind, part) -> defaultSources.autoSkip(mediaType, tmdbId, part)?.let { on -> kind to on } }.toMap()
            val primary = introDb.segments(imdb, season, episode, movie)
            useSegments(primary)
            val s = season; val e = episode
            if (!movie && s != null && e != null) {
                // Gli altri tempi si riportano a questo video: serve la sua durata (arriva poco dopo l'avvio).
                var dur = player?.duration ?: 0L
                while (dur <= 0 && player != null) { kotlinx.coroutines.delay(250); dur = player?.duration ?: 0L }
                val durS = dur / 1000.0
                val byCut = theIntroDb.segments(imdb, s, e, durS)
                val known = it.ron1n.tvos.core.content.TheIntroDbClient.merge(primary, byCut, durS)
                val sameCut = it.ron1n.tvos.core.content.TheIntroDbClient.sameCut(byCut, durS)
                useSegments(known)
                log.i(TAG, "TheIntroDB: ${byCut.segments.size} tempi, durata ${byCut.length.toInt()} s, video ${dur / 1000} s")
                // Anime: AniSkip riempie intro, riassunto e sigla finale che mancano ancora.
                // Prima solo se mancava l'intro: con l'intro da IntroDB il riassunto di AniSkip non arrivava mai.
                if (listOf("intro", "recap", "outro").any { k -> known.none { it.kind == k } }) {
                    val times = aniSkip.segments(imdb, s, e)
                    val aligned = it.ron1n.tvos.core.content.AniSkipClient.align(times, if (sameCut) known else primary, durS)
                    useSegments(it.ron1n.tvos.core.content.AniSkipClient.merge(known, aligned))
                    log.i(TAG, "AniSkip: durata ${times.length.toInt()} s, video ${dur / 1000} s")
                }
            }
            log.i(TAG, "salti: ${segments.map { s -> "${s.kind}@${s.start.toInt()}" }}" + if (skipDelays.none) "" else " (ritardo intro ${skipDelays.intro} s, riassunto ${skipDelays.recap} s, fine ${skipDelays.end} s)")
        }
        val tmdb = intent.getIntExtra(EXTRA_TMDB_ID, 0)
        val s = season; val e = episode
        if (mediaType == it.ron1n.tvos.core.content.MediaType.SERIES && tmdb > 0 && s != null && e != null) scope.launch {
            val seasons = runCatching { content.detail(mediaType, tmdb).seasons }.getOrDefault(emptyList())
            next = content.nextEpisode(tmdb, s, e, seasons)
            // Per «Prossimo episodio» esteso: titolo e anteprima del prossimo.
            next?.let { (ns, ne) -> runCatching { content.episodes(tmdb, ns).firstOrNull { it.number == ne } }.getOrNull()?.let { ep -> nextInfo = ep.name to ep.still.ifEmpty { ep.stillLarge } } }
            prev = if (e > 1) s to e - 1 else seasons.filter { it.number in 1 until s && it.episodeCount > 0 }.maxByOrNull { it.number }?.let { it.number to it.episodeCount }
            log.i(TAG, "prossimo: $next")
            // La ricerca è una sola richiesta mirata (fonte preferita o in riproduzione): parte poco dopo l'inizio, non solo negli ultimi minuti.
            delay(15_000)
            next?.let { (ns, ne) -> prepareNext(imdb, tmdb, ns, ne) }
        }
    }

    /**
     * Cerca in anticipo la fonte del prossimo episodio, ma solo dalla fonte preferita del titolo (se c'è) o, come ripiego, da quella in
     * riproduzione: una sola richiesta mirata invece di interrogare tutti. Se non ne esce nulla, «Prossimo» apre la selezione fonte.
     */
    private suspend fun prepareNext(imdb: String, tmdb: Int, ns: Int, ne: Int) {
        val quality = runCatching { it.ron1n.tvos.core.content.StreamRank.Quality.valueOf(intent.getStringExtra(EXTRA_QUALITY).orEmpty()) }.getOrDefault(it.ron1n.tvos.core.content.StreamRank.Quality.UNKNOWN)
        val preferred = defaultSources.get(mediaType, tmdb)
        val playing = intent.getStringExtra(EXTRA_ADDON).orEmpty().ifEmpty { null }
        for (provider in listOfNotNull(preferred, playing).distinct()) {
            var last = emptyList<it.ron1n.tvos.core.content.AddonStream>()
            kotlinx.coroutines.withTimeoutOrNull(25_000) {
                sources.streams(mediaType, "$imdb:$ns:$ne", tmdb, ns, ne, only = provider).collect { last = it }
            }
            // Un torrent non parte da un indirizzo diretto: se serve, ci pensa la selezione fonti.
            nextStream = it.ron1n.tvos.core.content.NextEpisode.pick(last.filterNot { s -> it.ron1n.tvos.core.content.StreamRank.isTorrent(s) }, provider, quality)?.takeIf { s -> s.addon == provider || preferred == null }
            log.i(TAG, "fonte del prossimo ($provider): ${nextStream?.addon ?: "nessuna"}")
            if (nextStream != null) return
        }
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

    /** I canali sopra il video (come nel layout di riferimento), con «Guida TV» per aprire la guida completa. */
    private val channelList by lazy {
        ChannelListOverlay(this, onPick = { i -> zap(i - it.ron1n.tvos.iptv.LiveSession.index) }, onGuide = {
            startActivity(Intent(this, it.ron1n.tvos.iptv.LiveTvActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            finish()
        }).also { findViewById<android.view.ViewGroup>(android.R.id.content).addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }
    }

    private fun showChannelList() {
        val list = it.ron1n.tvos.iptv.LiveSession.channels
        if (list.isEmpty()) return
        overlay.hide()
        channelList.show(list, it.ron1n.tvos.iptv.LiveSession.index, emptyMap())
        // Il programma in onda di tutti i canali con una sola lettura della guida salvata.
        scope.launch { channelList.updateNow(withContext(Dispatchers.IO) { runCatching { iptv.nowFor(list) }.getOrDefault(emptyMap()) }) }
    }

    /** Su e giù cambiano canale (tra quelli della lista aperta). */
    private fun zap(delta: Int) {
        val ch = it.ron1n.tvos.iptv.LiveSession.step(delta) ?: return
        val p = player ?: return
        zapped = true
        retryJob?.cancel(); liveRetry.reset(); livePlayingSince = 0L; liveSaved = false
        stateText.visibility = View.GONE
        p.setMediaItem(item(ch.url))
        p.prepare()
        p.playWhenReady = true
        showChannelInfo(ch)
    }

    /** La diretta si è fermata: si riprova da soli con attese crescenti; finiti i tentativi resta l'errore (e si può cambiare canale). */
    private fun liveDropped(why: String) {
        livePlayingSince = 0L
        retryJob?.cancel()
        val wait = liveRetry.next()
        stateText.visibility = View.VISIBLE
        spinner.visibility = View.GONE
        if (wait == null) { stateText.text = getString(R.string.player_error); log.w(TAG, "diretta: $why, tentativi finiti"); return }
        stateText.text = getString(R.string.player_reconnecting, liveRetry.attempt, LiveRetry.MAX)
        log.i(TAG, "diretta: $why, tentativo ${liveRetry.attempt} tra ${wait / 1000} s")
        retryJob = scope.launch { delay(wait); reconnectLive() }
    }

    private fun reconnectLive() {
        val p = player ?: return
        // Usciti dall'app nel frattempo: si riprende tornando (onResume).
        if (!inForeground) return
        retryJob = null
        p.seekToDefaultPosition()
        p.prepare()
        p.playWhenReady = true
    }

    /** Va al prossimo episodio: con la fonte già pronta parte subito, con una predefinita la si cerca (caricamento di questa stessa schermata), altrimenti la selezione fonti. */
    private fun startNext() {
        val (ns, ne) = next ?: return
        if (nextStarted || torrents.active) return
        nextStarted = true
        scope.launch {
            val e = runCatching { content.episodes(intent.getIntExtra(EXTRA_TMDB_ID, 0), ns).firstOrNull { it.number == ne } }.getOrNull()
            val imdb = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty().substringBefore(':')
            val show = intent.getStringExtra(EXTRA_SHOW).orEmpty()
            val st = nextStream
            val def = defaultSources.get(mediaType, intent.getIntExtra(EXTRA_TMDB_ID, 0))
            if (st == null && def == null) { openSourcesFor(ns, ne, e?.name.orEmpty(), e?.stillLarge.orEmpty(), manual = false, pre = null); return@launch }
            savePosition(force = true)
            intent.removeExtra(EXTRA_START_MS); intent.removeExtra(EXTRA_RESUME_MS)
            val go = Intent(this@PlayerActivity, PlayerActivity::class.java).putExtras(intent).putExtra(EXTRA_TORRENT, false)
                .putExtra(EXTRA_TITLE, "$show · S${ns}E$ne").putExtra(EXTRA_KEY, "$imdb:$ns:$ne").putExtra(EXTRA_VIDEO_ID, "$imdb:$ns:$ne")
                .putExtra(EXTRA_SEASON, ns).putExtra(EXTRA_EPISODE, ne).putExtra(EXTRA_DEFAULT_TRY, true)
                .putExtra(EXTRA_BACKDROP, e?.stillLarge.orEmpty().ifEmpty { intent.getStringExtra(EXTRA_BACKDROP).orEmpty() })
            // L'ultima fonte era dell'episodio di prima.
            go.removeExtra(EXTRA_LAST)
            if (st != null) go.putExtra(EXTRA_URL, st.url).putExtra(EXTRA_ADDON, st.addon).putExtra(EXTRA_HEADERS, HashMap(st.headers))
                .putExtra(EXTRA_SOURCE_LABEL, it.ron1n.tvos.core.content.PlayingSource.labelOf(st))
                .putStringArrayListExtra(EXTRA_SUBTITLES, ArrayList(st.subtitleUrls)).putStringArrayListExtra(EXTRA_SUBTITLE_LANGS, ArrayList(st.subtitleLangs))
                .putExtra(EXTRA_AUDIO_DELAY, st.audioDelayMs).removeExtra(EXTRA_RESOLVE)
            else go.putExtra(EXTRA_URL, "").putExtra(EXTRA_RESOLVE, def)
            restartWith(go)
        }
    }

    /**
     * Riparte con un altro contenuto in questa stessa schermata. Il player è `singleTop`: un nuovo PlayerActivity lanciato da qui
     * non si apriva (arrivava solo un onNewIntent) e il finish() subito dopo riportava alla Home.
     */
    private fun restartWith(go: Intent) {
        switching = true
        // Il torrent di prima non serve più; se anche il nuovo contenuto è un torrent il motore è già passato a quello e non va fermato.
        if (intent.getBooleanExtra(EXTRA_TORRENT, false) && !go.getBooleanExtra(EXTRA_TORRENT, false)) kotlinx.coroutines.GlobalScope.launch(Dispatchers.IO) { runCatching { torrent.stopAndClear() } }
        player?.playWhenReady = false
        setIntent(go)
        recreate()
    }

    /** Un altro contenuto mentre il player è aperto (es. da una notifica o da un tasto): riparte con quello. */
    override fun onNewIntent(newIntent: Intent) {
        super.onNewIntent(newIntent)
        if (newIntent.getStringExtra(EXTRA_KEY) == key && newIntent.getStringExtra(EXTRA_URL) == intent.getStringExtra(EXTRA_URL)) return
        savePosition(force = true)
        restartWith(newIntent)
    }

    /** Tenendo premuto «Prossimo episodio»: la selezione fonte del prossimo, senza partire da sola. */
    private fun openNextSources() {
        val (ns, ne) = next ?: return
        if (nextStarted) return
        nextStarted = true
        scope.launch {
            val e = runCatching { content.episodes(intent.getIntExtra(EXTRA_TMDB_ID, 0), ns).firstOrNull { it.number == ne } }.getOrNull()
            openSourcesFor(ns, ne, e?.name.orEmpty(), e?.stillLarge.orEmpty(), manual = true, pre = null)
        }
    }

    /** Audio non italiano: accende i sottotitoli italiani se ci sono (ADR 0021). Una volta sola. */
    private fun onTracks(tracks: Tracks) {
        val p = player ?: return
        tracksReady = tracks
        if (autoSubsDone) return
        val audio = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected } ?: return
        autoSubsDone = true
        val lang = audio.mediaTrackGroup.getFormat(0).language.orEmpty()
        if (lang.startsWith("it")) return
        val sub = tracks.groups.firstOrNull { g -> g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { g.mediaTrackGroup.getFormat(it).language.orEmpty().startsWith("it") } }
        if (sub == null) { autoExternal(); return }
        subtitleChosen = true
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .addOverride(androidx.media3.common.TrackSelectionOverride(sub.mediaTrackGroup, listOf(0))).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
    }

    private fun langName(code: String): String {
        val c = code.lowercase().take(3)
        val l = when { c.startsWith("it") -> "it"; c.startsWith("en") -> "en"; else -> code.take(3) }
        val n = Locale(l).displayLanguage.replaceFirstChar { it.titlecase() }
        return if (n.isEmpty() || n.equals(code, true)) code.uppercase() else n
    }

    private fun trackName(g: Tracks.Group, i: Int): String {
        val f = g.mediaTrackGroup.getFormat(0)
        val lang = f.language?.takeIf { it != "und" }?.let { langName(it) } ?: getString(R.string.player_track, i + 1)
        return listOfNotNull(lang, f.label?.takeIf { it != lang }, f.channelCount.takeIf { it > 2 }?.let { "${it}ch" }).joinToString(" · ")
    }

    /** Audio come in Nuvio: le tracce, e sotto il ritardo (←/→ ogni 50 ms, OK lo azzera). Quello chiesto dalla fonte si somma. */
    private fun audioPanel() {
        val p = player ?: return
        val groups = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val names = groups.mapIndexed { i, g -> trackName(g, i) }
        val sel = groups.indexOfFirst { it.isSelected }
        val adj = OverlayAdjuster(
            getString(R.string.player_audio_delay),
            { fmtDelay(deviceAudioDelay + sourceAudioDelay) + if (sourceAudioDelay != 0) "  (${getString(R.string.player_source_delay, fmtDelay(sourceAudioDelay))})" else "" },
            { dir -> setAudioDelay((deviceAudioDelay + dir * 50).coerceIn(-3000, 5000)) },
            { setAudioDelay(0) },
        )
        overlay.choose(getString(R.string.player_audio), names, sel, listOf(adj)) { which ->
            val b = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).addOverride(androidx.media3.common.TrackSelectionOverride(groups[which].mediaTrackGroup, listOf(0)))
            p.trackSelectionParameters = b.build()
            extend()
        }
    }

    private fun fmtDelay(ms: Int) = (if (ms > 0) "+" else "") + ms + " ms"

    private fun setAudioDelay(device: Int) {
        deviceAudioDelay = device
        devicePrefs.edit().putInt("audioDelay", device).apply()
        delayProc.delayMs = device + sourceAudioDelay
        // Il nuovo ritardo vale dal prossimo svuotamento del sink: un salto sul posto, dopo che si smette di premere.
        audioSeekJob?.cancel()
        audioSeekJob = scope.launch { delay(450); player?.let { it.seekTo(it.currentPosition) } }
    }

    /** Sottotitoli come in Nuvio: spenti, incorporati, esterni; sotto ritardo (←/→ ogni 0,1 s) e dimensione. */
    private fun subtitlePanel() {
        val p = player ?: return
        val groups = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val names = mutableListOf(getString(R.string.player_off))
        groups.forEachIndexed { i, g -> names += trackName(g, i) }
        externals.forEach { names += it.label + " · " + getString(R.string.player_sub_external) }
        val sel = when {
            activeExternal != null -> 1 + groups.size + externals.indexOf(activeExternal)
            else -> groups.indexOfFirst { it.isSelected }.let { if (it < 0) 0 else it + 1 }
        }
        val delayAdj = OverlayAdjuster(getString(R.string.player_sub_delay),
            { (if (subDelayMs > 0) "+" else "") + "%.1f s".format(subDelayMs / 1000f) },
            { dir -> setSubDelay((subDelayMs + dir * 100).coerceIn(-10_000, 10_000)) }, { setSubDelay(0) })
        val sizeAdj = OverlayAdjuster(getString(R.string.player_sub_size),
            { "${prefs.current.subtitleSize}%" },
            { dir -> prefs.edit { it.copy(subtitleSize = (it.subtitleSize + dir * 10).coerceIn(50, 200)) }; applySubtitleSize() },
            { prefs.edit { it.copy(subtitleSize = 100) }; applySubtitleSize() })
        val colorAdj = OverlayAdjuster(getString(R.string.player_sub_color), { subtitleColorName(prefs.current.subtitleColor) },
            { dir -> prefs.edit { it.copy(subtitleColor = (it.subtitleColor + dir).mod(5)) }; applySubtitleStyle() },
            { prefs.edit { it.copy(subtitleColor = 0) }; applySubtitleStyle() })
        val bgAdj = OverlayAdjuster(getString(R.string.player_sub_bg), { subtitleBgName(prefs.current.subtitleBg) },
            { dir -> prefs.edit { it.copy(subtitleBg = (it.subtitleBg + dir).mod(4)) }; applySubtitleStyle() },
            { prefs.edit { it.copy(subtitleBg = 0) }; applySubtitleStyle() })
        overlay.choose(getString(R.string.player_subtitles), names, sel, listOf(delayAdj, sizeAdj, colorAdj, bgAdj)) { which ->
            subtitleChosen = true
            if (!live) defaultSources.setSubtitlesOff(mediaType, intent.getIntExtra(EXTRA_TMDB_ID, 0), which == 0)
            val b = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
            when {
                which == 0 -> { b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true); selectExternal(null) }
                which <= groups.size -> {
                    b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).addOverride(androidx.media3.common.TrackSelectionOverride(groups[which - 1].mediaTrackGroup, listOf(0)))
                    selectExternal(null)
                }
                else -> { b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true); selectExternal(externals[which - 1 - groups.size]) }
            }
            p.trackSelectionParameters = b.build()
            extend()
        }
    }

    private fun setSubDelay(ms: Int) {
        subDelayMs = ms
        lastExternalText = emptyList()
        if (activeExternal == null && ms < 0) android.widget.Toast.makeText(this, R.string.player_sub_early_na, android.widget.Toast.LENGTH_SHORT).show()
        onEmbeddedCues(embeddedCues)
    }

    private fun applySubtitleSize() {
        subtitles.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * prefs.current.subtitleSize / 100f)
    }

    /** Colore e sfondo scelti (contorno, ombra, riquadro trasparente o pieno); anche per i sottotitoli esterni, disegnati qui. */
    private fun applySubtitleStyle() {
        val s = prefs.current
        val fg = it.ron1n.tvos.settings.SubtitleStyle.color(s.subtitleColor)
        val (bg, edge) = when (s.subtitleBg.mod(it.ron1n.tvos.settings.SubtitleStyle.BACKGROUNDS)) {
            1 -> android.graphics.Color.TRANSPARENT to androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
            2 -> 0x99000000.toInt() to androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE
            3 -> 0xFF000000.toInt() to androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE
            else -> android.graphics.Color.TRANSPARENT to androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE
        }
        subtitles.setStyle(androidx.media3.ui.CaptionStyleCompat(fg, bg, android.graphics.Color.TRANSPARENT, edge, android.graphics.Color.BLACK, it.ron1n.tvos.ui.Fonts.bold))
        applySubtitleSize()
    }

    private fun subtitleColorName(i: Int) = getString(listOf(R.string.sub_white, R.string.sub_yellow, R.string.sub_cyan, R.string.sub_green, R.string.sub_grey)[i.mod(5)])
    private fun subtitleBgName(i: Int) = getString(listOf(R.string.sub_outline, R.string.sub_shadow, R.string.sub_box, R.string.sub_box_solid)[i.mod(4)])

    /** Sceglie (o toglie, con null) un sottotitolo esterno: lo scarica una volta sola e lo disegna da sé. */
    private fun selectExternal(sub: ExtSub?) {
        activeExternal = sub
        lastExternalText = emptyList()
        subtitles.setCues(emptyList())
        if (sub == null) { onEmbeddedCues(embeddedCues); return }
        if (sub.cues != null) return
        scope.launch {
            val cues = withContext(Dispatchers.IO) {
                runCatching {
                    http.newCall(okhttp3.Request.Builder().url(sub.url).header("User-Agent", "ron1n-tvOS").build()).execute().use { r ->
                        if (!r.isSuccessful) error("HTTP ${r.code}")
                        SubParser.parse(SubParser.decode(r.body!!.bytes()))
                    }
                }.onFailure { log.w(TAG, "sottotitolo ${sub.label}: ${it.message}") }.getOrDefault(emptyList())
            }
            sub.cues = cues
            if (cues.isEmpty() && activeExternal === sub) { activeExternal = null; android.widget.Toast.makeText(this@PlayerActivity, R.string.player_sub_failed, android.widget.Toast.LENGTH_LONG).show() }
        }
    }

    /** Se l'audio non è italiano e nel file non ci sono sottotitoli italiani, si accende il primo esterno italiano. */
    private fun autoExternal() {
        if (autoExtDone || subtitleChosen) return
        val tr = tracksReady ?: return
        val audio = tr.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected } ?: return
        if (audio.mediaTrackGroup.getFormat(0).language.orEmpty().startsWith("it")) { autoExtDone = true; return }
        val hasEmbeddedIt = tr.groups.any { g -> g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { g.mediaTrackGroup.getFormat(it).language.orEmpty().startsWith("it") } }
        if (hasEmbeddedIt) { autoExtDone = true; return }
        val ita = externals.firstOrNull { e -> e.lang == "it" } ?: return
        autoExtDone = true
        val p = player ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        selectExternal(ita)
        log.i(TAG, "sottotitolo esterno italiano: ${ita.label}")
    }

    /** Le battute dei sottotitoli incorporati; col ritardo positivo arrivano dopo, col negativo non si può anticipare. */
    private fun onEmbeddedCues(cues: List<androidx.media3.common.text.Cue>) {
        embeddedCues = cues
        if (activeExternal != null) return
        embeddedDelayJob?.cancel()
        if (subDelayMs > 0 && cues.isNotEmpty()) embeddedDelayJob = scope.launch { delay(subDelayMs.toLong()); if (activeExternal == null) subtitles.setCues(cues) }
        else subtitles.setCues(cues)
    }

    private fun updateExternalCues() {
        val sub = activeExternal ?: return
        val cues = sub.cues ?: return
        val p = player ?: return
        val now = SubParser.at(cues, p.currentPosition - subDelayMs).map { it.text }
        if (now == lastExternalText) return
        lastExternalText = now
        subtitles.setCues(now.map { androidx.media3.common.text.Cue.Builder().setText(it).build() })
    }

    /** Il fondale del vetro è il fotogramma vero, sfocato: copia piccola del video ogni tanto mentre i comandi sono aperti. */
    private fun grabBackdrop() {
        lastGrab = System.currentTimeMillis()
        if (!firstFrame || !surface.holder.surface.isValid || grabbing) return
        grabbing = true
        runCatching {
            android.view.PixelCopy.request(surface, blurBmp, { res ->
                grabbing = false
                if (res == android.view.PixelCopy.SUCCESS) {
                    val blurred = Blur.glass(blurBmp, saturation = 1.25f, gain = 0.9f, lift = 0f)
                    runOnUiThread { Surfaces.setBackdrop(blurred) }
                }
            }, android.os.Handler(grabThread.looper))
        }.onFailure { grabbing = false }
    }

    /** Al pannello di casa (ADR 0051): solo con il video partito e a schermo. */
    private fun reportHome(p: ExoPlayer) {
        if (!inForeground || !firstFrame) return
        val channel = if (live) it.ron1n.tvos.iptv.LiveSession.current() else null
        val show = intent.getStringExtra(EXTRA_SHOW).orEmpty()
        homePanel.update(it.ron1n.tvos.core.home.NowPlaying(
            title = channel?.name ?: if (episode != null) show.ifEmpty { title.substringBefore(" · S") } else title,
            detail = if (live) "" else subtitleLine(),
            image = channel?.logo ?: intent.getStringExtra(EXTRA_BACKDROP).orEmpty(),
            playing = p.playWhenReady,
            positionMs = p.currentPosition,
            durationMs = p.duration.coerceAtLeast(0),
            live = live,
        ))
    }

    /**
     * I tasti multimediali, dal telecomando o dal pannello di casa: fanno sempre quello che dicono, anche con i comandi aperti o
     * «Stai guardando» a schermo. Play/pausa resta a [dispatchKeyEvent], che lo usa anche per i pulsanti a schermo.
     */
    private fun mediaKey(p: ExoPlayer, code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY -> { overlay.hidePause(); p.playWhenReady = true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (p.playWhenReady) pausedAt = System.currentTimeMillis(); p.playWhenReady = false; if (!overlay.pauseShown) extend() }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (!live && !overlay.panelOpen) { overlay.hidePause(); seekBy(seekStepMs()) }
            KeyEvent.KEYCODE_MEDIA_REWIND -> if (!live && !overlay.panelOpen) { overlay.hidePause(); seekBy(-seekStepMs()) }
            else -> return false
        }
        return true
    }

    private fun tick() {
        val p = player ?: return
        reportHome(p)
        // Mentre si prepara un torrent c'è la sua schermata: niente pulsanti, focus o «Stai guardando» sotto.
        if (torrents.active) return
        if (!firstFrame && intent.getBooleanExtra(EXTRA_TORRENT, false))
            loading.setProgress(it.ron1n.tvos.content.TorrentFill.READY + (1f - it.ron1n.tvos.content.TorrentFill.READY) * ((p.bufferedPosition - p.currentPosition).coerceAtLeast(0) / 6000f).coerceAtMost(1f))
        val now = System.currentTimeMillis()
        val idle = now - lastKeyAt > HIDE_MS
        if (live) {
            if (livePlayingSince > 0) {
                if (liveRetry.attempt > 0 && now - livePlayingSince > LiveRetry.STABLE_MS) liveRetry.reset()
                // Un minuto di visione: è il canale buono per quella partita.
                if (!liveSaved && now - livePlayingSince > 60_000L) {
                    liveSaved = true
                    it.ron1n.tvos.iptv.LiveSession.let { s -> s.current()?.let { ch -> it.ron1n.tvos.sport.MatchMemory(this).save(s.matchKeys, ch.id) } }
                }
            }
            if (!prefs.current.liveBlur && (overlay.visible || overlay.panelOpen) && now - lastGrab > 3000) grabBackdrop()
            if (overlay.visible && idle && now > hideAt) overlay.hide()
            return
        }
        if (!prefs.current.liveBlur && (overlay.visible || overlay.panelOpen || overlay.pauseShown) && now - lastGrab > 3000) grabBackdrop()
        val dur = p.duration.takeIf { it > 0 } ?: return
        val pos = p.currentPosition
        overlay.update(pos, dur, p.bufferedPosition, p.playWhenReady)
        thumbs?.update(pos, p.playbackState == Player.STATE_BUFFERING, p.playWhenReady, p.bufferedPosition - pos)
        overlay.setNextVisible(next != null)
        overlay.setPrevVisible(prev != null)
        themes?.durationS = dur / 1000.0
        val posS = pos / 1000.0
        // Se due tratti si sovrappongono (es. l'intro di una fonte che comprende il riassunto di un'altra) vale quello iniziato dopo, il più preciso: il riassunto non resta nascosto sotto l'intro.
        // La scena dopo i titoli non si salta: è il contenuto da vedere (prima compariva «Salta i titoli» anche lì).
        val seg = segments.filter { it.kind != "post-credits" && posS >= it.start - 0.4 && posS < it.end - 1 }.maxByOrNull { it.start }
        if (seg?.kind != skipHidden) skipHidden = null
        skipTarget = if (skipHidden == null) seg else null
        // Salto automatico (Impostazioni → Player) di intro e riassunto; i titoli solo se non c'è un episodio dopo (lì c'è «Prossimo episodio»).
        // Sigla, riassunto e fine (titoli) hanno ciascuno il suo interruttore; i titoli con un episodio dopo li gestisce «Prossimo episodio», se parte da solo.
        // La scelta fatta per il titolo (menu di «Riproduci») vale più di quella generale.
        val auto = seg != null && (ownAutoSkip[seg.kind] ?: prefs.current.autoSkips(seg.kind)) && (!seg.isCredits || next == null || !autoNext) && seg.kind !in skipCancelled
        val shownSeg = skipTarget
        // Il salto automatico aspetta che il pulsante si riempia; in pausa o con un pannello aperto il conto si ferma e poi ricomincia.
        val counting = auto && p.playWhenReady && !overlay.panelOpen && !overlay.pauseShown
        val skipLabel = getString(when {
            shownSeg != null && sceneAfter(shownSeg, dur) != null -> R.string.player_skip_to_post_credits
            shownSeg?.isCredits == true -> R.string.player_skip_credits
            shownSeg?.kind == "recap" -> R.string.player_skip_recap
            else -> R.string.player_skip
        })
        if (skipLabel != lastSkipLabel) { lastSkipLabel = skipLabel; skipButton.setPillText(skipLabel) }
        // Il pulsante si riempie in modo continuo in 8 secondi (animatore a 60 fps) e resta per tutto il tratto.
        // Se arrivano i tempi di un'altra fonte per lo stesso tratto cambia solo il punto d'arrivo: il riempimento non ricomincia.
        val restart = shownSeg?.kind != skipSeg?.kind || counting != skipAuto
        if (shownSeg != skipSeg) {
            log.i(TAG, "salto: ${shownSeg?.kind ?: "nessuno"} ${shownSeg?.start?.toInt()}–${shownSeg?.end?.toInt()} s (a ${posS.toInt()} s)")
            skipSeg = shownSeg
        }
        if (restart) {
            skipAuto = counting
            // Col focus il riempimento finito resta bianco, ma non quando deve partire il salto.
            skipButton.holdFilledOnFocus = !counting
            if (shownSeg == null || auto && !counting) skipButton.stopFill()
            else skipButton.fillProgress(pillFillMs()) { skipButton.stopFill(); if (skipAuto) autoSkipNow() }
        }
        skipButton.visibility = if (shownSeg != null && !overlay.panelOpen && !overlay.pauseShown) View.VISIBLE else View.GONE
        // Sempre sopra la barra dei comandi: si vede anche quando i comandi sono in evidenza.
        if (skipButton.visibility == View.VISIBLE && skipButton.translationZ < 1f) { skipButton.translationZ = dp(PILL_LIFT_DP).toFloat(); skipButton.bringToFront() }

        // Prossimo episodio: compare all'inizio dei titoli di coda (o verso la fine, se non si conoscono), con o senza comandi aperti.
        val inEnd = it.ron1n.tvos.core.content.NextEpisode.inEndWindow(segments, pos, dur, endDelay)
        if (!inEnd) {
            // Tornati indietro (seek): si riparte da capo, il conto alla rovescia si rifarà rientrando nel finale.
            if (nextCountdown) { nextCountdown = false; nextCard.stopFill() }
            nextHidden = false; nextCancelled = false
        }
        val canGo = nextStream != null || defaultSources.get(mediaType, intent.getIntExtra(EXTRA_TMDB_ID, 0)) != null
        // Con una scena dopo i titoli ancora da vedere niente conto alla rovescia (partirebbe prima della scena): il pulsante c'è, e a fine file si passa da soli.
        val sceneAhead = segments.any { it.kind == "post-credits" && it.start * 1000 < dur && posS < it.end - 1 }
        if (next != null && inEnd && canGo && !sceneAhead && autoNext && !nextCancelled && !nextCountdown && !nextStarted && !overlay.panelOpen) {
            nextCountdown = true
            nextCard.fillProgress(pillFillMs()) {
                nextCountdown = false
                // Con un pannello aperto (es. si sta scegliendo un'altra fonte) non si cambia episodio: il conto riparte quando si chiude.
                if (overlay.panelOpen) nextCard.stopFill() else startNext()
            }
        }
        // Con l'avvio automatico spento non compare da solo: lo si trova aprendo i comandi, come dopo averlo nascosto con Indietro.
        val wantNext = next != null && inEnd && !nextStarted && !overlay.pauseShown && !overlay.panelOpen && (autoNext && !nextHidden || overlay.visible)
        if (wantNext && nextCard.visibility != View.VISIBLE) {
            val nextLabel = getString(R.string.player_next_label, next?.first ?: 0, next?.second ?: 0)
            if (prefs.current.nextExtended) extendNextCard(nextLabel, nextInfo?.first.orEmpty(), nextInfo?.second.orEmpty())
            else nextCard.setPillText(nextLabel)
            nextCard.visibility = View.VISIBLE
            nextCard.translationZ = dp(PILL_LIFT_DP).toFloat(); nextCard.bringToFront()
            // Appena compare prende il focus (a comandi chiusi): OK lo avvia.
            if (!overlay.visible) nextCard.requestFocus()
        } else if (!wantNext && nextCard.visibility == View.VISIBLE) nextCard.visibility = View.GONE
        // Con «Prossimo episodio» a schermo «Salta i titoli» non serve (comparivano insieme): resta solo «Vai alla scena dopo i titoli». Se però sta per saltare da solo si deve vedere, per poterlo annullare.
        if (nextCard.visibility == View.VISIBLE && !skipAuto && shownSeg != null && shownSeg.isCredits && sceneAfter(shownSeg, dur) == null) skipButton.visibility = View.GONE
        // A comandi chiusi il focus sta su uno dei pulsanti finché c'è: se si perde, lo si riprende (prima «Prossimo», poi «Salta»).
        if (!overlay.visible && !overlay.panelOpen) focusPill()
        // I comandi spariscono da soli mentre il video va; in pausa resta tutto finché non si preme un tasto.
        if (overlay.visible && p.playWhenReady && idle && now > hideAt) overlay.hide()
        // In pausa, dopo qualche secondo senza tasti: «Stai guardando» (come Nuvio).
        if (!p.playWhenReady && !overlay.pauseShown && !overlay.panelOpen && now - maxOf(lastKeyAt, pausedAt) > PAUSE_INFO_MS) overlay.showPause()
    }

    /** Dà il focus a «Prossimo episodio» o, se non c'è, a «Salta», a meno che non l'abbia già uno dei due. */
    private fun focusPill() {
        val f = currentFocus
        if ((f === nextCard || f === skipButton) && f.visibility == View.VISIBLE) return
        when {
            nextCard.visibility == View.VISIBLE -> nextCard.requestFocus()
            skipButton.visibility == View.VISIBLE -> skipButton.requestFocus()
        }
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
        if (torrents.active) { torrents.handleBack(e); return true }
        if (p != null && e.action == KeyEvent.ACTION_DOWN && mediaKey(p, e.keyCode)) return true
        if (live && channelList.handle(e)) return true
        // Qualsiasi tasto toglie «Stai guardando» e rimostra i comandi.
        if (e.action == KeyEvent.ACTION_DOWN && overlay.pauseShown && e.keyCode != KeyEvent.KEYCODE_BACK) {
            overlay.hidePause(); extend(focus = true); return true
        }
        if (e.action == KeyEvent.ACTION_DOWN && e.keyCode == KeyEvent.KEYCODE_BACK) {
            when {
                overlay.panelOpen -> { overlay.closePanel(); extend(focus = true); return true }
                overlay.pauseShown -> { overlay.hidePause(); return true }
                skipAuto && skipButton.visibility == View.VISIBLE -> { cancelAutoSkip(); return true }
                nextCountdown -> { nextCancelled = true; nextCountdown = false; nextCard.stopFill(); if (!overlay.visible) { nextHidden = true; nextCard.visibility = View.GONE; focusPill() }; return true }
                overlay.visible -> { overlay.hide(); return true }
                // «Prossimo episodio» senza conto alla rovescia: Indietro lo nasconde (lo si ritrova aprendo i comandi).
                nextCard.visibility == View.VISIBLE -> { nextHidden = true; nextCard.visibility = View.GONE; focusPill(); return true }
            }
        }
        if (overlay.panelOpen) return super.dispatchKeyEvent(e)
        // Tra «Salta» e «Prossimo» ci si sposta con sinistra/destra (con o senza comandi); a comandi aperti dalla barra si sale su di loro e si torna giù.
        if (e.action == KeyEvent.ACTION_DOWN && !overlay.panelOpen) {
            val f = currentFocus
            val skipUp = skipButton.visibility == View.VISIBLE; val nextUp = nextCard.visibility == View.VISIBLE
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (f === skipButton && nextUp) { nextCard.requestFocus(); if (overlay.visible) extend(); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> if (f === nextCard && skipUp) { skipButton.requestFocus(); if (overlay.visible) extend(); return true }
            }
            if (overlay.visible) when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> if (f === overlay.bar && (skipUp || nextUp)) { (if (nextUp) nextCard else skipButton).requestFocus(); extend(); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> if (f === skipButton || f === nextCard) { overlay.bar.requestFocus(); extend(); return true }
            }
        }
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
                    // Un pulsante in focus ci pensa da sé: «Prossimo» (click = avanti, tenuto premuto = selezione fonte) o «Salta».
                    if (e.keyCode != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && ((nextCard.isFocused && nextCard.visibility == View.VISIBLE) || (skipButton.isFocused && skipButton.visibility == View.VISIBLE))) return super.dispatchKeyEvent(e)
                    if (nextCountdown) { startNext(); return true }
                    skipTarget?.let { skipTo(it); skipButton.visibility = View.GONE; return true }
                    playPause(); extend(focus = true); return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { seekBy(seekStepMs()); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { seekBy(-seekStepMs()); return true }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU -> {
                    val onPill = skipButton.isFocused || nextCard.isFocused
                    // Comandi già aperti e il focus sul pulsante: ci si sposta nel player (e di nuovo sul pulsante) con le frecce.
                    if (onPill && overlay.visible && e.keyCode != KeyEvent.KEYCODE_MENU) return super.dispatchKeyEvent(e)
                    // Aprendo il player mentre il pulsante «Salta» è in focus, il focus resta su di lui.
                    extend(focus = !onPill); return true
                }
            }
        }
        if (controlsFocused && e.action == KeyEvent.ACTION_DOWN) extend()
        if (controlsFocused && e.action == KeyEvent.ACTION_DOWN && e.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) { playPause(); return true }
        return super.dispatchKeyEvent(e)
    }

    /** Salva dove sei arrivato con tutto il necessario per riprendere (ADR 0024). */
    private fun saveEntry(pos: Long, dur: Long, force: Boolean = false) {
        @Suppress("UNCHECKED_CAST")
        val headers = (intent.getSerializableExtra(EXTRA_HEADERS) as? HashMap<String, String>).orEmpty()
        // Nel finale (titoli di coda) conta come visto: si salva la fine.
        val at = PlaybackPositions.savedPosition(pos, dur, it.ron1n.tvos.core.content.NextEpisode.inEndWindow(segments, pos, dur, endDelay))
        val entry = WatchEntry(
            key = key, title = title, type = intent.getStringExtra(EXTRA_TYPE) ?: "MOVIE", tmdbId = intent.getIntExtra(EXTRA_TMDB_ID, 0),
            show = intent.getStringExtra(EXTRA_SHOW).orEmpty(), season = season ?: -1, episode = episode ?: -1, positionMs = at, durationMs = dur,
            backdrop = intent.getStringExtra(EXTRA_BACKDROP).orEmpty(), url = intent.getStringExtra(EXTRA_URL).orEmpty(), headers = headers,
            addon = intent.getStringExtra(EXTRA_ADDON).orEmpty(), quality = intent.getStringExtra(EXTRA_QUALITY).orEmpty(),
            infoHash = playing().infoHash, fileIdx = playing().fileIdx, label = playing().label,
        )
        positions.save(entry)
        // Anche su Nuvio, se l'account è collegato: «Continua a guardare» uguale sui due dispositivi.
        nuvio.pushProgress(entry, force)
    }

    private fun savePosition(force: Boolean = false) {
        val p = player ?: return
        if (p.duration > 0 && !live) saveEntry(p.currentPosition, p.duration, force)
    }

    override fun onResume() {
        super.onResume(); inForeground = true
        // Una riconnessione rimasta in sospeso mentre l'app era chiusa.
        if (live && retryJob != null) { retryJob?.cancel(); reconnectLive() }
    }

    /** Usciti mentre si preparava un torrent: non deve partire a schermo spento. */
    override fun onStop() { torrents.cancel(); super.onStop() }

    override fun onPause() {
        inForeground = false
        if (!switching) savePosition(force = true)
        player?.playWhenReady = false
        homePanel.closed()
        super.onPause()
    }

    override fun onDestroy() {
        // Uscendo dal player la sessione torrent si chiude e la cache si svuota (ADR 0022). Se parte il prossimo
        // episodio il nuovo player riavvia il motore da capo, quindi si pulisce solo se non sta partendo un altro
        // (cambiando fonte ci ha già pensato [restartWith]).
        if ((intent.getBooleanExtra(EXTRA_TORRENT, false) || torrents.active) && !nextStarted && !switching) {
            kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { torrent.stopAndClear() } }
        }
        scope.cancel()
        thumbs?.close(); thumbs = null
        themes?.close(); themes = null
        player?.release()
        player = null
        startBackdrop?.let { b -> Surfaces.setBackdrop(b) }
        grabThread.quitSafely()
        super.onDestroy()
    }

    companion object {
        private const val SEEK_MS = 10_000L
        /** Quanto si aspetta un pezzo di un torrent prima di riprovare, e quante volte. */
        private const val TORRENT_READ_S = 90L
        private const val TORRENT_RETRIES = 6
        const val EXTRA_URL = "url"
        /** Da dove partire (ms) al posto del punto salvato: si arriva dall'anteprima dell'hero, che ha lasciato il suo fotogramma in [PreviewHandoff]. */
        const val EXTRA_START_MS = "startMs"
        /** Senza indirizzo: nome della fonte predefinita da cercare (e far partire) mentre si mostra il caricamento. */
        const val EXTRA_RESOLVE = "resolve"
        /** Cambio di fonte: riprende da qui (ms). */
        const val EXTRA_RESUME_MS = "resumeMs"
        /** Senza anteprime della barra: in questo video hanno fatto cadere il decoder. */
        const val EXTRA_THUMBS_OFF = "thumbsOff"
        /** Torrent in uso e nome della fonte: servono a segnarla nel pannello delle fonti ([it.ron1n.tvos.core.content.PlayingSource]). */
        const val EXTRA_INFO_HASH = "infoHash"
        const val EXTRA_FILE_IDX = "fileIdx"
        const val EXTRA_SOURCE_LABEL = "sourceLabel"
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
        const val EXTRA_SUBTITLE_LANGS = "subtitleLangs"
        /** Partito dalla sorgente predefinita: se non va si torna alla lista delle fonti. */
        const val EXTRA_DEFAULT_TRY = "defaultTry"
        const val EXTRA_AUDIO_DELAY = "audioDelay"
        /** Partito dalla fonte salvata in «Continua a guardare»: se non va, prima la predefinita (o di nuovo il suo fornitore) e poi la lista. */
        const val EXTRA_SAVED_SOURCE = "savedSource"
        /** L'ultima fonte riprodotta del titolo ([WatchEntry.toText]), da «Continua a guardare». */
        const val EXTRA_LAST = "last"
        const val EXTRA_AUDIO_DELAY_LANG = "audioDelayLang"

        /** Mette in [i] la fonte da riprodurre ([url] è quello locale per i torrent); null = ancora da cercare. */
        fun putSource(i: Intent, s: it.ron1n.tvos.core.content.AddonStream?, url: String, torrent: Boolean): Intent = i
            .putExtra(EXTRA_URL, url).putExtra(EXTRA_TORRENT, torrent).putExtra(EXTRA_HEADERS, HashMap(s?.headers.orEmpty())).putExtra(EXTRA_ADDON, s?.addon.orEmpty())
            .putExtra(EXTRA_QUALITY, (s?.let { x -> it.ron1n.tvos.core.content.StreamRank.quality(x) } ?: it.ron1n.tvos.core.content.StreamRank.Quality.UNKNOWN).name)
            .putExtra(EXTRA_INFO_HASH, s?.infoHash.orEmpty()).putExtra(EXTRA_FILE_IDX, s?.fileIdx ?: -1).putExtra(EXTRA_SOURCE_LABEL, s?.let { x -> it.ron1n.tvos.core.content.PlayingSource.labelOf(x) }.orEmpty())
            .putExtra(EXTRA_AUDIO_DELAY, s?.audioDelayMs ?: 0).putExtra(EXTRA_AUDIO_DELAY_LANG, s?.audioDelayLanguage.orEmpty())
            .putStringArrayListExtra(EXTRA_SUBTITLES, ArrayList(s?.subtitleUrls.orEmpty())).putStringArrayListExtra(EXTRA_SUBTITLE_LANGS, ArrayList(s?.subtitleLangs.orEmpty()))

        /** L'ultimo contenuto aperto nel player: la selezione fonti sotto, se nel frattempo si è passati a un altro episodio, si chiude da sola. */
        @Volatile var lastVideoId: String? = null
        private const val HIDE_MS = 5_000L
        private const val PAUSE_INFO_MS = 6_000L
        private const val TAG = "Player"
    }
}
