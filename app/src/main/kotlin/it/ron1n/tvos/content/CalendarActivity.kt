package it.ron1n.tvos.content

import it.ron1n.tvos.sport.MatchUi
import it.ron1n.tvos.ui.safeX
import it.ron1n.tvos.ui.railInset
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import coil3.load
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.ui.AppSidebar
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.MenuItem
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.Tv
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.setPillIcon
import it.ron1n.tvos.ui.glassMenu
import it.ron1n.tvos.ui.glassPill
import it.ron1n.tvos.ui.glassRound
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.ui.rounded
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Il calendario delle uscite (episodi e film): a elenco per giorni oppure a mese. OK su una card
 * (o su un giorno, nel mese) apre il dettaglio. La vista scelta resta salvata.
 */
class CalendarActivity : Activity() {
    private lateinit var sidebar: AppSidebar
    private val column = it.ron1n.tvos.ui.ColumnFocus(keepColumn = true)
    override fun dispatchKeyEvent(event: android.view.KeyEvent) = sidebar.handleKey(event) || (!sidebar.open && column.handle(this, event)) || super.dispatchKeyEvent(event)

    private val repo: CalendarRepository by inject()
    private val football: it.ron1n.tvos.widgets.FootballRepository by inject()
    private val settings: it.ron1n.tvos.settings.AppSettings by inject()
    private val iptv: it.ron1n.tvos.iptv.IptvRepository by inject()

    /** Le partite della squadra del cuore (due mesi), per giorno: stanno nel calendario con le uscite. */
    private fun matchesByDay(): Map<String, List<it.ron1n.tvos.widgets.Match>> =
        it.ron1n.tvos.sport.MatchUi.favoriteMatches(football.cache.state.value?.data.orEmpty(), settings.current.footballTeams, 60).groupBy { m -> it.ron1n.tvos.sport.MatchUi.dayKey(m) }

