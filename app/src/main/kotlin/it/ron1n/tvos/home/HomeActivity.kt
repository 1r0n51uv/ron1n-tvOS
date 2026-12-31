package it.ron1n.tvos.home

import android.app.Activity
import it.ron1n.tvos.ui.GlassDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import coil3.load
import coil3.request.allowHardware
import coil3.request.crossfade
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.apps.AllAppsActivity
import it.ron1n.tvos.apps.AppEntry
import it.ron1n.tvos.apps.AppsRepository
import it.ron1n.tvos.content.CatalogActivity
import it.ron1n.tvos.content.asTitles
import it.ron1n.tvos.content.ContentRepository
import it.ron1n.tvos.content.FavoritesRepository
import it.ron1n.tvos.content.SourcesActivity
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.NextEpisode
import it.ron1n.tvos.player.PlaybackPositions
import it.ron1n.tvos.player.PlayerActivity
import it.ron1n.tvos.player.PreviewHandoff
import it.ron1n.tvos.player.WatchEntry
import it.ron1n.tvos.content.RecommendationsRepository
import it.ron1n.tvos.content.SearchActivity
import it.ron1n.tvos.content.DetailActivity
import it.ron1n.tvos.core.content.Title
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.settings.AppSettings
import it.ron1n.tvos.settings.Settings
import it.ron1n.tvos.settings.SettingsActivity
import it.ron1n.tvos.sources.Input
import it.ron1n.tvos.sources.Inputs
import it.ron1n.tvos.ui.Blur
import it.ron1n.tvos.ui.MenuItem
import it.ron1n.tvos.ui.RowFocus
import it.ron1n.tvos.ui.glassMenu
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.Surfaces
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.ui.MetaRow
import it.ron1n.tvos.ui.Fonts
import it.ron1n.tvos.ui.prettyDate
import it.ron1n.tvos.ui.skeletonLines
import it.ron1n.tvos.ui.prettyRuntime
import it.ron1n.tvos.wallpaper.WallpaperRepository
import it.ron1n.tvos.widgets.FootballRepository
import it.ron1n.tvos.widgets.WeatherRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

/**
 * La home (ADR 0008, 0013): sfondo, una `RecyclerView` verticale di righe e l'orologio piccolo.
 * Tutto parte dalle copie su disco; la rete arriva dopo, in background.
 *
 * Le pagine Film e Serie ([it.ron1n.tvos.content.CatalogActivity]) sono la stessa schermata con [page] impostato: in alto il
 * carosello, sotto i cataloghi degli addon di quel tipo; stesso hero, trailer e card che si allargano (ADR 0036).
 */
open class HomeActivity : Activity(), HomeActions {

    /** null = la Home; film o serie = la pagina di quel tipo. */
    protected open val page: MediaType? get() = null

    private val scope = MainScope()
    private val log: RotatingLog by inject()
    private val updates: it.ron1n.tvos.update.UpdateCoordinator by inject()
    private val settings: AppSettings by inject()
    private val appsRepo: AppsRepository by inject()
    private val inputs: Inputs by inject()
    private val weather: WeatherRepository by inject()
    private val football: FootballRepository by inject()
    private val wallpapers: WallpaperRepository by inject()
    private val addonsRepo: it.ron1n.tvos.content.AddonRepository by inject()
    private val content: ContentRepository by inject()
    private val recs: RecommendationsRepository by inject()
    private val favorites: FavoritesRepository by inject()
    private val iptv: it.ron1n.tvos.iptv.IptvRepository by inject()
    private val upcoming: it.ron1n.tvos.content.UpcomingRepository by inject()
    private val positions: PlaybackPositions by inject()
    private val cinemeta: it.ron1n.tvos.core.content.Cinemeta by inject()
    private val nuvio: it.ron1n.tvos.nuvio.NuvioLink by inject()
    private val catalogRows: it.ron1n.tvos.content.CatalogRows by inject()
    private val http: okhttp3.OkHttpClient by inject()
    private val addonClient: it.ron1n.tvos.core.content.StremioAddonClient by inject()
    private val nextCache = HashMap<String, WatchEntry?>()

    // Su e giù tra le righe si arriva sempre alla prima card, con la riga riportata all'inizio; la colonna vale solo tra widget e carosello.
    private val column = it.ron1n.tvos.ui.ColumnFocus(keepColumn = true)
    private val state = HomeState()
    private lateinit var adapter: HomeRowsAdapter
    private lateinit var list: RecyclerView
    private lateinit var wallpaper: ImageView
    private lateinit var veil: View
    private lateinit var hint: TextView
    private lateinit var chrome: HomeChrome
    private lateinit var scrim: View
    private lateinit var heroImage: ImageView
    private lateinit var trailer: it.ron1n.tvos.ui.TrailerView
    private var trailerJob: Job? = null
    private lateinit var heroShade: View
    private lateinit var heroText: LinearLayout
    private lateinit var heroMatch: it.ron1n.tvos.sport.MatchHeroView
    private lateinit var heroLogo: ImageView
    private lateinit var heroName: TextView
    private lateinit var heroMeta: MetaRow
    private lateinit var heroMeta2: MetaRow
    private lateinit var heroOverview: it.ron1n.tvos.ui.AutoScrollText
    private lateinit var heroSkel: LinearLayout
    private var heroLoading = false
    private lateinit var heroLogoSkel: View
    private lateinit var heroExtra: TextView
    private var heroOn = false
    private var heroJob: Job? = null
    private var heroKey: String? = null
    private val tmdbIds = HashMap<String, Int>()
    private val rowAlpha = java.util.WeakHashMap<View, Float>()
    /** Lo sfondo della home sfocato: torna sotto il vetro quando lo sfondo dinamico si spegne. */
    private var wallpaperBlur: Bitmap? = null
    private var heroBlur: Bitmap? = null
    private var bannerBlur: Bitmap? = null
    private var bannerJob: Job? = null
    /** Solo la home in primo piano decide la base del vetro: in sottofondo il carosello continua a girare. */
    private var foreground = false
    /** Dove sta la riga col focus quando lo sfondo dinamico è acceso (frazione dell'altezza). */
    private var heroRowTop = 0
    private var safeY = 0
    private var headerShown = true
    /** Dove tornare col focus quando la barra si chiude. */
    private var beforeSidebar: View? = null
    private var swallowUp = -1
    private var refresher: Job? = null
    private val idle = Runnable { startScreensaver() }
    private var shown: Settings? = null
    private var wallpaperLoaded = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    /** Il titolo chiesto dal pannello di casa (ADR 0051), finché non si apre. */
    private val request = it.ron1n.tvos.core.home.PlayRequest()
    private var requestJob: Job? = null

    private fun takeRequest(i: Intent) {
        val id = it.ron1n.tvos.core.home.HomeReport.titleId(i.getStringExtra(EXTRA_PLAY)) ?: return
        request.ask(id, SystemClock.elapsedRealtime())
        // Una volta sola: ricreando la schermata non deve ripartire.
        i.removeExtra(EXTRA_PLAY)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeRequest(intent)
    }

    /** Apre il titolo chiesto, se ce n'è uno. Se la home si ferma prima di riuscirci, riprova quando torna in primo piano. */
    private fun serveRequest() {
        val id = request.pending(SystemClock.elapsedRealtime()) ?: return
        requestJob?.cancel()
        requestJob = scope.launch {
            val opened = kotlinx.coroutines.withTimeoutOrNull(request.left(SystemClock.elapsedRealtime())) { playRequested(id) }
            if (opened == true) return@launch
            log.w(TAG, "dal pannello di casa: ${if (opened == null) "tempo scaduto" else "titolo non trovato"}")
            request.done()
            Toast.makeText(this@HomeActivity, R.string.home_panel_missing, Toast.LENGTH_LONG).show()
        }
    }

    /** Riprende [id] da dove si era arrivati; se qui non risulta ancora aspetta i progressi di Nuvio, e se manca lo fa partire dalla sua scheda. */
    private suspend fun playRequested(id: String): Boolean {
        Toast.makeText(this, R.string.home_panel_opening, Toast.LENGTH_LONG).show()
        awaitNetwork()
        val entry = findWatched(id)
        if (entry != null) {
            log.i(TAG, "dal pannello di casa: si riprende")
            request.done(); openContinue(entry)
            return true
        }
        val title = findTitle(id) ?: return false
        log.i(TAG, "dal pannello di casa: non era a metà, parte dalla scheda")
        request.done(); openTitle(title, play = true)
        return true
    }

    /** Appena accesa la TV la rete arriva dopo qualche secondo: senza, la fonte salvata sembrerebbe scaduta. */
    private suspend fun awaitNetwork() {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return
        fun has(capability: Int) = runCatching { cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(capability) }.getOrNull() == true
        while (!has(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)) delay(300)
        // Con certi filtri DNS la rete non risulta mai verificata: dopo un po' si va avanti lo stesso.
        kotlinx.coroutines.withTimeoutOrNull(VALIDATED_MS) { while (!has(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) delay(300) }
    }

    /** I progressi si guardano mentre arrivano: al risveglio è in corso anche la sincronizzazione completa, che può durare minuti. */
    private suspend fun findWatched(id: String): WatchEntry? {
        fun find(): WatchEntry? {
            val all = positions.all()
            return PlaybackPositions.resumeFor(id, all) ?: all.firstOrNull { it.key.substringBefore(':') == id }?.let { nextCache[it.key] }
        }
        find()?.let { return it }
        val sync = scope.launch { runCatching { nuvio.syncProgressIfDue(0) } }
        kotlinx.coroutines.withTimeoutOrNull(PROGRESS_MS) { while (sync.isActive && find() == null) delay(300) }
        return find()
    }

    /** Il titolo dal suo id IMDb; un errore di rete si ritenta, un id che non esiste no. */
    private suspend fun findTitle(id: String): Title? {
        repeat(TITLE_TRIES) {
            var failed = false
            for (t in MediaType.entries) {
                try {
                    content.metadata.findByImdb(id, t)?.let { return it }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed = true
                }
            }
            if (!failed) return null
            delay(2_000)
        }
        return null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val t0 = SystemClock.uptimeMillis()
        super.onCreate(savedInstanceState)
        if (page == null) takeRequest(intent)
        buildViews()
        // All'avvio dell'app (non tornando alla home) l'animazione col logo di ron1n, sopra la home che intanto si prepara.
        if (savedInstanceState == null && !request.waiting && javaClass == HomeActivity::class.java) it.ron1n.tvos.ui.LaunchIntro.show(this)
        // Prima i dati salvati: la home è completa anche senza rete (ADR 0015).
        state.weather = weather.cache.state.value?.data
        state.matches = football.pick(football.cache.state.value?.data.orEmpty(), MATCHES)
        loadContent()
        applySettings(settings.current)
        observe()
        startPage()
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { onBack() }
        }
        list.post { log.i(TAG, "home pronta in ${SystemClock.uptimeMillis() - t0} ms") }
    }

