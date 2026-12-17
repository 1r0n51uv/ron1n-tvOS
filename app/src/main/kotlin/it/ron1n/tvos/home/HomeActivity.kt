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
import it.ron1n.tvos.content.ContentRepository
import it.ron1n.tvos.content.FavoritesRepository
import it.ron1n.tvos.content.SourcesActivity
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.NextEpisode
import it.ron1n.tvos.player.PlaybackPositions
import it.ron1n.tvos.player.PlayerActivity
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
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

/**
 * La home (ADR 0008, 0013): sfondo, una `RecyclerView` verticale di righe e l'orologio piccolo.
 * Tutto parte dalle copie su disco; la rete arriva dopo, in background.
 */
class HomeActivity : Activity(), HomeActions {

    private val scope = MainScope()
    private val log: RotatingLog by inject()
    private val updates: it.ron1n.tvos.update.UpdateCoordinator by inject()
    private val settings: AppSettings by inject()
    private val appsRepo: AppsRepository by inject()
    private val inputs: Inputs by inject()
    private val weather: WeatherRepository by inject()
    private val football: FootballRepository by inject()
    private val wallpapers: WallpaperRepository by inject()
    private val content: ContentRepository by inject()
    private val recs: RecommendationsRepository by inject()
    private val favorites: FavoritesRepository by inject()
    private val iptv: it.ron1n.tvos.iptv.IptvRepository by inject()
    private val upcoming: it.ron1n.tvos.content.UpcomingRepository by inject()
    private val positions: PlaybackPositions by inject()
    private val cinemeta: it.ron1n.tvos.core.content.Cinemeta by inject()
    private val nuvio: it.ron1n.tvos.nuvio.NuvioLink by inject()
    private val nextCache = HashMap<String, WatchEntry?>()

    private val column = it.ron1n.tvos.ui.ColumnFocus()
    private val state = HomeState()
    private lateinit var adapter: HomeRowsAdapter
    private lateinit var list: RecyclerView
    private lateinit var wallpaper: ImageView
    private lateinit var veil: View
    private lateinit var smallClock: TextClock
    private lateinit var hint: TextView
    private lateinit var chrome: HomeChrome
    private lateinit var scrim: View
    private lateinit var heroImage: ImageView
    private lateinit var trailer: it.ron1n.tvos.ui.TrailerView
    private var trailerJob: Job? = null
    private lateinit var heroShade: View
    private lateinit var heroText: LinearLayout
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

