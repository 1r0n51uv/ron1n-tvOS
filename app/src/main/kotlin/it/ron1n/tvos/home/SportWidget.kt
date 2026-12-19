package it.ron1n.tvos.home

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil3.load
import it.ron1n.tvos.R
import it.ron1n.tvos.ui.GlassFrame
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.widgets.FootballRepository
import it.ron1n.tvos.widgets.Match
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Il widget calcio della Home con più informazioni e i colori delle squadre (ADR 0038). Lo stile si sceglie in Impostazioni → Widget:
 * - [STYLE_HERO] «Squadra del cuore»: la partita della preferita sui colori delle due squadre, loghi grandi, classifica; sotto la successiva.
 * - [STYLE_BANDS] «Fasce»: come le card della pagina Sport (squadre su fasce colorate, stadio e ora), poi due righe.
 * - [STYLE_BOARD] «Tabellone»: tre righe con la striscia dei colori delle squadre; la preferita in oro, le dirette in rosso.
 * - [STYLE_POSTER] «Locandina»: il logo della preferita sul suo colore, conto alla rovescia o risultato, posizione e punti.
 * La prima partita di [bind] è sempre quella della squadra preferita (se c'è), come nel widget di prima.
 * OK lo allarga sulle prossime partite (orari o risultati, la preferita in oro); OK di nuovo apre la pagina Sport, Indietro o
 * spostarsi lo richiudono.
 */
class SportWidget(c: Context, onClick: () -> Unit, onLongClick: () -> Unit) : GlassFrame(c, 26f, lensDp = 12f) {
    private val box = FrameLayout(c)
    var style = STYLE_HERO
        private set

    /** Allargato sulle prossime partite. */
    var expanded = false
        private set
    private var last: Triple<List<Match>, List<String>, Map<String, FootballRepository.Standing>>? = null

    init {
        clipToOutline = true
        addView(box, LayoutParams(MATCH, MATCH))
        focusScale(1.02f)
        setOnClickListener { if (expanded || last?.first.isNullOrEmpty()) onClick() else setExpanded(true) }
        setOnLongClickListener { onLongClick(); true }
        // Con «da solo» si allarga poco dopo aver preso il focus; spostandosi si richiude.
        val scaleL = onFocusChangeListener
        setOnFocusChangeListener { v, has ->
            scaleL?.onFocusChange(v, has)
            removeCallbacks(autoOpen)
            if (!has) setExpanded(false) else if (autoExpand) postDelayed(autoOpen, 450)
        }
        setOnKeyListener { _, code, e ->
            if (code == android.view.KeyEvent.KEYCODE_BACK && expanded) { if (e.action == android.view.KeyEvent.ACTION_UP) setExpanded(false); true } else false
        }
    }

    fun setStyle(s: String) { style = s }

    /** L'altezza attuale in dp: quella dello stile, o quella della lista allargata. */
    fun currentHeightDp(): Int = if (expanded) expandedHeightDp() else heightDp(style)

    private fun expandedHeightDp(): Int = 40 + (last?.first?.size ?: 0).coerceIn(1, EXPANDED_ROWS) * 38

    /** Si allarga da solo col focus (Impostazioni → Widget), invece che con OK. */
    var autoExpand = false
    private val autoOpen = Runnable { if (hasFocus() || isFocused) setExpanded(true) }
    private var heightAnim: android.animation.ValueAnimator? = null

    /** Allarga o richiude con un'animazione morbida dell'altezza (prima scattava). */
    private fun setExpanded(on: Boolean) {
        if (expanded == on) return
        expanded = on
        last?.let { (l, t, tb) -> bind(l, t, tb) }
        val lp = layoutParams as? LinearLayout.LayoutParams ?: return
        val from = if (lp.height > 0) lp.height else height
        val to = dp(currentHeightDp())
        heightAnim?.cancel()
        box.alpha = 0f; box.animate().alpha(1f).setDuration(260).start()
        heightAnim = android.animation.ValueAnimator.ofInt(from, to).apply {
            duration = 320; interpolator = android.view.animation.DecelerateInterpolator(1.6f)
            addUpdateListener { a -> lp.height = a.animatedValue as Int; layoutParams = lp }
            start()
        }
    }

    private var liveIndex = 0
    private val rotate = Runnable { liveIndex++; last?.let { (l, t, tb) -> if (!expanded) bind(l, t, tb) } }

    override fun onDetachedFromWindow() { removeCallbacks(rotate); super.onDetachedFromWindow() }

    /** [teams] le squadre preferite; [table] la loro riga di classifica (per nome, minuscolo), quando c'è. */
    fun bind(list: List<Match>, teams: List<String>, table: Map<String, FootballRepository.Standing>) {
        last = Triple(list, teams, table)
        // Il vetro velato di scuro (più da allargato): al centro del widget il chiaro del vetro copriva i colori e i nomi.
        shade = if (expanded) 0x73000000 else 0x33000000
        box.removeAllViews()
        val c = context
        if (expanded && list.isNotEmpty()) {
            box.addView(upcoming(list.take(EXPANDED_ROWS), teams), LayoutParams(MATCH, MATCH))
            return
        }
        if (list.isEmpty()) {
            box.addView(c.label(c.getString(R.string.widget_football_empty), 13f, color = Palette.TEXT_DIM), LayoutParams(WRAP, WRAP, Gravity.CENTER))
            return
        }
        // Partite in corso: chiuso, il widget mostra quella col risultato al posto della prossima; se sono più d'una, una alla volta
        // ogni 5 secondi (prima la partita della preferita di domani copriva quelle in corso, senza punteggio).
        removeCallbacks(rotate)
        val live = list.filter { it.live }.sortedByDescending { FootballRepository.isFavorite(it, teams) }
        val first = if (live.isEmpty()) list.first() else live[liveIndex.mod(live.size)]
        if (live.size > 1) postDelayed(rotate, 5_000)
        val rest = list.filter { it !== first }
        val fav = teams.firstOrNull { FootballRepository.isFavorite(first, listOf(it)) }
        val standing = fav?.let { f -> table.entries.firstOrNull { it.key.contains(f, true) || f.contains(it.key, true) }?.value }
        box.addView(when (style) {
            STYLE_BANDS -> bands(first, rest.take(1), teams)
            STYLE_BOARD -> board((listOf(first) + rest).take(3), teams)
            STYLE_POSTER -> poster(first, fav, standing)
            else -> hero(first, rest.firstOrNull(), fav, standing)
        }, LayoutParams(MATCH, MATCH))
    }

    // ------------------------------------------------------------------ 1. Squadra del cuore

    private fun hero(m: Match, next: Match?, fav: String?, st: FootballRepository.Standing?): View {
        val c = context
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        // Il fondo: a sinistra il colore della squadra di casa, a destra quello degli ospiti.
        val top = FrameLayout(c).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(shade(m.homeColor, 0xE6), shade(m.homeColor, 0x80), shade(m.awayColor, 0x80), shade(m.awayColor, 0xE6))) }
        val head = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(8), dp(12), 0) }
        head.addView(c.label(m.league, 11f, bold = true, color = 0xCCFFFFFF.toInt()).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(badge(m))
        top.addView(head, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        val mid = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(14), dp(10), 0) }
        mid.addView(side(m.home, m.homeLogo, 30), LinearLayout.LayoutParams(0, WRAP, 1f))
        mid.addView(c.label(centerText(m), if (m.live || m.finished) 24f else 17f, bold = true).apply { gravity = Gravity.CENTER; setSingleLine() }, LinearLayout.LayoutParams(dp(70), WRAP))
        mid.addView(side(m.away, m.awayLogo, 30), LinearLayout.LayoutParams(0, WRAP, 1f))
        top.addView(mid, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL))
        col.addView(top, LinearLayout.LayoutParams(MATCH, 0, 1f))
        // Sotto: solo la partita (quando e dove), come nella card «In arrivo»; niente partita successiva.
        val info = listOf(whenShort(m), m.venue).filter { it.isNotEmpty() }
        col.addView(c.label(info.joinToString("  ·  "), 11f, color = Palette.TEXT_DIM).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END; setPadding(dp(14), 0, dp(14), 0); gravity = Gravity.CENTER_VERTICAL },
            LinearLayout.LayoutParams(MATCH, dp(26)))
        return col
    }

    private fun side(name: String, logo: String, sizeDp: Int): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        addView(logoView(logo, sizeDp))
        addView(context.label(name, 12f, bold = true).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
    }

    // ------------------------------------------------------------------ 2. Fasce

    private fun bands(m: Match, others: List<Match>, teams: List<String>): View {
        val c = context
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(10), 0) }
        head.addView(c.label(m.league, 11f, color = Palette.TEXT_DIM).apply { setSingleLine() }, LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(badge(m))
        col.addView(head, LinearLayout.LayoutParams(MATCH, dp(24)))
        col.addView(band(m.home, m.homeLogo, m.homeScore, m.homeColor, m, teams), LinearLayout.LayoutParams(MATCH, dp(30)))
        col.addView(band(m.away, m.awayLogo, m.awayScore, m.awayColor, m, teams), LinearLayout.LayoutParams(MATCH, dp(30)))
        col.addView(c.label(listOf(whenShort(m), m.venue).filter { it.isNotEmpty() }.joinToString(" · "), 11f, color = 0xCCF2F4F8.toInt()).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END; setPadding(dp(14), 0, dp(14), 0); gravity = Gravity.CENTER_VERTICAL },
            LinearLayout.LayoutParams(MATCH, dp(22)))
        others.forEach { o -> col.addView(mini(o, teams), LinearLayout.LayoutParams(MATCH, dp(22))) }
        return col
    }

    private fun band(name: String, logo: String, score: String, color: String, m: Match, teams: List<String>): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, dp(14), 0)
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(shade(color, 0xE6), shade(color, 0x40)))
        addView(logoView(logo, 20), LinearLayout.LayoutParams(dp(20), dp(20)).apply { rightMargin = dp(10) })
        val star = if (teams.any { name.contains(it, true) }) " ★" else ""
        addView(context.label(name + star, 14f, bold = true).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (m.state != "pre" && score.isNotEmpty()) addView(context.label(score, 15f, bold = true))
    }

    private fun mini(m: Match, teams: List<String>): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0)
        addView(context.label(if (m.live) m.detail else whenShort(m), 10f, bold = m.live, color = if (m.live) Palette.LIVE else Palette.TEXT_DIM).apply { setSingleLine() }, LinearLayout.LayoutParams(dp(62), WRAP))
        addView(logoView(m.homeLogo, 14), LinearLayout.LayoutParams(dp(14), dp(14)).apply { rightMargin = dp(4) })
        val fav = FootballRepository.isFavorite(m, teams)
        val vs = if (m.live || m.finished) " ${m.homeScore}-${m.awayScore} " else " – "
        addView(context.label("${m.home}$vs${m.away}", 11f, bold = fav || m.live, color = if (fav) GOLD else Palette.TEXT).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(logoView(m.awayLogo, 14), LinearLayout.LayoutParams(dp(14), dp(14)).apply { leftMargin = dp(4) })
    }

    // ------------------------------------------------------------------ 3. Tabellone a colori

    private fun board(list: List<Match>, teams: List<String>): View {
        val c = context
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(8)) }
        col.addView(c.label(c.getString(R.string.widget_football), 11f, bold = true, color = Palette.TEXT_DIM), LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(4); bottomMargin = dp(4) })
        list.forEach { m ->
            val fav = FootballRepository.isFavorite(m, teams)
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, dp(8), 0)
                background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(shade(m.homeColor, 0x99), 0x40000000, shade(m.awayColor, 0x99))).apply {
                    cornerRadius = dp(10f).toFloat()
                    if (m.live) setStroke(dp(2), Palette.LIVE) else if (fav) setStroke(dp(2), GOLD)
                }
            }
            row.addView(logoView(m.homeLogo, 18), LinearLayout.LayoutParams(dp(18), dp(18)))
            row.addView(c.label(m.home, 12f, bold = true).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.END }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(5) })
            row.addView(c.label(centerText(m), 12f, bold = true, color = if (m.live) Palette.LIVE else Palette.TEXT).apply { gravity = Gravity.CENTER; setSingleLine() }, LinearLayout.LayoutParams(dp(50), WRAP))
            row.addView(c.label(m.away, 12f, bold = true).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(5) })
            row.addView(logoView(m.awayLogo, 18), LinearLayout.LayoutParams(dp(18), dp(18)))
            col.addView(row, LinearLayout.LayoutParams(MATCH, dp(30)).apply { bottomMargin = dp(5) })
        }
        return col
    }

    // ------------------------------------------------------------------ 4. Locandina

    private fun poster(m: Match, fav: String?, st: FootballRepository.Standing?): View {
        val c = context
        val homeFav = fav != null && m.home.contains(fav, true)
        val mine = if (homeFav || fav == null) Triple(m.home, m.homeLogo, m.homeColor) else Triple(m.away, m.awayLogo, m.awayColor)
        val other = if (homeFav || fav == null) Triple(m.away, m.awayLogo, m.awayColor) else Triple(m.home, m.homeLogo, m.homeColor)
        val root = FrameLayout(c).apply { background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(shade(mine.third, 0xF2), shade(mine.third, 0x66), 0x33000000)) }
        // Il logo grande della preferita, tutto dentro il riquadro (niente tagliato).
        root.addView(logoView(mine.second, 72), FrameLayout.LayoutParams(dp(72), dp(72), Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dp(12) })
        val right = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL; setPadding(0, dp(6), dp(14), dp(6)) }
        right.addView(badge(m))
        right.addView(c.label(if (m.live || m.finished) "${m.homeScore} – ${m.awayScore}" else countdown(m.startMs), 22f, bold = true).apply { setSingleLine(); gravity = Gravity.END }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) })
        right.addView(LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(c.label(if (homeFav) "vs" else "@", 11f, color = 0xCCFFFFFF.toInt()))
            addView(logoView(other.second, 18), LinearLayout.LayoutParams(dp(18), dp(18)).apply { leftMargin = dp(6); rightMargin = dp(6) })
            addView(c.label(other.first, 13f, bold = true).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END })
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(2) })
        right.addView(c.label(listOf(whenShort(m), m.league).joinToString(" · "), 11f, color = 0xCCFFFFFF.toInt()).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.END }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) })
        st?.let { right.addView(c.label(c.getString(R.string.sw_rank_full, it.rank, it.points, it.wins, it.draws, it.losses), 11f, bold = true, color = GOLD).apply { setSingleLine(); gravity = Gravity.END }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(2) }) }
        root.addView(right, FrameLayout.LayoutParams(dp(170), MATCH, Gravity.END))
        return root
    }

    // ------------------------------------------------------------------ allargato: le prossime partite

    private fun upcoming(list: List<Match>, teams: List<String>): View {
        val c = context
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(6)) }
        col.addView(c.label(c.getString(R.string.sw_upcoming), 11f, bold = true, color = Palette.TEXT_DIM), LinearLayout.LayoutParams(WRAP, dp(22)).apply { leftMargin = dp(4) })
        list.forEach { m ->
            val fav = FootballRepository.isFavorite(m, teams)
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, dp(8), 0)
                background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(shade(m.homeColor, 0x80), 0x40000000, shade(m.awayColor, 0x80))).apply {
                    cornerRadius = dp(10f).toFloat()
                    if (m.live) setStroke(dp(2), Palette.LIVE) else if (fav) setStroke(dp(2), GOLD)
                }
            }
            val top = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            top.addView(logoView(m.homeLogo, 16), LinearLayout.LayoutParams(dp(16), dp(16)))
            top.addView(c.label(m.home, 11f, bold = true, color = Palette.TEXT).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.END }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(4) })
            // Il risultato in diretta in bianco su una pillola rossa (in rosso sul rosso della cornice non si leggeva).
            top.addView(c.label(centerText(m), 11f, bold = true, color = Palette.TEXT).apply {
                gravity = Gravity.CENTER; setSingleLine()
                if (m.live) background = GradientDrawable().apply { cornerRadius = dp(6f).toFloat(); setColor(Palette.LIVE) }
            }, LinearLayout.LayoutParams(dp(44), WRAP))
            top.addView(c.label(m.away, 11f, bold = true, color = Palette.TEXT).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(4) })
            top.addView(logoView(m.awayLogo, 16), LinearLayout.LayoutParams(dp(16), dp(16)))
            row.addView(top, LinearLayout.LayoutParams(MATCH, WRAP))
            // Sotto: competizione e giorno (o minuto, o «Finale»).
            val sub = listOf(m.league, if (m.live) m.detail else if (m.finished) c.getString(R.string.sport_final) else whenShort(m)).filter { it.isNotEmpty() }.joinToString("  ·  ")
            row.addView(c.label(sub, 9f, color = if (fav) GOLD else Palette.TEXT_DIM).apply { gravity = Gravity.CENTER; setSingleLine(); ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(MATCH, WRAP))
            col.addView(row, LinearLayout.LayoutParams(MATCH, dp(34)).apply { bottomMargin = dp(4) })
        }
        return col
    }

    // ------------------------------------------------------------------ comuni

    private fun badge(m: Match): TextView {
        val c = context
        val (text, fill) = when {
            m.live -> (m.detail.ifEmpty { "LIVE" }) to Palette.LIVE
            m.finished -> c.getString(R.string.sport_final) to 0x66000000
            sameDay(m.startMs, 0) -> c.getString(R.string.sport_today) to 0x66000000
            sameDay(m.startMs, 1) -> c.getString(R.string.sport_tomorrow) to 0x66000000
            else -> SimpleDateFormat("EEE d", Locale.getDefault()).format(Date(m.startMs)).uppercase() to 0x66000000
        }
        return c.label(text, 10f, bold = true).apply {
            setShadowLayer(0f, 0f, 0f, 0); setSingleLine(); setPadding(dp(7), dp(1), dp(7), dp(1))
            background = GradientDrawable().apply { cornerRadius = dp(8f).toFloat(); setColor(fill); setStroke(dp(1), 0x55FFFFFF) }
        }
    }

    private fun logoView(url: String, sizeDp: Int) = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        if (url.isNotEmpty()) load(url)
    }

    /** In mezzo: il risultato (in corso o finale) o l'ora d'inizio. */
    private fun centerText(m: Match) = if (m.live || m.finished) "${m.homeScore} - ${m.awayScore}" else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(m.startMs))

    private fun whenShort(m: Match): String = when {
        m.live -> m.detail
        sameDay(m.startMs, 0) -> context.getString(R.string.sport_today_at, hm(m.startMs))
        sameDay(m.startMs, 1) -> context.getString(R.string.sport_tomorrow_at, hm(m.startMs))
        else -> SimpleDateFormat("EEE d MMM HH:mm", Locale.getDefault()).format(Date(m.startMs))
    }

    private fun hm(ms: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

    /** «tra 2 g 4 h», «tra 3 h», «tra 25 min». */
    private fun countdown(ms: Long): String {
        val mins = ((ms - System.currentTimeMillis()) / 60_000).coerceAtLeast(0)
        val d = mins / 1440; val h = (mins % 1440) / 60
        return when {
            d > 0 -> context.getString(R.string.sw_in_days, d, h)
            h > 0 -> context.getString(R.string.sw_in_hours, h)
            else -> context.getString(R.string.sw_in_minutes, mins)
        }
    }

    private fun sameDay(ms: Long, plusDays: Int): Boolean {
        val a = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, plusDays) }
        val b = Calendar.getInstance().apply { timeInMillis = ms }
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    companion object {
        const val STYLE_CLASSIC = "classic"
        const val STYLE_HERO = "hero"
        const val STYLE_BANDS = "bands"
        const val STYLE_BOARD = "board"
        const val STYLE_POSTER = "poster"
        val STYLES = listOf(STYLE_HERO, STYLE_BANDS, STYLE_BOARD, STYLE_POSTER, STYLE_CLASSIC)

        /** Il nome di uno stile, per il menu (Impostazioni e OK tenuto premuto sul widget). */
            fun styleName(id: String) = when (id) {
            STYLE_BANDS -> R.string.fw_bands
            STYLE_BOARD -> R.string.fw_board
            STYLE_POSTER -> R.string.fw_poster
            STYLE_CLASSIC -> R.string.fw_classic
            else -> R.string.fw_hero
        }
        private const val GOLD = 0xFFFFD54F.toInt()
        /** Quante partite nel widget allargato. */
        const val EXPANDED_ROWS = 7

        /** Altezza del widget per stile, in dp (il classico resta com'era). */
        /** Chiuso, ogni stile ha la stessa altezza (anche il classico): cambiando stile la colonna dei widget non si sposta. */
        const val COLLAPSED_DP = 132
        fun heightDp(@Suppress("UNUSED_PARAMETER") style: String) = COLLAPSED_DP

        /** Il colore di una squadra (esadecimale ESPN) con l'opacità data; quasi bianchi diventano grigi e i troppo chiari si scuriscono, per leggere il testo bianco. */
        fun shade(hex: String, alpha: Int): Int {
            val c = runCatching { Color.parseColor("#$hex") }.getOrDefault(0xFF2A2D35.toInt())
            val hsv = FloatArray(3).also { Color.colorToHSV(c, it) }
            if (hsv[2] > 0.75f && hsv[1] < 0.25f) hsv[2] = 0.45f
            hsv[2] = hsv[2].coerceAtMost(0.7f)
            return (Color.HSVToColor(hsv) and 0x00FFFFFF) or (alpha shl 24)
        }
    }
}