    private fun buildViews() {
        val root = FrameLayout(this).apply { clipChildren = false }
        wallpaper = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageDrawable(defaultWallpaper())
        }
        root.addView(wallpaper, FrameLayout.LayoutParams(MATCH, MATCH))
        // Velo scuro in basso per leggere bene righe e widget.
        veil = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x33000000, 0x8C000000.toInt(), 0xD9000000.toInt()))
        }
        root.addView(veil, FrameLayout.LayoutParams(MATCH, MATCH))
        root.setBackgroundColor(0xFF000000.toInt())

        // Area sicura di tvOS (1920×1080: 90 px ai lati, 60 px sopra e sotto): niente sulle cornici dei TV con overscan.
        val dm = resources.displayMetrics
        val safeX = (dm.widthPixels * 130 / 1920f).toInt()
        safeY = (dm.heightPixels * 72 / 1080f).toInt()
        val railLeft = 0
        // Le righe partono a destra della colonna di icone.
        state.inset = railLeft + dp(HomeChrome.RAIL_W) + dp(28)
        // Nella Home la prima riga («Continua a guardare») sta un po' più in basso: l'hero sopra ha più spazio.
        heroRowTop = (dm.heightPixels * (if (page == null) 0.56f else 0.50f)).toInt()

        // Sfondo dinamico (ADR 0032): l'immagine del titolo col focus, scurita a sinistra e in basso come Nuvio.
        heroImage = it.ron1n.tvos.ui.FadedImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        // Come in Nuvio: l'immagine sta in alto a destra e sfuma a sinistra e in basso.
        root.addView(heroImage, FrameLayout.LayoutParams((dm.widthPixels * 0.62f).toInt(), (dm.heightPixels * 0.82f).toInt(), Gravity.TOP or Gravity.END))
        trailer = it.ron1n.tvos.ui.TrailerView(this)
        // Liquid glass dinamico: mentre gira il trailer il vetro (barra, pulsanti, popup) segue il video; la pausa si adatta al costo della copia.
        val liveBmp = Bitmap.createBitmap(192, 108, Bitmap.Config.ARGB_8888)
        scope.launch {
            while (isActive) {
                if (settings.current.liveBlur && foreground && state.trailerPlaying && trailer.active) {
                    val t0 = android.os.SystemClock.uptimeMillis()
                    if (trailer.grab(liveBmp)) {
                        val blurred = withContext(Dispatchers.Default) { Blur.glass(liveBmp, saturation = 1.1f, gain = 0.75f, lift = 6f) }
                        Surfaces.setBackdrop(blurred)
                    }
                    delay(((android.os.SystemClock.uptimeMillis() - t0) * 3).coerceIn(200L, 1500L))
                } else delay(500)
            }
        }
        root.addView(trailer, FrameLayout.LayoutParams((dm.widthPixels * 0.62f).toInt(), (dm.heightPixels * 0.82f).toInt(), Gravity.TOP or Gravity.END))
        heroShade = View(this).apply {
            alpha = 0f
            background = android.graphics.drawable.LayerDrawable(arrayOf(
                GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x99000000.toInt(), 0x66000000, 0x1A000000, 0x00000000)),
                GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0x00000000, 0x66000000, 0xB3000000.toInt())),
            ))
        }
        root.addView(heroShade, FrameLayout.LayoutParams(MATCH, MATCH))
        heroLogo = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true; visibility = View.GONE }
        heroName = label(sizeSp = 40f, bold = true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        heroMeta = MetaRow(this)
        heroMeta2 = MetaRow(this)
        heroOverview = it.ron1n.tvos.ui.AutoScrollText(this, if (page == null) 4 else 3, 16f)
        heroExtra = label(sizeSp = 17f, bold = true).apply { visibility = View.GONE }
        heroLogoSkel = it.ron1n.tvos.ui.SkeletonView(this, 14f).apply { visibility = View.GONE }
        heroSkel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(skeletonLines(listOf(520), heightDp = 16, gapDp = 18))
            addView(skeletonLines(listOf(700, 700, 460), heightDp = 14, gapDp = 10))
        }
        heroMatch = it.ron1n.tvos.sport.MatchHeroView(this).apply { visibility = View.GONE }
        heroText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            alpha = 0f
            addView(heroMatch, LinearLayout.LayoutParams(WRAP, WRAP))
            addView(heroLogo, LinearLayout.LayoutParams(dp(400), dp(120)))
            addView(heroExtra, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
            addView(heroLogoSkel, LinearLayout.LayoutParams(dp(340), dp(70)).apply { bottomMargin = dp(8) })
            addView(heroName, LinearLayout.LayoutParams(dp(760), WRAP))
            addView(heroMeta, LinearLayout.LayoutParams(dp(900), WRAP).apply { topMargin = dp(14) })
            addView(heroMeta2, LinearLayout.LayoutParams(dp(900), WRAP).apply { topMargin = dp(6) })
            addView(heroOverview, LinearLayout.LayoutParams(dp(760), heroOverview.boxHeight()).apply { topMargin = dp(10) })
            addView(heroSkel, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(14) })
        }
        root.addView(heroText, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply {
            leftMargin = state.inset
            bottomMargin = dm.heightPixels - heroRowTop + dp(18)
        })

        adapter = HomeRowsAdapter(state, this)
        list = RecyclerView(this).apply {
            // Come in tvOS la riga col focus sale in cima; il banner resta attaccato al bordo alto.
            // Con lo sfondo dinamico la riga col focus sta a metà schermo, sotto logo e trama.
            // Nella Home la lista parte già a heroRowTop (padding in alto); nelle pagine il carosello sta in cima e le righe salgono a heroRowTop.
            layoutManager = AlignedLayoutManager(this@HomeActivity) { _ -> if (page == null) 0 else heroRowTop }
            adapter = this@HomeActivity.adapter
            clipChildren = false
            clipToPadding = false
            itemAnimator = null
            isVerticalScrollBarEnabled = false
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) { updateHeader(); fadeRowsAbove() }
            })
        }
        root.addView(list, FrameLayout.LayoutParams(MATCH, MATCH))

        chrome = HomeChrome(this, this, selected = when (page) { null -> 0; MediaType.MOVIE -> 2; else -> 3 }) { closeSidebar(); if (page == null) scrollToTop() else goHome() }
        // Il saluto sta più in alto (prima a 72 px dal bordo): l'hero sotto ha più spazio.
        chrome.header.setPadding(state.inset, safeY / 3, safeX, 0)
        // Film e Serie: niente saluto né widget.
        if (page != null) chrome.header.visibility = View.GONE
        root.addView(chrome.header)

        // Velo che scurisce le righe quando la barra è aperta.
        scrim = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xD9000000.toInt(), 0xA6000000.toInt(), 0x8C000000.toInt()))
            visibility = View.GONE
        }
        root.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(chrome.sidebar, FrameLayout.LayoutParams(dp(HomeChrome.RAIL_W), MATCH, Gravity.START))
        list.viewTreeObserver.addOnGlobalFocusChangeListener { _, now ->
            fadeRowsAbove()
            // Sui widget (es. il calcio da allargare) il trailer o l'anteprima si fermano: altrimenti li nascondevano proprio mentre si usano.
            if (now != null && now.isInside(chrome.widgetsBlock) && (trailer.active || trailerJob?.isActive == true)) stopTrailer()
        }

        hint = label(getString(R.string.move_hint), 16f).apply {
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(20f).toFloat(); setColor(0xCC000000.toInt()) }
            visibility = View.GONE
        }
        root.addView(hint, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(28)
        })
        val bar = it.ron1n.tvos.ui.UpdateBar(this, updates)
        bar.bind(scope)
        // Come Nuvio: la barra degli aggiornamenti si prende il suo spazio in alto e spinge giù il resto (non sta sopra i contenuti).
        val outer = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; setBackgroundColor(0xFF000000.toInt()) }
        outer.addView(bar, android.widget.LinearLayout.LayoutParams(MATCH, WRAP))
        outer.addView(root, android.widget.LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(outer)
    }

    private fun defaultWallpaper() = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF1B2440.toInt(), 0xFF0E1222.toInt(), 0xFF2A1638.toInt()),
    )

    private fun observe() {
        scope.launch { settings.state.collect { applySettings(it) } }
        scope.launch {
            appsRepo.apps.collect {
                state.dock = appsRepo.dock(it, settings.current.dock)
                adapter.refresh(RowType.APPS)
            }
        }
        scope.launch {
            weather.cache.state.collect {
                state.weather = it?.data
                chrome.bind(state)
            }
        }
        // Ogni riga ha i suoi dati: gli aggiornamenti si raccolgono in uno solo per fotogramma (all'avvio arrivano tutti insieme,
        // e 60 ricaricamenti di fila tenevano occupato il thread principale per secondi: Home vuota e tasti ignorati).
        recs.slots.forEach { s -> scope.launch { s.state.collect { requestRefresh() } } }
        scope.launch { upcoming.items.state.collect { requestRefresh() } }
        scope.launch { content.movies.state.collect { requestRefresh() } }
        scope.launch { content.series.state.collect { requestRefresh() } }
        scope.launch {
            football.cache.state.collect {
                state.matches = football.pick(it?.data.orEmpty(), MATCHES)
                loadFootballTable()
                requestRefresh()
                chrome.bind(state)
            }
        }
    }

    private var refreshQueued = false

    /**
     * Ricarica dati e righe una volta sola, al prossimo fotogramma, per quante richieste arrivino prima. Con un'altra schermata davanti
     * non serve: [onResume] rilegge tutto.
     */
    private fun requestRefresh() {
        if (refreshQueued || !foreground) return
        refreshQueued = true
        list.post { refreshQueued = false; loadContent(); showRows() }
    }

    /** La riga di classifica delle squadre preferite (per il widget calcio), dal campionato della loro prossima partita. */
    private fun loadFootballTable() {
        val teams = settings.current.footballTeams
        val codes = football.cache.state.value?.data.orEmpty().filter { FootballRepository.isFavorite(it, teams) && it.code.endsWith(".1") }.map { it.code }.distinct()
        if (codes.isEmpty()) return
        scope.launch {
            val rows = codes.flatMap { runCatching { football.standings(it) }.getOrDefault(emptyList()) }
            state.footballTable = rows.filter { r -> teams.any { r.team.contains(it, true) } }.associateBy { it.team.lowercase() }
            chrome.bind(state)
        }
    }

    private fun applySettings(s: Settings) {
        val old = shown
        state.footballStyle = s.footballStyle
        state.sportAutoExpand = s.sportAutoExpand
        state.weatherAutoExpand = s.weatherAutoExpand
        state.footballTeams = s.footballTeams
        if (old != null && old.footballStyle != s.footballStyle) chrome.bind(state)
        shown = s
        state.cardDelayMs = s.cardDelayMs
        state.trailerAuto = s.trailerAuto
        if (old?.surface != s.surface) Surfaces.use(s.surface)
        Surfaces.setSidebar(s.sidebarStyle)
        if (old?.userName != s.userName) { chrome.userName = s.userName; if (old != null) chrome.bind(state) }
        if (old != null && old.widgetsAlways != s.widgetsAlways) chrome.fadeHeader(headerShown, s.widgetsAlways)
        if (old?.dock != s.dock) {
            state.dock = appsRepo.dock(appsRepo.apps.value, s.dock)
            adapter.refresh(RowType.APPS)
        }
        // Carattere cambiato nelle impostazioni: la home si ridisegna da capo.
        if (old != null && old.font != s.font) { Fonts.use(this, s.font); recreate(); return }
        // Zoom cambiato: tutte le misure (dp) cambiano, la schermata si ridisegna.
        if (old != null && old.uiZoom != s.uiZoom) { AppLocale.zoom = s.uiZoom; recreate(); return }
        if (old != null && (old.carousels != s.carousels || old.pageRows != s.pageRows) && page != null) { recreate(); return }
        if (old?.focusStyle != s.focusStyle) {
            state.focusStyle = s.focusStyle
            if (old != null) adapter.notifyItemRangeChanged(0, adapter.itemCount)
        }
        if (old == null || old.rows != s.rows) {
            state.layout = HomeLayouts.DEFAULT
            // Con la barra nera e lo sfondo sfumato il fondo è nero puro: lo sfondo del tema non deve fare da «stacco» dietro la sfumatura.
            wallpaper.visibility = View.GONE
            veil.visibility = View.GONE
            // Il banner parte dal bordo alto.
            list.setPadding(0, if (page == null) heroRowTop else 0, 0, dp(80))
            showRows()
            list.post { updateHeader() }
        }
        if (old != null && old.weatherPlace != s.weatherPlace) scope.launch { weather.refresh(force = true) }
        if (old != null && old.leagues != s.leagues) scope.launch { runCatching { football.refresh(force = true) } }
        if (old != null && old.footballTeams != s.footballTeams) {
            state.matches = football.pick(football.cache.state.value?.data.orEmpty(), MATCHES)
            chrome.bind(state)
        }
    }

    /** Copia i titoli salvati nello stato della home (le righe si nascondono se sono vuoti). */
    private var nuvioFirstDone = false

    private fun loadContent() {
        if (page != null) { loadPageContent(); return }
        state.movies = content.movies.state.value?.data.orEmpty()
        state.series = content.series.state.value?.data.orEmpty()
        state.library = favorites.all()
        state.channelsFav = iptv.favorites()
        updateSchedule()
        refreshShowGuide()
        state.continueItems = continueList()
        state.recs = List(RecommendationsRepository.SLOTS) { recs.titles(it) }
        state.recTitles = recs.allTitles()
        state.banner = bannerTitles().map { t ->
            val d = content.cachedDetail(t.type, t.id)
            BannerPick(t.name, t.overview, t.backdrop, t, logo = d?.logo.orEmpty(),
                meta = if (d != null) detailParts(t.type, d) else listOf(getString(if (t.type == MediaType.MOVIE) R.string.kind_movie else R.string.kind_series), t.year),
                imdb = d?.let { cinemeta.cached(it.imdbId) }.orEmpty(), tmdb = t.rating, certification = d?.certification.orEmpty())
        }
        if (::adapter.isInitialized) { adapter.refresh(RowType.BANNER) }
    }

    /** Rimette ogni evento nella riga giusta per quest'ora («In arrivo», «Nuovi episodi»); `true` se qualcosa è cambiato. */
    private fun updateSchedule(): Boolean {
        val now = System.currentTimeMillis()
        val matches = it.ron1n.tvos.sport.MatchUi.favoriteMatches(football.cache.state.value?.data.orEmpty(), settings.current.footballTeams, 14, now)
        val next = HomeSchedule.of(upcoming.items.state.value?.data.orEmpty(), matches, showGuide, now, upcoming::isSeen)
        if (next == state.schedule) return false
        state.schedule = next
        return true
    }

    /** I programmi della guida, di ieri e di oggi, con il nome di una serie che ha un episodio in quei giorni (per id della serie). */
    private var showGuide: Map<Int, List<Pair<String, it.ron1n.tvos.iptv.EpgEntry>>> = emptyMap()
    private var showGuideAt = 0L
    private var showGuideFor: List<Title> = emptyList()
    private var showGuideJob: kotlinx.coroutines.Job? = null

    /** Al più ogni 5 minuti (o se cambiano gli episodi del giorno), fuori dal thread principale: il database può essere occupato dal download. */
    private fun refreshShowGuide() {
        if (showGuideJob?.isActive == true) return
        val now = System.currentTimeMillis()
        val yesterday = HomeSchedule.day(now, -1); val today = HomeSchedule.day(now)
        val shows = if (!iptv.configured()) emptyList() else upcoming.items.state.value?.data.orEmpty().filter { it.season >= 0 && it.date in yesterday..today }.map { it.title }.distinctBy { it.id }
        val at = android.os.SystemClock.uptimeMillis()
        if (shows == showGuideFor && (shows.isEmpty() || at - showGuideAt < 5 * 60_000L)) return
        showGuideFor = shows; showGuideAt = at
        showGuideJob = scope.launch {
            val found = withContext(Dispatchers.IO) {
                shows.associate { t ->
                    t.id to runCatching { iptv.epg.search(now - 24 * 3_600_000L, now + 24 * 3_600_000L, listOf(t.name)) }.getOrDefault(emptyList()).filter { (_, p) -> HomeSchedule.isShow(p.title, t.name) }
                }
            }
            if (found == showGuide) return@launch
            showGuide = found
            if (updateSchedule()) showRows()
        }
    }

    /** I titoli del carosello in alto, secondo la scelta in Impostazioni → Aspetto (tendenza, solo film, solo serie, libreria, consigli). */
    private fun bannerTitles(): List<Title> {
        if (page != null) return pageBanner
        val pool = when (settings.current.heroSource) {
            "movies" -> state.movies
            "series" -> state.series
            "library" -> state.library
            "recs" -> state.recs.flatten()
            else -> return content.banner()
        }
        return pool.filter { it.backdrop.isNotEmpty() }.distinctBy { it.type to it.id }.take(BANNER_MAX).ifEmpty { content.banner() }
    }

    /** In sospeso (oltre 2 minuti, sotto il 90%) e, per le serie finite, il prossimo episodio (ADR 0024). */
    private fun continueList(): List<WatchEntry> {
        // Quelli tolti a mano restano fuori finché non si guardano di nuovo (le voci importate da Nuvio hanno il loro vecchio orario).
        val all = positions.all().filterNot { positions.isDismissed(it) }
        val pending = all.filter { PlaybackPositions.resumable(it) }
        val nexts = all.filter { it.fraction >= 0.9f && it.isEpisode }.distinctBy { it.show }.mapNotNull { nextCache[it.key] }
        return (pending + nexts).sortedByDescending { it.savedAt }.distinctBy { it.show.ifEmpty { it.key } }.take(12)
    }

    /** Cerca in background il prossimo episodio delle serie finite; al ritorno la riga si aggiorna. */
    private suspend fun resolveNexts() {
        val todo = positions.all().filter { it.fraction >= 0.9f && it.isEpisode && it.key !in nextCache && it.tmdbId > 0 }.take(4)
        if (todo.isEmpty()) return
        todo.forEach { e ->
            val seasons = runCatching { content.detail(MediaType.SERIES, e.tmdbId).seasons }.getOrDefault(emptyList())
            val n = content.nextEpisode(e.tmdbId, e.season, e.episode, seasons)
            nextCache[e.key] = n?.let { (s, ep) ->
                val imdb = e.key.substringBefore(':')
                e.copy(key = "$imdb:$s:$ep", title = "${e.show} · S${s}E$ep", season = s, episode = ep, positionMs = 0, durationMs = 0, url = "")
            }
        }
        requestRefresh()
    }

    /** I loghi dei titoli del carosello: un dettaglio per titolo, poi il carosello si ridisegna. */
    private suspend fun prefetchBannerLogos() {
        val missing = bannerTitles().filter { t -> content.cachedDetail(t.type, t.id).let { it == null || (it.imdbId.isNotEmpty() && cinemeta.cached(it.imdbId) == null) } }
        if (missing.isEmpty()) return
        missing.forEach { t -> runCatching { content.detail(t.type, t.id) }.getOrNull()?.let { d -> cinemeta.imdbRating(t.type, d.imdbId) } }
        loadContent()
    }

    // ------------------------------------------------------------------ pagine Film e Serie

    private var pageSections: List<it.ron1n.tvos.content.CatalogRef> = emptyList()
    /** I titoli per chiave del catalogo: la posizione cambia quando un addon aggiunge o toglie righe. */
    private val pageLists = HashMap<String, List<Title>>()
    private val pageAsked = HashSet<String>()
    private val pageGate = kotlinx.coroutines.sync.Semaphore(3)
    private var pageBanner: List<Title> = emptyList()

    private fun bannerPick(t: Title): BannerPick {
        val d = content.cachedDetail(t.type, t.id)
        return BannerPick(t.name, d?.title?.overview.orEmpty().ifEmpty { t.overview }, t.backdrop, t, logo = d?.logo.orEmpty(),
            meta = if (d != null) detailParts(t.type, d) else listOf(getString(if (t.type == MediaType.MOVIE) R.string.kind_movie else R.string.kind_series), t.year),
            imdb = d?.let { cinemeta.cached(it.imdbId) }.orEmpty(), tmdb = t.rating, certification = d?.certification.orEmpty())
    }

    private fun loadPageContent() {
        state.recs = List(RecommendationsRepository.SLOTS) { i -> pageSections.getOrNull(i)?.let { pageLists[it.key] }.orEmpty() }
        state.recTitles = List(RecommendationsRepository.SLOTS) { pageSections.getOrNull(it)?.title.orEmpty() }
        state.continueItems = continueList()
        state.banner = pageBanner.map(::bannerPick)
        if (::adapter.isInitialized) adapter.refresh(RowType.BANNER)
    }

    /**
     * Film e Serie: prima i cataloghi già noti, poi quelli dei manifest appena riscaricati (una categoria accesa da poco su
     * ron1n Metadata compare subito), e il carosello scelto nelle impostazioni.
     */
    private fun startPage() {
        val type = page ?: return
        scope.launch {
            showSections(type)
            val known = pageSections.isNotEmpty()
            if (known) launch { startCarousel(type) }
            runCatching { addonsRepo.refresh(maxAgeMs = PAGE_MANIFEST_MS) }.onFailure { log.w(TAG, "addon: ${it.message}") }
            showSections(type)
            if (pageSections.isEmpty()) Toast.makeText(this@HomeActivity, R.string.catalogs_none_type, Toast.LENGTH_LONG).show()
            if (!known) startCarousel(type)
        }
    }

    private suspend fun startCarousel(type: MediaType) {
        val manifests = addonsRepo.installed().associateBy { it.baseUrl }
        pageBanner = runCatching { carouselTitles(type, manifests) }.onFailure { log.w(TAG, "carosello: ${it.message}") }.getOrDefault(emptyList())
        loadContent(); showRows()
        prefetchBannerLogos()
    }

    /** Le righe della pagina secondo i manifest di adesso; si chiedono solo i cataloghi non ancora chiesti (tre alla volta, ognuno compare appena arriva). */
    private fun showSections(type: MediaType) {
        pageSections = it.ron1n.tvos.content.typeCatalogs(addonsRepo, catalogRows, type, settings.current.pageRows[type.name]).take(RecommendationsRepository.SLOTS)
        val manifests = addonsRepo.installed().associateBy { it.baseUrl }
        pageSections.forEach { ref ->
            val m = manifests[ref.addonBase] ?: return@forEach
            // Col parametro obbligatorio (es. l'anno di Cinemeta): se cambia, la riga si rilegge.
            val extra = m.catalogs.firstOrNull { it.type == ref.type && it.id == ref.id }?.defaultExtra.orEmpty()
            if (pageAsked.add("${ref.key}|$extra")) scope.launch { loadSection(m, ref) }
        }
        requestRefresh()
    }

    /** Un catalogo che non risponde si richiede una volta: prima la riga mancava finché non si riapriva la pagina. */
    private suspend fun loadSection(m: it.ron1n.tvos.core.content.AddonManifest, ref: it.ron1n.tvos.content.CatalogRef) {
        for (attempt in 0..1) {
            pageGate.acquire()
            val got = try { runCatching { addonClient.catalog(m, ref.type, ref.id).asTitles() } } finally { pageGate.release() }
            got.onSuccess { pageLists[ref.key] = it.take(PAGE_ITEMS); requestRefresh(); return }
            // Mai la chiave del catalogo nel log: contiene l'indirizzo dell'addon, col suo segreto.
            got.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; log.w(TAG, "catalogo ${ref.label}: ${it.message}") }
            if (attempt == 0) delay(PAGE_RETRY_MS)
        }
        // L'addon non risponde (es. mini PC spento): vale la copia della riga che c'è già in Home.
        recs.saved(ref.key)?.let { pageLists[ref.key] = it.take(PAGE_ITEMS); requestRefresh() }
    }

    /**
     * I titoli del carosello di Film o Serie (Impostazioni → Film e Serie): quelli di tendenza o un'altra riga di ron1n Metadata,
     * che li dà già completi. Senza ron1n Metadata gli elementi degli altri addon hanno solo l'id IMDb e si abbinano a TMDB.
     */
    private suspend fun carouselTitles(type: MediaType, manifests: Map<String, it.ron1n.tvos.core.content.AddonManifest>): List<Title> {
        val key = settings.current.carousels[type.name].orEmpty()
        val ref = pageSections.firstOrNull { it.key == key } ?: catalogRows.available().firstOrNull { it.key == key }
        val m = ref?.let { manifests[it.addonBase] }
        val fromMetadata = m != null && m.baseUrl == addonsRepo.metadataBase()
        if (ref != null && fromMetadata) {
            content.metadata.row(type, ref.id)?.filter { it.backdrop.isNotEmpty() }?.take(BANNER_MAX)?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        if (ref == null || m == null || fromMetadata) {
            runCatching { content.refresh() }
            return (if (type == MediaType.MOVIE) content.movies else content.series).state.value?.data.orEmpty().filter { it.backdrop.isNotEmpty() }.take(BANNER_MAX)
        }
        val items = addonClient.catalog(m, ref.type, ref.id).asTitles().take(BANNER_MAX + 4)
        return kotlinx.coroutines.coroutineScope {
            items.map { t -> async { runCatching { content.metadata.findByImdb(t.imdbId, t.type) }.getOrNull()?.let { f -> f.copy(imdbId = t.imdbId, backdrop = f.backdrop.ifEmpty { t.backdrop }) } } }
                .mapNotNull { it.await() }
        }.filter { it.backdrop.isNotEmpty() }.distinctBy { it.id }.take(BANNER_MAX)
    }

    /** Dalle pagine la barra porta alle altre destinazioni ripartendo dalla Home (la pila resta Home → pagina). */
    private fun navigate(target: Intent) {
        if (page != null) {
            closeSidebar(restoreFocus = false)
            startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        startActivity(target)
    }

    private fun goHome() {
        closeSidebar(restoreFocus = false)
        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    // ------------------------------------------------------------------ sfondo dinamico (hero)

    override fun onBannerImage(bitmap: Bitmap) {
        bannerJob?.cancel()
        bannerJob = scope.launch {
            val blurred = withContext(Dispatchers.Default) { Blur.glass(bitmap, saturation = 1.1f, gain = 0.75f, lift = 6f) }
            bannerBlur = blurred
            if (!heroOn && foreground) Surfaces.setBackdrop(blurred)
        }
    }

    override fun onHero(info: HeroInfo?) {
        if (info == null) {
            stopTrailer()
            if (!heroOn) return
            heroOn = false
            heroKey = null
            heroJob?.cancel()
            listOf(heroImage, heroShade, heroText).forEach { it.animate().alpha(0f).setDuration(220).start() }
            (bannerBlur ?: wallpaperBlur)?.let { Surfaces.setBackdrop(it) }
            return
        }
        val key = info.title?.let { "${it.type}:${it.id}:${it.imdbId}:${it.name}:${info.episode}" } ?: info.name
        if (heroOn && key == heroKey) return
        heroKey = key
        stopTrailer()
        if (!heroOn) {
            heroOn = true
            listOf(heroShade, heroText).forEach { it.animate().alpha(1f).setDuration(220).start() }
        }
        // Un titolo mostra solo i segnaposto finché il dettaglio non è pronto (anche se è in cache): niente nome o durata che compaiono e poi cambiano.
        val t = info.title
        setHeroLoading(t != null)
        showHero(info)
        heroJob?.cancel()
        if (t == null) return
        heroJob = scope.launch {
            try { loadHeroDetail(t, info, key) } finally { if (heroKey == key) setHeroLoading(false) }
        }
    }

    private val titlePrefs by lazy { it.ron1n.tvos.content.DefaultSources(this) }
    private fun typeOf(e: WatchEntry) = if (e.type == "SERIES") MediaType.SERIES else MediaType.MOVIE

    /** Dopo [Settings.trailerDelaySec] secondi col focus fermo sullo stesso titolo parte il trailer nello sfondo. */
    private fun scheduleTrailer(key: String, youtubeId: String, resume: it.ron1n.tvos.player.WatchEntry? = null) {
        trailerJob?.cancel()
        val s = settings.current
        // L'anteprima dell'episodio ha il suo interruttore (Impostazioni → Trailer e salvaschermo), indipendente dai trailer.
        // Si può spegnere anche per un titolo solo, dal menu di «Continua a guardare».
        val preview = resume != null && s.heroEpisodePreview && !titlePrefs.previewOff(typeOf(resume), resume.tmdbId)
        val withTrailer = s.trailerAuto && youtubeId.isNotEmpty()
        if (!preview && !withTrailer) return
        trailerJob = scope.launch {
            delay(s.trailerDelaySec * 1000L)
            if (heroKey != key || !heroOn || !foreground || sidebarOpen) return@launch
            // «Continua a guardare»: al posto del trailer riprende lo streaming qualche secondo prima; se non parte, il trailer.
            if (preview && resume != null) trailer.playStream(http, resume.url, resume.headers, resume.positionMs - 8_000, s.trailerSound,
                onFail = { trailerOnScreen(false); if (withTrailer && heroKey == key && heroOn) playTrailer(youtubeId) },
                onPlaying = { trailerOnScreen(true); armAutoPlay(resume, key) })
            else playTrailer(youtubeId)
        }
    }

    /** L'episodio di «Continua a guardare» che gira nell'hero: dopo [AUTO_PLAY_MS] senza tasti si apre a tutto schermo nel player. */
    private var autoPlay: Runnable? = null

    private fun armAutoPlay(e: WatchEntry, key: String) {
        autoPlay?.let(list::removeCallbacks)
        if (!settings.current.heroAutoPlayer) return
        autoPlay = Runnable {
            autoPlay = null
            // Solo se il focus è ancora sulle righe (non, ad esempio, sulla barra degli aggiornamenti comparsa nel frattempo).
            if (heroKey == key && heroOn && foreground && !sidebarOpen && trailer.active && list.hasFocus()) { log.i(TAG, "anteprima → player: ${e.title}"); openContinue(e); overridePendingTransition(0, 0) }
        }.also { list.postDelayed(it, AUTO_PLAY_MS) }
    }

    private fun stopTrailer() {
        autoPlay?.let(list::removeCallbacks); autoPlay = null
        trailerJob?.cancel()
        trailer.stop()
        trailerOnScreen(false)
    }

    /** Il trailer parte: sparisce l'immagine del carosello e i widget; quando finisce tornano. */
    private fun trailerOnScreen(on: Boolean) {
        val was = state.trailerPlaying
        chrome.hideWidgets(on)
        adapter.banner?.bannerImage?.animate()?.alpha(if (on) 0f else 1f)?.setDuration(400)?.start()
        state.trailerPlaying = on
        // Con il trailer l'immagine di sfondo sparisce del tutto (resta solo il video).
        if (!heroOn) return
        // Il video sfuma sopra l'immagine già accesa: accendendola insieme, a metà si vedeva il nero.
        if (was && !on) { heroImage.animate().cancel(); heroImage.alpha = 1f }
        else heroImage.animate().alpha(if (on) 0f else 1f).setDuration(400).start()
    }

    private fun playTrailer(id: String) {
        val s = settings.current
        trailer.play(id, s.trailerSound, onFail = { trailerOnScreen(false) }, onPlaying = { trailerOnScreen(true) }, onEnded = { trailerOnScreen(false) })
    }

    private var bannerTitle: Title? = null

    /** Anche sul carosello, fermi sul titolo qualche secondo, parte il trailer. */
    override fun onBannerPick(title: Title?) {
        bannerTitle = title
        if (heroOn) return
        stopTrailer()
        if (title == null) return
        trailerJob = scope.launch {
            val s = settings.current
            if (!s.trailerAuto) return@launch
            delay(s.trailerDelaySec * 1000L)
            if (heroOn || !foreground || bannerTitle !== title || sidebarOpen) return@launch
            val d = runCatching { content.detail(title.type, title.id) }.getOrNull() ?: return@launch
            log.i(TAG, "trailer carosello: ${title.name} -> '${d.trailer}'")
            if (d.trailer.isNotEmpty() && !heroOn && foreground && bannerTitle === title) playTrailer(d.trailer)
        }
    }

    private fun setHeroLoading(on: Boolean) {
        if (heroLoading == on) return
        heroLoading = on
        heroSkel.visibility = if (on) View.VISIBLE else View.GONE
        heroLogoSkel.visibility = if (on) View.VISIBLE else View.GONE
        if (!on) {
            lastHero?.let(::showHero)
            listOf<View>(heroName, heroExtra, heroMeta, heroMeta2, heroOverview).forEach { it.alpha = 0f; it.animate().alpha(1f).setDuration(260).start() }
        } else listOf<View>(heroName, heroLogo, heroExtra, heroMeta, heroMeta2, heroOverview).forEach { it.visibility = View.GONE }
    }

    private suspend fun loadHeroDetail(t: Title, info: HeroInfo, key: String) {
        val cached = if (t.id > 0) content.cachedDetail(t.type, t.id) else null
        val d = cached ?: run {
            delay(250)
            // I titoli dei consigli degli addon hanno solo l'id IMDb: prima si abbinano a TMDB. Si ricorda solo una risposta vera (anche «non c'è»):
            // una richiesta annullata (ci si è spostati, o la rete era occupata dal trailer) o fallita prima si salvava come «non c'è», e quel titolo
            // restava per sempre senza logo, dati e trama nell'hero.
            val id = t.id.takeIf { it > 0 } ?: tmdbIds[t.imdbId] ?: if (t.imdbId.isEmpty()) 0 else {
                val r = try { content.metadata.findByImdb(t.imdbId, t.type)?.id ?: 0 }
                    catch (c: kotlinx.coroutines.CancellationException) { throw c }
                    catch (e: Exception) { log.w(TAG, "hero: abbinamento ${t.imdbId}: ${e.message}"); -1 }
                if (r >= 0) tmdbIds[t.imdbId] = r
                r
            }
            if (id <= 0) null else try { content.detail(t.type, id) }
                catch (c: kotlinx.coroutines.CancellationException) { throw c }
                catch (e: Exception) { log.w(TAG, "hero: dettaglio ${t.name}: ${e.message}"); null }
        }
        if (heroKey != key) return
        if (d == null) { showHero(info.copy(backdrop = info.backdrop.ifEmpty { t.backdrop }, overview = info.overview.ifEmpty { t.overview })); return }
        // «Continua a guardare» di una serie: al posto della trama della serie quella dell'episodio, preceduta dal suo nome (se TMDB ce l'ha).
        val ep = info.episode?.let { (s, n) -> runCatching { content.episodes(d.title.id.takeIf { it > 0 } ?: t.id, s) }.getOrNull()?.firstOrNull { it.number == n } }
        if (heroKey != key) return
        val overview: CharSequence = if (ep != null && ep.overview.isNotEmpty()) android.text.SpannableStringBuilder().apply {
            append(ep.name.ifEmpty { getString(R.string.detail_episode_n, ep.number) }, android.text.style.StyleSpan(android.graphics.Typeface.BOLD), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append("\n"); append(ep.overview)
        } else info.overview.ifEmpty { d.title.overview }
        val full = info.copy(
            logo = d.logo,
            parts = detailParts(t.type, d),
            tmdb = d.title.rating, certification = d.certification,
            imdb = cinemeta.cached(d.imdbId).orEmpty(),
            overview = overview.toString(), richOverview = overview,
            // Lo sfondo è sempre quello del titolo (anche per un episodio di «Continua a guardare»).
            backdrop = info.backdrop.ifEmpty { d.title.backdrop.ifEmpty { t.backdrop } },
        )
        showHero(full)
        scheduleTrailer(key, d.trailer, info.resume)
        // Il voto IMDb arriva da Cinemeta, a parte (i segnaposto restano al più un attimo in più).
        if (full.imdb.isEmpty() && d.imdbId.isNotEmpty()) {
            val r = kotlinx.coroutines.withTimeoutOrNull(1500) { cinemeta.imdbRating(t.type, d.imdbId) }.orEmpty()
            if (heroKey == key && r.isNotEmpty()) showHero(full.copy(imdb = r))
        }
    }

    /** Le parti della riga dei dati come Nuvio: tipo, generi, durata, data di uscita. */
    private fun detailParts(type: MediaType, d: it.ron1n.tvos.core.content.TitleDetail) = listOf(
        getString(if (type == MediaType.MOVIE) R.string.kind_movie else R.string.kind_series),
        d.genres.take(2).joinToString(", "),
        prettyRuntime(d.runtimeMin),
        prettyDate(d.releaseDate).ifEmpty { d.title.year },
    )

    private var lastHero: HeroInfo? = null
    /** L'immagine dell'hero adesso a schermo, da passare al dettaglio (vedi [openTitle]). */
    private var heroBitmap: Bitmap? = null

    private fun showHero(info: HeroInfo) {
        lastHero = info
        heroName.text = info.name
        heroExtra.text = info.extra
        // Prima riga: tipo, generi, durata. Seconda: data di uscita, divieto, IMDb, TMDB. Terza: la trama (scorre da sola).
        val parts = info.parts.ifEmpty { listOf(info.meta) }
        if (parts.size >= 4) { heroMeta.set(parts.take(3)); heroMeta2.set(listOf(parts[3]), info.imdb, info.tmdb, info.certification) }
        else { heroMeta.set(parts, info.imdb, info.tmdb, info.certification); heroMeta2.set(emptyList()) }
        heroOverview.setText(info.richOverview ?: info.overview)
        if (heroLoading) {
            listOf<View>(heroName, heroLogo, heroExtra, heroMeta, heroMeta2, heroOverview).forEach { it.visibility = View.GONE }
        } else {
            heroExtra.visibility = if (info.extra.isEmpty()) View.GONE else View.VISIBLE
            heroMeta.visibility = View.VISIBLE; heroMeta2.visibility = View.VISIBLE
            heroOverview.visibility = if (info.overview.isEmpty()) View.GONE else View.VISIBLE
            showHeroLogo(info)
        }
        // Una partita: il pannello coi loghi al posto di logo, nome e dati; forma, classifica e notizie arrivano dopo.
        val m = info.match
        heroMatch.visibility = if (m != null) View.VISIBLE else View.GONE
        if (m != null) {
            listOf<View>(heroName, heroLogo, heroExtra, heroMeta, heroMeta2, heroOverview, heroLogoSkel).forEach { it.visibility = View.GONE }
            if (heroMatch.matchId != m.id) {
                heroMatch.bind(m, info.extra, info.parts.joinToString("  ·  "))
                val key = heroKey
                scope.launch { football.summary(m)?.let { s -> if (heroKey == key && heroMatch.matchId == m.id) heroMatch.setSummary(s) } }
            }
        }
        info.backdropDrawable?.let { d ->
            heroBitmap = null
            heroImage.tag = d; heroImage.setImageDrawable(d)
            if (!state.trailerPlaying) heroImage.animate().alpha(1f).setDuration(220).start()
            return
        }
        if (info.backdrop.isEmpty()) {
            // In caricamento resta l'immagine di prima finché non arriva quella giusta.
            if (!heroLoading) { heroImage.animate().alpha(0f).setDuration(220).start(); heroImage.tag = null; heroBitmap = null; wallpaperBlur?.let { Surfaces.setBackdrop(it) } }
            return
        }
        if (heroImage.tag == info.backdrop) return
        heroImage.tag = info.backdrop
        heroBitmap = null
        heroImage.load(info.backdrop) {
            crossfade(300)
            allowHardware(false)
            listener(onSuccess = { _, r ->
                if (!state.trailerPlaying) heroImage.animate().alpha(1f).setDuration(220).start()
                // Il vetro della colonna e dei widget prende i colori dello sfondo nuovo.
                val bmp = (r.image as? coil3.BitmapImage)?.bitmap ?: return@listener
                heroBitmap = bmp
                scope.launch {
                    val blurred = withContext(Dispatchers.Default) { Blur.glass(bmp, saturation = 0.9f, gain = 0.6f, lift = 4f) }
                    heroBlur = blurred
                    if (heroOn && foreground) Surfaces.setBackdrop(blurred)
                }
            })
        }
    }

    /** Il logo compare solo quando l'immagine è arrivata (fino ad allora il segnaposto); se non si carica, al suo posto il nome. */
    private fun showHeroLogo(info: HeroInfo) {
        val url = info.logo
        if (url.isEmpty()) { heroLogoUrl = ""; heroLogo.visibility = View.GONE; heroLogoSkel.visibility = View.GONE; heroName.visibility = View.VISIBLE; return }
        heroName.visibility = View.GONE
        if (url == heroLogoUrl && heroLogo.drawable != null) { heroLogo.visibility = View.VISIBLE; heroLogoSkel.visibility = View.GONE; return }
        heroLogoUrl = url
        heroLogo.visibility = View.INVISIBLE
        heroLogoSkel.visibility = View.VISIBLE
        heroLogo.load(url) {
            crossfade(false)
            listener(
                onSuccess = { _, _ -> if (heroLogoUrl == url && !heroLoading) { heroLogoSkel.visibility = View.GONE; heroLogo.visibility = View.VISIBLE; heroLogo.alpha = 0f; heroLogo.animate().alpha(1f).setDuration(200).start() } },
                onError = { _, _ -> if (heroLogoUrl == url) { log.w(TAG, "logo non caricato: $url"); heroLogoUrl = ""; heroLogoSkel.visibility = View.GONE; heroLogo.visibility = View.GONE; if (!heroLoading) heroName.visibility = View.VISIBLE } },
            )
        }
    }

    /** Con lo sfondo dinamico le righe sopra quella col focus spariscono: logo e trama restano leggibili. */
    private fun fadeRowsAbove() {
        val focused = currentFocus?.let { list.findContainingViewHolder(it)?.bindingAdapterPosition } ?: return
        val hide = focused > 0
        for (i in 0 until list.childCount) {
            val child = list.getChildAt(i)
            val pos = list.getChildAdapterPosition(child)
            val target = if (hide && pos in 0 until focused) 0f else 1f
            // Anche se una riga è stata ridisegnata (opacità rimessa a 1) si riallinea all'obiettivo.
            if (rowAlpha[child] != target || (child.alpha != target && child.animation == null && !child.hasTransientState())) {
                rowAlpha[child] = target
                child.animate().alpha(target).setDuration(180).start()
            }
        }
    }

    /**
     * «Continua a guardare»: se c'è la fonte usata l'ultima volta si riparte subito da lì (prima si rifaceva ogni volta la ricerca, lenta);
     * se non va più (indirizzo scaduto) o non si può riusare (torrent, episodio dopo) la si cerca di nuovo: nella predefinita o, se non c'è, dal
     * fornitore dell'ultima fonte riprodotta. La selezione si apre solo se non si trova niente. Riprende dal punto salvato.
     */
    override fun openContinue(e: WatchEntry) = openContinue(e, chooseSource = false)

    /** [chooseSource]: «Continua con un'altra fonte», si apre sempre la selezione, senza la fonte salvata né la predefinita. */
    private fun openContinue(e: WatchEntry, chooseSource: Boolean) {
        val (rect, url) = currentLogo()
        val saved = e.url.takeIf { !chooseSource && reusable(it) }
        // L'anteprima di questo episodio gira nell'hero: il player riparte dallo stesso punto e dal suo ultimo fotogramma, dritto a tutto schermo.
        val from = saved?.let { trailer.streamPosition(it) }
        if (from != null) PreviewHandoff.put(trailer.frame())
        startActivity(Intent(this, SourcesActivity::class.java)
            .apply {
                if (from != null) putExtra(SourcesActivity.EXTRA_PRE_START, from)
                if (saved != null) putExtra(SourcesActivity.EXTRA_PRE_URL, saved).putExtra(SourcesActivity.EXTRA_PRE_ADDON, e.addon)
                    .putExtra(SourcesActivity.EXTRA_PRE_HEADERS, HashMap(e.headers)).putExtra(SourcesActivity.EXTRA_PRE_SAVED, true)
            }
            .apply { if (rect != null) { putExtra(SourcesActivity.EXTRA_LOGO_RECT, rect); putExtra(SourcesActivity.EXTRA_LOGO_URL, url); putExtra(SourcesActivity.EXTRA_LOGO, url) } }
            .putExtra(SourcesActivity.EXTRA_TYPE, e.type).putExtra(SourcesActivity.EXTRA_TITLE, e.title)
            .putExtra(SourcesActivity.EXTRA_VIDEO_ID, e.key).putExtra(SourcesActivity.EXTRA_TMDB_ID, e.tmdbId)
            .putExtra(SourcesActivity.EXTRA_SEASON, e.season).putExtra(SourcesActivity.EXTRA_EPISODE, e.episode)
            .putExtra(SourcesActivity.EXTRA_SHOW, e.show).putExtra(SourcesActivity.EXTRA_BACKDROP, e.backdrop)
            .putExtra(SourcesActivity.EXTRA_MANUAL, chooseSource)
            .putExtra(SourcesActivity.EXTRA_LAST, if (chooseSource) null else positions.lastSource(e)?.toText()))
        if (from != null) overridePendingTransition(0, 0)
    }

    /** Una fonte salvata si può riusare se è un indirizzo vero: non il server locale dei torrent, che a player chiuso non c'è più. */
    private fun reusable(u: String): Boolean {
        if (u.startsWith("data:")) return true
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false
        val host = android.net.Uri.parse(u).host.orEmpty()
        return host != "127.0.0.1" && host != "localhost"
    }

    private fun showRows() {
        val changed = adapter.submit(if (page != null) listOf(RowType.BANNER) + HomeLayouts.RECS.take(pageSections.size)
            else HomeLayouts.visibleRows(state.layout, settings.current.rows[state.layout.id]))
        // I dati dentro le righe si aggiornano comunque (le righe che restano non vengono ricostruite).
        adapter.refreshData()
        rowAlpha.clear()
        list.post { fadeRowsAbove() }
    }

    private var stopInputs: (() -> Unit)? = null

    /** I dispositivi HDMI collegati nel widget: letti in un altro thread (il registro CEC passa da dumpsys). */
    private var inputsJob: kotlinx.coroutines.Job? = null

    /** Gli avvisi della TV arrivano a raffica (anche per ingressi che non c'entrano): si aspetta un attimo e si legge una volta sola. */
    private fun refreshInputs() {
        if (page != null) return
        inputsJob?.cancel()
        inputsJob = scope.launch {
            delay(400)
            val list = withContext(Dispatchers.IO) { runCatching { it.ron1n.tvos.inputs.HdmiInputs.connected(this@HomeActivity) }.getOrDefault(emptyList()) }
            chrome.bindInputs(list, { d -> it.ron1n.tvos.inputs.SourcePlayerActivity.open(this@HomeActivity, d) }, ::configureInput)
        }
    }

    /** Tenendo premuto un dispositivo HDMI: che tipo è (cambia l'immagine), il nome, o di nuovo automatico. */
    private fun configureInput(d: it.ron1n.tvos.inputs.HdmiInputs.Device) {
        val H = it.ron1n.tvos.inputs.HdmiInputs
        val cur = H.overrideKind(this, d.inputId)
        glassMenu(d.name, d.portLabel, listOf(
            MenuItem(getString(R.string.input_type), R.drawable.ic_gamepad) {
                glassMenu(getString(R.string.input_type), d.name, it.ron1n.tvos.inputs.HdmiInputs.Kind.entries.map { k: it.ron1n.tvos.inputs.HdmiInputs.Kind ->
                    MenuItem(k.title, if (k == (cur ?: d.kind)) R.drawable.ic_check else k.icon) { H.setOverride(this, d.inputId, k, getSharedPreferences("hdmi", MODE_PRIVATE).getString("name:${d.inputId}", null)); chrome.resetInputs(); refreshInputs() }
                })
            },
            MenuItem(getString(R.string.input_rename), R.drawable.ic_list) {
                val input = android.widget.EditText(this).apply { setText(d.name); setSingleLine(); setSelection(text.length) }
                it.ron1n.tvos.ui.GlassDialog.Builder(this).setTitle(R.string.input_rename).setView(input)
                    .setPositiveButton(android.R.string.ok) { _, _ -> H.setOverride(this, d.inputId, cur, input.text.toString().trim().ifEmpty { null }); chrome.resetInputs(); refreshInputs() }
                    .setNegativeButton(android.R.string.cancel, null).show()
            },
            MenuItem(getString(R.string.input_auto), R.drawable.ic_swap) { H.setOverride(this, d.inputId, null, null); chrome.resetInputs(); refreshInputs() },
        ))
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        updates.resumed()
        refreshInputs()
        if (stopInputs == null && page == null) stopInputs = it.ron1n.tvos.inputs.HdmiInputs.watch(this) { refreshInputs() }
        // Le altre schermate cambiano la base del vetro: qui torna quella della home.
        (if (heroOn) heroBlur else bannerBlur ?: wallpaperBlur)?.let { Surfaces.setBackdrop(it) }
        chrome.bind(state)
        if (page != null) { loadContent(); showRows(); prefetchOnce(); return }
        // Tornando dal player la riga «Continua a guardare» e i preferiti vanno riletti.
        // «Continua a guardare» è la prima cosa che si vede: con Nuvio collegato e niente in locale, scheletro finché non arriva la sincronizzazione (al più 4 s).
        if (!nuvioFirstDone && nuvio.linked && continueList().isEmpty()) {
            state.continueLoading = true
            list.postDelayed({ if (state.continueLoading) { state.continueLoading = false; showRows() } }, 4000)
        }
        loadContent(); showRows()
        scope.launch {
            runCatching { nuvio.syncIfDue(5 * 60_000L); nuvio.syncProgressIfDue() }.onFailure { log.w(TAG, "nuvio: ${it.message}") }
            nuvioFirstDone = true
            state.continueLoading = false
            requestRefresh()
        }
        // Una alla volta: rientrando più volte di fila (da un HDMI all'altro) quella di prima può essere ancora in corso.
        if (nextsJob?.isActive != true) nextsJob = scope.launch { resolveNexts() }
        prefetchOnce()
        scope.launch {
            val now = withContext(Dispatchers.IO) { inputs.list() }
            if (now == state.inputs) return@launch
            state.inputs = now
            showRows()
            adapter.refresh(RowType.SOURCES)
        }
        if (!wallpaperLoaded) loadWallpaper()
        // Al primo avvio subito; tornando qui, solo se ci si resta: chi passa dalla Home per cambiare HDMI non fa partire niente.
        val settle = if (resumedOnce) RETURN_SETTLE_MS else 0L
        resumedOnce = true
        refresher = scope.launch { delay(settle); refreshLoop() }
        scope.launch { updates.autoCheck() }
        armIdle()
        serveRequest()
        // La prima volta si apre la configurazione guidata (una volta sola).
        if (!settings.current.wizardDone) { settings.edit { it.copy(wizardDone = true) }; startActivity(Intent(this, it.ron1n.tvos.wizard.WizardActivity::class.java)) }
    }

    /** Salvaschermo: dopo qualche minuto senza tasti si apre con gli sfondi dei titoli della home. */
    private fun armIdle() {
        list.removeCallbacks(idle)
        val s = settings.current
        if (s.screensaver && foreground && page == null) list.postDelayed(idle, s.screensaverMinutes * 60_000L)
    }

    private fun startScreensaver() {
        if (!foreground || isFinishing) return
        // Mentre il trailer gira non è inattività: il salvaschermo aspetta e il trailer non viene interrotto.
        if (trailer.active) { armIdle(); return }
        val pool = (state.banner.map { it.source } + state.movies + state.series + state.library).filterNotNull().distinctBy { it.type to it.id }
            .filter { it.backdrop.isNotEmpty() }.shuffled().take(24)
        if (pool.isEmpty()) return
        scope.launch {
            // Logo, voti e trama servono al salvaschermo come nel dettaglio: si completano quelli che mancano (con un limite di tempo).
            kotlinx.coroutines.withTimeoutOrNull(12_000) {
                kotlinx.coroutines.coroutineScope {
                    pool.filter { content.cachedDetail(it.type, it.id) == null }.map { t -> launch { runCatching { content.detail(t.type, t.id).also { d -> cinemeta.imdbRating(t.type, d.imdbId) } } } }.forEach { it.join() }
                }
            }
            if (!foreground || isFinishing) return@launch
            it.ron1n.tvos.screensaver.ScreensaverSession.slides = pool.map { t ->
                val d = content.cachedDetail(t.type, t.id)
                it.ron1n.tvos.screensaver.Slide(d?.title?.name ?: t.name, d?.title?.backdrop.orEmpty().ifEmpty { t.backdrop }, d?.logo.orEmpty(), d?.genres.orEmpty().take(3),
                    parts = if (d != null) detailParts(t.type, d) else listOf(t.year), overview = d?.title?.overview.orEmpty().ifEmpty { t.overview },
                    imdb = d?.let { cinemeta.cached(it.imdbId) }.orEmpty(), tmdb = t.rating, cert = d?.certification.orEmpty())
            }
            stopTrailer()
            startActivity(Intent(this@HomeActivity, it.ron1n.tvos.screensaver.ScreensaverActivity::class.java))
        }
    }

    private var resumedOnce = false
    private var nextsJob: Job? = null
    private var logosJob: Job? = null

    private fun prefetchOnce() { if (logosJob?.isActive != true) logosJob = scope.launch { prefetchBannerLogos() } }

    override fun onStop() {
        // Guardando un HDMI la TV manda avvisi sugli ingressi a raffica, e per ognuno si rileggeva il registro CEC: qui dietro non serve,
        // al rientro si rilegge comunque.
        stopInputs?.invoke(); stopInputs = null
        inputsJob?.cancel()
        super.onStop()
    }

    override fun onPause() {
        list.removeCallbacks(idle)
        requestJob?.cancel()
        foreground = false
        stopTrailer()
        closeSidebar()
        refresher?.cancel()
        super.onPause()
    }

    /** Lo scaricamento in corso degli elenchi On Demand (uno alla volta, sopravvive all'uscita dalla home). */
    private var vodWarm: kotlinx.coroutines.Job? = null

    /** Un passo del giro: un errore si scrive nel log e si va avanti; usciti dalla Home ci si ferma qui, senza provare i passi dopo. */
    private suspend fun step(what: String, block: suspend () -> Unit) {
        currentCoroutineContext().ensureActive()
        try { block() } catch (e: Throwable) { currentCoroutineContext().ensureActive(); log.w(TAG, "$what: ${e.message}") }
    }

    /** Finché la home è visibile: meteo, calcio e sfondo si rinfrescano quando sono vecchi. Le righe si ridisegnano solo se è cambiato qualcosa. */
    private suspend fun refreshLoop() {
        while (true) {
            // Prima i manifest degli addon (quelli vecchi si riscaricano) e le righe dei cataloghi: sono il contenuto principale.
            step("addon") { addonsRepo.refresh(maxAgeMs = HOME_MANIFEST_MS) }
            step("consigli") { recs.refresh() }
            step("meteo") { weather.refresh() }
            step("calcio") { football.refresh() }
            step("in arrivo") { upcoming.refresh() }
            // Anche senza dati nuovi il tempo passa: una partita inizia o finisce, un giorno finisce.
            step("eventi") { refreshShowGuide(); if (updateSchedule()) showRows() }
            step("iptv") {
                if (iptv.configured()) {
                    val channels = iptv.refresh()
                    val guide = iptv.refreshGuide() > 0
                    if (channels || guide) requestRefresh()
                }
            }
            // Gli elenchi On Demand in sottofondo (non blocca il giro): col provider lento la prima ricerca di fonti non aspetta minuti.
            if (iptv.account() != null && vodWarm?.isActive != true) vodWarm = kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) { iptv.warmVod() }
            step("nuvio") { nuvio.syncIfDue(5 * 60_000L)?.getOrNull()?.let { requestRefresh() } }
            step("nuvio progressi") { if (nuvio.syncProgressIfDue() > 0) requestRefresh() }
            step("contenuti") { content.refresh() }
            step("connessione") { content.warmUp() }
            delay(60_000)
        }
    }

    private fun loadWallpaper() {
        scope.launch {
            val dm = resources.displayMetrics
            val bmp: Bitmap? = wallpapers.load(dm.widthPixels, dm.heightPixels)
            if (bmp == null) {
                wallpaper.setImageDrawable(defaultWallpaper())
            } else {
                wallpaper.alpha = 0f
                wallpaper.setImageBitmap(bmp)
                wallpaper.animate().alpha(1f).setDuration(600).start()
            }
            wallpaperLoaded = true
            val source = bmp ?: Bitmap.createBitmap(192, 108, Bitmap.Config.ARGB_8888).also {
                defaultWallpaper().apply { setBounds(0, 0, 192, 108) }.draw(android.graphics.Canvas(it))
            }
            val blurred = withContext(Dispatchers.Default) { Blur.glass(source) }
            wallpaperBlur = blurred
            if (!heroOn && bannerBlur == null) Surfaces.setBackdrop(blurred)
        }
    }

    // ------------------------------------------------------------------ azioni delle righe

    override fun openApp(app: AppEntry) {
        if (!appsRepo.launch(app)) Toast.makeText(this, R.string.app_open_failed, Toast.LENGTH_SHORT).show()
    }

    override fun openCalendar() = navigate(Intent(this, it.ron1n.tvos.content.CalendarActivity::class.java))
    override fun openSport() = navigate(Intent(this, it.ron1n.tvos.sport.SportActivity::class.java))
    override fun openMatch(m: it.ron1n.tvos.widgets.Match) = it.ron1n.tvos.sport.MatchUi.open(this, scope, iptv, m)

    override fun openLiveEpisode(e: LiveEpisode) {
        // Lo stesso canale può esserci a più qualità: prima i preferiti, poi la più alta. Su e giù nel player passano agli altri.
        val same = iptv.all().filter { c -> c.epgId.ifEmpty { c.id } == e.channel }
            .sortedWith(compareByDescending<it.ron1n.tvos.iptv.IptvChannel> { c -> iptv.isFavorite(c.id) }.thenByDescending { c -> it.ron1n.tvos.sport.MatchChannels.quality(c.name) })
        if (same.isEmpty()) openTitle(e.item.title) else openChannel(same, 0)
    }

    override fun comingSoon() = Toast.makeText(this, R.string.coming_soon, Toast.LENGTH_SHORT).show()

    override fun openAllApps() = navigate(Intent(this, AllAppsActivity::class.java))
    override fun openSettings() = navigate(Intent(this, SettingsActivity::class.java))

    override fun openChannel(list: List<it.ron1n.tvos.iptv.IptvChannel>, index: Int) {
        it.ron1n.tvos.iptv.LiveSession.open(list, index)
        startActivity(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_LIVE, true))
    }

    override fun openLiveTv() = navigate(Intent(this, it.ron1n.tvos.iptv.LiveTvActivity::class.java))

    override fun openSearch() = navigate(Intent(this, SearchActivity::class.java))

    override fun openCatalog(type: it.ron1n.tvos.core.content.MediaType) {
        if (type == page) { closeSidebar(); return }
        navigate(Intent(this, CatalogActivity::class.java).putExtra(CatalogActivity.EXTRA_TYPE, type.name))
    }

    override fun openTitle(title: Title) = openTitle(title, play = false)

    /** [play]: la scheda fa partire subito il titolo, come premendo «Riproduci». */
    private fun openTitle(title: Title, play: Boolean) {
        // Il logo che si vede (hero della riga o carosello) passa al dettaglio, che lo sposta al suo posto mentre il resto sfuma.
        val (rect, url) = currentLogo()
        // Quello che si vede nell'hero resta a schermo finché il dettaglio non ha il suo sfondo. In «Continua a guardare» di solito gira
        // l'anteprima dell'episodio: si fermava uscendo, l'immagine sotto era spenta e si passava dal nero.
        val still = if (state.trailerPlaying) trailer.frame() ?: heroBitmap.takeIf { heroOn } else heroBitmap.takeIf { heroOn }
        PreviewHandoff.put(still)
        // Lo sfondo che si vede nell'hero resta quello del dettaglio.
        val bg = (if (heroOn) lastHero?.backdrop else adapter.banner?.backdropUrl).orEmpty().ifEmpty { title.backdrop }
        startActivity(
            Intent(this, DetailActivity::class.java).putExtra(DetailActivity.EXTRA_TYPE, title.type.name).putExtra(DetailActivity.EXTRA_ID, title.id)
                .putExtra(DetailActivity.EXTRA_IMDB, title.imdbId).putExtra(DetailActivity.EXTRA_BACKDROP, bg).putExtra(DetailActivity.EXTRA_PLAY, play)
                .apply { if (rect != null) { putExtra(DetailActivity.EXTRA_LOGO_RECT, rect); putExtra(DetailActivity.EXTRA_LOGO_URL, url) } },
        )
        // Niente dissolvenza incrociata: il dettaglio appare subito con lo stesso sfondo; il logo si sposta, il resto scompare e luccicano i segnaposto.
        if (rect != null || still != null) overridePendingTransition(0, 0)
    }

    private var heroLogoUrl = ""

    /** Il logo che si vede adesso (hero della riga o carosello): posizione e misura sullo schermo e indirizzo, per la schermata dopo. */
    private fun currentLogo(): Pair<IntArray?, String> {
        val (view, url) = if (heroOn && heroLogo.isShown) heroLogo to heroLogoUrl else adapter.banner?.let { it.logoView to it.logoUrl } ?: (null to "")
        val rect = view?.takeIf { it.isShown && it.width > 0 && url.isNotEmpty() }?.let { v -> val l = IntArray(2).also { v.getLocationOnScreen(it) }; intArrayOf(l[0], l[1], v.width, v.height) }
        return rect to url
    }

    override fun openInput(input: Input) {
        if (!inputs.open(input)) Toast.makeText(this, R.string.source_unavailable, Toast.LENGTH_SHORT).show()
    }

    override fun refreshWeather() {
        Toast.makeText(this, R.string.widget_refreshing, Toast.LENGTH_SHORT).show()
        scope.launch { runCatching { weather.refresh(force = true) }.onFailure { toastOffline() } }
    }

    override fun chooseFootballStyle() {
        val cur = settings.current.footballStyle
        glassMenu(getString(R.string.set_football_style), "", SportWidget.STYLES.map { st ->
            MenuItem(getString(SportWidget.styleName(st)), if (st == cur) R.drawable.ic_check else R.drawable.ic_sport) { settings.edit { it.copy(footballStyle = st) } }
        })
    }

    override fun refreshFootball() {
        Toast.makeText(this, R.string.widget_refreshing, Toast.LENGTH_SHORT).show()
        scope.launch { runCatching { football.refresh(force = true) }.onFailure { toastOffline() } }
    }

    private fun toastOffline() = Toast.makeText(this, R.string.widget_offline, Toast.LENGTH_SHORT).show()

    /** Il popup in vetro di OK tenuto premuto: azioni sul titolo o sull'app, poi quelle sulla riga. */
    override fun rowMenu(row: RowType, app: AppEntry?, title: Title?, entry: WatchEntry?) {
        if (state.moving != null) return
        val items = mutableListOf<MenuItem>()
        // Spostare o nascondere le righe si fa solo da Impostazioni → Aspetto, come in Nuvio.
        if (title == null && entry == null && app == null) return
        if (title != null) {
            items += MenuItem(getString(R.string.menu_details), R.drawable.ic_info) { openTitle(title) }
            val fav = favorites.isFavorite(title)
            // Visto / da vedere (per i film, come l'occhio di Nuvio).
            val imdb = title.imdbId.ifEmpty { content.cachedDetail(title.type, title.id)?.imdbId.orEmpty() }
            if (title.type == MediaType.MOVIE && imdb.isNotEmpty()) {
                val seen = positions.isWatched(imdb)
                items += MenuItem(getString(if (seen) R.string.detail_unwatched else R.string.detail_watched), if (seen) R.drawable.ic_eye_off else R.drawable.ic_eye) {
                    if (seen) positions.forget(imdb) else positions.markWatched(imdb, title.name, "MOVIE", title.id, backdrop = title.backdrop)
                    loadContent(); showRows()
                }
            }
            items += MenuItem(getString(if (fav) R.string.detail_unfav else R.string.detail_fav), if (fav) R.drawable.ic_delete else R.drawable.ic_add) {
                favorites.toggle(title); loadContent(); showRows()
                Toast.makeText(this, if (fav) R.string.detail_fav_removed else R.string.detail_fav_added, Toast.LENGTH_SHORT).show()
            }
        }
        if (entry != null) {
            // Come dalle altre righe: stesso sfondo, logo che resta al suo posto e niente schermata nera tra le due.
            if (entry.tmdbId > 0) items += MenuItem(getString(R.string.menu_details), R.drawable.ic_info) {
                openTitle(Title(entry.tmdbId, if (entry.type == "SERIES") MediaType.SERIES else MediaType.MOVIE, entry.show.ifEmpty { entry.title }, imdbId = entry.key.substringBefore(':')))
            }
            items += MenuItem(getString(R.string.cw_other_source), R.drawable.ic_swap) { openContinue(entry, chooseSource = true) }
            items += MenuItem(getString(R.string.cw_start_over), R.drawable.ic_replay) { positions.forget(entry.key); openContinue(entry.copy(positionMs = 0)) }
            // Solo se l'anteprima è accesa nelle impostazioni: spenta lì, non parte niente per nessun titolo.
            if (entry.tmdbId > 0 && settings.current.heroEpisodePreview) {
                val off = titlePrefs.previewOff(typeOf(entry), entry.tmdbId)
                items += MenuItem(getString(if (off) R.string.cw_autoplay_on else R.string.cw_autoplay_off), if (off) R.drawable.ic_play else R.drawable.ic_pause) {
                    titlePrefs.setPreviewOff(typeOf(entry), entry.tmdbId, !off)
                    if (!off) stopTrailer()
                    Toast.makeText(this, if (off) R.string.cw_autoplay_on_done else R.string.cw_autoplay_off_done, Toast.LENGTH_SHORT).show()
                }
            }
            items += MenuItem(getString(R.string.detail_watched), R.drawable.ic_eye) {
                positions.markWatched(entry.key, entry.title, entry.type, entry.tmdbId, entry.show, entry.season, entry.episode, entry.backdrop); loadContent(); showRows()
            }
            items += MenuItem(getString(R.string.menu_remove_continue), R.drawable.ic_remove_circle) { positions.dismiss(entry); if (PlaybackPositions.resumable(entry)) nuvio.deleteProgress(entry); positions.removeFromContinue(entry.key); nextCache.remove(entry.key); loadContent(); showRows() }
        }
        if (app != null) {
            items += MenuItem(getString(R.string.menu_app_left), R.drawable.ic_chevron_left) { appsRepo.moveInDock(app.packageName, -1) }
            items += MenuItem(getString(R.string.menu_app_right), R.drawable.ic_chevron_right) { appsRepo.moveInDock(app.packageName, 1) }
            items += MenuItem(getString(R.string.menu_app_remove), R.drawable.ic_check) { appsRepo.removeFromDock(app.packageName) }
        }
        glassMenu(title?.name ?: entry?.title ?: app?.label ?: getString(rowName(row)), subtitle = if (title != null || entry != null || app != null) getString(rowName(row)) else "", items = items)
    }

    private fun rowName(row: RowType) = when (row) {
        RowType.BANNER -> R.string.row_banner
        RowType.CONTINUE -> R.string.row_continue
        RowType.APPS -> R.string.row_apps
        RowType.SOURCES -> R.string.row_sources
        RowType.MOVIES -> R.string.row_movies
        RowType.SERIES -> R.string.row_series
        RowType.LIBRARY -> R.string.row_library
        RowType.CHANNELS -> R.string.row_channels
        RowType.UPCOMING -> R.string.row_upcoming
        RowType.NEW_EPISODES -> R.string.row_new_episodes
        else -> R.string.row_recs
    }

    // ------------------------------------------------------------------ sposta riga (OK tenuto premuto)

    private fun startMoving(row: RowType) {
        state.moving = row
        hint.visibility = View.VISIBLE
        adapter.notifyItemRangeChanged(0, adapter.itemCount)
    }

    private fun stopMoving() {
        state.moving = null
        hint.visibility = View.GONE
        adapter.notifyItemRangeChanged(0, adapter.itemCount)
    }

    private fun moveBy(delta: Int) {
        val row = state.moving ?: return
        val from = adapter.rows.indexOf(row)
        settings.edit { s ->
            s.copy(rows = s.rows + (state.layout.id to HomeLayouts.move(state.layout, s.rows[state.layout.id], row, delta)))
        }
        applySettings(settings.current)
        val to = adapter.rows.indexOf(row)
        if (to >= 0 && to != from) list.smoothScrollToPosition(to)
        adapter.notifyItemRangeChanged(0, adapter.itemCount)
    }

    // ------------------------------------------------------------------ barra a scomparsa e intestazione

    private val sidebarOpen get() = chrome.expanded

    private fun openSidebar() {
        if (sidebarOpen) return
        beforeSidebar = currentFocus
        chrome.setExpanded(true)
        scrim.visibility = View.VISIBLE
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(220).start()
        chrome.firstFocus().requestFocus()
    }

    private fun closeSidebar(restoreFocus: Boolean = true) {
        if (!sidebarOpen) return
        // Prima il focus torna dov'era, poi la barra esce: così non resta mai senza focus.
        if (restoreFocus) (beforeSidebar?.takeIf { it.isAttachedToWindow && it.isShown } ?: list).requestFocus()
        beforeSidebar = null
        chrome.setExpanded(false)
        scrim.animate().alpha(0f).setDuration(180).withEndAction { scrim.visibility = View.GONE }.start()
    }

    /** ← sul bordo sinistro: non c'è niente più a sinistra del focus, quindi si apre la barra. */
    private fun atLeftEdge(): Boolean {
        val from = currentFocus ?: return true
        // Dai widget si cerca solo tra i widget: prima ← finiva su una card delle righe e ne serviva un altro per la barra.
        if (from.isInside(chrome.header)) return android.view.FocusFinder.getInstance().findNextFocus(chrome.header, from, View.FOCUS_LEFT) == null
        return RowFocus.beside(from, View.FOCUS_LEFT) == null
    }

    /** → sull'ultimo elemento della riga: il focus resta lì (prima passava a una card più a destra di un'altra riga). */
    private fun atRightEdge(): Boolean {
        val from = currentFocus ?: return false
        return !from.isInside(chrome.header) && RowFocus.atRightEdge(from)
    }

    private fun View.isInside(parent: View): Boolean {
        var v: View? = this
        while (v != null) {
            if (v === parent) return true
            v = v.parent as? View
        }
        return false
    }

    /** Saluto e widget si vedono solo in cima: appena si scende nelle righe sfumano via. */
    private fun updateHeader() {
        val show = list.computeVerticalScrollOffset() < dp(24)
        if (show == headerShown) return
        headerShown = show
        chrome.setHeaderFocusable(show)
        chrome.fadeHeader(show, settings.current.widgetsAlways)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            armIdle()
            // Chi sceglie qualcosa col telecomando non vuole che parta altro.
            if (request.waiting && event.keyCode in CHOICE_KEYS) { request.done(); requestJob?.cancel() }
            // Un tasto rimanda l'apertura a tutto schermo dell'anteprima: deve passare un po' «senza muovere niente».
            autoPlay?.let { list.removeCallbacks(it); list.postDelayed(it, AUTO_PLAY_MS) }
        }
        if (state.moving == null && event.action == KeyEvent.ACTION_DOWN) {
            if (sidebarOpen) when (event.keyCode) {
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_RIGHT -> { closeSidebar(); swallowUp = event.keyCode; return true }
                // Su e giù scorrono le voci della barra e si fermano alle estremità.
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    val items = chrome.items
                    val at = items.indexOf(currentFocus)
                    val to = (at + if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1).coerceIn(0, items.lastIndex)
                    if (at >= 0 && to != at) items[to].requestFocus()
                    return true
                }
                // Il focus resta nella barra: a sinistra ci sono solo le card scorse fuori dallo schermo.
                KeyEvent.KEYCODE_DPAD_LEFT -> return true
            } else if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && atLeftEdge()) {
                openSidebar()
                swallowUp = event.keyCode
                return true
            } else if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && atRightEdge()) return true
        }
        // Il rilascio del tasto già usato per aprire o chiudere la barra non deve fare altro (es. Indietro).
        if (event.action == KeyEvent.ACTION_UP && event.keyCode == swallowUp) { swallowUp = -1; return true }
        if (state.moving == null) return (!sidebarOpen && column.handle(this, event)) || super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> moveBy(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> moveBy(1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK -> stopMoving()
        }
        // In modalità "sposta" i tasti non arrivano alle righe.
        return true
    }

    // ------------------------------------------------------------------ resto

    /**
     * Indietro torna in cima alla home; se è già in cima la manda dietro senza chiuderla, così
     * riapre subito. Quando l'app sarà la home di sistema, lì non succede nulla.
     */
    private fun onBack() {
        if (state.moving != null) return stopMoving()
        if (sidebarOpen) return closeSidebar()
        val focusedRow = currentFocus?.let { list.findContainingViewHolder(it)?.bindingAdapterPosition } ?: 0
        if (focusedRow > 0) {
            list.smoothScrollToPosition(0)
            list.post { list.findViewHolderForAdapterPosition(0)?.itemView?.let { focusFirst(it) } }
        } else if (page != null) {
            finish()
        } else {
            moveTaskToBack(true)
        }
    }

    private fun scrollToTop() {
        list.smoothScrollToPosition(0)
        list.post { list.findViewHolderForAdapterPosition(0)?.itemView?.let { focusFirst(it) } }
    }

    private fun focusFirst(v: View) {
        if (v.isFocusable) v.requestFocus() else v.focusSearch(View.FOCUS_DOWN)?.requestFocus() ?: v.requestFocus()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = onBack()

    override fun onDestroy() {
        stopInputs?.invoke(); stopInputs = null
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "Home"
        /** L'id IMDb da riprendere: lo manda Home Assistant (ADR 0051), il nome sta anche nel suo script. */
        const val EXTRA_PLAY = "riproduci"
        const val VALIDATED_MS = 10_000L
        const val PROGRESS_MS = 20_000L
        const val TITLE_TRIES = 5
        val CHOICE_KEYS = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK)
        /** Le partite del widget calcio: 3 negli stili normali, fino a 7 allargato (SportWidget.EXPANDED_ROWS). */
        const val MATCHES = SportWidget.EXPANDED_ROWS
        const val BANNER_MAX = 8
        const val PAGE_ITEMS = 30
        /** Quanto può essere vecchio l'elenco delle righe di un addon: aprendo Film o Serie, e nel giro della home. */
        const val PAGE_MANIFEST_MS = 60_000L
        const val HOME_MANIFEST_MS = 10 * 60_000L
        const val PAGE_RETRY_MS = 5_000L
        const val AUTO_PLAY_MS = 10_000L
        /** Quanto si resta sulla Home, tornandoci, prima che riparta il giro degli aggiornamenti. */
        const val RETURN_SETTLE_MS = 1_500L
    }
}
