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
import coil3.request.crossfade
import it.ron1n.tvos.R
import it.ron1n.tvos.apps.AppEntry
import it.ron1n.tvos.core.content.Title
import it.ron1n.tvos.sources.Input
import it.ron1n.tvos.ui.FadeFrame
import it.ron1n.tvos.ui.GlassFrame
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.label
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
    var moving: RowType? = null
    /** Titoli veri da TMDB (Fase 2). Vuoti = righe nascoste e banner di prova. */
    var banner: List<BannerPick> = emptyList()
    var movies: List<Title> = emptyList()
    var series: List<Title> = emptyList()
    /** Righe di consigli da un addon: titolo e locandine per ciascuna delle quattro. */
    var recTitles: List<String> = List(4) { "" }
    var recs: List<List<Title>> = List(4) { emptyList() }
    var library: List<Title> = emptyList()
    var channelsFav: List<it.ron1n.tvos.iptv.IptvChannel> = emptyList()
    /** Canali preferiti con il programma in onda (può mancare). */
    var onAir: List<Pair<it.ron1n.tvos.iptv.IptvChannel, it.ron1n.tvos.iptv.EpgEntry?>> = emptyList()
    var upcoming: List<it.ron1n.tvos.content.UpcomingItem> = emptyList()
    /** Cosa riprendere: in sospeso e prossimi episodi. Vuoto = riga nascosta. */
    var continueItems: List<it.ron1n.tvos.player.WatchEntry> = emptyList()
    /** Margine sicuro a sinistra e a destra, in px: le righe scorrono fino al bordo ma partono da qui. */
    var inset: Int = 0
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
    /** Per le cose che arrivano nelle fasi dopo (riprendi, dettaglio, ricerca). */
    fun comingSoon()
    /** OK tenuto premuto su una riga; [app] se era su un'app del dock. */
    fun rowMenu(row: RowType, app: AppEntry?)
}

