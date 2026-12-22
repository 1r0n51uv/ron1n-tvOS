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
import it.ron1n.tvos.clips.Clip
import it.ron1n.tvos.clips.ClipUi
import it.ron1n.tvos.clips.ClipsRepository
import it.ron1n.tvos.iptv.IptvRepository
import it.ron1n.tvos.settings.AppSettings
import it.ron1n.tvos.ui.AppSidebar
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * La pagina Sport (ADR 0037, 0039). A sinistra la prima riga è della squadra del cuore (le sue prossime partite in card con i
 * colori delle squadre), poi per ogni campionato l'elenco delle partite con l'etichetta della data; a destra, fissa, la
 * classifica del campionato di riferimento (quello della preferita), con la sua riga in evidenza. OK su una partita apre i
 * canali dove vederla (guida TV e canali IPTV delle squadre), o i suoi highlights se è finita.
 */
class SportActivity : Activity() {
    private val football: FootballRepository by inject()
    private val settings: AppSettings by inject()
    private val iptv: IptvRepository by inject()
    private val clips: ClipsRepository by inject()
    /** Gli ultimi highlights dei campionati scelti; null finché si caricano. */
    private var latestClips: List<Clip>? = null
    private val scope = MainScope()
    private lateinit var sidebar: AppSidebar
    private lateinit var leftCol: LinearLayout
    private lateinit var leftScroll: ScrollView
    private lateinit var table: LinearLayout
    private lateinit var tableTitle: android.widget.TextView
    private var leftW = 0
    private var rendered = false

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // ← e → sulle righe di una competizione passano alla giornata precedente e successiva (prima della barra laterale).
        if (!sidebar.open && (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT || event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            val f = currentFocus
            val code = f?.let { rowCode[it] }
            if (code != null) {
                val by = if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                val more = roundIdx[code]?.let { roundsBy[code]?.getOrNull(it + by) } != null
                // Finite le giornate, una nuova pressione esce dalla riga: a sinistra la barra laterale, a destra la classifica.
                if (event.action != KeyEvent.ACTION_DOWN || more || event.repeatCount > 0) {
                    if (event.action == KeyEvent.ACTION_DOWN && more) shiftRound(code, by, boxes[code]?.indexOfChild(f) ?: 0)
                    return true
                }
            }
        }
        if (!sidebar.open && moveFocus(event)) return true
        return sidebar.handleKey(event) || super.dispatchKeyEvent(event)
    }

    /** La card da cui si è usciti da ogni riga orizzontale (il suo tag), e dalla colonna di sinistra andando alla classifica. */
    private val lastIn = HashMap<Any, Any?>()
    private var lastLeft: Any? = null

    /** Le righe della colonna di sinistra, dall'alto: quelle di card (più elementi) e le partite (una per riga). */
    private fun leftRows(): List<List<View>> = (0 until leftCol.childCount).map { leftCol.getChildAt(it) }.flatMap { v ->
        when {
            v is HorizontalScrollView -> listOf((v.getChildAt(0) as LinearLayout).let { r -> (0 until r.childCount).map { r.getChildAt(it) } }.filter { it.isFocusable })
            boxes.containsValue(v) -> (v as LinearLayout).let { b -> (0 until b.childCount).map { listOf(b.getChildAt(it)) } }
            else -> emptyList()
        }
    }.filter { it.isNotEmpty() }