    private fun openMatch(m: it.ron1n.tvos.widgets.Match) = it.ron1n.tvos.sport.MatchUi.open(this, scope, iptv, m)
    private val scope = MainScope()
    private val prefs by lazy { getSharedPreferences("calendario", MODE_PRIVATE) }
    private lateinit var content: FrameLayout
    private lateinit var monthBar: LinearLayout
    private lateinit var monthLabel: TextView
    private var monthMode = false
    private var month = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }
    private var items: List<CalendarItem> = emptyList()
    private var focusTarget: View? = null
    private var dataFocused = false
    private val key = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        monthMode = prefs.getBoolean("mese", false)
        val dm = resources.displayMetrics
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false
            setPadding(railInset(), (dm.heightPixels * 72 / 1080f).toInt(), (dm.widthPixels * 130 / 1920f).toInt(), 0)
        }
        root.addView(body, FrameLayout.LayoutParams(MATCH, MATCH))

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false; setPadding(0, dp(6), 0, dp(6)) }
        header.addView(label(getString(R.string.nav_calendar), 30f, bold = true), LinearLayout.LayoutParams(0, WRAP, 1f))
        monthBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false }
        monthBar.addView(glassRound(R.drawable.ic_chevron_left, getString(R.string.cal_prev), 42) { shift(-1) }.also { (it.layoutParams as? LinearLayout.LayoutParams)?.rightMargin = dp(8) })
        monthLabel = label("", 19f, bold = true).apply { gravity = Gravity.CENTER; minWidth = dp(190) }
        monthBar.addView(monthLabel)
        monthBar.addView(glassRound(R.drawable.ic_chevron_right, getString(R.string.cal_next), 42) { shift(1) }.also { (it.layoutParams as? LinearLayout.LayoutParams)?.leftMargin = dp(8) })
        header.addView(monthBar, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = dp(24) })
        // La vista attiva ha la spunta: prima le due pillole erano uguali e non si capiva quale fosse scelta.
        listBtn = glassPill(getString(R.string.cal_list), heightDp = 44) { setMode(false) }.also { (it.layoutParams as? LinearLayout.LayoutParams)?.rightMargin = dp(10) }
        monthBtn = glassPill(getString(R.string.cal_month), heightDp = 44) { setMode(true) }
        header.addView(listBtn); header.addView(monthBtn)
        body.addView(header)

        content = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        body.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(8) })
        sidebar = AppSidebar(this, root, 6)
        setContentView(root)

        items = repo.items.state.value?.data.orEmpty()
        render(focusFirst = true)
        scope.launch {
            repo.items.state.collect {
                items = it?.data.orEmpty()
                // La prima volta che arrivano dati il focus va sulla prima card (il ridisegno lo toglieva e finiva sul pulsante «Elenco»).
                val first = !dataFocused && items.isNotEmpty()
                if (first) dataFocused = true
                render(focusFirst = first)
            }
        }
        scope.launch { runCatching { repo.refresh() } }
        scope.launch { runCatching { football.refresh() }; render(focusFirst = false) }
    }

    private fun setMode(m: Boolean) { monthMode = m; prefs.edit().putBoolean("mese", m).apply(); render(focusFirst = true) }

    private fun shift(by: Int) { month.add(Calendar.MONTH, by); render(focusFirst = false) }

    private lateinit var listBtn: it.ron1n.tvos.ui.GlassButton
    private lateinit var monthBtn: it.ron1n.tvos.ui.GlassButton

    private fun render(focusFirst: Boolean) {
        monthBar.visibility = if (monthMode) View.VISIBLE else View.GONE
        listBtn.setPillIcon(if (monthMode) 0 else R.drawable.ic_check); monthBtn.setPillIcon(if (monthMode) R.drawable.ic_check else 0)
        content.removeAllViews(); focusTarget = null
        if (monthMode) renderMonth() else renderList()
        if (focusFirst) content.post { (focusTarget ?: firstFocusable(content))?.let(sidebar::focusContent) }
    }

    private fun firstFocusable(v: View): View? {
        if (v.isFocusable) return v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) firstFocusable(v.getChildAt(i))?.let { return it }
        return null
    }

    private fun openTitle(t: it.ron1n.tvos.core.content.Title) = startActivity(
        Intent(this, DetailActivity::class.java).putExtra(DetailActivity.EXTRA_TYPE, t.type.name).putExtra(DetailActivity.EXTRA_ID, t.id).putExtra(DetailActivity.EXTRA_IMDB, t.imdbId),
    )

    private fun what(i: CalendarItem) = if (i.season < 0) getString(R.string.cal_film) else "S${i.season} E${i.episode}"

    // ------------------------------------------------------------------ elenco per giorni

    private fun renderList() {
        val today = key.format(Calendar.getInstance().time)
        val matches = matchesByDay()
        val upcoming = items.filter { it.date >= today }.groupBy { it.date }.toSortedMap()
        matches.keys.filter { it >= today && it !in upcoming }.forEach { upcoming[it] = emptyList() }
        if (upcoming.isEmpty()) { content.addView(label(getString(R.string.cal_empty), 18f, color = Palette.TEXT_DIM), FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER)); return }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(0, dp(4), 0, dp(120)) }
        upcoming.forEach { (date, list) ->
            // Giorno e card alla stessa x del titolo «Calendario» (prima 8 dp più a destra).
            col.addView(label(dayName(date, today), 20f, bold = true), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(14); bottomMargin = dp(6) })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(0, dp(10), dp(8), dp(12)) }
            // Prima le partite della squadra del cuore del giorno, poi le uscite.
            matches[date].orEmpty().forEach { m -> row.addView(it.ron1n.tvos.sport.MatchUi.card(this, m, settings.current.footballTeams) { openMatch(it) }, LinearLayout.LayoutParams(dp(270), dp(140)).apply { rightMargin = dp(14) }) }
            list.forEach { row.addView(card(it), LinearLayout.LayoutParams(dp(250), dp(140)).apply { rightMargin = dp(14) }) }
            col.addView(HorizontalScrollView(this).apply { isFocusable = false; isHorizontalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; addView(row) })
        }
        content.addView(it.ron1n.tvos.ui.MarginScrollView(this).apply { isVerticalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; isSmoothScrollingEnabled = true; addView(col) }, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun dayName(date: String, today: String): String {
        val d = key.parse(date)!!
        val tomorrow = key.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }.time)
        val long = SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(d).replaceFirstChar { it.uppercase() }
        return when (date) { today -> getString(R.string.cal_today) + " · " + long; tomorrow -> getString(R.string.cal_tomorrow) + " · " + long; else -> long }
    }

    private fun card(i: CalendarItem): View {
        val frame = FrameLayout(this).apply { setBackgroundColor(0x1FFFFFFF); rounded(12f) }
        frame.addView(ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; load(i.title.backdrop.ifEmpty { i.title.poster }) }, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.TRANSPARENT, 0xEE000000.toInt())) }, FrameLayout.LayoutParams(MATCH, dp(80), Gravity.BOTTOM))
        frame.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(i.title.name, 15f, bold = true).apply { maxLines = 1 })
            addView(label(what(i) + if (i.episodeName.isNotEmpty()) " · ${i.episodeName}" else "", 12f, color = Palette.TEXT_DIM).apply { maxLines = 1 })
        }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(10)) })
        ring(frame, 12f)
        frame.setOnClickListener { openTitle(i.title) }
        frame.contentDescription = "${i.title.name} ${what(i)}"
        return frame
    }

    /** Filo bianco col focus e una leggera crescita, come le copertine delle stagioni. */
    private fun ring(v: View, radius: Float) {
        val stroke = GradientDrawable().apply { cornerRadius = dp(radius).toFloat(); setStroke(dp(3), 0xFFFFFFFF.toInt()); setColor(0) }
        v.focusScale(1.04f)
        val prev = v.onFocusChangeListener
        v.setOnFocusChangeListener { x, has -> prev?.onFocusChange(x, has); x.foreground = if (has) stroke else null }
    }

    // ------------------------------------------------------------------ mese

    private fun renderMonth() {
        monthLabel.text = SimpleDateFormat("LLLL yyyy", Locale.getDefault()).format(month.time).replaceFirstChar { it.uppercase() }
        val dm = resources.displayMetrics
        val usableW = dm.widthPixels - railInset() - safeX() - dp(16)
        val cellW = usableW / 7
        val cellH = ((dm.heightPixels - (dm.heightPixels * 72 / 1080f).toInt() - dp(150)) / 6).coerceAtMost(dp(118))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(0, 0, dp(16), 0) }
        // Intestazione dei giorni: da lunedì.
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val names = SimpleDateFormat("EEE", Locale.getDefault())
        val monday = Calendar.getInstance().apply { set(Calendar.DAY_OF_WEEK, Calendar.MONDAY) }
        repeat(7) { d -> head.addView(label(names.format(monday.apply { if (d > 0) add(Calendar.DAY_OF_YEAR, 1) }.time).replaceFirstChar { it.uppercase() }, 13f, color = Palette.TEXT_DIM).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(cellW, WRAP)) }
        col.addView(head)
        val grid = GridLayout(this).apply { columnCount = 7; clipChildren = false; clipToPadding = false }
        val first = (month.clone() as Calendar)
        val lead = (first.get(Calendar.DAY_OF_WEEK) + 5) % 7           // lunedì = 0
        val days = first.getActualMaximum(Calendar.DAY_OF_MONTH)
        val todayKey = key.format(Calendar.getInstance().time)
        val byDay = items.groupBy { it.date }
        val matches = matchesByDay()
        repeat(lead) { grid.addView(View(this), GridLayout.LayoutParams().apply { width = cellW; height = cellH }) }
        for (d in 1..days) {
            val date = key.format((month.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, d) }.time)
            val list = byDay[date].orEmpty()
            val cell = dayCell(d, date == todayKey, list, matches[date].orEmpty())
            if (date == todayKey || (focusTarget == null && d == 1)) focusTarget = cell
            grid.addView(cell, GridLayout.LayoutParams().apply { width = cellW; height = cellH; setMargins(dp(3), dp(3), dp(3), dp(3)) })
        }
        col.addView(grid)
        content.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; addView(col) }, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun dayCell(day: Int, today: Boolean, list: List<CalendarItem>, games: List<it.ron1n.tvos.widgets.Match> = emptyList()): View {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(12f).toFloat(); setColor(if (today) 0x40FFFFFF else if (list.isNotEmpty() || games.isNotEmpty()) 0x24FFFFFF else 0x10FFFFFF)
                // Il giorno di una partita della squadra del cuore ha il bordo oro.
                if (games.isNotEmpty()) setStroke(dp(2), it.ron1n.tvos.sport.MatchUi.GOLD)
            }
        }
        cell.addView(label(day.toString(), 15f, bold = today || list.isNotEmpty() || games.isNotEmpty(), color = if (today) Palette.TEXT else Palette.TEXT_DIM))
        games.forEach { m -> cell.addView(label("⚽ ${m.home} – ${m.away}", 11f, bold = true, color = it.ron1n.tvos.sport.MatchUi.GOLD).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }) }
        list.take((2 - games.size).coerceAtLeast(0)).forEach { i -> cell.addView(label(i.title.name, 11f, color = if (i.mine) Palette.TEXT else Palette.TEXT_DIM).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }) }
        val hidden = list.size - (2 - games.size).coerceAtLeast(0)
        if (hidden > 0) cell.addView(label(getString(R.string.cal_more, hidden), 11f, color = Palette.TEXT_DIM))
        ring(cell, 12f)
        cell.setOnClickListener {
            if (list.isEmpty() && games.isEmpty()) return@setOnClickListener
            if (games.size == 1 && list.isEmpty()) openMatch(games[0])
            else if (games.isEmpty() && list.size == 1) openTitle(list[0].title)
            else if (list.isEmpty()) glassMenu(getString(R.string.nav_sport), "", games.map { m -> MenuItem("${m.home} – ${m.away} · ${MatchUi.hm(m.startMs)}", R.drawable.ic_sport) { openMatch(m) } })
            else glassMenu(SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(key.parse(list[0].date)!!).replaceFirstChar { it.uppercase() }, "",
                games.map { m -> MenuItem("${m.home} – ${m.away} · ${MatchUi.hm(m.startMs)}", R.drawable.ic_sport) { openMatch(m) } } +
                list.map { i -> MenuItem(i.title.name + " · " + what(i), R.drawable.ic_play) { openTitle(i.title) } })
        }
        return cell
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
