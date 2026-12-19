package it.ron1n.tvos.home

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import it.ron1n.tvos.R
import it.ron1n.tvos.ui.Tv
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.label
import java.util.Calendar
import java.util.Locale

/**
 * Il contorno della home in stile Apple TV (ADR 0028), sopra le righe e non accanto:
 * - [sidebar]: nascosta; entra da sinistra quando si preme ← sul bordo e sparisce quando si esce.
 * - [header]: saluto in alto a sinistra, orologio e widget in alto a destra, sopra il banner.
 *   Sfuma quando si scende nelle righe.
 */
class HomeChrome(c: Context, private val actions: HomeActions, private val selected: Int = 0, private val onHome: () -> Unit) {

    val sidebar: it.ron1n.tvos.ui.SidebarPanel
    /** Le due metà dell'intestazione: il saluto (sfuma scendendo) e i widget (restano se l'impostazione lo chiede). */
    lateinit var greetingBlock: View
    lateinit var widgetsBlock: View
    val header: FrameLayout

    private val greeting: TextView = c.label(sizeSp = 30f, bold = true).apply { setSingleLine() }
    private val weather = WeatherWidget(c, compact = true, onClick = { actions.refreshWeather() }, onLongClick = { actions.comingSoon() })
    private val football = FootballWidget(c, rowsShown = 3, onClick = { actions.refreshFootball() }, onLongClick = { actions.chooseFootballStyle() })
    /** Il widget calcio nuovo (più informazioni e colori); quello di prima resta come stile «classico». OK apre la pagina Sport. */
    // Tenendo premuto si sceglie lo stile del widget.
    private val sport = SportWidget(c, onClick = { actions.openSport() }, onLongClick = { actions.chooseFootballStyle() })
    private val memory = MemoryWidget(c)
    private val inputsBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; visibility = View.GONE }
    private var inputsShown: List<it.ron1n.tvos.inputs.HdmiInputs.Device>? = null
    /** Dopo una modifica a mano i quadrati si ridisegnano anche se l'elenco sembra uguale. */
    fun resetInputs() { inputsShown = null }

    /**
     * I dispositivi collegati all'HDMI; si ridisegnano solo se cambiano. Uno solo: un quadrato. Più d'uno: un rettangolo di vetro
     * con tre quadrati per riga, tra cui ci si sposta col focus.
     */
    fun bindInputs(list: List<it.ron1n.tvos.inputs.HdmiInputs.Device>, open: (it.ron1n.tvos.inputs.HdmiInputs.Device) -> Unit, configure: (it.ron1n.tvos.inputs.HdmiInputs.Device) -> Unit) {
        if (list == inputsShown) return
        inputsShown = list
        inputsBox.removeAllViews()
        // Niente collegato: il widget sparisce (anche il suo margine).
        inputsBox.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        val c = inputsBox.context
        if (list.size == 1) {
            val d = list[0]
            inputsBox.addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; clipChildren = false
                addView(InputTile(c, d, { open(d) }, { configure(d) }), LinearLayout.LayoutParams(0, dp(121), 1f).apply { rightMargin = dp(8) })
                // Resta quadrato, non si allarga.
                addView(View(c), LinearLayout.LayoutParams(0, dp(121), 1f))
            }, LinearLayout.LayoutParams(MATCH, WRAP))
            return
        }
        val pad = dp(7); val gap = dp(6)
        // Quadrati: (250 - 2 × 7 - 2 × 6) / 3 = 75 dp.
        val side = dp(75)
        val rows = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(pad, pad, pad, pad) }
        list.chunked(3).forEachIndexed { r, three ->
            rows.addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; clipChildren = false
                three.forEachIndexed { i, d -> addView(InputTile(c, d, { open(d) }, { configure(d) }, compact = true), LinearLayout.LayoutParams(0, side, 1f).apply { if (i < 2) rightMargin = gap }) }
                // Riga incompleta: i quadrati restano della stessa misura.
                repeat(3 - three.size) { k -> addView(View(c), LinearLayout.LayoutParams(0, side, 1f).apply { if (three.size + k < 2) rightMargin = gap }) }
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { if (r > 0) topMargin = gap })
        }
        inputsBox.addView(it.ron1n.tvos.ui.GlassFrame(c, 22f, lensDp = 12f).apply { clipChildren = false; clipToPadding = false; addView(rows, FrameLayout.LayoutParams(MATCH, WRAP)) },
            LinearLayout.LayoutParams(MATCH, WRAP))
    }
    var userName = ""
    private lateinit var homeItem: View
    /** Le voci della barra, dall'alto in basso: su e giù le scorrono senza cercare fuori dalla barra. */
    val items = mutableListOf<View>()
    private val repaint = mutableListOf<() -> Unit>()

    private val density = c.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()
    private fun dp(v: Float): Int = (v * density + 0.5f).toInt()

    companion object {
        /** Larghezza della colonna chiusa (solo icone) e aperta (icone e nomi), in dp. */
        const val RAIL_W = 84
        const val RAIL_OPEN_W = 300
    }


    fun bind(state: HomeState) {
        weather.bind(state.weather)
        weather.autoExpand = state.weatherAutoExpand
        football.bind(state.matches)
        val classic = state.footballStyle == SportWidget.STYLE_CLASSIC
        football.visibility = if (classic) View.VISIBLE else View.GONE
        sport.visibility = if (classic) View.GONE else View.VISIBLE
        if (!classic) { sport.setStyle(state.footballStyle); sport.autoExpand = state.sportAutoExpand; sport.bind(state.matches, state.footballTeams, state.footballTable) }
        (sport.layoutParams as? LinearLayout.LayoutParams)?.let { lp -> val h = dp(sport.currentHeightDp()); if (lp.height != h) { lp.height = h; sport.layoutParams = lp } }
        memory.refresh()
        greeting.text = greetingText(greeting.context)
    }

    /** La voce da cui parte il focus quando la barra si apre. */
    fun firstFocus(): View = items.getOrNull(selected) ?: homeItem

    private fun greetingText(c: Context): String {
        val part = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..12 -> R.string.greeting_morning
            in 13..17 -> R.string.greeting_afternoon
            in 18..22 -> R.string.greeting_evening
            else -> R.string.greeting_night
        }
        val name = userName.trim()
        return if (name.isEmpty()) c.getString(R.string.greeting, c.getString(part))
        else "${c.getString(part).replaceFirstChar { it.titlecase() }}, $name"
    }

    // ------------------------------------------------------------------ colonna di icone a sinistra

    private val labels = mutableListOf<TextView>()
    private lateinit var appName: TextView
    var expanded = false
        private set

    /**
     * Colonna di icone sempre visibile, come Nuvio (ADR 0032), in una capsula di Liquid Glass.
     * Quando il focus ci arriva si allarga e mostra i nomi; uscendo torna stretta.
     */
    private fun buildSidebar(c: Context): it.ron1n.tvos.ui.SidebarPanel {
        val panel = it.ron1n.tvos.ui.SidebarPanel(c)
        val bar = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false  // il focus ingrandisce la voce oltre il padding: non va tagliata
            setPadding(dp(0), dp(14), dp(0), dp(14))
        }
        panel.clipChildren = false
        // Le voci stanno al centro in verticale, a tutta altezza la barra fa solo da sfondo.
        panel.addView(bar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL))
        appName = c.label(c.getString(R.string.app_name), 18f, bold = true).apply {
            setSingleLine()
            setPadding(dp((RAIL_W - 44) / 2 + 10), dp(2), 0, dp(10))
            setShadowLayer(0f, 0f, 0f, 0)
            visibility = View.GONE
        }
        bar.addView(appName)
        // Le stesse voci di ron1n-tv, più le Applicazioni; Impostazioni in fondo.
        val soon = { actions.comingSoon() }
        homeItem = item(c, R.drawable.ic_home, R.string.nav_home, selected = selected == 0) { onHome() }
        bar.addView(homeItem)
        bar.addView(item(c, R.drawable.ic_search, R.string.nav_search) { actions.openSearch() })
        bar.addView(item(c, R.drawable.ic_movie, R.string.nav_movies, selected = selected == 2) { actions.openCatalog(it.ron1n.tvos.core.content.MediaType.MOVIE) })
        bar.addView(item(c, R.drawable.ic_tv, R.string.nav_series, selected = selected == 3) { actions.openCatalog(it.ron1n.tvos.core.content.MediaType.SERIES) })
        bar.addView(item(c, R.drawable.ic_live_tv, R.string.nav_tv) { actions.openLiveTv() })
        bar.addView(item(c, R.drawable.ic_sport, R.string.nav_sport) { actions.openSport() })
        bar.addView(item(c, R.drawable.ic_calendar, R.string.nav_calendar) { actions.openCalendar() })
        bar.addView(item(c, R.drawable.ic_apps, R.string.nav_apps) { actions.openAllApps() })
        bar.addView(item(c, R.drawable.ic_settings, R.string.settings) { actions.openSettings() }.also {
            (it.layoutParams as LinearLayout.LayoutParams).topMargin = dp(14)
        })
        panel.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        return panel
    }

    /** Allarga (nomi visibili, voci raggiungibili) o stringe la colonna. */
    fun setExpanded(on: Boolean) {
        if (expanded == on) return
        expanded = on
        sidebar.descendantFocusability = if (on) ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
        labels.forEach { it.visibility = if (on) View.VISIBLE else View.GONE }
        // Chiusa, ogni voce è un cerchio attorno all'icona; aperta, una riga intera.
        // Aperta: fasce attaccate al bordo sinistro (icone alla stessa x di prima), niente pillole arrotondate.
        items.forEach { v ->
            (v.layoutParams as LinearLayout.LayoutParams).apply { width = if (on) MATCH else dp(44); height = dp(if (on) 52 else 44); gravity = if (on) Gravity.NO_GRAVITY else Gravity.CENTER_HORIZONTAL }
            v.setPadding(dp(if (on) (RAIL_W - 44) / 2 + 10 else 10), 0, dp(10), 0)
            v.requestLayout()
        }
        repaint.forEach { it() }
        appName.visibility = if (on) View.VISIBLE else View.GONE
        val lp = sidebar.layoutParams ?: return
        val from = lp.width
        val to = it.ron1n.tvos.ui.SidebarPanel.widthFor(sidebar.context, if (on) 1f else 0f)
        android.animation.ValueAnimator.ofInt(from, to).apply {
            duration = 220
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { a ->
                lp.width = a.animatedValue as Int
                sidebar.layoutParams = lp
                sidebar.openness = it.ron1n.tvos.ui.SidebarPanel.opennessFor(sidebar.context, lp.width)
            }
            start()
        }
    }

    /** Voce della colonna: icona (e testo quando è aperta); col focus diventa un riquadro chiaro con testo scuro. */
    private fun item(c: Context, icon: Int, text: Int, selected: Boolean = false, onClick: () -> Unit): View {
        val dim = 0xB3F2F4F8.toInt()
        val name = c.label(c.getString(text), 17f, bold = selected, color = if (selected) Palette.TEXT else dim).apply {
            setSingleLine()
            setShadowLayer(0f, 0f, 0f, 0)
            visibility = View.GONE
        }
        labels += name
        val glyph = ImageView(c).apply { setImageResource(icon) }
        val v = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
            addView(glyph, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(name, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(14) })
        }
        v.contentDescription = c.getString(text)
        fun paint() {
            val has = v.hasFocus()
            v.background = it.ron1n.tvos.ui.SidebarPanel.itemBackground(c, expanded, has, selected)
            name.setTextColor(if (has) it.ron1n.tvos.ui.SidebarPanel.itemInk(expanded, true) else if (selected) Palette.TEXT else dim)
            glyph.imageTintList = ColorStateList.valueOf(it.ron1n.tvos.ui.SidebarPanel.itemInk(expanded, has))
        }
        paint()
        repaint += ::paint
        v.isFocusable = true
        v.setOnFocusChangeListener { _, _ -> paint() }
        v.setOnClickListener { onClick() }
        v.layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { bottomMargin = dp(6); gravity = Gravity.CENTER_HORIZONTAL }
        items += v
        return v
    }

    // ------------------------------------------------------------------ intestazione

    private fun buildHeader(c: Context): FrameLayout {
        // Niente ritaglio ai margini: i widget col focus si ingrandiscono e perdevano il bordo destro e quello in basso.
        val box = FrameLayout(c).apply { clipChildren = false; clipToPadding = false }
        val left = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(greeting)
            val date = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM")
            addView(TextClock(c).apply {
            typeface = it.ron1n.tvos.ui.Fonts.regular
                format24Hour = date
                format12Hour = date
                setTextColor(Palette.TEXT_DIM)
                textSize = 18f
                setShadowLayer(dp(4f).toFloat(), 0f, 0f, 0x99000000.toInt())
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) })
        }
        // Larghezza fissa: con WRAP il saluto restava largo quanto la data e veniva tagliato.
        // Un po' più in basso, all'altezza del meteo (0.20.1).
        box.addView(left, FrameLayout.LayoutParams(dp(640), WRAP, Gravity.TOP or Gravity.START).apply { topMargin = dp(22) })
        greetingBlock = left

        val right = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            gravity = Gravity.END
        }
        // L'orologio in un widget Liquid Glass: largo quanto un quadrato (meteo, memoria), alto la metà, a destra; a sinistra il
        // Wi-Fi (tacche e colore secondo il segnale) e il pulsante delle Impostazioni della Fire TV.
        val clockRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL; clipChildren = false }
        clockRow.addView(SettingsShortcut(c), LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(8) })
        clockRow.addView(NetworkWidget(c), LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(8) })
        right.addView(clockRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
        clockRow.addView(it.ron1n.tvos.ui.GlassFrame(c, 22f, lensDp = 10f).apply {
            addView(TextClock(c).apply {
                typeface = it.ron1n.tvos.ui.Fonts.regular
                format24Hour = "HH:mm"
                format12Hour = "HH:mm"
                setTextColor(Palette.TEXT)
                textSize = 28f
                includeFontPadding = false
                gravity = Gravity.CENTER
                setShadowLayer(0f, 0f, 0f, 0)
            }, FrameLayout.LayoutParams(MATCH, MATCH))
        }, LinearLayout.LayoutParams(dp(121), dp(42)))
        // Due versioni: quadrati (meteo e memoria, affiancati) e rettangolare (sport, a tutta larghezza).
        right.addView(LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            addView(weather, LinearLayout.LayoutParams(0, dp(84), 1f).apply { rightMargin = dp(8) })
            addView(memory, LinearLayout.LayoutParams(0, dp(84), 1f))
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
        right.addView(football, LinearLayout.LayoutParams(MATCH, dp(SportWidget.COLLAPSED_DP)))
        right.addView(sport, LinearLayout.LayoutParams(MATCH, dp(SportWidget.heightDp(SportWidget.STYLE_HERO))))
        // Sotto il calcio i dispositivi collegati all'HDMI, due per riga (0.19.2).
        right.addView(inputsBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
        box.addView(right, FrameLayout.LayoutParams(dp(250), WRAP, Gravity.TOP or Gravity.END))
        widgetsBlock = right
        box.layoutParams = FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP)
        return box
    }

    /** Il saluto e i widget si possono raggiungere col focus solo quando si vedono. */
    fun setHeaderFocusable(on: Boolean) {
        header.descendantFocusability = if (on) ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }

    /** Il saluto, e i widget se non sono fissi, sfumano scendendo nelle righe. */
    private var widgetsHidden = false
    private var lastShow = true
    private var lastAlways = false

    /** Con il trailer nello sfondo i widget si nascondono; tornano quando finisce o ci si sposta. */
    fun hideWidgets(on: Boolean) { widgetsHidden = on; fadeHeader(lastShow, lastAlways) }

    fun fadeHeader(show: Boolean, widgetsAlways: Boolean) {
        lastShow = show; lastAlways = widgetsAlways
        val dy = if (show) 0f else -dp(16).toFloat()
        greetingBlock.animate().alpha(if (show) 1f else 0f).translationY(dy).setDuration(200).start()
        val keep = (show || widgetsAlways) && !widgetsHidden
        widgetsBlock.animate().alpha(if (keep) 1f else 0f).translationY(if (keep) 0f else dy).setDuration(200).start()
    }

    // In fondo: le liste usate da buildSidebar devono essere già create.
    init {
        sidebar = buildSidebar(c)
        header = buildHeader(c)
    }
}
