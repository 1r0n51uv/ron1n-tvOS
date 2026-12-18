package it.ron1n.tvos.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.format.DateFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import coil3.load
import it.ron1n.tvos.R
import it.ron1n.tvos.settings.PlayerStyle
import it.ron1n.tvos.ui.GlassButton
import it.ron1n.tvos.ui.GlassFrame
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.Tv
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.glassPill
import it.ron1n.tvos.ui.label
import java.util.Date

/** Quello che i comandi del player chiedono all'Activity. */
interface PlayerControls {
    fun playPause()
    fun seekBy(ms: Long)
    fun audio()
    fun subtitles()
    fun sources()
    fun nextEpisode()
    fun episodes()
    fun aspect()
}

/**
 * I comandi del player (ADR 0032), in due stili scelti nelle impostazioni:
 * - [PlayerStyle.NUVIO]: come Nuvio, titolo e barra in basso sulla sfumatura, pulsanti rotondi
 *   in una capsula di Liquid Glass, tempo a destra; ora e «Finisce alle» in alto.
 * - [PlayerStyle.APPLE]: come Apple TV, un pannello di vetro in basso con titolo, barra, tempo
 *   trascorso e mancante e i pulsanti a destra.
 * In pausa, dopo qualche secondo, compare «Stai guardando» con logo e trama (come Nuvio).
 */
class PlayerOverlay(private val c: Context, private val style: PlayerStyle, private val cb: PlayerControls) {

