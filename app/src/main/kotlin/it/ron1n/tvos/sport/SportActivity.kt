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
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import coil3.load
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.iptv.IptvRepository
import it.ron1n.tvos.settings.AppSettings
import it.ron1n.tvos.ui.AppSidebar
import it.ron1n.tvos.ui.ColumnFocus
import it.ron1n.tvos.ui.Fonts
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.MarginScrollView
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.SkeletonView
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.ui.railInset
import it.ron1n.tvos.widgets.FootballRepository
import it.ron1n.tvos.widgets.Match
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * La pagina Sport (ADR 0037, 0039). A sinistra la prima riga è della squadra del cuore (le sue prossime partite in card con i
 * colori delle squadre), poi per ogni campionato l'elenco delle partite con l'etichetta della data; a destra, fissa, la
 * classifica del campionato di riferimento (quello della preferita), con la sua riga in evidenza. OK su una partita apre i
 * canali dove vederla (guida TV e canali IPTV delle squadre).
 */
class SportActivity : Activity() {
    private val football: FootballRepository by inject()
    private val settings: AppSettings by inject()
    private val iptv: IptvRepository by inject()
    private val scope = MainScope()
    private val column = ColumnFocus()
    private lateinit var sidebar: AppSidebar
    private lateinit var leftCol: LinearLayout
    private lateinit var table: LinearLayout
    private lateinit var tableTitle: android.widget.TextView
    private var leftW = 0
    private var rendered = false

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun dispatchKeyEvent(event: KeyEvent) = sidebar.handleKey(event) || (!sidebar.open && column.handle(this, event)) || super.dispatchKeyEvent(event)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dm = resources.displayMetrics
        val safeX = (dm.widthPixels * 130 / 1920f).toInt()
        val top = (dm.heightPixels * 48 / 1080f).toInt()
        val inset = railInset()
        val contentW = dm.widthPixels - inset - safeX
        val gap = dp(28)
        val tableW = (contentW * 0.34f).toInt()
        leftW = contentW - tableW - gap
        val root = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF1C1E24.toInt(), 0xFF0E0F12.toInt(), 0xFF000000.toInt()))
        }
        // Sinistra: intestazione, squadra del cuore e campionati (scorre).
        leftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(0, top, dp(12), dp(80)) }
        root.addView(MarginScrollView(this).apply {
            clipChildren = false; clipToPadding = false; isVerticalScrollBarEnabled = false
            isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(48)); addView(leftCol)
        }, FrameLayout.LayoutParams(leftW + dp(12), MATCH, Gravity.START).apply { leftMargin = inset })
        // Destra: la classifica (scorre da sola, col focus sulle righe).
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, top, 0, 0) }
        right.addView(TextClock(this).apply { typeface = Fonts.regular; format24Hour = "HH:mm"; format12Hour = "HH:mm"; setTextColor(Palette.TEXT); textSize = 26f; gravity = Gravity.END },
            LinearLayout.LayoutParams(MATCH, WRAP))
        tableTitle = label("", 20f, bold = true)
        right.addView(tableTitle, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10); bottomMargin = dp(8) })
        table = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(dp(4), dp(4), dp(4), dp(40)) }
        right.addView(MarginScrollView(this, 24).apply {
            clipChildren = false; clipToPadding = false; isVerticalScrollBarEnabled = false
            isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(32)); addView(table)
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(right, FrameLayout.LayoutParams(tableW, MATCH, Gravity.END).apply { rightMargin = safeX })
        sidebar = AppSidebar(this, root, 5)
        setContentView(root)
        leftCol.addView(label(getString(R.string.nav_sport), 32f, bold = true), LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = dp(8) })
        // Finché i dati non arrivano: segnaposto al posto delle card e delle righe.
        leftCol.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; repeat(3) { addView(SkeletonView(context, 14f), LinearLayout.LayoutParams(dp(300), dp(156)).apply { rightMargin = dp(16) }) } })
        repeat(6) { leftCol.addView(SkeletonView(this, 12f), LinearLayout.LayoutParams(MATCH, dp(52)).apply { topMargin = dp(10) }) }
        render(football.cache.state.value?.data.orEmpty())
        scope.launch {
            runCatching { football.refresh(force = true) }
            render(football.cache.state.value?.data.orEmpty())
        }
    }

    private fun render(all: List<Match>) {
        if (all.isEmpty()) return
        val focusedTag = currentFocus?.tag as? String
        while (leftCol.childCount > 1) leftCol.removeViewAt(1)
        val now = System.currentTimeMillis()
        val teams = settings.current.footballTeams
        val active = football.activeLeagues().toSet()
        val open = { m: Match -> MatchUi.openChannels(this, scope, iptv, m) }
        // 1) La squadra del cuore: le sue prossime partite in card (in qualunque competizione).
        val mine = MatchUi.favoriteMatches(all, teams, 30, now)
        if (mine.isNotEmpty()) {
            section(teams.joinToString(" · "), resources.getQuantityString(R.plurals.sport_team_next, mine.size, mine.size), live = mine.any { it.live }, gold = true)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(0, dp(8), dp(8), dp(12)) }
            // Tre card per volta, larghe quanto la colonna (prima la terza restava tagliata dal bordo); le altre scorrono.
            val cardW = (leftW - dp(12) - 2 * dp(16)) / 3
            mine.take(8).forEach { row.addView(MatchUi.card(this, it, teams, open), LinearLayout.LayoutParams(cardW, dp(156)).apply { rightMargin = dp(16) }) }
            leftCol.addView(HorizontalScrollView(this).apply { isFocusable = false; isHorizontalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; addView(row) })
        }
        // 2) Ogni campionato: l'elenco delle partite (risultati delle ultime 48 ore, in corso, prossime), con l'etichetta della data.
        val shown = all.filter { (it.code in active || FootballRepository.isFavorite(it, teams)) && (if (it.finished) now - it.startMs < 48 * HOUR else it.startMs >= now - 3 * HOUR) }
        FootballRepository.LEAGUES.filter { code -> shown.any { it.code == code } }.forEach { code ->
            val list = shown.filter { it.code == code }.sortedWith(compareBy<Match>({ !it.finished }, { it.startMs }))
            section(FootballRepository.LEAGUE_NAMES[code] ?: code, resources.getQuantityString(R.plurals.sport_matches, list.size, list.size), live = list.any { it.live })
            list.take(14).forEach { m -> leftCol.addView(MatchUi.row(this, m, teams, open), LinearLayout.LayoutParams(MATCH, dp(52)).apply { bottomMargin = dp(8) }) }
        }
        if (shown.isEmpty() && mine.isEmpty()) leftCol.addView(label(getString(R.string.football_none), 16f, color = Palette.TEXT_DIM))
        // 3) A destra la classifica del campionato della preferita (o della Serie A).
        val code = mine.firstOrNull { it.code.endsWith(".1") }?.code ?: all.firstOrNull { FootballRepository.isFavorite(it, teams) && it.code.endsWith(".1") }?.code ?: "ita.1"
        scope.launch { standings(code, teams) }
        if (!rendered || focusedTag != null) {
            rendered = true
            leftCol.post { (focusedTag?.let { t -> leftCol.findViewWithTag<View>(t) } ?: firstFocusable(leftCol))?.requestFocus() }
        }
    }

    private fun firstFocusable(v: View): View? =
        if (v.isFocusable && v.tag is String) v else (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { firstFocusable(g.getChildAt(it)) } }

    private fun section(title: String, hint: String, live: Boolean = false, gold: Boolean = false) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        if (live) row.addView(View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Palette.LIVE) } },
            LinearLayout.LayoutParams(dp(12), dp(12)).apply { rightMargin = dp(10) })
        if (gold) row.addView(label("★", 20f, bold = true, color = MatchUi.GOLD), LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = dp(8) })
        row.addView(label(title, 22f, bold = true).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (hint.isNotEmpty()) row.addView(label(hint, 15f, color = Palette.TEXT_DIM))
        leftCol.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(20); bottomMargin = dp(8) })
    }

    /** La classifica come in ron1n-tv: posizione, squadra, G, DR, PT; le squadre preferite in oro. */
    private suspend fun standings(code: String, teams: List<String>) {
        val rows = football.standings(code)
        if (rows.isEmpty()) return
        tableTitle.text = getString(R.string.sport_table, FootballRepository.LEAGUE_NAMES[code] ?: code)
        table.removeAllViews()
        fun cells(v: List<String>, bold: Boolean, color: Int, logo: String? = null) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            v.forEachIndexed { i, t ->
                if (i == 1 && logo != null) addView(ImageView(this@SportActivity).apply { if (logo.isNotEmpty()) load(logo) }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(8) })
                addView(label(t, 15f, bold = bold, color = color).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END; gravity = if (i == 1) Gravity.START else Gravity.CENTER },
                    LinearLayout.LayoutParams(if (i == 1) 0 else dp(if (i == 0) 32 else 44), WRAP, if (i == 1) 1f else 0f))
            }
        }
        table.addView(cells(listOf("#", getString(R.string.sport_team), "G", "DR", "PT"), true, Palette.TEXT_DIM).apply { setPadding(dp(10), 0, dp(10), dp(6)) })
        var mine: View? = null
        rows.forEach { r ->
            val fav = teams.any { r.team.contains(it, ignoreCase = true) }
            val line = cells(listOf("${r.rank}", r.team, "${r.played}", r.diff, "${r.points}"), fav, if (fav) MatchUi.GOLD else Palette.TEXT, r.logo).apply {
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = GradientDrawable().apply { cornerRadius = dp(10f).toFloat(); setColor(if (fav) 0x33FFD54F else 0x0FFFFFFF); if (fav) setStroke(dp(2), 0xCCFFD54F.toInt()) }
                // Le righe prendono il focus per scorrere la classifica col telecomando (→ dalla colonna delle partite).
                isFocusable = true
                val ring = GradientDrawable().apply { cornerRadius = dp(10f).toFloat(); setStroke(dp(2), Color.WHITE); setColor(0) }
                setOnFocusChangeListener { v, has -> v.foreground = if (has) ring else null }
            }
            if (fav && mine == null) mine = line
            table.addView(line, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(4) })
        }
        // La riga della preferita in vista anche senza focus.
        mine?.let { v -> table.post { (table.parent as? ScrollView)?.smoothScrollTo(0, (v.top - dp(120)).coerceAtLeast(0)) } }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private companion object { const val HOUR = 3_600_000L }
}
