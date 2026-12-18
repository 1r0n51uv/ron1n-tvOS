package it.ron1n.tvos.sport

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import coil3.load
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.settings.AppSettings
import it.ron1n.tvos.ui.AppSidebar
import it.ron1n.tvos.ui.ColumnFocus
import it.ron1n.tvos.ui.Fonts
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.MarginScrollView
import it.ron1n.tvos.ui.MenuItem
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.SkeletonView
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.glassMenu
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.ui.posterFocus
import it.ron1n.tvos.ui.railInset
import it.ron1n.tvos.ui.rounded
import it.ron1n.tvos.widgets.FootballRepository
import it.ron1n.tvos.widgets.Match
import it.ron1n.tvos.iptv.LiveTvActivity
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * La pagina Sport (ADR 0037): ibrido tra ron1n-tv (aspetto: card delle partite con i colori delle squadre, sezioni per squadra,
 * classifica) e tvOS-Launcher (dati: i tabelloni ESPN del widget calcio). Si apre con la griglia delle partite: prima quelle in
 * corso, poi le prossime, le squadre seguite per prime; sotto le squadre seguite, la classifica e i risultati recenti.
 */
class SportActivity : Activity() {
    private val football: FootballRepository by inject()
    private val settings: AppSettings by inject()
    private val scope = MainScope()
    private val column = ColumnFocus()
    private lateinit var sidebar: AppSidebar
    private lateinit var body: LinearLayout
    private var contentW = 0

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun dispatchKeyEvent(event: KeyEvent) = sidebar.handleKey(event) || (!sidebar.open && column.handle(this, event)) || super.dispatchKeyEvent(event)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dm = resources.displayMetrics
        val safeX = (dm.widthPixels * 130 / 1920f).toInt()
        val left = railInset()
        contentW = dm.widthPixels - left - safeX
        val root = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF1C1E24.toInt(), 0xFF0E0F12.toInt(), 0xFF000000.toInt()))
        }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(left, (dm.heightPixels * 48 / 1080f).toInt(), safeX, dp(80))
        }
        root.addView(MarginScrollView(this).apply { clipChildren = false; clipToPadding = false; isVerticalScrollBarEnabled = false; isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(48)); addView(body) }, FrameLayout.LayoutParams(MATCH, MATCH))
        sidebar = AppSidebar(this, root, 5)
        setContentView(root)
        header()
        // Finché i dati non arrivano: la griglia di segnaposto al posto delle card.
        val skel = grid(List(8) { SkeletonView(this, 14f) })
        body.addView(skel)
        render(football.cache.state.value?.data.orEmpty(), skel)
        scope.launch {
            runCatching { football.refresh(force = true) }
            render(football.cache.state.value?.data.orEmpty(), null)
        }
    }

    private fun header() {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(label(getString(R.string.nav_sport), 32f, bold = true), LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(TextClock(this).apply {
            typeface = Fonts.regular; format24Hour = "HH:mm"; format12Hour = "HH:mm"; setTextColor(Palette.TEXT); textSize = 26f
        })
        body.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
    }

    private var rendered = false

    private fun render(all: List<Match>, skeleton: View?) {
        if (all.isEmpty()) return
        // Tolto tutto tranne l'intestazione: la pagina si ridisegna quando arrivano i dati freschi (colori e stadi).
        val focusedId = currentFocus?.tag as? String
        while (body.childCount > 1) body.removeViewAt(1)
        skeleton?.let { body.removeView(it) }
        val now = System.currentTimeMillis()
        val teams = settings.current.footballTeams
        val active = football.activeLeagues().toSet()
        fun fav(m: Match) = FootballRepository.isFavorite(m, teams)
        val upcoming = all.filter { !it.finished && it.startMs >= now - 3 * HOUR && (fav(it) || it.code in active) }
            .sortedWith(compareBy<Match>({ !it.live }, { it.startMs }, { !fav(it) }))
        // 1) La griglia: in corso e in arrivo, tutto quello che segui, prima il più vicino.
        section(getString(R.string.sport_live_upcoming), getString(R.string.sport_live_upcoming_hint), live = upcoming.any { it.live })
        if (upcoming.isEmpty()) body.addView(label(getString(R.string.football_none), 16f, color = Palette.TEXT_DIM), LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = dp(12) })
        else body.addView(grid(upcoming.take(12).map(::card)))
        // 2) Le squadre seguite: le loro prossime partite.
        teams.forEach { t ->
            val mine = all.filter { !it.finished && it.startMs >= now - 3 * HOUR && FootballRepository.isFavorite(it, listOf(t)) }.sortedBy { it.startMs }
            if (mine.isEmpty()) return@forEach
            section(t, resources.getQuantityString(R.plurals.sport_team_next, mine.size, mine.size))
            body.addView(grid(mine.take(4).map(::card)))
        }
        // 3) Risultati delle ultime 48 ore.
        val results = all.filter { it.finished && now - it.startMs < 48 * HOUR && (fav(it) || it.code in active) }.sortedByDescending { it.startMs }
        if (results.isNotEmpty()) {
            section(getString(R.string.sport_results), "")
            body.addView(grid(results.take(8).map(::card)))
        }
        // 4) La classifica del campionato della squadra seguita (o della Serie A).
        val code = upcoming.firstOrNull { fav(it) && it.code.endsWith(".1") }?.code ?: "ita.1"
        val tableBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(tableBox)
        scope.launch { standings(tableBox, code, teams) }
        if (!rendered || focusedId != null) {
            rendered = true
            body.post { (focusedId?.let { id -> body.findViewWithTag<View>(id) } ?: firstCard())?.requestFocus() }
        }
    }

    private fun firstCard(): View? {
        fun find(v: View): View? = if (v.isFocusable && v.tag is String) v else (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
        return find(body)
    }

    private fun section(title: String, hint: String, live: Boolean = false) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        if (live) row.addView(View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFE53935.toInt()) } },
            LinearLayout.LayoutParams(dp(14), dp(14)).apply { rightMargin = dp(12) })
        row.addView(label(title, 22f, bold = true), LinearLayout.LayoutParams(0, WRAP, 1f))
        if (hint.isNotEmpty()) row.addView(label(hint, 15f, color = Palette.TEXT_DIM))
        body.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(22); bottomMargin = dp(10) })
    }

    /** Quattro card per riga, larghe quanto lo spazio a destra della barra. */
    private fun grid(cards: List<View>): View {
        val gap = dp(16)
        val w = (contentW - gap * (COLUMNS - 1)) / COLUMNS
        return GridLayout(this).apply {
            columnCount = COLUMNS
            clipChildren = false; clipToPadding = false
            cards.forEachIndexed { i, v ->
                addView(v, GridLayout.LayoutParams().apply {
                    width = w; height = dp(CARD_H)
                    setMargins(0, 0, if (i % COLUMNS == COLUMNS - 1) 0 else gap, gap)
                })
            }
        }
    }

    /** La card di una partita come in ron1n-tv: competizione e quando in alto, le due squadre su fasce dei loro colori, ora e stadio sotto. */
    private fun card(m: Match): View {
        val card = FrameLayout(this).apply { background = GradientDrawable().apply { cornerRadius = dp(14f).toFloat(); setColor(0xFF15171C.toInt()); setStroke(dp(1), 0x26FFFFFF) }; rounded(14f) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(12), 0) }
        head.addView(label(m.league, 13f, color = Palette.TEXT_DIM).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f))
        badge(m)?.let { (text, fill) -> head.addView(label(text, 11f, bold = true).apply {
            setShadowLayer(0f, 0f, 0f, 0); setPadding(dp(8), dp(2), dp(8), dp(2))
            background = GradientDrawable().apply { cornerRadius = dp(9f).toFloat(); setColor(fill); setStroke(dp(1), 0x66FFFFFF) }
        }) }
        col.addView(head, LinearLayout.LayoutParams(MATCH, dp(30)))
        col.addView(team(m.home, m.homeLogo, m.homeScore, m.homeColor, m), LinearLayout.LayoutParams(MATCH, 0, 1f))
        col.addView(team(m.away, m.awayLogo, m.awayScore, m.awayColor, m), LinearLayout.LayoutParams(MATCH, 0, 1f))
        val foot = listOf(whenText(m), m.venue).filter { it.isNotEmpty() }.joinToString("  ·  ")
        col.addView(label(foot, 13f, bold = false, color = 0xCCF2F4F8.toInt()).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END; setPadding(dp(14), 0, dp(14), 0); gravity = Gravity.CENTER_VERTICAL },
            LinearLayout.LayoutParams(MATCH, dp(30)))
        card.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        card.tag = "match:${m.id}"
        card.contentDescription = "${m.home} - ${m.away}"
        card.posterFocus({ it.ron1n.tvos.settings.FocusStyle.APPLE }, 0, 0)
        card.setOnClickListener {
            glassMenu("${m.home} – ${m.away}", listOf(m.league, whenText(m), m.venue).filter { it.isNotEmpty() }.joinToString(" · "), listOf(
                MenuItem(getString(R.string.sport_open_tv), R.drawable.ic_live_tv) { startActivity(android.content.Intent(this, LiveTvActivity::class.java)) },
                MenuItem(getString(R.string.sport_refresh), R.drawable.ic_swap) { scope.launch { runCatching { football.refresh(force = true) }; render(football.cache.state.value?.data.orEmpty(), null) } },
            ))
        }
        return card
    }

    /** Una squadra: logo, nome e risultato su una fascia del suo colore che sfuma nel fondo della card. */
    private fun team(name: String, logo: String, score: String, color: String, m: Match): View {
        val c = runCatching { Color.parseColor("#$color") }.getOrDefault(0xFF2A2D35.toInt())
        // Colori quasi bianchi diventano grigi: il nome bianco deve restare leggibile.
        val hsv = FloatArray(3).also { Color.colorToHSV(c, it) }
        if (hsv[2] > 0.75f && hsv[1] < 0.25f) hsv[2] = 0.45f
        hsv[2] = hsv[2].coerceAtMost(0.7f)
        val base = Color.HSVToColor(hsv)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(16), 0)
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf((base and 0x00FFFFFF) or (0xE6 shl 24), (base and 0x00FFFFFF) or (0x59 shl 24)))
        }
        row.addView(ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; if (logo.isNotEmpty()) load(logo) }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(12) })
        row.addView(label(name, 18f, bold = true).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (m.state != "pre" && score.isNotEmpty()) row.addView(label(score, 20f, bold = true))
        return row
    }

    private fun badge(m: Match): Pair<String, Int>? = when {
        m.live -> (m.detail.ifEmpty { getString(R.string.sport_live) }.uppercase()) to 0xFFE53935.toInt()
        m.finished -> getString(R.string.sport_final) to 0x66000000
        sameDay(m.startMs, 0) -> getString(R.string.sport_today) to 0x66000000
        sameDay(m.startMs, 1) -> getString(R.string.sport_tomorrow) to 0x66000000
        else -> null
    }

    private fun sameDay(ms: Long, plusDays: Int): Boolean {
        val a = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, plusDays) }
        val b = Calendar.getInstance().apply { timeInMillis = ms }
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    private fun whenText(m: Match): String {
        if (m.live) return m.detail
        val hm = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(m.startMs))
        return when {
            m.finished -> SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(m.startMs))
            sameDay(m.startMs, 0) -> getString(R.string.sport_today_at, hm)
            sameDay(m.startMs, 1) -> getString(R.string.sport_tomorrow_at, hm)
            else -> SimpleDateFormat("EEE d MMM HH:mm", Locale.getDefault()).format(Date(m.startMs))
        }
    }

    /** La classifica come in ron1n-tv: posizione, squadra, G V N P DR PT; le squadre seguite evidenziate. */
    private suspend fun standings(box: LinearLayout, code: String, teams: List<String>) {
        val rows = football.standings(code)
        if (rows.isEmpty()) return
        box.removeAllViews()
        val name = FootballRepository.LEAGUE_NAMES[code] ?: code
        box.addView(label(getString(R.string.sport_table, name), 22f, bold = true), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(22); bottomMargin = dp(10) })
        fun cells(v: List<String>, bold: Boolean, color: Int) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            v.forEachIndexed { i, t ->
                val w = if (i == 1) 0 else dp(if (i == 0) 44 else 64)
                addView(label(t, 16f, bold = bold, color = color).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END; gravity = if (i == 1) Gravity.START else Gravity.CENTER },
                    LinearLayout.LayoutParams(w, WRAP, if (i == 1) 1f else 0f))
            }
        }
        box.addView(cells(listOf("#", getString(R.string.sport_team), "G", "V", "N", "P", "DR", "PT"), true, Palette.TEXT_DIM).apply { setPadding(dp(14), 0, dp(14), dp(6)) })
        rows.forEach { r ->
            val mine = teams.any { r.team.contains(it, ignoreCase = true) }
            val line = cells(listOf("${r.rank}", r.team, "${r.played}", "${r.wins}", "${r.draws}", "${r.losses}", r.diff, "${r.points}"), mine, Palette.TEXT).apply {
                setPadding(dp(14), dp(8), dp(14), dp(8))
                addView(ImageView(this@SportActivity).apply { if (r.logo.isNotEmpty()) load(r.logo) }, 1, LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(10) })
                background = GradientDrawable().apply { cornerRadius = dp(10f).toFloat(); setColor(if (mine) 0x33FFD54F else 0x0FFFFFFF); if (mine) setStroke(dp(2), 0xCCFFD54F.toInt()) }
                // Le righe prendono il focus per scorrere la classifica col telecomando.
                isFocusable = true
                val ring = GradientDrawable().apply { cornerRadius = dp(10f).toFloat(); setStroke(dp(2), Color.WHITE); setColor(0) }
                setOnFocusChangeListener { v, has -> v.foreground = if (has) ring else null }
            }
            box.addView(line, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(4) })
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private companion object {
        const val COLUMNS = 4
        const val CARD_H = 156
        const val HOUR = 3_600_000L
    }
}