    val root = FrameLayout(c).apply { clipChildren = false; clipToPadding = false }
    private val controls = FrameLayout(c).apply { clipChildren = false; clipToPadding = false; visibility = View.GONE }
    /** L'orologio in una capsula di liquid glass larga quanto serve a contenere ora e «finisce alle». */
    private val clock = GlassFrame(c, 24f, lensDp = 8f).apply { visibility = View.GONE; clipChildren = false }
    private val clockCol = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(c.dp(26), c.dp(12), c.dp(26), c.dp(12)); minimumWidth = c.dp(190) }
    private val endsAt = c.label(sizeSp = 17f, color = Palette.TEXT_DIM)
    private val title = c.label(sizeSp = if (style == PlayerStyle.NUVIO) 28f else 22f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val subtitle = c.label(sizeSp = 15f, color = Palette.TEXT_DIM).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val elapsed = c.label(sizeSp = 15f, color = Palette.TEXT)
    private val remaining = c.label(sizeSp = 15f, color = Palette.TEXT_DIM)
    val bar = SeekBarView(c)
    private val buttons = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
    lateinit var playButton: View
        private set
    private lateinit var playGlyph: ImageView
    private var nextButton: View? = null
    private var sourcesButton: View? = null
    private var episodesButton: View? = null

    // «Stai guardando»
    private val pause = FrameLayout(c).apply { visibility = View.GONE; setBackgroundColor(0x8C000000.toInt()) }
    private val pauseLogo = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true; visibility = View.GONE }
    private val pauseTitle = c.label(sizeSp = 40f, bold = true).apply { maxLines = 2 }
    private val pauseMeta = it.ron1n.tvos.ui.MetaRow(c, 16f)
    private val pauseOverview = c.label(sizeSp = 17f).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.15f) }

    // Pannello laterale delle scelte (audio, sottotitoli)
    private var panel: View? = null
    val panelOpen get() = panel != null

    /** L'altezza del blocco dei comandi (titolo, barra, pulsanti, margine in basso): serve a mettere sopra di lui il pulsante «Salta». */
    fun blockHeight(): Int = controls.getChildAt(controls.childCount - 1)?.height ?: 0

    private val safeX: Int
    private val safeY: Int

    init {
        val dm = c.resources.displayMetrics
        safeX = (dm.widthPixels * 130 / 1920f).toInt()
        safeY = (dm.heightPixels * 72 / 1080f).toInt()
        buildPause()
        if (style == PlayerStyle.NUVIO) buildNuvio() else buildApple()
        buildClock()
        root.addView(controls, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    // ------------------------------------------------------------------ costruzione

    private fun buildClock() {
        clock.addView(clockCol, FrameLayout.LayoutParams(WRAP, WRAP))
        clockCol.addView(TextClock(c).apply {
            typeface = it.ron1n.tvos.ui.Fonts.regular
            format24Hour = "HH:mm"; format12Hour = "HH:mm"
            setTextColor(Palette.TEXT); textSize = 34f
            setShadowLayer(c.dp(4f).toFloat(), 0f, 0f, 0x99000000.toInt())
        })
        clockCol.addView(endsAt, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = c.dp(2) })
        root.addView(clock, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, safeY, safeX, 0) })
    }

    private fun buildNuvio() {
        controls.addView(View(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xB3000000.toInt(), 0x00000000))
        }, FrameLayout.LayoutParams(MATCH, c.dp(140), Gravity.TOP))
        controls.addView(View(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0x99000000.toInt(), 0xE6000000.toInt()))
        }, FrameLayout.LayoutParams(MATCH, c.dp(260), Gravity.BOTTOM))
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        col.addView(title)
        col.addView(subtitle, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = c.dp(2) })
        // Barra a tre livelli: capsula esterna in liquid glass, sotto il tratto in buffer (grigio) e il progresso vero (bianco). Selezionata, ha un cerchio liquid alla fine.
        val barBox = FrameLayout(c).apply { clipChildren = false; clipToPadding = false }
        val barGlass = GlassFrame(c, 12f, lensDp = 4f).apply { clipChildren = false; clipToPadding = false }
        bar.glassTrack = true
        barGlass.addView(bar, FrameLayout.LayoutParams(MATCH, MATCH))
        barBox.addView(barGlass, FrameLayout.LayoutParams(MATCH, MATCH))
        // Il pallino alla fine del tratto visto: bianco, ben visibile.
        val knob = View(c).apply { visibility = View.GONE; background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }; elevation = c.dp(6f).toFloat() }
        barBox.addView(knob, FrameLayout.LayoutParams(c.dp(34), c.dp(34), Gravity.CENTER_VERTICAL or Gravity.START))
        bar.onFraction = { f, focused ->
            knob.visibility = if (focused) View.VISIBLE else View.GONE
            // Alla fine del tratto visto: stessa geometria del disegno della barra (margine di 5 dp).
            val inner = (barBox.width - c.dp(10f)).coerceAtLeast(0)
            knob.translationX = c.dp(5f) + inner * f - c.dp(17f)
        }
        col.addView(barBox, LinearLayout.LayoutParams(MATCH, c.dp(24)).apply { topMargin = c.dp(14) })
        // Menu al centro in una capsula di vetro: a sinistra gli altri comandi, Play/Pausa al centro, a destra prossimo episodio, sottotitoli e audio; sotto il tempo.
        val capsule = GlassFrame(c, 32f, lensDp = 10f).apply { clipChildren = false; clipToPadding = false }
        buttons.setPadding(c.dp(6), c.dp(6), c.dp(6), c.dp(6))
        capsule.addView(buttons, FrameLayout.LayoutParams(WRAP, WRAP))
        addButtons(inCapsule = true)
        balance()
        col.addView(capsule, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = c.dp(14); gravity = Gravity.CENTER_HORIZONTAL })
        col.addView(LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; addView(elapsed); addView(c.label(" / ", 15f, color = Palette.TEXT_DIM)); addView(remaining) },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = c.dp(8); gravity = Gravity.CENTER_HORIZONTAL })
        controls.addView(col, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(safeX, 0, safeX, safeY) })
    }

    private fun buildApple() {
        controls.addView(View(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0x80000000.toInt()))
        }, FrameLayout.LayoutParams(MATCH, c.dp(300), Gravity.BOTTOM))
        val panel = GlassFrame(c, 30f, lensDp = 12f).apply { clipChildren = false; clipToPadding = false }
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(c.dp(28), c.dp(20), c.dp(28), c.dp(18)) }
        val top = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
        top.addView(LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; addView(title); addView(subtitle) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        top.addView(buttons, LinearLayout.LayoutParams(WRAP, WRAP))
        addButtons(inCapsule = false)
        col.addView(top)
        col.addView(bar, LinearLayout.LayoutParams(MATCH, c.dp(22)).apply { topMargin = c.dp(14) })
        col.addView(LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(elapsed, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(remaining)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = c.dp(6) })
        panel.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        controls.addView(panel, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(safeX, 0, safeX, safeY) })
    }

    private fun addButtons(inCapsule: Boolean) {
        val size = if (inCapsule) 52 else 46
        if (inCapsule) {
            // Tre zone: gli altri comandi a sinistra, Play/Pausa al centro, prossimo episodio, sottotitoli e audio a destra.
            val left = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
            val right = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.START or Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
            val (v, g) = roundButton(R.drawable.ic_pause, R.string.player_pause, size) { cb.playPause() }
            playButton = v; playGlyph = g
            leftGroup = left; rightGroup = right
            buttons.addView(left, LinearLayout.LayoutParams(WRAP, WRAP))
            buttons.addView(v, LinearLayout.LayoutParams(c.dp(size), c.dp(size)).apply { leftMargin = c.dp(10); rightMargin = c.dp(10) })
            buttons.addView(right, LinearLayout.LayoutParams(WRAP, WRAP))
            fun add(into: LinearLayout, b: View) { into.addView(b); (b.layoutParams as LinearLayout.LayoutParams).apply { if (into.childCount > 1) { if (into === left) rightMargin = 0; leftMargin = c.dp(6) } } }
            episodesButton = roundButton(R.drawable.ic_list, R.string.player_episodes, size) { cb.episodes() }.first.also { it.visibility = View.GONE; add(left, it) }
            sourcesButton = roundButton(R.drawable.ic_swap, R.string.player_sources, size) { cb.sources() }.first.also { it.visibility = View.GONE; add(left, it) }
            add(left, roundButton(R.drawable.ic_aspect, R.string.player_aspect, size) { cb.aspect() }.first)
            nextButton = roundButton(R.drawable.ic_skip_next, R.string.player_next_episode, size) { cb.nextEpisode() }.first.also { it.visibility = View.GONE; add(right, it) }
            add(right, roundButton(R.drawable.ic_cc, R.string.player_subtitles, size) { cb.subtitles() }.first)
            add(right, roundButton(R.drawable.ic_audio, R.string.player_audio, size) { cb.audio() }.first)
            return
        }
        nextButton = roundButton(R.drawable.ic_skip_next, R.string.player_next_episode, size) { cb.nextEpisode() }.first.also { it.visibility = View.GONE; buttons.addView(it) }
        buttons.addView(roundButton(R.drawable.ic_aspect, R.string.player_aspect, size) { cb.aspect() }.first)
        buttons.addView(roundButton(R.drawable.ic_cc, R.string.player_subtitles, size) { cb.subtitles() }.first)
        buttons.addView(roundButton(R.drawable.ic_audio, R.string.player_audio, size) { cb.audio() }.first)
        sourcesButton = roundButton(R.drawable.ic_swap, R.string.player_sources, size) { cb.sources() }.first.also { it.visibility = View.GONE; buttons.addView(it) }
        episodesButton = roundButton(R.drawable.ic_list, R.string.player_episodes, size) { cb.episodes() }.first.also { it.visibility = View.GONE; buttons.addView(it) }
        if (!inCapsule) {
            // Stile Apple: niente pulsante Play (lo fa OK), il primo comando è la barra.
            playButton = bar
            playGlyph = ImageView(c)
        }
        (0 until buttons.childCount).forEach { i -> (buttons.getChildAt(i).layoutParams as LinearLayout.LayoutParams).leftMargin = if (i == 0) 0 else c.dp(if (inCapsule) 6 else 12) }
    }

    /** Pulsante rotondo: trasparente nella capsula di vetro, bianco pieno col focus. */
    private fun roundButton(icon: Int, desc: Int, sizeDp: Int, onClick: () -> Unit): Pair<View, ImageView> {
        val glyph = ImageView(c).apply { setImageResource(icon) }
        val v = FrameLayout(c).apply {
            addView(glyph, FrameLayout.LayoutParams(c.dp(sizeDp * 0.5f), c.dp(sizeDp * 0.5f), Gravity.CENTER))
            contentDescription = c.getString(desc)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (style == PlayerStyle.APPLE) 0x26FFFFFF else 0) }
        }
        v.focusScale(1.1f)
        val prev = v.onFocusChangeListener
        v.setOnFocusChangeListener { x, has ->
            prev?.onFocusChange(x, has)
            x.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (has) Tv.FOCUS_FILL else if (style == PlayerStyle.APPLE) 0x26FFFFFF else 0) }
            glyph.imageTintList = ColorStateList.valueOf(Tv.ink(has))
        }
        v.setOnClickListener { onClick() }
        v.layoutParams = LinearLayout.LayoutParams(c.dp(sizeDp), c.dp(sizeDp))
        return v to glyph
    }

    private fun buildPause() {
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(c.label(c.getString(R.string.player_watching), 17f, color = Palette.TEXT_DIM))
        col.addView(pauseLogo, LinearLayout.LayoutParams(c.dp(380), c.dp(120)).apply { topMargin = c.dp(14) })
        col.addView(pauseTitle, LinearLayout.LayoutParams(c.dp(760), WRAP).apply { topMargin = c.dp(10) })
        col.addView(pauseMeta, LinearLayout.LayoutParams(c.dp(900), WRAP).apply { topMargin = c.dp(14) })
        col.addView(pauseOverview, LinearLayout.LayoutParams(c.dp(760), WRAP).apply { topMargin = c.dp(10) })
        pause.addView(col, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply { setMargins(safeX, 0, safeX, safeY + c.dp(20)) })
        root.addView(pause, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    // ------------------------------------------------------------------ stato

    val visible get() = controls.visibility == View.VISIBLE
    val focused get() = controls.hasFocus()

    fun setTitle(t: String, sub: String) {
        title.text = t
        subtitle.text = sub
        subtitle.visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE
    }

    /** «Stai guardando»: titolo o logo, riga dei dati con i voti IMDb e TMDB (come Nuvio) e trama. */
    fun setPauseInfo(name: String, parts: List<String>, overview: String, logo: String, imdb: String = "", tmdb: Double = 0.0, certification: String = "") {
        pauseTitle.text = name
        pauseMeta.set(parts, imdb, tmdb, certification)
        pauseOverview.text = overview
        pauseOverview.visibility = if (overview.isEmpty()) View.GONE else View.VISIBLE
        if (logo.isNotEmpty()) { pauseLogo.visibility = View.VISIBLE; pauseTitle.visibility = View.GONE; pauseLogo.load(logo) }
        else { pauseLogo.visibility = View.GONE; pauseTitle.visibility = View.VISIBLE }
    }

    fun setNextVisible(on: Boolean) { nextButton?.visibility = if (on) View.VISIBLE else View.GONE; balance() }
    fun setSourcesVisible(on: Boolean) { sourcesButton?.visibility = if (on) View.VISIBLE else View.GONE; balance() }
    fun setEpisodesVisible(on: Boolean) { episodesButton?.visibility = if (on) View.VISIBLE else View.GONE; balance() }

    private var leftGroup: LinearLayout? = null
    private var rightGroup: LinearLayout? = null

    /** La capsula è larga quanto serve: i due lati hanno la stessa larghezza (quella del lato più pieno) così Play/Pausa resta al centro, senza spazio dove non ci sono icone. */
    private fun balance() {
        val l = leftGroup ?: return; val r = rightGroup ?: return
        fun count(g: LinearLayout) = (0 until g.childCount).count { g.getChildAt(it).visibility != View.GONE }
        val n = maxOf(count(l), count(r))
        val w = if (n == 0) 0 else n * c.dp(52) + (n - 1) * c.dp(6)
        l.minimumWidth = w; r.minimumWidth = w
        l.requestLayout(); r.requestLayout()
    }
    /** In diretta non c'è barra da scorrere. */
    fun setLive(on: Boolean) { bar.isFocusable = !on; if (on) { elapsed.text = ""; remaining.text = "" } }

    fun update(posMs: Long, durMs: Long, bufferedMs: Long, playing: Boolean) {
        bar.set(posMs, durMs, bufferedMs)
        elapsed.text = fmt(posMs)
        remaining.text = if (style == PlayerStyle.APPLE) "-" + fmt((durMs - posMs).coerceAtLeast(0)) else fmt(durMs)
        if (::playGlyph.isInitialized) playGlyph.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        if (::playButton.isInitialized && playButton !== bar) playButton.contentDescription = c.getString(if (playing) R.string.player_pause else R.string.player_play)
        val end = Date(System.currentTimeMillis() + (durMs - posMs).coerceAtLeast(0))
        endsAt.text = if (durMs > 0) c.getString(R.string.player_ends_at, DateFormat.format("HH:mm", end)) else ""
    }

    /** Diretta: quanto del programma in onda è già andato. */
    fun updateLive(fraction: Float) = bar.set((fraction * 1000).toLong(), 1000, 0)

    /** Comandi visibili o no: i sottotitoli salgono sopra i comandi quando ci sono. */
    var onShown: ((Boolean) -> Unit)? = null

    fun show(focus: Boolean) {
        hidePause()
        val wasVisible = visible
        if (controls.visibility != View.VISIBLE) { controls.visibility = View.VISIBLE; onShown?.invoke(true) }
        clock.visibility = View.VISIBLE
        // Dopo il layout: appena resa visibile, la barra prende da sola il focus (se nella finestra non c'era) al posto di Play,
        // e ←/→ spostavano il video invece di muoversi tra i comandi. Se è stato Android a darlo alla barra, va su Play.
        if (focus) controls.post {
            if (!controls.hasFocus() || (!wasVisible && bar.isFocused && playButton !== bar)) (if (playButton.isFocusable) playButton else buttons.getChildAt(0))?.requestFocus()
        }
    }

    fun hide() {
        if (controls.hasFocus()) controls.clearFocus()
        if (controls.visibility == View.VISIBLE) { controls.visibility = View.GONE; onShown?.invoke(false) }
        clock.visibility = View.GONE
    }

    fun showPause() {
        if (panelOpen) return
        hide()
        pause.alpha = 0f
        pause.visibility = View.VISIBLE
        clock.visibility = View.VISIBLE
        endsAt.visibility = View.GONE
        pause.animate().alpha(1f).setDuration(300).start()
    }

    fun hidePause() {
        if (pause.visibility != View.VISIBLE) return
        pause.visibility = View.GONE
        endsAt.visibility = View.VISIBLE
        if (!visible) clock.visibility = View.GONE
    }

    val pauseShown get() = pause.visibility == View.VISIBLE

    // ------------------------------------------------------------------ pannello laterale

    /** Una riga di regolazione in fondo a un pannello (ritardo, dimensione): ←/→ cambiano, OK riporta al valore di base. */
    class Adjuster(val label: String, val value: () -> String, val onStep: (Int) -> Unit, val onReset: (() -> Unit)? = null)

    /** Scelte in un pannello di vetro a sinistra (audio, sottotitoli, episodi, canali). Indietro lo chiude. */
    fun choose(titleText: String, items: List<String>, selected: Int, adjusters: List<Adjuster> = emptyList(), onPick: (Int) -> Unit) {
        closePanel()
        hide()
        val glass = GlassFrame(c, 28f, lensDp = 12f).apply { shade = 0x8C000000.toInt() }
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(c.dp(18), c.dp(22), c.dp(18), c.dp(22)) }
        col.addView(c.label(titleText, 24f, bold = true).apply { setPadding(c.dp(10), 0, 0, c.dp(14)); setShadowLayer(0f, 0f, 0f, 0) })
        // Margine di 10 dp: la riga col focus si ingrandisce del 3% e con 4 dp i bordi finivano tagliati dallo ScrollView.
        val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(c.dp(10), c.dp(6), c.dp(10), c.dp(6)) }
        items.forEachIndexed { i, text ->
            val name = c.label(text, 17f).apply { maxLines = 3; setShadowLayer(0f, 0f, 0f, 0) }
            val check = ImageView(c).apply { setImageResource(R.drawable.ic_check); visibility = if (i == selected) View.VISIBLE else View.INVISIBLE }
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(c.dp(16), c.dp(12), c.dp(16), c.dp(12))
                addView(name, LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(check, LinearLayout.LayoutParams(c.dp(22), c.dp(22)))
                contentDescription = text
            }
            row.focusScale(1.03f)
            val prev = row.onFocusChangeListener
            row.setOnFocusChangeListener { v, has ->
                prev?.onFocusChange(v, has)
                v.background = if (has) GradientDrawable().apply { cornerRadius = c.dp(16f).toFloat(); setColor(Tv.FOCUS_FILL) } else null
                name.setTextColor(Tv.ink(has))
                check.imageTintList = ColorStateList.valueOf(Tv.ink(has))
            }
            row.setOnClickListener { closePanel(); onPick(i) }
            list.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = c.dp(4) })
        }
        col.addView(ScrollView(c).apply { isFocusable = false; isVerticalScrollBarEnabled = false; isSmoothScrollingEnabled = true; addView(list) },
            LinearLayout.LayoutParams(MATCH, 0, 1f))
        adjusters.forEach { a -> col.addView(adjustRow(a), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = c.dp(6) }) }
        glass.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        val dm = c.resources.displayMetrics
        root.addView(glass, FrameLayout.LayoutParams(c.dp(420), MATCH, Gravity.START).apply { setMargins(safeX, safeY, 0, safeY) })
        glass.translationX = -c.dp(60f).toFloat(); glass.alpha = 0f
        glass.animate().translationX(0f).alpha(1f).setDuration(200).start()
        panel = glass
        list.getChildAt(selected.coerceIn(0, (items.size - 1).coerceAtLeast(0)))?.requestFocus()
    }

    private fun adjustRow(a: Adjuster): View {
        val name = c.label(a.label, 17f).apply { setSingleLine(); setShadowLayer(0f, 0f, 0f, 0) }
        val value = c.label(a.value(), 17f, bold = true).apply { setSingleLine(); setShadowLayer(0f, 0f, 0f, 0) }
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(c.dp(16), c.dp(12), c.dp(16), c.dp(12))
            addView(name, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(value)
            contentDescription = a.label
        }
        fun paint(has: Boolean) {
            row.background = if (has) GradientDrawable().apply { cornerRadius = c.dp(16f).toFloat(); setColor(Tv.FOCUS_FILL) } else GradientDrawable().apply { cornerRadius = c.dp(16f).toFloat(); setColor(0x1AFFFFFF) }
            name.setTextColor(Tv.ink(has)); value.setTextColor(Tv.ink(has))
            value.text = (if (has) "◀  " else "") + a.value() + (if (has) "  ▶" else "")
        }
        paint(false)
        row.isFocusable = true
        row.setOnFocusChangeListener { _, has -> paint(has) }
        row.setOnKeyListener { _, code, e ->
            if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { a.onStep(-1); paint(true); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { a.onStep(1); paint(true); true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { a.onReset?.invoke(); paint(true); true }
                else -> false
            }
        }
        return row
    }

    fun closePanel() {
        val p = panel ?: return
        panel = null
        root.removeView(p)
    }

    private fun fmt(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }
}

