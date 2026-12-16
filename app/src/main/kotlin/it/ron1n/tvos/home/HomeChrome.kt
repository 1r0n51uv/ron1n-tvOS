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
import it.ron1n.tvos.ui.GlassFrame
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
class HomeChrome(c: Context, private val actions: HomeActions, private val onHome: () -> Unit) {

    val sidebar: GlassFrame
    val header: FrameLayout

    private val greeting: TextView = c.label(sizeSp = 24f, bold = true).apply { setSingleLine() }
    private val weather = WeatherWidget(c, compact = true, onClick = { actions.refreshWeather() }, onLongClick = { actions.comingSoon() })
    private val football = FootballWidget(c, rowsShown = 1, onClick = { actions.refreshFootball() }, onLongClick = { actions.comingSoon() })
    private val memory = MemoryWidget(c)
    private lateinit var homeItem: View
    /** Le voci della barra, dall'alto in basso: su e giù le scorrono senza cercare fuori dalla barra. */
    val items = mutableListOf<View>()

    private val density = c.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()
    private fun dp(v: Float): Int = (v * density + 0.5f).toInt()

    init {
        sidebar = buildSidebar(c)
        header = buildHeader(c)
    }

    fun bind(state: HomeState) {
        weather.bind(state.weather)
        football.bind(state.matches)
        memory.refresh()
        greeting.text = greetingText(greeting.context)
    }

    /** La voce da cui parte il focus quando la barra si apre. */
    fun firstFocus(): View = homeItem

    private fun greetingText(c: Context): String {
        val part = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..12 -> R.string.greeting_morning
            in 13..17 -> R.string.greeting_afternoon
            in 18..22 -> R.string.greeting_evening
            else -> R.string.greeting_night
        }
        return c.getString(R.string.greeting, c.getString(part))
    }

    // ------------------------------------------------------------------ barra a sinistra

    private fun buildSidebar(c: Context): GlassFrame {
        // Piattaforma flottante come la Sidebar di tvOS: in Liquid Glass come tutto il resto.
        val panel = GlassFrame(c, 30f, lensDp = 14f).apply {
            elevation = dp(12f).toFloat()
            visibility = View.GONE
        }
        val bar = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false  // il focus ingrandisce la voce oltre il padding: non va tagliata
            setPadding(dp(14), dp(18), dp(14), dp(18))
        }
        panel.clipChildren = false
        panel.addView(bar, FrameLayout.LayoutParams(MATCH, MATCH))
        val top = c.label(c.getString(R.string.app_name), 20f, bold = true).apply {
            setSingleLine()
            setPadding(dp(14), dp(4), 0, 0)
            setShadowLayer(0f, 0f, 0f, 0)
        }
        bar.addView(top, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(14) })
        // Le stesse voci di ron1n-tv, più le Applicazioni; Impostazioni in fondo.
        val soon = { actions.comingSoon() }
        homeItem = item(c, R.drawable.ic_home, R.string.nav_home, selected = true) { onHome() }
        bar.addView(homeItem)
        bar.addView(item(c, R.drawable.ic_movie, R.string.nav_movies) { actions.openCatalog(it.ron1n.tvos.core.content.MediaType.MOVIE) })
        bar.addView(item(c, R.drawable.ic_tv, R.string.nav_series) { actions.openCatalog(it.ron1n.tvos.core.content.MediaType.SERIES) })
        bar.addView(item(c, R.drawable.ic_live_tv, R.string.nav_tv) { actions.openLiveTv() })
        bar.addView(item(c, R.drawable.ic_sport, R.string.nav_sport) { soon() })
        bar.addView(item(c, R.drawable.ic_calendar, R.string.nav_calendar) { soon() })
        bar.addView(item(c, R.drawable.ic_search, R.string.nav_search) { actions.openSearch() })
        bar.addView(item(c, R.drawable.ic_apps, R.string.nav_apps) { actions.openAllApps() })
        bar.addView(View(c), LinearLayout.LayoutParams(0, 0, 1f))
        bar.addView(item(c, R.drawable.ic_settings, R.string.settings) { actions.openSettings() })
        return panel
    }

    /** Voce della barra come in tvOS: icona e testo; col focus diventa un riquadro chiaro con testo scuro. */
    private fun item(c: Context, icon: Int, text: Int, selected: Boolean = false, onClick: () -> Unit): View {
        val dim = 0xB3F2F4F8.toInt()
        val name = c.label(c.getString(text), 17f, bold = selected, color = if (selected) Palette.TEXT else dim).apply {
            setSingleLine()
            setShadowLayer(0f, 0f, 0f, 0)
        }
        val glyph = ImageView(c).apply { setImageResource(icon) }
        val v = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
            addView(glyph, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(name, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(14) })
        }
        fun bg(focused: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(14f).toFloat()
            setColor(if (focused) 0xFFECECEC.toInt() else if (selected) 0x1FFFFFFF else 0x00000000)
        }
        v.background = bg(false)
        v.focusScale(1.04f)
        val prev = v.onFocusChangeListener
        v.setOnFocusChangeListener { x, has ->
            prev?.onFocusChange(x, has)
            x.background = bg(has)
            name.setTextColor(if (has) 0xFF101218.toInt() else if (selected) Palette.TEXT else dim)
            glyph.imageTintList = ColorStateList.valueOf(if (has) 0xFF101218.toInt() else Palette.TEXT)
        }
        v.setOnClickListener { onClick() }
        v.layoutParams = LinearLayout.LayoutParams(MATCH, dp(40)).apply { bottomMargin = dp(3) }
        items += v
        return v
    }

    // ------------------------------------------------------------------ intestazione

    private fun buildHeader(c: Context): FrameLayout {
        val box = FrameLayout(c).apply { clipChildren = false }
        val left = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(greeting)
            val date = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM")
            addView(TextClock(c).apply {
                format24Hour = date
                format12Hour = date
                setTextColor(Palette.TEXT_DIM)
                textSize = 15f
                setShadowLayer(dp(4f).toFloat(), 0f, 0f, 0x99000000.toInt())
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) })
        }
        // Larghezza fissa: con WRAP il saluto restava largo quanto la data e veniva tagliato.
        box.addView(left, FrameLayout.LayoutParams(dp(640), WRAP, Gravity.TOP or Gravity.START))

        val right = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            gravity = Gravity.END
        }
        right.addView(TextClock(c).apply {
            format24Hour = "HH:mm"
            format12Hour = "HH:mm"
            setTextColor(Palette.TEXT)
            textSize = 24f
            setShadowLayer(dp(4f).toFloat(), 0f, 0f, 0x99000000.toInt())
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = dp(12) })
        right.addView(weather, LinearLayout.LayoutParams(MATCH, dp(100)).apply { bottomMargin = dp(10) })
        right.addView(football, LinearLayout.LayoutParams(MATCH, dp(78)).apply { bottomMargin = dp(10) })
        right.addView(memory, LinearLayout.LayoutParams(MATCH, dp(66)))
        box.addView(right, FrameLayout.LayoutParams(dp(310), WRAP, Gravity.TOP or Gravity.END))
        box.layoutParams = FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP)
        return box
    }

    /** Il saluto e i widget si possono raggiungere col focus solo quando si vedono. */
    fun setHeaderFocusable(on: Boolean) {
        header.descendantFocusability = if (on) ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }
}