    /**
     * Su e giù una riga alla volta, senza saltare tra la colonna di sinistra e la classifica (la ricerca del focus di Android sceglie
     * l'elemento più vicino sullo schermo, anche dell'altra colonna). Tra due righe di card si resta nella stessa colonna; arrivando
     * da una partita si torna sull'ultima card. ← dalla classifica riporta dov'eri a sinistra.
     */
    private fun moveFocus(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val f = currentFocus ?: return false
        val inTable = f.parent === table
        val dir = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> -1
            KeyEvent.KEYCODE_DPAD_DOWN -> 1
            KeyEvent.KEYCODE_DPAD_LEFT -> return if (inTable) lastLeft?.let { leftCol.findViewWithTag<View>(it) }?.requestFocus() == true else sideways(f, -1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> return inTable || sideways(f, 1)
            else -> return false
        }
        if (inTable) { table.getChildAt(table.indexOfChild(f) + dir)?.takeIf { it.isFocusable }?.requestFocus(); return true }
        val rows = leftRows()
        val at = rows.indexOfFirst { f in it }
        if (at < 0) return false
        val from = rows[at]
        if (f.parent.parent is HorizontalScrollView) lastIn[(f.parent.parent as View).tag] = f.tag
        val to = rows.getOrNull(at + dir) ?: run { if (dir < 0) leftScroll.smoothScrollTo(0, 0); return true }
        val strip = to[0].parent.parent as? HorizontalScrollView
        val target = when {
            strip == null -> to[0]
            f.parent.parent is HorizontalScrollView -> nearest(f, to, strip)
            else -> to.firstOrNull { it.tag == lastIn[strip.tag] } ?: nearest(f, to, strip)
        }
        target.requestFocus()
        return true
    }

    /**
     * ← e → nella colonna di sinistra: la card accanto; dal bordo la barra laterale o, a destra, la riga della classifica alla stessa
     * altezza. Android sceglierebbe anche le card scorse fuori dallo schermo delle altre righe.
     */
    private fun sideways(f: View, by: Int): Boolean {
        val row = leftRows().firstOrNull { f in it } ?: return false
        val next = row.getOrNull(row.indexOf(f) + by)
        if (next != null) return next.requestFocus()
        if (by < 0) { sidebar.openFrom(f); return true }
        lastLeft = f.tag
        fun y(v: View) = IntArray(2).also { v.getLocationOnScreen(it) }[1] + v.height / 2
        (0 until table.childCount).map { table.getChildAt(it) }.filter { it.isFocusable }.minByOrNull { kotlin.math.abs(y(it) - y(f)) }?.requestFocus()
        return true
    }

    /** Tra le card intere a schermo della riga [to], quella col bordo sinistro più vicino a quello di [from]. */
    private fun nearest(from: View, to: List<View>, strip: View): View {
        fun x(v: View) = IntArray(2).also { v.getLocationOnScreen(it) }[0]
        val left = x(strip) - dp(12)
        return to.filter { x(it) >= left && x(it) + it.width <= left + strip.width + dp(24) }.ifEmpty { to }.minBy { kotlin.math.abs(x(it) - x(from)) }
    }

    /** Il focus aspetta sulla colonna mentre le sue righe si rifanno: altrimenti Android lo sposta da un'altra parte e la pagina scorre. */
    private fun parkFocus(on: Boolean) {
        leftCol.isFocusable = on
        if (on) leftCol.requestFocus()
    }

