package it.ron1n.tvos.home

import android.content.Context
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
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
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.label
import java.util.Calendar

/**
 * Il contorno della home del template (ADR 0028): barra a sinistra, messaggio di bentornato in
 * alto, icone e orologio in alto a destra, colonna di widget a destra. Le righe stanno in mezzo.
 */
class HomeChrome(c: Context, private val actions: HomeActions, private val onHome: () -> Unit) {

    /** Barra a sinistra. */
    val sidebar: View
    /** Messaggio di bentornato, sopra le righe. */
    val greeting: TextView = c.label(sizeSp = 22f, bold = true)
    /** Icone, orologio e widget. */
    val rightColumn: View

    private val weather = WeatherWidget(c, compact = true, onClick = { actions.refreshWeather() }, onLongClick = { actions.comingSoon() })
    private val football = FootballWidget(c, rowsShown = 1, onClick = { actions.refreshFootball() }, onLongClick = { actions.comingSoon() })
    private val memory = MemoryWidget(c)

    private val density = c.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()
    private fun dp(v: Float): Int = (v * density + 0.5f).toInt()

    init {
        sidebar = buildSidebar(c)
        rightColumn = buildRightColumn(c)
    }

    fun bind(state: HomeState) {
        weather.bind(state.weather)
        football.bind(state.matches)
        memory.refresh()
        greeting.text = greetingText(greeting.context)
    }

    fun show(visible: Boolean) {
        val v = if (visible) View.VISIBLE else View.GONE
        sidebar.visibility = v
        rightColumn.visibility = v
        greeting.visibility = v
    }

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

    private fun buildSidebar(c: Context): View {
        val bar = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(22), dp(14), dp(22))
            background = GradientDrawable().apply { setColor(0xB3080A12.toInt()) }
        }
        bar.addView(ImageView(c).apply {
            setImageResource(R.drawable.banner)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
            }
        }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { bottomMargin = dp(22) })
        bar.addView(item(c, R.drawable.ic_home, R.string.nav_home, selected = true) { onHome() })
        bar.addView(item(c, R.drawable.ic_explore, R.string.nav_explore) { actions.comingSoon() })
        bar.addView(item(c, R.drawable.ic_library, R.string.nav_library) { actions.comingSoon() })
        bar.addView(item(c, R.drawable.ic_apps, R.string.nav_apps) { actions.openAllApps() })
        bar.addView(View(c), LinearLayout.LayoutParams(0, 0, 1f))
        bar.addView(item(c, R.drawable.ic_settings, R.string.settings) { actions.openSettings() })
        return bar.also { it.layoutParams = LinearLayout.LayoutParams((c.resources.displayMetrics.widthPixels * 0.14f).toInt(), MATCH) }
    }

    private fun item(c: Context, icon: Int, text: Int, selected: Boolean = false, onClick: () -> Unit): View {
        val v = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(10), 0)
            addView(ImageView(c).apply { setImageResource(icon) }, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(c.label(c.getString(text), 16f, bold = selected), LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(14) })
        }
        fun bg(focused: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(14f).toFloat()
            setColor(if (selected) 0x663D7BFF else if (focused) 0x33FFFFFF else 0x00000000)
            if (focused) setStroke(dp(2), 0xE6FFFFFF.toInt())
            else if (selected) setStroke(dp(1), 0x996EA8FE.toInt())
        }
        v.background = bg(false)
        v.focusScale(1.04f)
        val prev = v.onFocusChangeListener
        v.setOnFocusChangeListener { x, has -> prev?.onFocusChange(x, has); x.background = bg(has) }
        v.setOnClickListener { onClick() }
        v.layoutParams = LinearLayout.LayoutParams(MATCH, c.dp(48)).apply { bottomMargin = c.dp(8) }
        return v
    }

    // ------------------------------------------------------------------ colonna di destra

    private fun buildRightColumn(c: Context): View {
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            setPadding(0, dp(18), dp(40), dp(24))
        }
        val top = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            addView(icon(c, R.drawable.ic_wifi) { actions.comingSoon() })
            addView(icon(c, R.drawable.ic_bell) { actions.comingSoon() }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { leftMargin = dp(10) })
            addView(icon(c, R.drawable.ic_settings) { actions.openSettings() }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { leftMargin = dp(10) })
            addView(TextClock(c).apply {
                format24Hour = "HH:mm"
                format12Hour = "HH:mm"
                setTextColor(Palette.TEXT)
                textSize = 24f
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(16) })
        }
        col.addView(top, LinearLayout.LayoutParams(MATCH, dp(40)).apply { bottomMargin = dp(14) })
        col.addView(weather, LinearLayout.LayoutParams(MATCH, dp(112)).apply { bottomMargin = dp(12) })
        col.addView(football, LinearLayout.LayoutParams(MATCH, dp(92)).apply { bottomMargin = dp(12) })
        col.addView(memory, LinearLayout.LayoutParams(MATCH, dp(72)))
        return col.also { it.layoutParams = LinearLayout.LayoutParams((c.resources.displayMetrics.widthPixels * 0.215f).toInt(), MATCH) }
    }

    private fun icon(c: Context, res: Int, onClick: () -> Unit) = ImageView(c).apply {
        setImageResource(res)
        setPadding(dp(6), dp(6), dp(6), dp(6))
        layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x00000000) }
        focusScale(1.15f)
        val prev = onFocusChangeListener
        setOnFocusChangeListener { v, has ->
            prev?.onFocusChange(v, has)
            (v.background as GradientDrawable).setColor(if (has) 0x55FFFFFF else 0x00000000)
        }
        setOnClickListener { onClick() }
    }
}

/** La parte centrale tra barra e widget: il saluto sopra, le righe sotto. */
fun centerColumn(c: Context, chrome: HomeChrome, list: View): LinearLayout = LinearLayout(c).apply {
    orientation = LinearLayout.VERTICAL
    clipChildren = false
    addView(chrome.greeting, LinearLayout.LayoutParams(WRAP, WRAP).apply {
        leftMargin = dp(36)
        topMargin = dp(24)
        bottomMargin = dp(4)
    })
    addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
    layoutParams = LinearLayout.LayoutParams(0, MATCH, 1f)
}
