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
import it.ron1n.tvos.sources.Input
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
}

/** Le azioni della home che le righe chiedono all'Activity. */
interface HomeActions {
    fun openApp(app: AppEntry)
    fun openAllApps()
    fun openSettings()
    fun openInput(input: Input)
    fun refreshWeather()
    fun refreshFootball()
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

    fun submit(newRows: List<RowType>) {
        // Le sorgenti spariscono se la TV non ha ingressi.
        val filtered = newRows.filter { it != RowType.SOURCES || state.inputs.isNotEmpty() }
        if (filtered == rows) return
        rows = filtered
        notifyDataSetChanged()
    }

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
            RowType.SOURCES -> SourcesHolder(c)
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
    private fun titled(root: LinearLayout, title: Int, content: View) = root.apply {
        val c = context
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
        setPadding(0, dp(6), 0, dp(10))
        layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
        addView(c.label(c.getString(title), 15f, bold = true, color = Palette.TEXT_DIM), LinearLayout.LayoutParams(WRAP, WRAP).apply {
            leftMargin = dp(4)
            bottomMargin = dp(4)
        })
        addView(content)
    }

    // ------------------------------------------------------------------ banner

    inner class BannerHolder(c: Context) : RowHolder(FrameLayout(c)) {
        private val frame = itemView as FrameLayout
        private val card = GlassFrame(c, 22f)
        private val image = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        private val title = c.label(sizeSp = 34f, bold = true)
        private val subtitle = c.label(sizeSp = 16f, color = Palette.TEXT_DIM)
        private val dots = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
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
                    outline.setRoundRect(0, 0, view.width, view.height, view.dp(22f).toFloat())
            }
            card.addView(image, FrameLayout.LayoutParams(MATCH, MATCH))
            card.addView(View(c).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xE6000000.toInt(), 0x66000000, Color.TRANSPARENT),
                )
            }, FrameLayout.LayoutParams(MATCH, MATCH))
            val text = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                addView(title)
                addView(subtitle, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })
                addView(dots, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(16) })
            }
            card.addView(text, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply {
                setMargins(dp(36), 0, 0, dp(30))
            })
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

        override fun bind() {
            val h = (itemView.resources.displayMetrics.heightPixels * state.layout.bannerHeight).toInt()
            card.layoutParams = FrameLayout.LayoutParams(MATCH, h)
            show(index)
            restart()
        }

        override fun unbind() { frame.removeCallbacks(advance) }

        private fun restart() {
            frame.removeCallbacks(advance)
            frame.postDelayed(advance, CAROUSEL_MS)
        }

        private fun show(i: Int) {
            val picks = BannerPicks.DEMO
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
            setPadding(dp(4), dp(8), dp(4), dp(8))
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
        private val weatherCard = GlassFrame(c)
        private val weatherIcon = ImageView(c)
        private val temp = c.label(sizeSp = 44f)
        private val weatherText = c.label(sizeSp = 15f)
        private val place = c.label(sizeSp = 13f, color = Palette.TEXT_DIM).apply { maxLines = 1 }
        private val forecast = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }

        private val footballCard = GlassFrame(c)
        private val matchesBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }

        init {
            val content = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                clipChildren = false
                setPadding(dp(4), dp(8), dp(4), dp(8))
            }
            buildWeather(c)
            buildFootball(c)
            content.addView(weatherCard, LinearLayout.LayoutParams(c.dp(330), c.dp(WIDGET_H)).apply { rightMargin = c.dp(20) })
            content.addView(footballCard, LinearLayout.LayoutParams(c.dp(440), c.dp(WIDGET_H)))
            titled(itemView as LinearLayout, R.string.row_widgets, content)
        }

        private fun buildWeather(c: Context) {
            val box = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(16), dp(20), dp(14))
            }
            val top = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(weatherIcon, LinearLayout.LayoutParams(dp(56), dp(56)))
                addView(temp, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(12) })
                addView(LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(weatherText)
                    addView(place, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) })
                }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(14) })
            }
            box.addView(top)
            box.addView(forecast, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
            weatherCard.addView(box, FrameLayout.LayoutParams(MATCH, MATCH))
            weatherCard.focusScale(1.04f)
            weatherCard.setOnClickListener { actions.refreshWeather() }
            weatherCard.rowLongPress()
        }

        private fun buildFootball(c: Context) {
            val box = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(14), dp(20), dp(12))
                addView(c.label(c.getString(R.string.widget_football), 14f, bold = true, color = Palette.TEXT_DIM))
                addView(matchesBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
            }
            footballCard.addView(box, FrameLayout.LayoutParams(MATCH, MATCH))
            footballCard.focusScale(1.04f)
            footballCard.setOnClickListener { actions.refreshFootball() }
            footballCard.rowLongPress()
        }

        override fun bind() {
            bindWeather()
            bindFootball()
        }

        private fun bindWeather() {
            val c = itemView.context
            val w = state.weather
            if (w == null) {
                weatherIcon.setImageBitmap(null)
                temp.text = "--°"
                weatherText.setText(R.string.widget_loading)
                place.text = ""
                forecast.removeAllViews()
                return
            }
            weatherIcon.setImageBitmap(WeatherIcons.get(w.code, w.day, c.dp(56)))
            temp.text = c.getString(R.string.temp, w.temp)
            weatherText.text = c.getString(WeatherRepository.describe(w.code, w.day))
            place.text = c.getString(R.string.weather_place, w.place, w.max, w.min)
            forecast.removeAllViews()
            val dayName = SimpleDateFormat("EEE", Locale.getDefault())
            val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            w.days.drop(1).take(3).forEach { d ->
                val name = runCatching { dayName.format(iso.parse(d.date)!!) }.getOrDefault("")
                forecast.addView(LinearLayout(c).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(c.label(name.replaceFirstChar { it.titlecase() }, 13f, color = Palette.TEXT_DIM))
                    addView(ImageView(c).apply { setImageBitmap(WeatherIcons.get(d.code, true, c.dp(22))) },
                        LinearLayout.LayoutParams(c.dp(22), c.dp(22)).apply { leftMargin = c.dp(6) })
                    addView(c.label(c.getString(R.string.temp_range, d.max, d.min), 13f),
                        LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = c.dp(6) })
                }, LinearLayout.LayoutParams(0, WRAP, 1f))
            }
        }

        private fun bindFootball() {
            val c = itemView.context
            matchesBox.removeAllViews()
            if (state.matches.isEmpty()) {
                matchesBox.addView(c.label(c.getString(R.string.widget_football_empty), 14f, color = Palette.TEXT_DIM))
                return
            }
            state.matches.forEach { m -> matchesBox.addView(matchLine(c, m), LinearLayout.LayoutParams(MATCH, c.dp(30))) }
        }

        private fun matchLine(c: Context, m: Match): View = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val status = when {
                m.live -> c.label(m.detail.ifEmpty { "LIVE" }, 12f, bold = true, color = Palette.LIVE)
                m.finished -> c.label(c.getString(R.string.match_finished), 12f, color = Palette.TEXT_DIM)
                else -> c.label(startText(m.startMs), 12f, color = Palette.TEXT_DIM)
            }
            addView(status.apply { maxLines = 1 }, LinearLayout.LayoutParams(c.dp(74), WRAP))
            addView(logo(c, m.homeLogo))
            addView(c.label(m.home, 14f).apply { maxLines = 1; gravity = Gravity.END },
                LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = c.dp(6) })
            val score = if (m.live || m.finished) "${m.homeScore} - ${m.awayScore}" else "-"
            addView(c.label(score, 14f, bold = true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(c.dp(56), WRAP))
            addView(c.label(m.away, 14f).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = c.dp(6) })
            addView(logo(c, m.awayLogo))
        }

        private fun logo(c: Context, url: String) = ImageView(c).apply {
            layoutParams = LinearLayout.LayoutParams(c.dp(20), c.dp(20))
            if (url.isNotEmpty()) load(url)
        }

        private fun startText(ms: Long): String {
            val now = System.currentTimeMillis()
            val sameDay = SimpleDateFormat("yyyyMMdd", Locale.US).let { it.format(Date(ms)) == it.format(Date(now)) }
            return SimpleDateFormat(if (sameDay) "HH:mm" else "EEE HH:mm", Locale.getDefault()).format(Date(ms))
        }
    }

    // ------------------------------------------------------------------ sorgenti

    inner class SourcesHolder(c: Context) : RowHolder(LinearLayout(c)) {
        private val box = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            setPadding(dp(4), dp(8), dp(4), dp(8))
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
        const val CAROUSEL_MS = 8_000L
    }
}