    override fun onCreate(savedInstanceState: Bundle?) {
        val t0 = SystemClock.uptimeMillis()
        super.onCreate(savedInstanceState)
        buildViews()
        // Prima i dati salvati: la home è completa anche senza rete (ADR 0015).
        state.weather = weather.cache.state.value?.data
        state.matches = football.pick(football.cache.state.value?.data.orEmpty(), MATCHES)
        loadContent()
        applySettings(settings.current)
        observe()
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { onBack() }
        }
        list.post { log.i(TAG, "home pronta in ${SystemClock.uptimeMillis() - t0} ms") }
    }

    private fun buildViews() {
        val root = FrameLayout(this)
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
        heroRowTop = (dm.heightPixels * 0.50f).toInt()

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
        heroOverview = it.ron1n.tvos.ui.AutoScrollText(this, 3, 16f)
        heroExtra = label(sizeSp = 17f, bold = true).apply { visibility = View.GONE }
        heroLogoSkel = it.ron1n.tvos.ui.SkeletonView(this, 14f).apply { visibility = View.GONE }
        heroSkel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(skeletonLines(listOf(520), heightDp = 16, gapDp = 18))
            addView(skeletonLines(listOf(700, 700, 460), heightDp = 14, gapDp = 10))
        }
        heroText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            alpha = 0f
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
            layoutManager = AlignedLayoutManager(this@HomeActivity) { pos -> if (pos == 0) 0 else if (state.layout.chrome) heroRowTop else safeY }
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

        chrome = HomeChrome(this, this) { closeSidebar(); scrollToTop() }
        chrome.header.setPadding(state.inset, safeY, safeX, 0)
        root.addView(chrome.header)

        // Velo che scurisce le righe quando la barra è aperta.
        scrim = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xD9000000.toInt(), 0xA6000000.toInt(), 0x8C000000.toInt()))
            visibility = View.GONE
        }
        root.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(chrome.sidebar, FrameLayout.LayoutParams(dp(HomeChrome.RAIL_W), MATCH, Gravity.START))
        list.viewTreeObserver.addOnGlobalFocusChangeListener { _, _ -> fadeRowsAbove() }

        smallClock = TextClock(this).apply {
            typeface = it.ron1n.tvos.ui.Fonts.regular
            format24Hour = "HH:mm"
            format12Hour = "HH:mm"
            setTextColor(Palette.TEXT)
            textSize = 26f
            setShadowLayer(dp(6f).toFloat(), 0f, 0f, 0x80000000.toInt())
        }
        root.addView(smallClock, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(22), dp(56), 0)
        })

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
        outer.addView(bar, android.widget.LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(safeX, safeY / 2, safeX, dp(8)) })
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
                adapter.refresh(RowType.WIDGETS)
                adapter.refresh(RowType.CLOCK)
            }
        }
        recs.slots.forEach { s -> scope.launch { s.state.collect { loadContent(); showRows() } } }
        scope.launch { upcoming.items.state.collect { loadContent(); showRows() } }
        scope.launch { content.movies.state.collect { loadContent(); showRows() } }
        scope.launch { content.series.state.collect { loadContent(); showRows() } }
        scope.launch {
            football.cache.state.collect {
                state.matches = football.pick(it?.data.orEmpty(), MATCHES)
                chrome.bind(state)
                adapter.refresh(RowType.WIDGETS)
            }
        }
    }

    private fun applySettings(s: Settings) {
        val old = shown
        shown = s
        state.cardDelayMs = s.cardDelayMs
        state.trailerAuto = s.trailerAuto
        if (old?.surface != s.surface) Surfaces.setKind(s.surface)
        Surfaces.setGlass(s.glass.refraction, s.glass.rim, s.glass.tint)
        if (old?.userName != s.userName) { chrome.userName = s.userName; if (old != null) chrome.bind(state) }
        if (old != null && old.heroSource != s.heroSource) { loadContent(); showRows() }
        if (old != null && old.widgetsAlways != s.widgetsAlways) chrome.fadeHeader(headerShown, s.widgetsAlways)
        if (old?.dock != s.dock) {
            state.dock = appsRepo.dock(appsRepo.apps.value, s.dock)
            adapter.refresh(RowType.APPS)
        }
        // Carattere cambiato nelle impostazioni: la home si ridisegna da capo.
        if (old != null && old.font != s.font) { Fonts.use(this, s.font); recreate(); return }
        if (old?.focusStyle != s.focusStyle) {
            state.focusStyle = s.focusStyle
            if (old != null) adapter.notifyItemRangeChanged(0, adapter.itemCount)
        }
        if (old?.layout != s.layout || old.rows != s.rows) {
            state.layout = HomeLayouts.byId(s.layout)
            val chromeOn = state.layout.chrome
            // Con la barra nera e lo sfondo sfumato il fondo è nero puro: lo sfondo del tema non deve fare da «stacco» dietro la sfumatura.
            wallpaper.visibility = if (chromeOn) View.GONE else View.VISIBLE
            veil.visibility = if (chromeOn) View.GONE else View.VISIBLE
            chrome.sidebar.visibility = if (chromeOn) View.VISIBLE else View.GONE
            if (!chromeOn) onHero(null)
            smallClock.visibility = if (state.layout.smallClock && !chromeOn) View.VISIBLE else View.GONE
            if (!chromeOn) closeSidebar(restoreFocus = false)
            chrome.header.visibility = if (chromeOn) View.VISIBLE else View.GONE
            // Nel template il banner parte dal bordo alto; negli altri layout c'è il margine sicuro.
            list.setPadding(0, if (chromeOn) 0 else safeY, 0, dp(80))
            showRows()
            list.post { updateHeader() }
        }
        if (old != null && old.wallpaper != s.wallpaper) scope.launch { wallpapers.refresh(); loadWallpaper() }
        if (old != null && old.weatherPlace != s.weatherPlace) scope.launch { weather.refresh(force = true) }
        if (old != null && old.leagues != s.leagues) scope.launch { runCatching { football.refresh(force = true) } }
        if (old != null && old.footballTeams != s.footballTeams) {
            state.matches = football.pick(football.cache.state.value?.data.orEmpty(), MATCHES)
            adapter.refresh(RowType.WIDGETS)
        }
    }

    /** Copia i titoli salvati nello stato della home (le righe si nascondono se sono vuoti). */
    private var nuvioFirstDone = false

    private fun loadContent() {
        state.movies = content.movies.state.value?.data.orEmpty()
        state.series = content.series.state.value?.data.orEmpty()
        state.library = favorites.all()
        state.channelsFav = iptv.favorites()
        state.onAir = iptv.favorites().let { fav -> val now = iptv.nowFor(fav); fav.map { it to now[it.epgId.ifEmpty { it.id }] } }
        state.upcoming = upcoming.items.state.value?.data.orEmpty()
        state.continueItems = continueList()
        state.recs = List(RecommendationsRepository.SLOTS) { recs.titles(it) }
        state.recTitles = List(RecommendationsRepository.SLOTS) { recs.title(it) }
        state.banner = bannerTitles().map { t ->
            val d = content.cachedDetail(t.type, t.id)
            BannerPick(t.name, t.overview, t.backdrop, t, logo = d?.logo.orEmpty(),
                meta = if (d != null) detailParts(t.type, d) else listOf(getString(if (t.type == MediaType.MOVIE) R.string.kind_movie else R.string.kind_series), t.year),
                imdb = d?.let { cinemeta.cached(it.imdbId) }.orEmpty(), tmdb = t.rating, certification = d?.certification.orEmpty())
        }
        if (::adapter.isInitialized) { adapter.refresh(RowType.BANNER) }
    }

    /** I titoli del carosello in alto, secondo la scelta in Impostazioni → Aspetto (tendenza, solo film, solo serie, libreria, consigli). */
    private fun bannerTitles(): List<Title> {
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
        positions.all().filter { it.fraction >= 0.9f && it.isEpisode && it.key !in nextCache && it.tmdbId > 0 }.take(4).forEach { e ->
            val seasons = runCatching { content.detail(MediaType.SERIES, e.tmdbId).seasons }.getOrDefault(emptyList())
            val n = content.nextEpisode(e.tmdbId, e.season, e.episode, seasons)
            nextCache[e.key] = n?.let { (s, ep) ->
                val imdb = e.key.substringBefore(':')
                e.copy(key = "$imdb:$s:$ep", title = "${e.show} · S${s}E$ep", season = s, episode = ep, positionMs = 0, durationMs = 0, url = "")
            }
        }
        loadContent(); showRows()
    }

    /** I loghi dei titoli del carosello: un dettaglio per titolo, poi il carosello si ridisegna. */
    private suspend fun prefetchBannerLogos() {
        val missing = bannerTitles().filter { t -> content.cachedDetail(t.type, t.id).let { it == null || cinemeta.cached(it.imdbId) == null } }
        if (missing.isEmpty()) return
        missing.forEach { t -> runCatching { content.detail(t.type, t.id) }.getOrNull()?.let { d -> cinemeta.imdbRating(t.type, d.imdbId) } }
        loadContent()
    }

    // ------------------------------------------------------------------ sfondo dinamico (hero)

    override fun onBannerImage(bitmap: Bitmap) {
        if (!state.layout.chrome) return
        bannerJob?.cancel()
        bannerJob = scope.launch {
            val blurred = withContext(Dispatchers.Default) { Blur.glass(bitmap, saturation = 1.1f, gain = 0.75f, lift = 6f) }
            bannerBlur = blurred
            if (!heroOn && foreground) Surfaces.setBackdrop(blurred)
        }
    }

    override fun onHero(info: HeroInfo?) {
        if (!state.layout.chrome) return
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
        val key = info.title?.let { "${it.type}:${it.id}:${it.imdbId}:${it.name}" } ?: info.name
        if (heroOn && key == heroKey) return
        heroKey = key
        stopTrailer()
        if (!heroOn) {
            heroOn = true
            listOf(heroShade, heroText).forEach { it.animate().alpha(1f).setDuration(220).start() }
        }
        // Finché il dettaglio non c'è, al posto dei dati e della trama luccicano dei segnaposto: niente testo che compare di scatto.
        val t = info.title
        setHeroLoading(t != null && (t.id <= 0 || content.cachedDetail(t.type, t.id) == null))
        showHero(info)
        // Il dettaglio porta logo, generi e durata: si chiede solo se il focus resta qui un attimo.
        heroJob?.cancel()
        if (t == null) return
        heroJob = scope.launch {
            try { loadHeroDetail(t, info, key) } finally { if (heroKey == key) setHeroLoading(false) }
        }
    }

    /** Dopo [Settings.trailerDelaySec] secondi col focus fermo sullo stesso titolo parte il trailer nello sfondo. */
    private fun scheduleTrailer(key: String, youtubeId: String, resume: it.ron1n.tvos.player.WatchEntry? = null) {
        trailerJob?.cancel()
        val s = settings.current
        if (!s.trailerAuto || (youtubeId.isEmpty() && resume == null)) return
        trailerJob = scope.launch {
            delay(s.trailerDelaySec * 1000L)
            if (heroKey != key || !heroOn || !foreground || sidebarOpen) return@launch
            // «Continua a guardare»: al posto del trailer riprende lo streaming qualche secondo prima; se non parte, il trailer.
            if (resume != null) trailer.playStream(resume.url, resume.headers, resume.positionMs - 8_000, s.trailerSound,
                onFail = { trailerOnScreen(false); if (youtubeId.isNotEmpty() && heroKey == key && heroOn) playTrailer(youtubeId) }, onPlaying = { trailerOnScreen(true) })
            else playTrailer(youtubeId)
        }
    }

    private fun stopTrailer() {
        trailerJob?.cancel()
        trailer.stop()
        trailerOnScreen(false)
    }

    /** Il trailer parte: sparisce l'immagine del carosello e i widget; quando finisce tornano. */
    private fun trailerOnScreen(on: Boolean) {
        chrome.hideWidgets(on)
        adapter.banner?.bannerImage?.animate()?.alpha(if (on) 0f else 1f)?.setDuration(400)?.start()
        state.trailerPlaying = on
        // Con il trailer l'immagine di sfondo sparisce del tutto (resta solo il video).
        if (heroOn) heroImage.animate().alpha(if (on) 0f else 1f).setDuration(400).start()
    }

    private fun playTrailer(id: String) {
        val s = settings.current
        trailer.play(id, s.trailerSound, onFail = { trailerOnScreen(false) }, onPlaying = { trailerOnScreen(true) })
    }

    private var bannerTitle: Title? = null

    /** Anche sul carosello, fermi sul titolo qualche secondo, parte il trailer. */
    override fun onBannerPick(title: Title?) {
        bannerTitle = title
        if (heroOn || !state.layout.chrome) return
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
            listOf<View>(heroMeta, heroMeta2, heroOverview).forEach { it.alpha = 0f; it.animate().alpha(1f).setDuration(260).start() }
        } else { heroMeta.visibility = View.GONE; heroMeta2.visibility = View.GONE; heroOverview.visibility = View.GONE }
    }

    private suspend fun loadHeroDetail(t: Title, info: HeroInfo, key: String) {
        run {
            val cached = if (t.id > 0) content.cachedDetail(t.type, t.id) else null
            val d = cached ?: run {
                delay(350)
                // I titoli dei consigli degli addon hanno solo l'id IMDb: prima si abbinano a TMDB.
                val id = t.id.takeIf { it > 0 } ?: tmdbIds.getOrPut(t.imdbId) {
                    if (t.imdbId.isEmpty()) 0 else runCatching { content.tmdb.findByImdb(t.imdbId, t.type)?.id }.getOrNull() ?: 0
                }
                if (id <= 0) null else runCatching { content.detail(t.type, id) }.getOrNull()
            } ?: return
            if (heroKey != key) return
            // «Continua a guardare»: lo sfondo è l'immagine dell'episodio (dalla stagione, già in cache dopo la prima volta), non quella della serie.
            val still = info.episode?.let { (s, n) -> runCatching { content.episodes(d.title.id.takeIf { it > 0 } ?: t.id, s) }.getOrNull()?.firstOrNull { it.number == n }?.stillLarge }.orEmpty()
            if (heroKey != key) return
            val full = info.copy(
                logo = d.logo,
                parts = detailParts(t.type, d),
                tmdb = d.title.rating, certification = d.certification,
                imdb = cinemeta.cached(d.imdbId).orEmpty(),
                overview = info.overview.ifEmpty { d.title.overview },
                backdrop = still.ifEmpty { info.backdrop.ifEmpty { d.title.backdrop } },
            )
            showHero(full)
            scheduleTrailer(key, d.trailer, info.resume)
            // Il voto IMDb arriva da Cinemeta, a parte.
            if (full.imdb.isEmpty() && d.imdbId.isNotEmpty()) {
                val r = cinemeta.imdbRating(t.type, d.imdbId)
                if (heroKey == key && r.isNotEmpty()) showHero(full.copy(imdb = r))
            }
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

    private fun showHero(info: HeroInfo) {
        lastHero = info
        heroName.text = info.name
        heroExtra.text = info.extra
        heroExtra.visibility = if (info.extra.isEmpty()) View.GONE else View.VISIBLE
        // Prima riga: tipo, generi, durata. Seconda: data di uscita, divieto, IMDb, TMDB. Terza: la trama (scorre da sola).
        val parts = info.parts.ifEmpty { listOf(info.meta) }
        if (parts.size >= 4) { heroMeta.set(parts.take(3)); heroMeta2.set(listOf(parts[3]), info.imdb, info.tmdb, info.certification) }
        else { heroMeta.set(parts, info.imdb, info.tmdb, info.certification); heroMeta2.set(emptyList()) }
        heroOverview.setText(info.overview)
        heroOverview.visibility = if (info.overview.isEmpty()) View.GONE else View.VISIBLE
        if (heroLoading) { heroMeta.visibility = View.GONE; heroMeta2.visibility = View.GONE; heroOverview.visibility = View.GONE; heroName.visibility = View.GONE; heroLogo.visibility = View.GONE }
        if (info.logo.isNotEmpty()) {
            heroLogo.load(info.logo) { crossfade(true) }
            heroLogoUrl = info.logo
            heroLogo.visibility = if (heroLoading) View.GONE else View.VISIBLE
            heroName.visibility = View.GONE
        } else {
            heroLogo.visibility = View.GONE
            heroName.visibility = if (heroLoading) View.GONE else View.VISIBLE
        }
        if (info.backdrop.isEmpty()) {
            heroImage.animate().alpha(0f).setDuration(220).start()
            wallpaperBlur?.let { Surfaces.setBackdrop(it) }
            return
        }
        heroImage.load(info.backdrop) {
            crossfade(300)
            allowHardware(false)
            listener(onSuccess = { _, r ->
                heroImage.animate().alpha(1f).setDuration(220).start()
                // Il vetro della colonna e dei widget prende i colori dello sfondo nuovo.
                val bmp = (r.image as? coil3.BitmapImage)?.bitmap ?: return@listener
                scope.launch {
                    val blurred = withContext(Dispatchers.Default) { Blur.glass(bmp, saturation = 0.9f, gain = 0.6f, lift = 4f) }
                    heroBlur = blurred
                    if (heroOn && foreground) Surfaces.setBackdrop(blurred)
                }
            })
        }
    }

    /** Con lo sfondo dinamico le righe sopra quella col focus spariscono: logo e trama restano leggibili. */
    private fun fadeRowsAbove() {
        val focused = currentFocus?.let { list.findContainingViewHolder(it)?.bindingAdapterPosition } ?: return
        val hide = state.layout.chrome && focused > 0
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

    /** «Continua a guardare» passa dalla selezione fonti: con una fonte predefinita parte da sola (loader del player), altrimenti si sceglie; riprende dal punto salvato. */
    override fun openContinue(e: WatchEntry) {
        val (rect, url) = currentLogo()
        startActivity(Intent(this, SourcesActivity::class.java)
            .apply { if (rect != null) { putExtra(SourcesActivity.EXTRA_LOGO_RECT, rect); putExtra(SourcesActivity.EXTRA_LOGO_URL, url); putExtra(SourcesActivity.EXTRA_LOGO, url) } }
            .putExtra(SourcesActivity.EXTRA_TYPE, e.type).putExtra(SourcesActivity.EXTRA_TITLE, e.title)
            .putExtra(SourcesActivity.EXTRA_VIDEO_ID, e.key).putExtra(SourcesActivity.EXTRA_TMDB_ID, e.tmdbId)
            .putExtra(SourcesActivity.EXTRA_SEASON, e.season).putExtra(SourcesActivity.EXTRA_EPISODE, e.episode)
            .putExtra(SourcesActivity.EXTRA_SHOW, e.show).putExtra(SourcesActivity.EXTRA_BACKDROP, e.backdrop))
    }

    private fun showRows() {
        val changed = adapter.submit(HomeLayouts.visibleRows(state.layout, settings.current.rows[state.layout.id]))
        // Se l'elenco delle righe è lo stesso, i dati dentro le righe si aggiornano comunque.
        if (!changed) adapter.refreshData()
        rowAlpha.clear()
        list.post { fadeRowsAbove() }
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        // Le altre schermate cambiano la base del vetro: qui torna quella della home.
        (if (heroOn) heroBlur else bannerBlur ?: wallpaperBlur)?.let { Surfaces.setBackdrop(it) }
        chrome.bind(state)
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
            loadContent(); showRows()
        }
        scope.launch { resolveNexts() }
        scope.launch { prefetchBannerLogos() }
        scope.launch {
            state.inputs = withContext(Dispatchers.IO) { inputs.list() }
            showRows()
            adapter.refresh(RowType.SOURCES)
        }
        if (!wallpaperLoaded) loadWallpaper()
        refresher = scope.launch { refreshLoop() }
        scope.launch { updates.autoCheck() }
        armIdle()
        // La prima volta si apre la configurazione guidata (una volta sola).
        if (!settings.current.wizardDone) { settings.edit { it.copy(wizardDone = true) }; startActivity(Intent(this, it.ron1n.tvos.wizard.WizardActivity::class.java)) }
    }

    /** Salvaschermo: dopo qualche minuto senza tasti si apre con gli sfondi dei titoli della home. */
    private fun armIdle() {
        list.removeCallbacks(idle)
        val s = settings.current
        if (s.screensaver && foreground) list.postDelayed(idle, s.screensaverMinutes * 60_000L)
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
                it.ron1n.tvos.screensaver.Slide(t.name, t.backdrop, d?.logo.orEmpty(), d?.genres.orEmpty().take(3),
                    parts = if (d != null) detailParts(t.type, d) else listOf(t.year), overview = d?.title?.overview.orEmpty().ifEmpty { t.overview },
                    imdb = d?.let { cinemeta.cached(it.imdbId) }.orEmpty(), tmdb = t.rating, cert = d?.certification.orEmpty())
            }
            stopTrailer()
            startActivity(Intent(this@HomeActivity, it.ron1n.tvos.screensaver.ScreensaverActivity::class.java))
        }
    }

    override fun onPause() {
        list.removeCallbacks(idle)
        foreground = false
        stopTrailer()
        closeSidebar()
        refresher?.cancel()
        super.onPause()
    }

    /** Finché la home è visibile: meteo, calcio e sfondo si rinfrescano quando sono vecchi. */
    private suspend fun refreshLoop() {
        while (scope.isActive) {
            runCatching { weather.refresh() }.onFailure { log.w(TAG, "meteo: ${it.message}") }
            runCatching { football.refresh() }.onFailure { log.w(TAG, "calcio: ${it.message}") }
            runCatching { upcoming.refresh() }.onFailure { log.w(TAG, "in arrivo: ${it.message}") }
            runCatching { if (iptv.configured()) { iptv.refresh(); iptv.refreshGuide(); loadContent(); showRows() } }.onFailure { log.w(TAG, "iptv: ${it.message}") }
            runCatching { nuvio.syncIfDue(5 * 60_000L)?.getOrNull()?.let { loadContent(); showRows() } }.onFailure { log.w(TAG, "nuvio: ${it.message}") }
            runCatching { if (nuvio.syncProgressIfDue() > 0) { loadContent(); showRows() } }.onFailure { log.w(TAG, "nuvio progressi: ${it.message}") }
            runCatching { recs.refresh() }.onFailure { log.w(TAG, "consigli: ${it.message}") }
            runCatching { content.refresh() }.onFailure { log.w(TAG, "contenuti: ${it.message}") }
            content.warmUp()
            if (wallpapers.refresh()) loadWallpaper()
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

    override fun openCalendar() = startActivity(Intent(this, it.ron1n.tvos.content.CalendarActivity::class.java))

    override fun comingSoon() = Toast.makeText(this, R.string.coming_soon, Toast.LENGTH_SHORT).show()

    override fun openAllApps() = startActivity(Intent(this, AllAppsActivity::class.java))
    override fun openSettings() = startActivity(Intent(this, SettingsActivity::class.java))

    override fun openChannel(list: List<it.ron1n.tvos.iptv.IptvChannel>, index: Int) {
        it.ron1n.tvos.iptv.LiveSession.channels = list
        it.ron1n.tvos.iptv.LiveSession.index = index
        startActivity(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_LIVE, true))
    }

    override fun openLiveTv() = startActivity(Intent(this, it.ron1n.tvos.iptv.LiveTvActivity::class.java))

    override fun openSearch() = startActivity(Intent(this, SearchActivity::class.java))

    override fun openCatalog(type: it.ron1n.tvos.core.content.MediaType) =
        startActivity(Intent(this, CatalogActivity::class.java).putExtra(CatalogActivity.EXTRA_TYPE, type.name))

    override fun openTitle(title: Title) {
        // Il logo che si vede (hero della riga o carosello) passa al dettaglio, che lo sposta al suo posto mentre il resto sfuma.
        val (rect, url) = currentLogo()
        // Lo sfondo che si vede nell'hero resta quello del dettaglio.
        val bg = (if (heroOn) lastHero?.backdrop else adapter.banner?.backdropUrl).orEmpty().ifEmpty { title.backdrop }
        startActivity(
            Intent(this, DetailActivity::class.java).putExtra(DetailActivity.EXTRA_TYPE, title.type.name).putExtra(DetailActivity.EXTRA_ID, title.id)
                .putExtra(DetailActivity.EXTRA_IMDB, title.imdbId).putExtra(DetailActivity.EXTRA_BACKDROP, bg)
                .apply { if (rect != null) { putExtra(DetailActivity.EXTRA_LOGO_RECT, rect); putExtra(DetailActivity.EXTRA_LOGO_URL, url) } },
        )
        // Niente dissolvenza incrociata: il dettaglio appare subito con lo stesso sfondo; il logo si sposta, il resto scompare e luccicano i segnaposto.
        if (rect != null) overridePendingTransition(0, 0)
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
                items += MenuItem(getString(if (seen) R.string.detail_unwatched else R.string.detail_watched), R.drawable.ic_eye) {
                    if (seen) positions.forget(imdb) else positions.markWatched(imdb, title.name, "MOVIE", title.id, backdrop = title.backdrop)
                    loadContent(); showRows()
                }
            }
            items += MenuItem(getString(if (fav) R.string.detail_unfav else R.string.detail_fav), if (fav) R.drawable.ic_check else R.drawable.ic_add) {
                favorites.toggle(title); loadContent(); showRows()
                Toast.makeText(this, if (fav) R.string.detail_fav_removed else R.string.detail_fav_added, Toast.LENGTH_SHORT).show()
            }
        }
        if (entry != null) {
            if (entry.tmdbId > 0) items += MenuItem(getString(R.string.menu_details), R.drawable.ic_info) {
                startActivity(Intent(this, DetailActivity::class.java).putExtra(DetailActivity.EXTRA_TYPE, entry.type).putExtra(DetailActivity.EXTRA_ID, entry.tmdbId))
            }
            items += MenuItem(getString(R.string.cw_start_over), R.drawable.ic_swap) { positions.forget(entry.key); openContinue(entry.copy(positionMs = 0)) }
            items += MenuItem(getString(R.string.detail_watched), R.drawable.ic_eye) {
                positions.markWatched(entry.key, entry.title, entry.type, entry.tmdbId, entry.show, entry.season, entry.episode, entry.backdrop); loadContent(); showRows()
            }
            items += MenuItem(getString(R.string.menu_remove_continue), R.drawable.ic_eye) { positions.dismiss(entry); if (PlaybackPositions.resumable(entry)) nuvio.deleteProgress(entry); positions.forget(entry.key); nextCache.remove(entry.key); loadContent(); showRows() }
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
        RowType.CLOCK -> R.string.row_clock
        RowType.CONTINUE -> R.string.row_continue
        RowType.APPS -> R.string.row_apps
        RowType.WIDGETS -> R.string.row_widgets
        RowType.SOURCES -> R.string.row_sources
        RowType.MOVIES -> R.string.row_movies
        RowType.SERIES -> R.string.row_series
        RowType.LIBRARY -> R.string.row_library
        RowType.CHANNELS -> R.string.row_channels
        RowType.ON_AIR -> R.string.row_on_air
        RowType.UPCOMING -> R.string.row_upcoming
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
        if (sidebarOpen || !state.layout.chrome) return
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
        if (from.isInside(chrome.header)) return false
        val next = from.focusSearch(View.FOCUS_LEFT) ?: return true
        if (next === from) return true
        val a = IntArray(2).also { from.getLocationOnScreen(it) }
        val b = IntArray(2).also { next.getLocationOnScreen(it) }
        return b[0] >= a[0]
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
        val show = state.layout.chrome && list.computeVerticalScrollOffset() < dp(24)
        if (show == headerShown) return
        headerShown = show
        chrome.setHeaderFocusable(show)
        chrome.fadeHeader(show, settings.current.widgetsAlways)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) armIdle()
        if (state.moving == null && state.layout.chrome && event.action == KeyEvent.ACTION_DOWN) {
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
            } else if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && atLeftEdge() && adapter.banner?.canGoBack(currentFocus) != true) {
                openSidebar()
                swallowUp = event.keyCode
                return true
            }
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
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "Home"
        const val MATCHES = 3
        const val BANNER_MAX = 8
    }
}