/**
 * Barra di avanzamento: sottile, si ingrossa col focus; ←/→ spostano di 10 s quando ha il focus.
 * Disegna la parte già scaricata e quella vista con gli angoli arrotondati.
 */
class SeekBarView(c: Context) : View(c) {
    private var pos = 0L
    private var dur = 0L
    private var buf = 0L
    var onSeek: ((Long) -> Unit)? = null
    var onOk: (() -> Unit)? = null
    /** Il fondo lo fa il vetro dietro (capsula): niente binario, il tratto occupa quasi tutta l'altezza. */
    var glassTrack = false
    /** (frazione già vista, focus): chi sta sopra disegna il progresso in liquid glass. */
    var onFraction: ((Float, Boolean) -> Unit)? = null
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x4DFFFFFF }
    private val buffered = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x80A8ADB8.toInt() }
    private val played = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; setShadowLayer(8f, 0f, 2f, 0x80000000.toInt()) }
    private val r = RectF()

    init {
        isFocusable = true
        contentDescription = c.getString(R.string.player_play)
        setOnFocusChangeListener { _, _ -> invalidate(); onFraction?.invoke(if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f, isFocused) }
        setOnKeyListener { _, code, e ->
            if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { onSeek?.invoke(-10_000); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { onSeek?.invoke(10_000); true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { onOk?.invoke(); true }
                else -> false
            }
        }
    }

    fun set(p: Long, d: Long, b: Long) { pos = p; dur = d; buf = b; invalidate(); onFraction?.invoke(if (d > 0) (p.toFloat() / d).coerceIn(0f, 1f) else 0f, isFocused) }

    override fun onDraw(canvas: Canvas) {
        val cy = height / 2f
        if (glassTrack) {
            // Dentro la capsula di vetro: il buffer grigio e il progresso bianco, con un margine di 5 dp.
            if (dur <= 0) return
            val h = height - dp(if (isFocused) 8f else 10f).toFloat()
            val x0 = dp(5f).toFloat()
            val w = width - dp(10f).toFloat()
            val fb = (buf.toFloat() / dur).coerceIn(0f, 1f)
            val fp = (pos.toFloat() / dur).coerceIn(0f, 1f)
            if (fb > 0f) { r.set(x0, cy - h / 2, x0 + w * fb, cy + h / 2); canvas.drawRoundRect(r, h / 2, h / 2, buffered) }
            r.set(x0, cy - h / 2, x0 + (w * fp).coerceAtLeast(h), cy + h / 2)
            canvas.drawRoundRect(r, h / 2, h / 2, played)
            return
        }
        val h = dp(if (isFocused) 8f else 5f).toFloat()
        val w = width.toFloat()
        val rad = h / 2
        r.set(0f, cy - h / 2, w, cy + h / 2)
        canvas.drawRoundRect(r, rad, rad, track)
        if (dur <= 0) return
        val fb = (buf.toFloat() / dur).coerceIn(0f, 1f)
        val fp = (pos.toFloat() / dur).coerceIn(0f, 1f)
        if (fb > 0f) { r.set(0f, cy - h / 2, w * fb, cy + h / 2); canvas.drawRoundRect(r, rad, rad, buffered) }
        r.set(0f, cy - h / 2, (w * fp).coerceAtLeast(h), cy + h / 2)
        canvas.drawRoundRect(r, rad, rad, played)
        if (isFocused) canvas.drawCircle((w * fp).coerceIn(dp(8f).toFloat(), w - dp(8f)), cy, dp(9f).toFloat(), knob)
    }
}

/** Per lo stile Apple: un pulsante di vetro col testo (es. «Salta intro»). */
fun Context.playerPill(text: String, onClick: () -> Unit): GlassButton = glassPill(text, 0, 48, onClick)

/** Toglie una view dal genitore, se ce l'ha. */
fun View.detach() { (parent as? ViewGroup)?.removeView(this) }

/** Scheda in vetro (prossimo episodio). */
class GlassFrameCard(c: Context) : GlassFrame(c, 22f, lensDp = 10f)

/** Una regolazione in fondo ai pannelli audio e sottotitoli. */
typealias OverlayAdjuster = PlayerOverlay.Adjuster
