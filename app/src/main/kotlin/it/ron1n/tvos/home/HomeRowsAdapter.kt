package it.ron1n.tvos.home

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.format.DateFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.allowHardware
import coil3.request.crossfade
import it.ron1n.tvos.R
import it.ron1n.tvos.apps.AppEntry
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.Title
import it.ron1n.tvos.settings.FocusStyle
import it.ron1n.tvos.sources.Input
import it.ron1n.tvos.ui.SkeletonView
import it.ron1n.tvos.ui.FadeFrame
import it.ron1n.tvos.ui.GlassFrame
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.ui.glassPill
import it.ron1n.tvos.ui.glassRound
import it.ron1n.tvos.ui.setPillText
import it.ron1n.tvos.ui.chip
import it.ron1n.tvos.ui.posterFocus
import it.ron1n.tvos.ui.resetPosterWidth
import it.ron1n.tvos.ui.rounded
import it.ron1n.tvos.ui.skeletonLines
import it.ron1n.tvos.widgets.Match
import it.ron1n.tvos.widgets.WeatherData
import it.ron1n.tvos.widgets.WeatherIcons
import it.ron1n.tvos.widgets.WeatherRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Quello che la home mostra adesso. Ogni riga legge solo la sua parte. */
class HomeState {
    var layout: HomeLayout = HomeLayouts.DEFAULT
    var dock: List<AppEntry> = emptyList()
    var inputs: List<Input> = emptyList()
    var weather: WeatherData? = null
    var matches: List<Match> = emptyList()
    /** Widget calcio: stile, squadre preferite e la loro riga di classifica (per nome, minuscolo). */
    var footballStyle: String = SportWidget.STYLE_HERO
    var footballTeams: List<String> = emptyList()
    var footballTable: Map<String, it.ron1n.tvos.widgets.FootballRepository.Standing> = emptyMap()
    /** Cosa è in arrivo, cosa è in onda e quali episodi nuovi ci sono, in questo momento (ADR 0048). */
    var schedule: HomeSchedule = HomeSchedule()
    var moving: RowType? = null
    /** Titoli veri da TMDB (Fase 2). Vuoti = righe nascoste e banner di prova. */
    var banner: List<BannerPick> = emptyList()
    var movies: List<Title> = emptyList()
    var series: List<Title> = emptyList()
    /** Righe di consigli da un addon: titolo e locandine per ciascuna delle quattro. */
    var recTitles: List<String> = List(it.ron1n.tvos.content.RecommendationsRepository.SLOTS) { "" }
    var recs: List<List<Title>> = List(it.ron1n.tvos.content.RecommendationsRepository.SLOTS) { emptyList() }
    var library: List<Title> = emptyList()
    var channelsFav: List<it.ron1n.tvos.iptv.IptvChannel> = emptyList()
    /** Canali preferiti con il programma in onda (può mancare). */
    var onAir: List<Pair<it.ron1n.tvos.iptv.IptvChannel, it.ron1n.tvos.iptv.EpgEntry?>> = emptyList()
    /** «In onda ora»: gli eventi in corso; i canali preferiti solo se non ci sono episodi nuovi, che prendono il loro posto. */
    val onAirChannels get() = if (schedule.newEpisodes.isEmpty()) onAir else emptyList()
    /** Cosa riprendere: in sospeso e prossimi episodi. Vuoto = riga nascosta. */
    var continueItems: List<it.ron1n.tvos.player.WatchEntry> = emptyList()
    /** All'avvio, con Nuvio collegato e niente da riprendere in locale: la riga mostra uno scheletro finché non arriva la sincronizzazione. */
    var continueLoading = false
    /** Margine sicuro a sinistra e a destra, in px: le righe scorrono fino al bordo ma partono da qui. */
    var inset: Int = 0
    /** Come reagiscono le locandine al focus (Impostazioni → Aspetto). */
    var focusStyle: it.ron1n.tvos.settings.FocusStyle = it.ron1n.tvos.settings.FocusStyle.WIDE
    /** Dopo quanti ms col focus fermo la locandina si allarga (Impostazioni → Aspetto). */
    var cardDelayMs: Int = 600
    var trailerAuto: Boolean = true
    /** Il trailer sta girando: il carosello non cambia titolo. */
    var trailerPlaying: Boolean = false
    var sportAutoExpand: Boolean = true
    var weatherAutoExpand: Boolean = true
    /** Film e Serie: «Vedi tutto» in fondo alle righe dei cataloghi apre la griglia del catalogo [i]. Nella Home è null. */
    var seeAll: ((Int) -> Unit)? = null
}

/** Le azioni della home che le righe chiedono all'Activity. */
interface HomeActions {
    fun openApp(app: AppEntry)
    fun openAllApps()
    fun openSettings()
    fun openInput(input: Input)
    fun openTitle(title: Title)
    fun openSearch()
    fun openCatalog(type: it.ron1n.tvos.core.content.MediaType)
    fun openLiveTv()
    fun openContinue(e: it.ron1n.tvos.player.WatchEntry)
    fun openChannel(list: List<it.ron1n.tvos.iptv.IptvChannel>, index: Int)
    fun refreshWeather()
    fun refreshFootball()
    /** Il menu degli stili del widget calcio (OK tenuto premuto sul widget). */
    fun chooseFootballStyle()
    /** Per le cose che arrivano nelle fasi dopo (riprendi, dettaglio, ricerca). */
    fun comingSoon()
    fun openCalendar()
    /** I canali dove vedere una partita (pagina Sport, «In arrivo»). */
    fun openMatch(m: it.ron1n.tvos.widgets.Match)
    fun openSport()
    /** Un episodio in onda: il canale che lo trasmette. */
    fun openLiveEpisode(e: LiveEpisode)
    /** OK tenuto premuto su una riga; [app] se era su un'app del dock. */
    fun rowMenu(row: RowType, app: AppEntry?, title: Title? = null, entry: it.ron1n.tvos.player.WatchEntry? = null)
    /** L'elemento col focus cambia: lo sfondo della home lo mostra; `null` = si è tornati al carosello. */
    fun onHero(info: HeroInfo?)
    /** L'immagine del carosello in vista: il vetro di colonna e widget ne prende i colori. */
    fun onBannerImage(bitmap: android.graphics.Bitmap)
    /** Il titolo del carosello in vista (per il trailer nello sfondo). */
    fun onBannerPick(title: Title?)
}

