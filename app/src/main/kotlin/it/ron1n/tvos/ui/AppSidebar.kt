package it.ron1n.tvos.ui

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import it.ron1n.tvos.R
import it.ron1n.tvos.apps.AllAppsActivity
import it.ron1n.tvos.content.CatalogActivity
import it.ron1n.tvos.content.SearchActivity
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.home.HomeActivity
import it.ron1n.tvos.iptv.LiveTvActivity
import it.ron1n.tvos.settings.SettingsActivity

/**
 * La barra laterale della home in tutte le altre pagine (tranne le impostazioni): stretta a sinistra con le
 * sole icone, si apre con ← sul bordo e porta alle stesse destinazioni. [selected] è la voce della pagina corrente.
 */
class AppSidebar(private val activity: Activity, private val root: FrameLayout, private val selected: Int) {
    private val panel = SidebarPanel(activity)
    private val brand = SidebarBrand(activity)
    private val items = mutableListOf<View>()
    private val labels = mutableListOf<TextView>()
    private val repaint = mutableListOf<() -> Unit>()
    var open = false
        private set
    private var before: View? = null
    private var swallow = -1

    private fun dp(v: Int) = activity.dp(v)

    private data class Entry(val icon: Int, val text: Int, val go: () -> Unit)

    init {
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, dp(14), 0, dp(14))
        }
        panel.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL))
        val entries = listOf(
            Entry(R.drawable.ic_home, R.string.nav_home) { go(HomeActivity::class.java) },
            Entry(R.drawable.ic_search, R.string.nav_search) { go(SearchActivity::class.java) },
            Entry(R.drawable.ic_movie, R.string.nav_movies) { go(CatalogActivity::class.java, MediaType.MOVIE.name) },
            Entry(R.drawable.ic_tv, R.string.nav_series) { go(CatalogActivity::class.java, MediaType.SERIES.name) },
            Entry(R.drawable.ic_live_tv, R.string.nav_tv) { go(LiveTvActivity::class.java) },
            Entry(R.drawable.ic_sport, R.string.nav_sport) { go(it.ron1n.tvos.sport.SportActivity::class.java) },
            Entry(R.drawable.ic_calendar, R.string.nav_calendar) { go(it.ron1n.tvos.content.CalendarActivity::class.java) },
            Entry(R.drawable.ic_apps, R.string.nav_apps) { go(AllAppsActivity::class.java) },
            Entry(R.drawable.ic_settings, R.string.settings) { go(SettingsActivity::class.java) },
        )
        entries.forEachIndexed { i, e -> bar.addView(item(e, i == selected).also { items += it }) }
        panel.addView(brand, SidebarBrand.layoutParams(activity))
        panel.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        root.addView(panel, FrameLayout.LayoutParams(dp(84), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
    }

    /** Si va alla destinazione partendo dalla home: la pila resta Home → pagina. */
    private fun go(target: Class<*>, type: String? = null) {
        if (target == activity.javaClass && type == null) { close(); return }
        activity.startActivity(Intent(activity, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        if (target != HomeActivity::class.java) activity.startActivity(Intent(activity, target).apply { if (type != null) putExtra(CatalogActivity.EXTRA_TYPE, type) })
    }

    private fun item(e: Entry, sel: Boolean): View {
        val dim = 0xB3F2F4F8.toInt()
        val name = activity.label(activity.getString(e.text), 17f, bold = sel, color = if (sel) Palette.TEXT else dim).apply { setSingleLine(); setShadowLayer(0f, 0f, 0f, 0); visibility = View.GONE }
        labels += name
        val glyph = ImageView(activity).apply { setImageResource(e.icon) }
        val v = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
            addView(glyph, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(name, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(14) })
            contentDescription = activity.getString(e.text)
        }
        fun paint() {
            val has = v.hasFocus()
            v.background = SidebarPanel.itemBackground(activity, open, has, sel)
            name.setTextColor(if (has) SidebarPanel.itemInk(open, true) else if (sel) Palette.TEXT else dim)
            glyph.imageTintList = ColorStateList.valueOf(SidebarPanel.itemInk(open, has))
        }
        paint()
        repaint += ::paint
        v.isFocusable = true
        v.setOnFocusChangeListener { _, _ -> paint() }
        v.setOnClickListener { e.go() }
        v.layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { bottomMargin = dp(6); gravity = Gravity.CENTER_HORIZONTAL }
        return v
    }

    private fun setOpen(on: Boolean) {
        if (open == on) return
        open = on
        panel.descendantFocusability = if (on) ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
        labels.forEach { it.visibility = if (on) View.VISIBLE else View.GONE }
        brand.setOpen(on)
        // Aperta: fasce attaccate al bordo sinistro che sfumano a destra (icone alla stessa x), come nella Home.
        items.forEach { v ->
            (v.layoutParams as LinearLayout.LayoutParams).apply { width = if (on) ViewGroup.LayoutParams.MATCH_PARENT else dp(44); height = dp(if (on) 52 else 44); gravity = if (on) Gravity.NO_GRAVITY else Gravity.CENTER_HORIZONTAL }
            v.setPadding(dp(if (on) (SidebarPanel.CLOSED - 44) / 2 + 10 else 10), 0, dp(10), 0)
            v.requestLayout()
        }
        repaint.forEach { it() }
        val lp = panel.layoutParams
        android.animation.ValueAnimator.ofInt(lp.width, SidebarPanel.widthFor(activity, if (on) 1f else 0f)).apply {
            duration = 220
            addUpdateListener { a -> lp.width = a.animatedValue as Int; panel.layoutParams = lp; panel.openness = SidebarPanel.opennessFor(activity, lp.width) }
            start()
        }
    }

    private fun close() {
        if (!open) return
        (before?.takeIf { it.isAttachedToWindow && it.isShown })?.requestFocus()
        before = null
        setOpen(false)
        // Niente a cui tornare (pagina ancora vuota): il focus non resta su una voce della barra chiusa.
        if (panel.hasFocus() && !root.requestFocus()) panel.findFocus()?.clearFocus()
    }

    private fun View.inside(parent: View): Boolean { var v: View? = this; while (v != null) { if (v === parent) return true; v = v.parent as? View }; return false }

    /** Da chiamare all'inizio di `dispatchKeyEvent`: vero se la barra ha gestito il tasto. */
    fun handleKey(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_UP && e.keyCode == swallow) { swallow = -1; return true }
        if (e.action != KeyEvent.ACTION_DOWN) return false
        if (open) {
            when (e.keyCode) {
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_RIGHT -> { close(); swallow = e.keyCode; return true }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    val at = items.indexOf(activity.currentFocus)
                    val to = (at + if (e.keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1).coerceIn(0, items.lastIndex)
                    if (at >= 0 && to != at) items[to].requestFocus()
                    return true
                }
                // A sinistra non c'è altro: Android passerebbe a una card scorsa fuori dallo schermo e muoverebbe la riga dietro.
                KeyEvent.KEYCODE_DPAD_LEFT -> return true
            }
            return false
        }
        if (e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            // Senza focus (la pagina sta caricando) si apre lo stesso: prima il primo ← andava perso.
            val from = activity.currentFocus
            if (from == null || RowFocus.beside(from, View.FOCUS_LEFT) == null) { openFrom(from); return true }
        }
        // → sull'ultimo elemento della riga: il focus resta lì.
        if (e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) return activity.currentFocus?.let { RowFocus.atRightEdge(it) } == true
        return false
    }

    /** Apre la barra con ← da [from], a cui si torna chiudendola: per le schermate che muovono il focus da sole. */
    fun openFrom(from: View?) { before = from; setOpen(true); items[selected].requestFocus(); swallow = KeyEvent.KEYCODE_DPAD_LEFT }

    /** Il focus a un contenuto arrivato dopo (dati caricati): con la barra aperta non glielo toglie, ci si torna chiudendola. */
    fun focusContent(v: View) { if (open) before = v else v.requestFocus() }
}