    /** Le giornate di ogni competizione, quella mostrata, il riquadro delle sue righe e la sua etichetta; le righe → la loro competizione. */
    private val roundsBy = HashMap<String, List<List<Match>>>()
    private val roundIdx = HashMap<String, Int>()
    private val boxes = HashMap<String, LinearLayout>()
    private val roundLabels = HashMap<String, android.widget.TextView>()
    private val rowCode = java.util.WeakHashMap<View, String>()
    private var teamsNow: List<String> = emptyList()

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
        // A sinistra un margine dentro lo scorrimento: le righe col focus si ingrandiscono e prima perdevano il bordo sinistro.
        leftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(dp(24), top, dp(12), dp(80)) }
        if (android.os.Build.VERSION.SDK_INT >= 26) leftCol.defaultFocusHighlightEnabled = false
        leftScroll = MarginScrollView(this).apply {
            clipChildren = false; clipToPadding = false; isVerticalScrollBarEnabled = false
            isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(48)); addView(leftCol)
        }
        root.addView(leftScroll, FrameLayout.LayoutParams(leftW + dp(36), MATCH, Gravity.START).apply { leftMargin = inset - dp(24) })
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
            latestClips = clips.latest(football.activeLeagues(), settings.current.footballTeams, 8)
            render(football.cache.state.value?.data.orEmpty())
        }
        scope.launch {
            runCatching { football.refresh(force = true) }
            render(football.cache.state.value?.data.orEmpty())
            // Finché la pagina è aperta: i risultati in corso si aggiornano (ogni 5 minuti con una partita in corso).
            while (isActive) {
                delay(60_000)
                if (runCatching { football.refresh() }.getOrDefault(false)) render(football.cache.state.value?.data.orEmpty())
            }
        }
    }

    private fun render(all: List<Match>) {
        if (all.isEmpty()) return
        val focused = currentFocus?.takeIf { f -> leftRows().any { f in it } }
        val focusedTag = focused?.tag as? String
        val scrollY = leftScroll.scrollY
        val scrollX = strips().associate { it.tag to it.scrollX }
        if (focused != null) parkFocus(true)
        while (leftCol.childCount > 1) leftCol.removeViewAt(1)
        val now = System.currentTimeMillis()
        val teams = settings.current.footballTeams
        val active = football.activeLeagues().toSet()
        val open = { m: Match -> MatchUi.open(this, scope, iptv, m) }
        // 1) La squadra del cuore: le sue prossime partite in card (in qualunque competizione).
        val mine = MatchUi.favoriteMatches(all, teams, 30, now)
        if (mine.isNotEmpty()) {
            section(teams.joinToString(" · "), resources.getQuantityString(R.plurals.sport_team_next, mine.size, mine.size), live = mine.any { it.live }, gold = true)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(0, dp(8), dp(8), dp(12)) }
            // Tre card per volta, larghe quanto la colonna (prima la terza restava tagliata dal bordo); le altre scorrono.
            val cardW = (leftW - dp(12) - 2 * dp(16)) / 3
            mine.take(8).forEach { row.addView(MatchUi.card(this, it, teams, open), LinearLayout.LayoutParams(cardW, dp(156)).apply { rightMargin = dp(16) }) }
            leftCol.addView(strip("squadra", row))
        }
        // 2) Gli ultimi highlights, con la ricerca in fondo alla riga; finché si caricano, segnaposto alti uguale (le righe sotto non si spostano).
        run {
            section(getString(R.string.clips_title), clips.sourceName)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(0, dp(8), dp(8), dp(12)) }
            val w = (leftW - dp(12) - 2 * dp(16)) / 3
            val cards = latestClips?.let { list -> list.map { ClipUi.card(this, it, w) } + ClipUi.searchCard(this, clips.sourceName) } ?: List(3) { SkeletonView(this, 14f) }
            cards.forEach { v ->
                row.addView(v, LinearLayout.LayoutParams(w, ClipUi.height(this, w)).apply { rightMargin = dp(16) })
            }
            leftCol.addView(strip("highlights", row))
        }
        // 3) Ogni competizione scelta nelle impostazioni (e quelle della preferita): una giornata alla volta, ← → per le altre.
        teamsNow = teams
        val codes = FootballRepository.LEAGUES.filter { code -> (code in active || all.any { it.code == code && FootballRepository.isFavorite(it, teams) }) && all.any { it.code == code } }
        boxes.clear(); roundLabels.clear()
        codes.forEach { code ->
            val rounds = Rounds.split(all.filter { it.code == code })
            roundsBy[code] = rounds
            val idx = (roundIdx[code] ?: Rounds.current(rounds)).coerceIn(0, rounds.lastIndex)
            roundIdx[code] = idx
            val label = section(FootballRepository.LEAGUE_NAMES[code] ?: code, "", live = rounds[idx].any { it.live })
            roundLabels[code] = label
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
            boxes[code] = box
            leftCol.addView(box, LinearLayout.LayoutParams(MATCH, WRAP))
            fillRound(code, -1)
        }
        val shown = codes
        if (shown.isEmpty() && mine.isEmpty()) leftCol.addView(label(getString(R.string.football_none), 16f, color = Palette.TEXT_DIM))
        // 4) A destra la classifica del campionato della preferita (o della Serie A).
        val code = mine.firstOrNull { it.code.endsWith(".1") }?.code ?: all.firstOrNull { FootballRepository.isFavorite(it, teams) && it.code.endsWith(".1") }?.code ?: "ita.1"
        scope.launch { standings(code, teams) }
        val first = !rendered
        rendered = true
        // Dopo che le righe nuove hanno le loro misure: la pagina e le righe tornano dov'erano, col focus sullo stesso elemento.
        leftCol.post {
            strips().forEach { s -> scrollX[s.tag]?.let { s.scrollTo(it, 0) } }
            if (!first) leftScroll.scrollTo(0, scrollY)
            if ((first && !sidebar.open) || leftCol.isFocused) (focusedTag?.let { t -> leftCol.findViewWithTag<View>(t) } ?: firstFocusable(leftCol))?.requestFocus()
            parkFocus(false)
        }
    }

    private fun strips() = (0 until leftCol.childCount).mapNotNull { leftCol.getChildAt(it) as? HorizontalScrollView }

    private fun strip(name: String, row: View) = HorizontalScrollView(this).apply {
        tag = name; isFocusable = false; isHorizontalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; addView(row)
    }

    private fun firstFocusable(v: View): View? =
        if (v.isFocusable && v.tag is String) v else (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { firstFocusable(g.getChildAt(it)) } }

    /** Le righe della giornata scelta di [code]; [focusAt] la riga a cui dare il focus (−1 nessuna). */
    private fun fillRound(code: String, focusAt: Int) {
        val rounds = roundsBy[code] ?: return
        val box = boxes[code] ?: return
        val idx = roundIdx[code] ?: return
        val round = rounds.getOrNull(idx) ?: return
        val open = { m: Match -> MatchUi.open(this, scope, iptv, m) }
        if (focusAt >= 0) parkFocus(true)
        box.removeAllViews()
        round.sortedBy { it.startMs }.forEach { m ->
            val row = MatchUi.row(this, m, teamsNow, open)
            rowCode[row] = code
            // La stessa partita può essere anche tra le card della preferita: tag diversi, o il focus tornerebbe su quella.
            row.tag = "riga:${m.id}"
            box.addView(row, LinearLayout.LayoutParams(MATCH, dp(52)).apply { bottomMargin = dp(8) })
        }
        val cup = code.startsWith("uefa") || code.contains("coppa")
        val prev = if (idx > 0) "‹  " else "    "; val next = if (idx < rounds.lastIndex) "  ›" else "    "
        roundLabels[code]?.text = prev + getString(if (cup) R.string.sport_round_cup else R.string.sport_round_league) + " · " + Rounds.label(round) + next
        if (focusAt >= 0) { box.getChildAt(focusAt.coerceAtMost(box.childCount - 1))?.requestFocus(); parkFocus(false) }
    }

    private fun shiftRound(code: String, by: Int, pos: Int) {
        val rounds = roundsBy[code] ?: return
        val idx = ((roundIdx[code] ?: 0) + by).coerceIn(0, rounds.lastIndex)
        if (idx == roundIdx[code]) return
        roundIdx[code] = idx
        fillRound(code, pos)
    }

    private fun section(title: String, hint: String, live: Boolean = false, gold: Boolean = false): android.widget.TextView {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        if (live) row.addView(View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Palette.LIVE) } },
            LinearLayout.LayoutParams(dp(12), dp(12)).apply { rightMargin = dp(10) })
        if (gold) row.addView(label("★", 20f, bold = true, color = MatchUi.GOLD), LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = dp(8) })
        row.addView(label(title, 22f, bold = true).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f))
        val hintView = label(hint, 15f, color = Palette.TEXT_DIM).apply { setSingleLine() }
        row.addView(hintView)
        leftCol.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(20); bottomMargin = dp(8) })
        return hintView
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