/** La home come `RecyclerView` verticale di moduli riga (ADR 0013). */
class HomeRowsAdapter(
    private val state: HomeState,
    private val actions: HomeActions,
) : RecyclerView.Adapter<HomeRowsAdapter.RowHolder>() {

    var rows: List<RowType> = emptyList()
        private set

    private var density = 1f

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
                (it != RowType.ON_AIR || state.onAir.isNotEmpty()) && (it != RowType.UPCOMING || state.upcoming.isNotEmpty()) && (it != RowType.CONTINUE || state.continueItems.isNotEmpty())
        }
        if (filtered == rows) return false
        rows = filtered
        notifyDataSetChanged()
        return true
    }

    private fun recIndex(t: RowType) = when (t) { RowType.REC1 -> 0; RowType.REC2 -> 1; RowType.REC3 -> 2; RowType.REC4 -> 3; else -> -1 }

    /** Rilegge i dati di tutte le righe che possono cambiare mentre la home è aperta (non il banner, che ricomincerebbe da capo). */
    fun refreshData() = listOf(
        RowType.CONTINUE, RowType.UPCOMING, RowType.ON_AIR, RowType.CHANNELS, RowType.LIBRARY, RowType.REC1, RowType.REC2, RowType.REC3, RowType.REC4, RowType.MOVIES, RowType.SERIES,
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
        return when (type) {
            RowType.BANNER -> BannerHolder(c)
            RowType.CLOCK -> ClockHolder(c)
            RowType.APPS -> AppsHolder(c)
            RowType.WIDGETS -> WidgetsHolder(c)
            RowType.CONTINUE -> ContinueHolder(c)
            RowType.SOURCES -> SourcesHolder(c)
            RowType.MOVIES -> PosterHolder(c, RowType.MOVIES, { c.getString(R.string.row_movies) }) { state.movies }
            RowType.SERIES -> PosterHolder(c, RowType.SERIES, { c.getString(R.string.row_series) }) { state.series }
            RowType.CHANNELS -> ChannelsHolder(c, onAir = false)
            RowType.ON_AIR -> ChannelsHolder(c, onAir = true)
            RowType.UPCOMING -> UpcomingHolder(c)
            RowType.LIBRARY -> PosterHolder(c, RowType.LIBRARY, { c.getString(R.string.row_library) }) { state.library }
            RowType.REC1, RowType.REC2, RowType.REC3, RowType.REC4 -> {
                val i = recIndex(type)
                PosterHolder(c, type, { state.recTitles[i] }) { state.recs[i] }
            }
        }
    }

    override fun onBindViewHolder(holder: RowHolder, position: Int) {
        holder.bind()
        val moving = state.moving == rows[position]
        holder.itemView.alpha = if (state.moving != null && !moving) 0.45f else 1f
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
        fun View.rowLongPress(app: AppEntry? = null) = setOnLongClickListener {
            if (bindingAdapterPosition >= 0) actions.rowMenu(row, app)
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
        setPadding(0, dp(6), 0, dp(10))
        layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
        addView(c.label(text ?: c.getString(title), 18f, bold = true, color = Palette.TEXT_DIM).also { titleViews[root] = it }, LinearLayout.LayoutParams(WRAP, WRAP).apply {
            leftMargin = state.inset
            bottomMargin = dp(2)
        })
        addView(content)
    }

    // ------------------------------------------------------------------ banner

    inner class BannerHolder(c: Context) : RowHolder(FadeFrame(c)) {
        private val frame = itemView as FadeFrame
        private val card = GlassFrame(c, 22f)
        private val image = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        private val kicker = c.label(c.getString(R.string.now_playing), 16f, bold = true, color = 0xFFFFA726.toInt())
        private val title = c.label(sizeSp = 34f, bold = true)
        private val buttons = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false }
        private val subtitle = c.label(sizeSp = 16f, color = Palette.TEXT_DIM)
        private val dots = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        private val fade = View(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.TRANSPARENT, 0x40000000, 0x99000000.toInt()))
        }
        private val textParams = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START)
        private var radius = 22f
        private var index = 0
        private val advance = object : Runnable {
            override fun run() {
                show(index + 1)
                frame.postDelayed(this, CAROUSEL_MS)
            }
        }

        init {
            frame.clipChildren = false
            card.clipToOutline = true
            card.outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, view.dp(radius).toFloat())
            }
            card.addView(image, FrameLayout.LayoutParams(MATCH, MATCH))
            card.addView(View(c).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xE6000000.toInt(), 0x66000000, Color.TRANSPARENT),
                )
            }, FrameLayout.LayoutParams(MATCH, MATCH))
            val text = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                clipToPadding = false
                setPadding(dp(8), dp(8), dp(8), dp(8))  // margine per il focus ingrandito dei pulsanti
                addView(kicker)
                addView(title, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) })
                addView(subtitle, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })
                addView(buttons, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(16) })
                addView(dots, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(16) })
            }
            // Nel template il banner va da bordo a bordo e sfuma in basso nello sfondo, come la Top Shelf.
            card.addView(fade, FrameLayout.LayoutParams(MATCH, MATCH))
            card.addView(text, textParams)
            buttons.addView(pill(c, R.string.resume, primary = true) { actions.comingSoon() }, LinearLayout.LayoutParams(WRAP, dp(44)))
            buttons.addView(pill(c, R.string.more_info, primary = false) { picks()[index].source?.let(actions::openTitle) ?: actions.comingSoon() },
                LinearLayout.LayoutParams(WRAP, dp(44)).apply { leftMargin = dp(14) })
            card.focusScale(1.02f)
            card.rowLongPress()
            card.setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { restart(); show(index + 1); true }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { restart(); show(index - 1); true }
                    else -> false
                }
            }
            frame.addView(card)
            frame.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { bottomMargin = c.dp(12) }
        }

        /** Pulsante a pillola: pieno (Riprendi) o trasparente con bordo (Altre info). */
        private fun picks() = state.banner.ifEmpty { BannerPicks.DEMO }

        private fun pill(c: Context, text: Int, primary: Boolean, onClick: () -> Unit): View {
            val v = c.label(c.getString(text), 17f, bold = true, color = Palette.TEXT).apply {
                gravity = Gravity.CENTER
                setPadding(dp(26), 0, dp(26), 0)
            }
            // Pulsanti come in tvOS: grigio traslucido; col focus riquadro chiaro, testo scuro, ingrandito e con ombra.
            fun bg(focused: Boolean) = GradientDrawable().apply {
                cornerRadius = dp(14f).toFloat()
                setColor(if (focused) 0xFFECECEC.toInt() else if (primary) 0xA6707070.toInt() else 0x80555555.toInt())
            }
            v.background = bg(false)
            v.focusScale(1.12f)
            val prev = v.onFocusChangeListener
            v.setOnFocusChangeListener { x, has ->
                prev?.onFocusChange(x, has)
                x.background = bg(has)
                (x as TextView).setTextColor(if (has) 0xFF101218.toInt() else Palette.TEXT)
            }
            v.setOnClickListener { onClick() }
            v.setOnLongClickListener { actions.rowMenu(RowType.BANNER, null); true }
            return v
        }

        override fun bind() {
            val chrome = state.layout.chrome
            kicker.visibility = if (chrome) View.VISIBLE else View.GONE
            buttons.visibility = if (chrome) View.VISIBLE else View.GONE
            title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, if (chrome) 44f else 34f)
            card.isFocusable = !chrome
            fade.visibility = if (chrome) View.VISIBLE else View.GONE
            frame.fadeFraction = 0.22f
            frame.fadeBottom = chrome
            radius = if (chrome) 0f else 22f
            card.invalidateOutline()
            val h = (itemView.resources.displayMetrics.heightPixels * state.layout.bannerHeight).toInt()
            val side = if (chrome) 0 else state.inset
            card.layoutParams = FrameLayout.LayoutParams(MATCH, h).apply { setMargins(side, 0, side, 0) }
            // Il testo resta sopra la parte che sfuma.
            textParams.setMargins(if (chrome) state.inset - dp(8) else dp(28), 0, 0, if (chrome) (h * 0.24f).toInt() else dp(30))
            card.updateViewLayout(card.getChildAt(card.childCount - 1), textParams)
            show(index)
            restart()
        }

        override fun unbind() { frame.removeCallbacks(advance) }

        private fun restart() {
            frame.removeCallbacks(advance)
            frame.postDelayed(advance, CAROUSEL_MS)
        }

        private fun show(i: Int) {
            val picks = picks()
            index = (i + picks.size) % picks.size
            val pick = picks[index]
            title.text = pick.title
            subtitle.text = pick.subtitle
            image.load(pick.backdrop) { crossfade(true) }
            dots.removeAllViews()
            picks.indices.forEach { d ->
                dots.addView(View(itemView.context).apply {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(4f).toFloat()
                        setColor(if (d == index) Color.WHITE else 0x66FFFFFF)
                    }
                }, LinearLayout.LayoutParams(dp(if (d == index) 22 else 8), dp(8)).apply { rightMargin = dp(6) })
            }
        }
    }

    // ------------------------------------------------------------------ film e serie (TMDB)

    /** Riga di locandine: una per titolo, OK apre il dettaglio. */
    private val titleViews = java.util.WeakHashMap<LinearLayout, android.widget.TextView>()

    inner class PosterHolder(c: Context, private val type: RowType, private val titleText: () -> String, private val items: () -> List<Title>) :
        RowHolder(LinearLayout(c)) {
        private val list = RecyclerView(c).apply {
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

        inner class PostersAdapter : RecyclerView.Adapter<PosterCard>() {
            var items: List<Title> = emptyList()
                set(v) {
                    if (v == field) return
                    field = v
                    notifyDataSetChanged()
                }
            override fun getItemCount() = items.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = PosterCard(parent.context)
            override fun onBindViewHolder(holder: PosterCard, position: Int) = holder.bind(items[position])
        }

        inner class PosterCard(c: Context) : RecyclerView.ViewHolder(GlassFrame(c, 14f)) {
            private val frame = itemView as GlassFrame
            private val image = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            private var title: Title? = null

            init {
                frame.layoutParams = RecyclerView.LayoutParams(c.dp(POSTER_W), c.dp(POSTER_H)).apply { rightMargin = c.dp(16) }
                frame.clipToOutline = true
                frame.outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) =
                        outline.setRoundRect(0, 0, view.width, view.height, view.dp(14f).toFloat())
                }
                frame.addView(image, FrameLayout.LayoutParams(MATCH, MATCH))
                frame.focusScale()
                frame.setOnClickListener { title?.let(actions::openTitle) }
                frame.setOnLongClickListener { actions.rowMenu(type, null); true }
            }

            fun bind(t: Title) {
                title = t
                frame.contentDescription = t.name
                image.load(t.poster) { crossfade(true) }
            }
        }
    }

    // ------------------------------------------------------------------ canali preferiti e in onda ora

    /** «Canali preferiti» (logo e nome) o «In onda ora» (con il programma e quanto è avanzato). OK apre il live. */
    inner class ChannelsHolder(c: Context, private val onAir: Boolean) : RowHolder(LinearLayout(c)) {
        private val box = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(state.inset, dp(10), state.inset, dp(14)) }

        init {
            val scroll = android.widget.HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; addView(box) }
            titled(itemView as LinearLayout, if (onAir) R.string.row_on_air else R.string.row_channels, scroll)
        }

        override fun bind() {
            val c = itemView.context
            box.removeAllViews()
            val items = if (onAir) state.onAir else state.channelsFav.map { it to null }
            val list = items.map { it.first }
            items.forEachIndexed { i, (ch, now) ->
                val card = GlassFrame(c, 14f)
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
                card.focusScale()
                card.setOnClickListener { actions.openChannel(list, i) }
                card.rowLongPress()
                box.addView(card, LinearLayout.LayoutParams(c.dp(if (onAir) 240 else 190), c.dp(if (onAir) 112 else 64)).apply { rightMargin = c.dp(14) })
            }
        }
    }

    // ------------------------------------------------------------------ in arrivo

    /** «In arrivo»: copertina della serie con «Nuovo · S2 E4» o «S2 E5 · 24 dic». OK apre il dettaglio. */
    inner class UpcomingHolder(c: Context) : RowHolder(LinearLayout(c)) {
        private val box = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(state.inset, dp(10), state.inset, dp(14)) }

        init {
            val scroll = android.widget.HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; addView(box) }
            titled(itemView as LinearLayout, R.string.row_upcoming, scroll)
        }

        override fun bind() {
            val c = itemView.context
            box.removeAllViews()
            val parse = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val show = SimpleDateFormat("d MMM", Locale.getDefault())
            state.upcoming.forEach { u ->
                val card = GlassFrame(c, 14f)
                card.clipToOutline = true
                card.outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setRoundRect(0, 0, view.width, view.height, view.dp(14f).toFloat())
                }
                card.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; load(u.title.backdrop.ifEmpty { u.title.poster }) }, FrameLayout.LayoutParams(MATCH, MATCH))
                card.addView(View(c).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.TRANSPARENT, 0xE6000000.toInt())) }, FrameLayout.LayoutParams(MATCH, c.dp(70), Gravity.BOTTOM))
                val when_ = if (u.aired) c.getString(R.string.upcoming_new) else runCatching { show.format(parse.parse(u.date)!!) }.getOrDefault(u.date)
                card.addView(LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(c.label(u.title.name, 15f, bold = true).apply { maxLines = 1 })
                    addView(c.label("S${u.season} E${u.episode} · $when_", 12f, color = if (u.aired) 0xFF6EE7A8.toInt() else Palette.TEXT_DIM))
                }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(c.dp(12), 0, c.dp(12), c.dp(10)) })
                card.contentDescription = "${u.title.name} S${u.season}E${u.episode}"
                card.focusScale()
                card.setOnClickListener { actions.openTitle(u.title) }
                card.rowLongPress()
                box.addView(card, LinearLayout.LayoutParams(c.dp(CONTINUE_W), c.dp(CONTINUE_H)).apply { rightMargin = c.dp(14) })
            }
        }
    }

    // ------------------------------------------------------------------ orologio grande

    inner class ClockHolder(c: Context) : RowHolder(LinearLayout(c)) {
        private val weather = c.label(sizeSp = 20f, color = Palette.TEXT_DIM)

        init {
            (itemView as LinearLayout).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
                setPadding(dp(4), dp(30), 0, dp(30))
                addView(TextClock(c).apply {
                    format24Hour = "HH:mm"
                    format12Hour = "HH:mm"
                    setTextColor(Palette.TEXT)
                    textSize = 110f
                    typeface = android.graphics.Typeface.create("sans-serif-thin", android.graphics.Typeface.NORMAL)
                    includeFontPadding = false
                })
                val date = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM")
                addView(TextClock(c).apply {
                    format24Hour = date
                    format12Hour = date
                    setTextColor(Palette.TEXT)
                    textSize = 24f
                }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) })
                addView(weather, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(10) })
                // Non prende il focus: si scende direttamente alle app.
                isFocusable = false
            }
        }

        override fun bind() {
            val w = state.weather
            weather.text = if (w == null) "" else itemView.context.getString(
                R.string.clock_weather, w.temp, itemView.context.getString(WeatherRepository.describe(w.code, w.day)), w.place,
            )
        }
    }

    // ------------------------------------------------------------------ app

    inner class AppsHolder(c: Context) : RowHolder(LinearLayout(c)) {
        private val list = RecyclerView(c).apply {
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

        inner class TileHolder(c: Context) : RecyclerView.ViewHolder(GlassFrame(c, 14f)) {
            private val frame = itemView as GlassFrame
            private val banner = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            private val icon = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            private val name = c.label(sizeSp = 13f).apply { gravity = Gravity.CENTER; maxLines = 1 }
            private var tile: Tile? = null

            init {
                frame.layoutParams = RecyclerView.LayoutParams(c.dp(TILE_W), c.dp(TILE_H)).apply { rightMargin = c.dp(16) }
                frame.clipToOutline = true
                frame.outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) =
                        outline.setRoundRect(0, 0, view.width, view.height, view.dp(14f).toFloat())
                }
                frame.addView(banner, FrameLayout.LayoutParams(MATCH, MATCH))
                frame.addView(icon, FrameLayout.LayoutParams(c.dp(44), c.dp(44), Gravity.CENTER).apply { bottomMargin = c.dp(14) })
                frame.addView(name, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply {
                    setMargins(c.dp(8), 0, c.dp(8), c.dp(10))
                })
                frame.focusScale()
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

    inner class WidgetsHolder(c: Context) : RowHolder(LinearLayout(c)) {
        private val weatherCard = WeatherWidget(c, compact = false, onClick = { actions.refreshWeather() }, onLongClick = { actions.rowMenu(row, null) })
        private val footballCard = FootballWidget(c, rowsShown = 3, onClick = { actions.refreshFootball() }, onLongClick = { actions.rowMenu(row, null) })

        init {
            val content = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                clipChildren = false
                setPadding(state.inset, dp(10), state.inset, dp(14))
            }
            content.addView(weatherCard, LinearLayout.LayoutParams(c.dp(330), c.dp(WIDGET_H)).apply { rightMargin = c.dp(20) })
            content.addView(footballCard, LinearLayout.LayoutParams(c.dp(440), c.dp(WIDGET_H)))
            titled(itemView as LinearLayout, R.string.row_widgets, content)
        }

        override fun bind() {
            weatherCard.bind(state.weather)
            footballCard.bind(state.matches)
        }
    }

    // ------------------------------------------------------------------ continua a guardare

    inner class ContinueHolder(c: Context) : RowHolder(LinearLayout(c)) {
        private val box = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(state.inset, dp(10), state.inset, dp(14))
        }

        init {
            val scroll = android.widget.HorizontalScrollView(c).apply {
                isHorizontalScrollBarEnabled = false
                clipChildren = false
                clipToPadding = false
                addView(box)
            }
            titled(itemView as LinearLayout, R.string.row_continue, scroll)
        }

        override fun bind() {
            val c = itemView.context
            box.removeAllViews()
            state.continueItems.forEach { e ->
                val card = GlassFrame(c, 14f)
                card.clipToOutline = true
                card.outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) =
                        outline.setRoundRect(0, 0, view.width, view.height, view.dp(14f).toFloat())
                }
                card.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; load(e.backdrop) },
                    FrameLayout.LayoutParams(MATCH, MATCH))
                card.addView(View(c).apply {
                    background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.TRANSPARENT, 0xE6000000.toInt()))
                }, FrameLayout.LayoutParams(MATCH, c.dp(64), Gravity.BOTTOM))
                card.addView(LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(c.label(e.title, 15f, bold = true).apply { maxLines = 1 })
                    addView(c.label(if (e.positionMs > 0) c.getString(R.string.minutes_left, e.minutesLeft) else c.getString(R.string.next_episode), 12f, color = Palette.TEXT_DIM))
                }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(c.dp(12), 0, c.dp(12), c.dp(10)) })
                card.focusScale()
                card.contentDescription = e.title
                card.setOnClickListener { actions.openContinue(e) }
                card.rowLongPress()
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
            val scroll = android.widget.HorizontalScrollView(c).apply {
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
                val tile = GlassFrame(c, 14f)
                tile.addView(LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    addView(ImageView(c).apply { setImageResource(if (input.usb) R.drawable.ic_usb else R.drawable.ic_input) },
                        LinearLayout.LayoutParams(c.dp(36), c.dp(36)))
                    addView(c.label(input.label, 15f, bold = true).apply { maxLines = 1 },
                        LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = c.dp(8) })
                }, FrameLayout.LayoutParams(MATCH, MATCH))
                tile.focusScale()
                tile.setOnClickListener { actions.openInput(input) }
                tile.rowLongPress()
                box.addView(tile, LinearLayout.LayoutParams(c.dp(TILE_W), c.dp(TILE_H)).apply { rightMargin = c.dp(16) })
            }
        }
    }

    companion object {
        const val TILE_W = 176
        const val TILE_H = 99
        const val WIDGET_H = 150
        const val POSTER_W = 128
        const val POSTER_H = 192
        const val CONTINUE_W = 230
        const val CONTINUE_H = 130
        const val CAROUSEL_MS = 8_000L
    }
}