/** La home come `RecyclerView` verticale di moduli riga (ADR 0013). */
class HomeRowsAdapter(
    private val state: HomeState,
    private val actions: HomeActions,
) : RecyclerView.Adapter<HomeRowsAdapter.RowHolder>() {

    var rows: List<RowType> = emptyList()
        private set

    private var density = 1f
    /** Con il trailer nello sfondo ogni titolo del carosello resta più a lungo, per lasciarlo partire. */
    private fun carouselMs() = if (state.trailerAuto) 24_000L else 8_000L
    var banner: BannerHolder? = null
    private lateinit var ctx: Context

    /** dp per i punti dove non c'è una View come ricevitore (es. dentro `LayoutParams.apply`). */
    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()
    private fun dp(v: Float): Int = (v * density + 0.5f).toInt()

    init { setHasStableIds(true) }

    /** Torna `true` se l'elenco delle righe è cambiato. */
    fun submit(newRows: List<RowType>): Boolean {
        // Le sorgenti spariscono se la TV non ha ingressi.
        val filtered = newRows.filter {
            (it != RowType.SOURCES || state.inputs.isNotEmpty()) &&
                (it != RowType.MOVIES || state.movies.isNotEmpty()) && (it != RowType.SERIES || state.series.isNotEmpty()) &&
                recIndex(it).let { i -> i < 0 || state.recs[i].isNotEmpty() } &&
                (it != RowType.LIBRARY || state.library.isNotEmpty()) && (it != RowType.CHANNELS || state.channelsFav.isNotEmpty()) &&
                (it != RowType.ON_AIR || state.schedule.liveMatches.isNotEmpty() || state.schedule.liveEpisodes.isNotEmpty() || state.onAirChannels.isNotEmpty()) &&
                (it != RowType.NEW_EPISODES || state.schedule.newEpisodes.isNotEmpty()) &&
                (it != RowType.UPCOMING || state.schedule.upcoming.isNotEmpty() || state.schedule.upcomingMatches.isNotEmpty()) && (it != RowType.CONTINUE || state.continueItems.isNotEmpty() || state.continueLoading)
        }
        if (filtered == rows) return false
        // Solo le righe aggiunte o tolte (prima notifyDataSetChanged ricostruiva tutte le righe, anche quella col focus: la card
        // staccata non perdeva mai il focus e restava col bordo bianco; nelle pagine succedeva a ogni catalogo arrivato).
        val old = rows
        rows = filtered
        androidx.recyclerview.widget.DiffUtil.calculateDiff(object : androidx.recyclerview.widget.DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = filtered.size
            override fun areItemsTheSame(o: Int, n: Int) = old[o] == filtered[n]
            override fun areContentsTheSame(o: Int, n: Int) = true
        }, false).dispatchUpdatesTo(this)
        return true
    }

    private fun recIndex(t: RowType) = when (t) { else -> HomeLayouts.RECS.indexOf(t) }

    /** Rilegge i dati di tutte le righe che possono cambiare mentre la home è aperta (non il banner, che ricomincerebbe da capo). */
    fun refreshData() = listOf(
        RowType.CONTINUE, RowType.UPCOMING, RowType.ON_AIR, RowType.NEW_EPISODES, RowType.CHANNELS, RowType.LIBRARY, *HomeLayouts.RECS.toTypedArray(), RowType.MOVIES, RowType.SERIES,
    ).forEach(::refresh)

    fun refresh(type: RowType) {
        val i = rows.indexOf(type)
        if (i >= 0) notifyItemChanged(i)
    }

    override fun getItemCount() = rows.size
    override fun getItemId(position: Int) = rows[position].ordinal.toLong()
    override fun getItemViewType(position: Int) = rows[position].ordinal

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder {
        val type = RowType.entries[viewType]
        val c = parent.context
        density = c.resources.displayMetrics.density
        ctx = c
        return when (type) {
            RowType.BANNER -> BannerHolder(c)
            RowType.APPS -> AppsHolder(c)
            RowType.CONTINUE -> ContinueHolder(c)
            RowType.SOURCES -> SourcesHolder(c)
            RowType.MOVIES -> PosterHolder(c, RowType.MOVIES, { c.getString(R.string.row_movies) }) { state.movies }
            RowType.SERIES -> PosterHolder(c, RowType.SERIES, { c.getString(R.string.row_series) }) { state.series }
            RowType.CHANNELS -> ChannelsHolder(c, onAir = false)
            RowType.ON_AIR -> ChannelsHolder(c, onAir = true)
            RowType.UPCOMING -> UpcomingHolder(c, fresh = false)
            RowType.NEW_EPISODES -> UpcomingHolder(c, fresh = true)
            RowType.LIBRARY -> PosterHolder(c, RowType.LIBRARY, { c.getString(R.string.row_library) }) { state.library }
            else -> { // REC1…REC12: i cataloghi degli addon
                val i = recIndex(type)
                PosterHolder(c, type, { state.recTitles[i] }) { state.recs[i] }
            }
        }
    }

    override fun onBindViewHolder(holder: RowHolder, position: Int) {
        holder.bind()
        val moving = state.moving == rows[position]
        // Fuori dalla modalità «sposta» l'opacità la decide la home (righe sopra il focus nascoste).
        if (state.moving != null) holder.itemView.alpha = if (moving) 1f else 0.45f
        else if (holder.itemView.alpha == 0.45f) holder.itemView.alpha = 1f
        holder.itemView.background = if (moving) GradientDrawable().apply {
            cornerRadius = holder.itemView.dp(20f).toFloat()
            setStroke(holder.itemView.dp(3), Palette.ACCENT)
        } else null
    }

    override fun onViewRecycled(holder: RowHolder) = holder.unbind()

    abstract inner class RowHolder(view: View) : RecyclerView.ViewHolder(view) {
        abstract fun bind()
        open fun unbind() = Unit
        val row: RowType get() = rows[bindingAdapterPosition.coerceAtLeast(0)]

        /** OK tenuto premuto su qualsiasi elemento della riga apre il menu della riga. */
        fun View.rowLongPress(app: AppEntry? = null, entry: it.ron1n.tvos.player.WatchEntry? = null) = setOnLongClickListener {
            if (bindingAdapterPosition >= 0) actions.rowMenu(row, app, entry = entry)
            true
        }
    }

    /** Una riga con il titolo sopra e [content] sotto. */
    private fun titled(root: LinearLayout, title: Int, content: View) = titledText(root, null, title, content)

    private fun titledText(root: LinearLayout, text: String?, title: Int, content: View) = root.apply {
        val c = context
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
        // Aria sopra il titolo della riga (dalla riga prima) e tra il titolo e le card.
        setPadding(0, dp(18), 0, dp(10))
        layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
        addView(c.label(text ?: c.getString(title), 19f, bold = true, color = Palette.TEXT).also { titleViews[root] = it }, LinearLayout.LayoutParams(WRAP, WRAP).apply {
            leftMargin = state.inset
            bottomMargin = dp(8)
        })
        addView(content)
    }

    // ------------------------------------------------------------------ banner

    inner class BannerHolder(c: Context) : RowHolder(FadeFrame(c)) {
        init { banner = this }
        private val c0 = c
        private val frame = itemView as FadeFrame
        private val card = GlassFrame(c, 22f)
        private val image = it.ron1n.tvos.ui.FadedImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        private val title = c.label(sizeSp = 44f, bold = true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        private val logo = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true; visibility = View.GONE }
        private val buttons = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false }
        // Più lenta che nell'hero delle righe: qui c'è solo la trama da leggere.
        private val subtitle = it.ron1n.tvos.ui.AutoScrollText(c, 3, 18f, pxPerSec = 14)
        private val meta = it.ron1n.tvos.ui.MetaRow(c)
        private val meta2 = it.ron1n.tvos.ui.MetaRow(c)
        /** I pallini del carosello: col focus ← e → passano al titolo prima e dopo (i pulsanti non scorrono più il carosello). */
        private val dots = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            setPadding(c.dp(10), c.dp(8), c.dp(4), c.dp(8))
            contentDescription = c.getString(R.string.carousel_dots)
        }
        private val playPill = c.glassPill(c.getString(R.string.resume), R.drawable.ic_play, 46) {
            val t = picks().getOrNull(index)?.source
            val e = t?.let { tt -> state.continueItems.firstOrNull { it.tmdbId == tt.id } }
            if (e != null) actions.openContinue(e) else if (t != null) actions.openTitle(t)
        }
        private val fade = View(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.TRANSPARENT, 0x40000000, 0x99000000.toInt()))
        }
        /** Finché i titoli del carosello non ci sono, al posto di logo, dati, trama e pulsanti luccicano i segnaposto (niente «Riproduci» sul nero). */
        private val skeleton = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(SkeletonView(c, 12f), LinearLayout.LayoutParams(c.dp(380), c.dp(100)))
            addView(c.skeletonLines(listOf(420), 16, 12), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = c.dp(18) })
            addView(c.skeletonLines(listOf(700, 700, 460), 14, 10), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = c.dp(8) })
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(SkeletonView(c, 23f), LinearLayout.LayoutParams(c.dp(190), c.dp(46)))
                addView(SkeletonView(c, 23f), LinearLayout.LayoutParams(c.dp(46), c.dp(46)).apply { leftMargin = c.dp(16) })
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = c.dp(16) })
        }
        private lateinit var text: LinearLayout
        private val textParams = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START)
        private var index = 0
        /** L'ultimo titolo passato a [HomeActions.onBannerPick]: ridisegnare il carosello (dati aggiornati) non deve fermare né rifar partire il trailer. */
        private var notified: String? = null
        val bannerImage get() = image
        /** Il logo del titolo del carosello (se si vede) e il suo indirizzo: il dettaglio lo fa «volare» al suo posto. */
        val logoView get() = logo
        var logoUrl = ""
        /** Lo sfondo del titolo del carosello: il dettaglio lo tiene uguale. */
        var backdropUrl = ""
        private val advance = object : Runnable {
            override fun run() {
                if (state.trailerPlaying || dots.hasFocus()) { frame.postDelayed(this, 3_000); return }
                show(index + 1)
                frame.postDelayed(this, carouselMs())
            }
        }

        init {
            frame.clipChildren = false
            card.clipToOutline = true
            card.outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setRect(0, 0, view.width, view.height)
            }
            // Come in Nuvio: l'immagine sta a destra e sfuma a sinistra e in basso, non riempie tutto lo schermo.
            card.addView(image, FrameLayout.LayoutParams((c.resources.displayMetrics.widthPixels * 0.62f).toInt(), MATCH, Gravity.END))
            card.addView(View(c).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xE6000000.toInt(), 0x66000000, Color.TRANSPARENT),
                )
            }, FrameLayout.LayoutParams(MATCH, MATCH))
            text = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                clipToPadding = false
                // Margine per il focus ingrandito dei pulsanti e per il contorno dei pallini (che sporgono di 10 dp a sinistra):
                // prima i pallini uscivano dal blocco e il loro contorno col focus veniva tagliato a sinistra.
                setPadding(dp(TEXT_PAD_LEFT), dp(8), dp(8), dp(8))
                addView(title, LinearLayout.LayoutParams(dp(760), WRAP).apply { topMargin = dp(4) })
                addView(logo, LinearLayout.LayoutParams(dp(420), dp(LOGO_DP)).apply { topMargin = dp(6) })
                addView(meta, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(12) })
                addView(meta2, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
                addView(subtitle, LinearLayout.LayoutParams(dp(760), subtitle.boxHeight()).apply { topMargin = dp(8) })
                addView(buttons, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(16) })
                addView(dots, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8); leftMargin = -dp(10) })
            }
            card.addView(fade, FrameLayout.LayoutParams(MATCH, MATCH))
            card.addView(text, textParams)
            card.addView(skeleton, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START))
            // «Riprendi» se il titolo è tra quelli in sospeso, altrimenti «Riproduci»: apre la ripresa o il dettaglio.
            buttons.addView(playPill.also { it.bannerKeys() })
            // I tre puntini: il menu del titolo (dettagli, libreria, visto).
            buttons.addView(c.glassRound(R.drawable.ic_more_vert, c.getString(R.string.more_options), 46) {
                picks().getOrNull(index)?.source?.let { actions.rowMenu(RowType.BANNER, null, title = it) }
            }.also { it.bannerKeys(); (it.layoutParams as LinearLayout.LayoutParams).leftMargin = dp(16) })
            val ring = GradientDrawable().apply { cornerRadius = c.dp(16f).toFloat(); setStroke(c.dp(2), Color.WHITE); setColor(0x26FFFFFF) }
            dots.setOnFocusChangeListener { v, has -> v.background = if (has) ring else null; if (has) actions.onHero(null); drawDots() }
            dots.setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { restart(); show(index + 1); true }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { restart(); show(index - 1); true }
                    else -> false
                }
            }
            // Il blocco di logo, dati, trama e pulsanti non deve uscire dall'area sicura in alto (sulle TV con overscan il bordo è tagliato).
            text.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> text.post { fitText() } }
            card.isFocusable = false
            card.flat = true
            frame.addView(card)
            frame.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { bottomMargin = c.dp(12) }
        }

        private fun picks() = state.banner

        /**
         * Tiene logo, dati, trama e pulsanti sotto l'area sicura in alto (72 px su 1080, come l'Home): sulle TV con overscan, con lo
         * zoom dell'interfaccia o con il testo di sistema grande prima il logo finiva oltre il bordo e si vedeva tagliato. Prima
         * rimpicciolisce il logo (fino a [LOGO_MIN_DP]), poi, se non basta, riduce tutto il blocco tenendo fermo il bordo in basso.
         */
        private fun fitText() {
            if (text.height == 0 || text.visibility != View.VISIBLE) return
            val safeTop = (itemView.resources.displayMetrics.heightPixels * 72 / 1080f).toInt()
            val avail = text.bottom - safeTop
            if (avail <= 0) return
            val overflow = text.height - avail
            if (logo.visibility == View.VISIBLE) {
                val lp = logo.layoutParams as LinearLayout.LayoutParams
                val want = (lp.height - overflow).coerceIn(dp(LOGO_MIN_DP), dp(LOGO_DP))
                if (want != lp.height) { lp.height = want; logo.layoutParams = lp; return }
            }
            val s = if (overflow > 0) avail.toFloat() / text.height else 1f
            text.pivotX = 0f
            text.pivotY = text.height.toFloat()
            if (text.scaleX != s) { text.scaleX = s; text.scaleY = s }
        }

        /** OK tenuto premuto apre il menu della riga; il focus sul carosello toglie lo sfondo dinamico. */
        private fun View.bannerKeys() {
            setOnLongClickListener { picks().getOrNull(index)?.source?.let { actions.rowMenu(RowType.BANNER, null, title = it) }; true }
            val prev = onFocusChangeListener
            setOnFocusChangeListener { v, has -> prev?.onFocusChange(v, has); if (has) actions.onHero(null) }
        }

        override fun bind() {
            fade.visibility = View.VISIBLE
            // Lo sfondo del carosello è alto quanto il trailer (82% dello schermo) e sfuma in basso nelle righe; la riga resta alta come il banner (margine negativo).
            frame.fadeFraction = 0.2f
            frame.fadeBottom = true
            val screenH = itemView.resources.displayMetrics.heightPixels
            val h = (screenH * state.layout.bannerHeight).toInt()
            val full = maxOf(h, (screenH * 0.82f).toInt())
            val extra = full - h
            card.layoutParams = FrameLayout.LayoutParams(MATCH, full)
            (frame.layoutParams as? RecyclerView.LayoutParams)?.let { lp -> val m = c0.dp(12) - extra; if (lp.bottomMargin != m) { lp.bottomMargin = m; frame.requestLayout() } }
            // Il testo resta sopra la parte che sfuma.
            textParams.setMargins(state.inset - dp(TEXT_PAD_LEFT), 0, 0, (h * 0.03f).toInt() + extra)
            card.updateViewLayout(text, textParams)
            (skeleton.layoutParams as FrameLayout.LayoutParams).let { it.setMargins(state.inset, 0, 0, (h * 0.03f).toInt() + extra + dp(40)); skeleton.layoutParams = it }
            show(index)
            restart()
        }

        override fun unbind() { frame.removeCallbacks(advance) }

        private fun restart() {
            frame.removeCallbacks(advance)
            frame.postDelayed(advance, carouselMs())
        }

        private fun show(i: Int) {
            val picks = picks()
            val empty = picks.isEmpty()
            skeleton.visibility = if (empty) View.VISIBLE else View.GONE
            text.visibility = if (empty) View.INVISIBLE else View.VISIBLE
            if (empty) { backdropUrl = ""; logoUrl = ""; return }
            index = (i + picks.size) % picks.size
            val pick = picks[index]
            backdropUrl = pick.backdrop
            title.text = pick.title
            val key = pick.source?.let { "${it.type}:${it.id}:${it.imdbId}" } ?: pick.title
            if (key != notified) { notified = key; actions.onBannerPick(pick.source) }
            // Il logo del titolo, quando c'è (come Nuvio); altrimenti, o se non si carica, il nome in grande.
            if (pick.logo.isNotEmpty()) {
                if (logoUrl != pick.logo) {
                    logoUrl = pick.logo
                    logo.visibility = View.VISIBLE
                    title.visibility = View.GONE
                    logo.load(pick.logo) {
                        crossfade(true)
                        listener(onError = { _, _ -> if (logoUrl == pick.logo) { logoUrl = ""; logo.visibility = View.GONE; title.visibility = View.VISIBLE } })
                    }
                }
            } else {
                logoUrl = ""
                logo.visibility = View.GONE
                title.visibility = View.VISIBLE
            }
            subtitle.setText(pick.subtitle)
            val resumable = pick.source?.let { tt -> state.continueItems.any { it.tmdbId == tt.id } } == true
            playPill.setPillText(itemView.context.getString(if (resumable) R.string.resume else R.string.detail_play))
            if (pick.meta.size >= 4) { meta.set(pick.meta.take(3)); meta2.set(listOf(pick.meta[3]), pick.imdb, pick.tmdb, pick.certification) } else { meta.set(pick.meta, pick.imdb, pick.tmdb, pick.certification); meta2.set(emptyList()) }
            if (image.tag != pick.backdrop) {
                image.tag = pick.backdrop
                image.load(pick.backdrop) {
                    crossfade(true)
                    allowHardware(false)
                    listener(onSuccess = { _, r -> (r.image as? coil3.BitmapImage)?.bitmap?.let(actions::onBannerImage) })
                }
            }
            drawDots()
        }

        private fun drawDots() {
            val n = picks().size
            val focused = dots.hasFocus() || dots.isFocused
            if (dots.childCount != n) {
                dots.removeAllViews()
                repeat(n) { dots.addView(View(itemView.context), LinearLayout.LayoutParams(dp(8), dp(8)).apply { rightMargin = dp(6) }) }
            }
            for (d in 0 until n) {
                val v = dots.getChildAt(d)
                v.background = GradientDrawable().apply { cornerRadius = dp(4f).toFloat(); setColor(if (d == index) Color.WHITE else if (focused) 0x99FFFFFF.toInt() else 0x66FFFFFF) }
                (v.layoutParams as LinearLayout.LayoutParams).let { lp -> val w = dp(if (d == index) 22 else 8); if (lp.width != w) { lp.width = w; v.layoutParams = lp } }
            }
        }
    }

    // ------------------------------------------------------------------ film e serie (TMDB)

    /** Riga di locandine: una per titolo, OK apre il dettaglio. */
    private val titleViews = java.util.WeakHashMap<LinearLayout, android.widget.TextView>()

    inner class PosterHolder(c: Context, private val type: RowType, private val titleText: () -> String, private val items: () -> List<Title>) :
        RowHolder(LinearLayout(c)) {
        private val list = RecyclerView(c).apply {
            // Vuoto (in caricamento o senza dati) non deve prendere il focus: sarebbe un focus invisibile; i suoi elementi sì.
            isFocusable = false
            layoutManager = LinearLayoutManager(c, LinearLayoutManager.HORIZONTAL, false)
            clipChildren = false
            clipToPadding = false
            setPadding(state.inset, dp(10), state.inset, dp(14))
            itemAnimator = null
        }
        private val posters = PostersAdapter()

        init {
            list.adapter = posters
            titledText(itemView as LinearLayout, titleText(), 0, list)
        }

        override fun bind() {
            titleViews[itemView as LinearLayout]?.text = titleText()
            posters.items = items()
        }

        /** In Film e Serie l'ultima card della riga è «Vedi tutto» (il catalogo completo). */
        private val seeAll get() = state.seeAll?.takeIf { HomeLayouts.RECS.indexOf(type) >= 0 }

        inner class PostersAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            var items: List<Title> = emptyList()
                set(v) {
                    if (v == field) return
                    field = v
                    notifyDataSetChanged()
                }
            override fun getItemCount() = items.size + if (seeAll != null && items.isNotEmpty()) 1 else 0
            override fun getItemViewType(position: Int) = if (position >= items.size) 1 else 0
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
                if (viewType == 1) SeeAllCard(parent.context) else PosterCard(parent.context)
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) { if (holder is PosterCard) holder.bind(items[position]) }
        }

        inner class SeeAllCard(c: Context) : RecyclerView.ViewHolder(it.ron1n.tvos.ui.GlassButton(c, 12f)) {
            init {
                val frame = itemView as it.ron1n.tvos.ui.GlassButton
                val txt = c.label(c.getString(R.string.see_all), 16f, bold = true).apply { gravity = Gravity.CENTER; setShadowLayer(0f, 0f, 0f, 0) }
                val icon = ImageView(c).apply { setImageResource(R.drawable.ic_chevron_right) }
                frame.addView(LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                    addView(icon, LinearLayout.LayoutParams(c.dp(30), c.dp(30)))
                    addView(txt, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = c.dp(6) })
                }, FrameLayout.LayoutParams(MATCH, MATCH))
                frame.focusScale(1.06f)
                val prev = frame.onFocusChangeListener
                frame.setOnFocusChangeListener { v, has ->
                    prev?.onFocusChange(v, has)
                    txt.setTextColor(it.ron1n.tvos.ui.Tv.ink(has)); icon.imageTintList = android.content.res.ColorStateList.valueOf(it.ron1n.tvos.ui.Tv.ink(has)); v.invalidate()
                    if (has) actions.onHero(HeroInfo(c.getString(R.string.see_all)))
                }
                frame.contentDescription = c.getString(R.string.see_all)
                frame.layoutParams = RecyclerView.LayoutParams(c.dp(POSTER_W), c.dp(POSTER_H)).apply { rightMargin = c.dp(16) }
                frame.setOnClickListener { seeAll?.invoke(HomeLayouts.RECS.indexOf(type)) }
            }
        }

        /** Locandina senza cornice (ADR 0032); col focus si allarga o si ingrandisce, e aggiorna lo sfondo. */
        inner class PosterCard(c: Context) : RecyclerView.ViewHolder(FrameLayout(c)) {
            private val frame = itemView as FrameLayout
            private val image = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            private val name = c.label(sizeSp = 15f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; visibility = View.GONE }
            private val shade = View(c).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.TRANSPARENT, 0xCC000000.toInt()))
                visibility = View.GONE
            }
            private var title: Title? = null
            private val normalW = c.dp(POSTER_W)

            init {
                frame.layoutParams = RecyclerView.LayoutParams(normalW, c.dp(POSTER_H)).apply { rightMargin = c.dp(16) }
                frame.setBackgroundColor(0x1FFFFFFF)
                frame.rounded(12f)
                frame.addView(image, FrameLayout.LayoutParams(MATCH, MATCH))
                frame.addView(shade, FrameLayout.LayoutParams(MATCH, c.dp(70), Gravity.BOTTOM))
                frame.addView(name, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(c.dp(14), 0, c.dp(14), c.dp(12)) })
                frame.posterFocus({ state.focusStyle }, normalW, c.dp(POSTER_H * 16 / 9), { state.cardDelayMs }) { wide -> showWide(wide) }
                val prev = frame.onFocusChangeListener
                frame.setOnFocusChangeListener { v, has -> prev?.onFocusChange(v, has); if (has) title?.let { actions.onHero(hero(it)) } }
                frame.setOnClickListener { title?.let(actions::openTitle) }
                frame.setOnLongClickListener { actions.rowMenu(type, null, title = title); true }
            }

            /** Allargata mostra lo sfondo del titolo col nome; stretta torna la locandina. */
            private fun showWide(wide: Boolean) {
                val t = title ?: return
                val useWide = wide && t.backdrop.isNotEmpty()
                image.load(if (useWide) t.backdrop else t.poster) { crossfade(true) }
                // Estesa non si ripete il nome: l'hero sopra lo mostra già.
                name.visibility = View.GONE
                shade.visibility = View.GONE
            }

            fun bind(t: Title) {
                title = t
                frame.contentDescription = t.name
                name.text = t.name
                frame.resetPosterWidth(normalW)
                showWide(false)
            }
        }
    }

    /** I dati di un titolo per lo sfondo dinamico. */
    private fun hero(t: Title) = HeroInfo(
        name = t.name,
        meta = listOfNotNull(
            ctx.getString(if (t.type == MediaType.MOVIE) R.string.kind_movie else R.string.kind_series),
            t.year.ifEmpty { null },
            t.rating.takeIf { it > 0 }?.let { "★ %.1f".format(it) },
        ).joinToString("  ·  "),
        overview = t.overview, backdrop = t.backdrop, title = t,
    )

    /** Focus delle card orizzontali (continua, in arrivo, canali, app): sempre stile Apple, con il filo bianco. */
    private fun View.cardFocus(onFocus: () -> Unit) {
        posterFocus({ FocusStyle.APPLE }, 0, 0)
        val prev = onFocusChangeListener
        setOnFocusChangeListener { v, has -> prev?.onFocusChange(v, has); if (has) onFocus() }
    }

    // ------------------------------------------------------------------ canali preferiti e in onda ora

    /** «Canali preferiti» (logo e nome) o «In onda ora» (prima le partite e gli episodi in corso, poi i canali col programma e quanto è avanzato). OK apre il live. */
    inner class ChannelsHolder(c: Context, private val onAir: Boolean) : RowHolder(LinearLayout(c)) {
        private val box = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(state.inset, dp(10), state.inset, dp(14)) }

        init {
            val scroll = it.ron1n.tvos.ui.InsetHorizontalScrollView(c, state.inset).apply { addView(box) }
            titled(itemView as LinearLayout, if (onAir) R.string.row_on_air else R.string.row_channels, scroll)
        }

        override fun bind() {
            val c = itemView.context
            box.removeAllViews()
            if (onAir) {
                state.schedule.liveMatches.forEach { box.addView(matchCard(c, it), eventSize(c)) }
                state.schedule.liveEpisodes.forEach { e -> box.addView(episodeCard(c, e.item, e).apply { rowLongPress() }, eventSize(c)) }
            }
            val items = if (onAir) state.onAirChannels else state.channelsFav.map { it to null }
            val list = items.map { it.first }
            items.forEachIndexed { i, (ch, now) ->
                val card = FrameLayout(c).apply { background = GradientDrawable().apply { cornerRadius = c.dp(12f).toFloat(); setColor(0x24FFFFFF) }; rounded(12f) }
                card.addView(LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(c.dp(14), c.dp(10), c.dp(14), c.dp(10))
                    addView(LinearLayout(c).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        addView(ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; if (ch.logo.isNotEmpty()) load(ch.logo) }, LinearLayout.LayoutParams(c.dp(52), c.dp(36)))
                        addView(c.label(ch.name, 14f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = c.dp(10) })
                    })
                    if (onAir) {
                        addView(c.label(now?.title ?: c.getString(R.string.iptv_no_guide), 13f, color = Palette.TEXT_DIM).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END },
                            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = c.dp(8) })
                        if (now != null) {
                            // Quanto del programma è già andato: due barre in proporzione (riempita e vuota).
                            val frac = ((System.currentTimeMillis() - now.startMs).toFloat() / (now.endMs - now.startMs)).coerceIn(0.02f, 1f)
                            addView(LinearLayout(c).apply {
                                orientation = LinearLayout.HORIZONTAL
                                background = GradientDrawable().apply { cornerRadius = c.dp(2f).toFloat(); setColor(0x33FFFFFF) }
                                addView(View(c).apply { background = GradientDrawable().apply { cornerRadius = c.dp(2f).toFloat(); setColor(0xFFFFFFFF.toInt()) } }, LinearLayout.LayoutParams(0, MATCH, frac))
                                addView(View(c), LinearLayout.LayoutParams(0, MATCH, 1f - frac))
                            }, LinearLayout.LayoutParams(MATCH, c.dp(4)).apply { topMargin = c.dp(8) })
                        }
                    }
                })
                card.contentDescription = ch.name
                card.cardFocus {
                    val hm = SimpleDateFormat("HH:mm", Locale.getDefault())
                    actions.onHero(HeroInfo(ch.name, now?.let { "${hm.format(Date(it.startMs))} – ${hm.format(Date(it.endMs))}" }.orEmpty(), now?.title.orEmpty()))
                }
                card.setOnClickListener { actions.openChannel(list, i) }
                card.rowLongPress()
                box.addView(card, LinearLayout.LayoutParams(c.dp(if (onAir) 240 else 190), c.dp(if (onAir) 112 else 64)).apply { rightMargin = c.dp(14) })
            }
        }
    }

    // ------------------------------------------------------------------ in arrivo

    /** «In arrivo» (episodi, film e partite, nell'ordine dei giorni) o, con [fresh], «Nuovi episodi». OK apre il dettaglio. */
    inner class UpcomingHolder(c: Context, private val fresh: Boolean) : RowHolder(LinearLayout(c)) {
        private val box = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(state.inset, dp(10), state.inset, dp(14)) }

        init {
            val scroll = it.ron1n.tvos.ui.InsetHorizontalScrollView(c, state.inset).apply { addView(box) }
            titled(itemView as LinearLayout, if (fresh) R.string.row_new_episodes else R.string.row_upcoming, scroll)
        }

        override fun bind() {
            val c = itemView.context
            box.removeAllViews()
            val s = state.schedule
            val cards: List<Pair<String, () -> View>> = if (fresh) s.newEpisodes.map { u -> u.date to { episodeCard(c, u).apply { rowLongPress() } } }
            else (s.upcoming.map { u -> u.date to { episodeCard(c, u).apply { rowLongPress() } } } +
                s.upcomingMatches.map { m -> it.ron1n.tvos.sport.MatchUi.dayKey(m) to { matchCard(c, m) } }).sortedBy { it.first }
            cards.forEach { (_, view) -> box.addView(view(), eventSize(c)) }
        }
    }

    private fun eventSize(c: Context) = LinearLayout.LayoutParams(c.dp(CONTINUE_W), c.dp(CONTINUE_H)).apply { rightMargin = c.dp(14) }

    /** La copertina della serie con stagione, episodio e data; in onda ([live]) l'orario del programma e OK apre il canale. */
    private fun episodeCard(c: Context, u: it.ron1n.tvos.content.UpcomingItem, live: LiveEpisode? = null): View {
        val card = FrameLayout(c).apply { setBackgroundColor(0x1FFFFFFF); rounded(12f) }
        card.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; load(u.title.backdrop.ifEmpty { u.title.poster }) }, FrameLayout.LayoutParams(MATCH, MATCH))
        card.addView(View(c).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.TRANSPARENT, 0xE6000000.toInt())) }, FrameLayout.LayoutParams(MATCH, c.dp(70), Gravity.BOTTOM))
        // In basso sempre stagione, episodio e data; «Nuovo» è un'etichetta in alto a destra (prima stava al posto della data).
        val date = if (live != null) "${it.ron1n.tvos.sport.MatchUi.hm(live.program.startMs)} – ${it.ron1n.tvos.sport.MatchUi.hm(live.program.endMs)}"
        else runCatching { SimpleDateFormat("d MMM", Locale.getDefault()).format(SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(u.date)!!) }.getOrDefault(u.date)
        val when_ = listOf(if (u.season < 0) c.getString(R.string.cal_film) else "S${u.season} E${u.episode}", date).filter { it.isNotEmpty() }.joinToString(" · ")
        card.addView(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(c.label(u.title.name, 15f, bold = true).apply { maxLines = 1 })
            addView(c.label(when_, 12f, color = Palette.TEXT_DIM))
        }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(c.dp(12), 0, c.dp(12), c.dp(10)) })
        // Ogni episodio nuovo (uscito o in uscita) ha l'etichetta «Nuovo», in onda «Live»; i film in uscita no.
        val chip = if (live != null) c.chip(c.getString(R.string.sport_live).uppercase(), color = Color.WHITE, fill = Palette.LIVE)
        else if (u.season >= 0) c.chip(c.getString(R.string.upcoming_new).uppercase(), color = 0xFF0B2A1A.toInt(), fill = 0xFF6EE7A8.toInt()) else null
        if (chip != null) card.addView(chip, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, c.dp(10), c.dp(10), 0) })
        card.contentDescription = if (u.season < 0) u.title.name else "${u.title.name} S${u.season}E${u.episode}"
        card.cardFocus { actions.onHero(hero(u.title)) }
        card.setOnClickListener { if (live != null) actions.openLiveEpisode(live) else actions.openTitle(u.title) }
        return card
    }

    /**
     * L'hero di una partita: sullo sfondo i colori delle due squadre (come la card); competizione, giorno e ora, stadio; in diretta il
     * risultato e il minuto, prima il conto alla rovescia; sotto la classifica delle squadre (quando ESPN la dà).
     */
    private fun matchHero(c: Context, m: it.ron1n.tvos.widgets.Match): HeroInfo {
        val bg = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xFF0B0C10.toInt(), SportWidget.shade(m.homeColor, 0xD9), SportWidget.shade(m.awayColor, 0xD9)))
        val now = System.currentTimeMillis()
        val extra = when {
            m.live -> "● ${m.detail.ifEmpty { "LIVE" }}  ·  ${m.homeScore} - ${m.awayScore}"
            m.finished -> "${c.getString(R.string.sport_final)}  ·  ${m.homeScore} - ${m.awayScore}"
            m.startMs > now -> { val mins = (m.startMs - now) / 60_000; val d = mins / 1440; val h = mins / 60 % 24
                when { d > 0 -> c.getString(R.string.sw_in_days, d.toInt(), h.toInt()); h > 0 -> c.getString(R.string.sw_in_hours, h.toInt()); else -> c.getString(R.string.sw_in_minutes, mins.toInt()) } }
            else -> ""
        }
        val table = state.footballTable
        fun standing(team: String) = table.entries.firstOrNull { (k, _) -> k.contains(team, true) || team.contains(k, true) }?.value
        val lines = listOf(m.home, m.away).mapNotNull { t -> standing(t)?.let { s -> c.getString(R.string.hero_standing, t, s.rank, s.points, s.wins, s.draws, s.losses) } }
        return HeroInfo("${m.home} – ${m.away}", parts = listOf(m.league, it.ron1n.tvos.sport.MatchUi.whenText(c, m), m.venue).filter { s -> s.isNotEmpty() },
            extra = extra, overview = lines.joinToString("\n"), backdropDrawable = bg, match = m)
    }

    /** Una partita della squadra del cuore in «In arrivo» o «In onda ora»: la card della pagina Sport; OK apre i canali dove vederla. */
    private fun matchCard(c: Context, m: it.ron1n.tvos.widgets.Match): View {
        val card = it.ron1n.tvos.sport.MatchUi.card(c, m, state.footballTeams) { actions.openMatch(it) }
        val prev = card.onFocusChangeListener
        card.setOnFocusChangeListener { v, has ->
            prev?.onFocusChange(v, has)
            if (has) actions.onHero(matchHero(c, m))
        }
        return card
    }

    // ------------------------------------------------------------------ orologio grande


    // ------------------------------------------------------------------ app

    inner class AppsHolder(c: Context) : RowHolder(LinearLayout(c)) {
        private val list = RecyclerView(c).apply {
            // Vuoto (in caricamento o senza dati) non deve prendere il focus: sarebbe un focus invisibile; i suoi elementi sì.
            isFocusable = false
            layoutManager = LinearLayoutManager(c, LinearLayoutManager.HORIZONTAL, false)
            clipChildren = false
            clipToPadding = false
            setPadding(state.inset, dp(10), state.inset, dp(14))
            itemAnimator = null
        }
        private val tiles = TilesAdapter()

        init {
            list.adapter = tiles
            titled(itemView as LinearLayout, R.string.row_apps, list)
        }

        override fun bind() {
            tiles.items = state.dock.map { Tile.App(it) } + Tile.AllApps + Tile.Settings
        }
    }

    sealed interface Tile {
        data class App(val app: AppEntry) : Tile
        data object AllApps : Tile
        data object Settings : Tile
    }

    inner class TilesAdapter : RecyclerView.Adapter<TilesAdapter.TileHolder>() {
        var items: List<Tile> = emptyList()
            set(v) {
                if (v == field) return
                field = v
                notifyDataSetChanged()
            }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = TileHolder(parent.context)

        override fun onBindViewHolder(holder: TileHolder, position: Int) = holder.bind(items[position])

        inner class TileHolder(c: Context) : RecyclerView.ViewHolder(FrameLayout(c)) {
            private val frame = itemView as FrameLayout
            private val banner = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            private val icon = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            private val name = c.label(sizeSp = 13f).apply { gravity = Gravity.CENTER; maxLines = 1 }
            private var tile: Tile? = null

            init {
                frame.layoutParams = RecyclerView.LayoutParams(c.dp(TILE_W), c.dp(TILE_H)).apply { rightMargin = c.dp(16) }
                frame.background = GradientDrawable().apply { cornerRadius = c.dp(12f).toFloat(); setColor(0x24FFFFFF) }
                frame.rounded(12f)
                frame.addView(banner, FrameLayout.LayoutParams(MATCH, MATCH))
                frame.addView(icon, FrameLayout.LayoutParams(c.dp(44), c.dp(44), Gravity.CENTER).apply { bottomMargin = c.dp(14) })
                frame.addView(name, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply {
                    setMargins(c.dp(8), 0, c.dp(8), c.dp(10))
                })
                frame.cardFocus { actions.onHero(HeroInfo(frame.contentDescription?.toString().orEmpty())) }
                frame.setOnClickListener {
                    when (val t = tile) {
                        is Tile.App -> actions.openApp(t.app)
                        Tile.AllApps -> actions.openAllApps()
                        Tile.Settings -> actions.openSettings()
                        null -> Unit
                    }
                }
                frame.setOnLongClickListener {
                    actions.rowMenu(RowType.APPS, (tile as? Tile.App)?.app)
                    true
                }
            }

            fun bind(t: Tile) {
                tile = t
                val c = itemView.context
                when (t) {
                    is Tile.App -> {
                        val hasBanner = t.app.banner != null
                        banner.setImageDrawable(t.app.banner)
                        banner.visibility = if (hasBanner) View.VISIBLE else View.GONE
                        icon.setImageDrawable(if (hasBanner) null else t.app.icon)
                        icon.visibility = if (hasBanner) View.GONE else View.VISIBLE
                        name.text = if (hasBanner) "" else t.app.label
                        frame.contentDescription = t.app.label
                    }
                    Tile.AllApps, Tile.Settings -> {
                        banner.visibility = View.GONE
                        icon.visibility = View.VISIBLE
                        icon.setImageResource(if (t == Tile.AllApps) R.drawable.ic_apps else R.drawable.ic_settings)
                        name.setText(if (t == Tile.AllApps) R.string.all_apps else R.string.settings)
                        frame.contentDescription = name.text
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ widget


    // ------------------------------------------------------------------ continua a guardare

    inner class ContinueHolder(c: Context) : RowHolder(LinearLayout(c)) {
        private val box = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(state.inset, dp(10), state.inset, dp(14))
        }

        init {
            val scroll = it.ron1n.tvos.ui.InsetHorizontalScrollView(c, state.inset).apply {
                isFocusable = false
                isHorizontalScrollBarEnabled = false
                clipChildren = false
                clipToPadding = false
                addView(box)
            }
            titled(itemView as LinearLayout, R.string.row_continue, scroll)
        }

        private var lastItems: List<it.ron1n.tvos.player.WatchEntry>? = null
        private var lastLoading = false

        override fun bind() {
            val c = itemView.context
            // Se i dati sono gli stessi non si ricostruiscono le card: tornando dalla Home il focus non si perde e non si riprende due volte (l'hero non lampeggia).
            if (box.childCount > 0 && state.continueItems == lastItems && state.continueLoading == lastLoading) return
            lastItems = state.continueItems; lastLoading = state.continueLoading
            box.removeAllViews()
            if (state.continueItems.isEmpty() && state.continueLoading) {
                repeat(4) { box.addView(SkeletonView(c, 12f), LinearLayout.LayoutParams(c.dp(CONTINUE_W), c.dp(CONTINUE_H)).apply { rightMargin = c.dp(14) }) }
                return
            }
            state.continueItems.forEach { e ->
                val card = FrameLayout(c).apply { setBackgroundColor(0x1FFFFFFF); rounded(12f) }
                card.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; load(e.backdrop) },
                    FrameLayout.LayoutParams(MATCH, MATCH))
                card.addView(View(c).apply {
                    background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.TRANSPARENT, 0xE6000000.toInt()))
                }, FrameLayout.LayoutParams(MATCH, c.dp(64), Gravity.BOTTOM))
                // Il nome della serie (o del film) e, per gli episodi, stagione ed episodio: questi restano anche col focus.
                val name = c.label(e.show.ifEmpty { e.title }, 15f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
                val nameBox = LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(name)
                    if (e.isEpisode) addView(c.label(c.getString(R.string.detail_season, e.season) + " · " + c.getString(R.string.detail_episode_n, e.episode), 12f, bold = true, color = Palette.TEXT_DIM).apply { maxLines = 1 })
                }
                card.addView(nameBox, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(c.dp(14), 0, c.dp(14), c.dp(24)) })
                // In alto a sinistra la fonte salvata: l'emoji del fornitore (🏮 AnimeUnity) o, senza, le sue iniziali; un torrent sempre 🧲
                // (il player lo legge dal server locale del motore torrent).
                val torrentSrc = e.url.startsWith("http://127.0.0.1") || e.url.startsWith("http://localhost") || e.url.startsWith("magnet:")
                (if (torrentSrc) "🧲" else providerMark(e.addon))?.let { mark ->
                    // Solo l'icona, senza cerchio dietro; un'ombra la tiene leggibile su qualsiasi immagine.
                    // Più piccola (0.20.2) e con un po' di spazio sotto: prima l'emoji e la sua ombra erano tagliate in basso.
                    card.addView(c.label(mark, if (mark.any { ch -> ch.isLetterOrDigit() }) 11f else 14f, bold = true).apply {
                        gravity = Gravity.CENTER; includeFontPadding = true; setPadding(c.dp(3), c.dp(2), c.dp(3), c.dp(5))
                        setShadowLayer(c.dp(3).toFloat(), 0f, c.dp(1).toFloat(), 0xCC000000.toInt())
                        contentDescription = e.addon
                    }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START).apply { setMargins(c.dp(9), c.dp(8), 0, 0) })
                }
                // Come Nuvio: quanto manca in un'etichetta in alto a destra.
                card.addView(c.chip(if (e.positionMs > 0) c.getString(R.string.minutes_left, e.minutesLeft) else c.getString(R.string.next_episode), fill = 0xB3000000.toInt()),
                    FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, c.dp(10), c.dp(10), 0) })
                // Quanto si è visto: una barra in evidenza, staccata dal bordo (con la card in focus e ingrandita il bordo non si vedeva), con il binario sotto.
                if (e.durationMs > 0 && e.positionMs > 0) {
                    val inset = c.dp(14)
                    val trackW = c.dp(CONTINUE_W) - 2 * inset
                    card.addView(View(c).apply { background = GradientDrawable().apply { cornerRadius = c.dp(4f).toFloat(); setColor(0x66FFFFFF) } },
                        FrameLayout.LayoutParams(trackW, c.dp(6), Gravity.BOTTOM or Gravity.START).apply { setMargins(inset, 0, 0, c.dp(12)) })
                    card.addView(View(c).apply { background = GradientDrawable().apply { cornerRadius = c.dp(4f).toFloat(); setColor(0xFFFFFFFF.toInt()) } },
                        FrameLayout.LayoutParams((trackW * e.fraction).toInt().coerceAtLeast(c.dp(8)), c.dp(6), Gravity.BOTTOM or Gravity.START).apply { setMargins(inset, 0, 0, c.dp(12)) })
                }
                card.cardFocus {
                    // Lo sfondo è quello della serie (o del film), non l'immagine dell'episodio: arriva dal dettaglio.
                    val t = if (e.tmdbId > 0) Title(e.tmdbId, if (e.type == "SERIES") MediaType.SERIES else MediaType.MOVIE, e.show.ifEmpty { e.title }) else null
                    actions.onHero(HeroInfo(e.show.ifEmpty { e.title }, "", "", if (t != null) "" else e.backdrop, title = t, resume = e.takeIf { it.url.isNotEmpty() && it.positionMs > 1 }, episode = if (e.isEpisode) e.season to e.episode else null))
                }
                // Il nome sparisce dalla card quando ha il focus (lo dice già l'hero); stagione ed episodio restano.
                val prevFocus = card.onFocusChangeListener
                card.setOnFocusChangeListener { v, has -> prevFocus?.onFocusChange(v, has); name.animate().alpha(if (has) 0f else 1f).setDuration(120).start() }
                card.contentDescription = e.title
                card.setOnClickListener { actions.openContinue(e) }
                card.rowLongPress(entry = e)
                box.addView(card, LinearLayout.LayoutParams(c.dp(CONTINUE_W), c.dp(CONTINUE_H)).apply { rightMargin = c.dp(14) })
            }
        }
    }

    // ------------------------------------------------------------------ sorgenti

    inner class SourcesHolder(c: Context) : RowHolder(LinearLayout(c)) {
        private val box = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(state.inset, dp(10), state.inset, dp(14))
        }

        init {
            val scroll = it.ron1n.tvos.ui.InsetHorizontalScrollView(c, state.inset).apply {
                isFocusable = false
                isHorizontalScrollBarEnabled = false
                clipChildren = false
                clipToPadding = false
                addView(box)
            }
            titled(itemView as LinearLayout, R.string.row_sources, scroll)
        }

        override fun bind() {
            val c = itemView.context
            box.removeAllViews()
            state.inputs.forEach { input ->
                val tile = FrameLayout(c).apply { background = GradientDrawable().apply { cornerRadius = c.dp(12f).toFloat(); setColor(0x24FFFFFF) }; rounded(12f) }
                tile.addView(LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    addView(ImageView(c).apply { setImageResource(if (input.usb) R.drawable.ic_usb else R.drawable.ic_input) },
                        LinearLayout.LayoutParams(c.dp(36), c.dp(36)))
                    addView(c.label(input.label, 15f, bold = true).apply { maxLines = 1 },
                        LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = c.dp(8) })
                }, FrameLayout.LayoutParams(MATCH, MATCH))
                tile.cardFocus { actions.onHero(HeroInfo(input.label)) }
                tile.setOnClickListener { actions.openInput(input) }
                tile.rowLongPress()
                box.addView(tile, LinearLayout.LayoutParams(c.dp(TILE_W), c.dp(TILE_H)).apply { rightMargin = c.dp(16) })
            }
        }
    }

    companion object {
        /** Margine sinistro del blocco di testo del carosello: contiene i pallini (−10 dp) e il focus ingrandito dei pulsanti. */
        const val TEXT_PAD_LEFT = 16
        /** Altezza del logo nel carosello e il minimo a cui scende per stare nell'area sicura. */
        const val LOGO_DP = 120
        const val LOGO_MIN_DP = 72

        /** Il segno del fornitore: l'emoji con cui inizia il nome (es. «🏮 AnimeUnity»), altrimenti le iniziali (al più due); null senza nome. */
        fun providerMark(name: String): String? {
            val n = name.trim()
            if (n.isEmpty()) return null
            val bi = java.text.BreakIterator.getCharacterInstance().apply { setText(n) }
            val first = n.substring(0, bi.next().coerceAtLeast(1))
            if (!Character.isLetterOrDigit(first.codePointAt(0))) return first
            val words = n.split(' ', '-', '_', '.').filter { w -> w.isNotEmpty() && w[0].isLetterOrDigit() }
            return (if (words.size >= 2) "${words[0][0]}${words[1][0]}" else words.firstOrNull()?.take(2).orEmpty()).uppercase().ifEmpty { null }
        }

        const val TILE_W = 176
        const val TILE_H = 99
        const val WIDGET_H = 150
        const val POSTER_W = 128
        const val POSTER_H = 192
        const val CONTINUE_W = 230
        const val CONTINUE_H = 130

    }
}
