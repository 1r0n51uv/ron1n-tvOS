package it.ron1n.tvos.settings

import android.Manifest
import android.app.Activity
import it.ron1n.tvos.ui.GlassDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings as SystemSettings
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.BuildConfig
import it.ron1n.tvos.R
import it.ron1n.tvos.content.AddonRepository
import it.ron1n.tvos.content.SourcesRepository
import it.ron1n.tvos.plugins.PluginManager
import it.ron1n.tvos.core.device.DeviceProfile
import it.ron1n.tvos.core.server.HttpResponse
import it.ron1n.tvos.phone.PhoneLink
import it.ron1n.tvos.firetv.HomeFixService
import it.ron1n.tvos.firetv.HomeKey
import it.ron1n.tvos.home.HomeLayouts
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Surfaces
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.MenuItem
import it.ron1n.tvos.ui.glassMenu
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.widgets.FootballRepository
import it.ron1n.tvos.widgets.WeatherRepository
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import java.io.File

/**
 * Impostazioni a due livelli come in tvOS-Launcher (ADR 0029): a sinistra le sezioni, a destra
 * le opzioni della sezione scelta. ← torna alle sezioni, → entra nelle opzioni, Indietro esce.
 */
class SettingsActivity : Activity() {

    private enum class Section(val title: Int, val icon: Int) {
        // Meno sezioni (prima 12): via «Rapide» (solo doppioni), Liquid Glass dentro Aspetto, Info dentro Sistema; righe e cataloghi in Home.
        HOME(R.string.sec_home, R.drawable.ic_home),
        /** Le pagine Film e Serie: carosello e righe (cataloghi degli addon), come per la Home. */
        PAGES(R.string.sec_pages, R.drawable.ic_movie),
        LOOK(R.string.sec_look, R.drawable.ic_explore),
        CONTENT(R.string.sec_content, R.drawable.ic_person),
        ADDONS(R.string.sec_addons, R.drawable.ic_add),
        PLUGINS(R.string.sec_plugins, R.drawable.ic_swap),
        PLAYER(R.string.sec_player, R.drawable.ic_tv),
        MEDIA(R.string.sec_media, R.drawable.ic_trailer),
        IPTV(R.string.sec_iptv, R.drawable.ic_live_tv),
        WIDGETS(R.string.sec_widgets, R.drawable.ic_apps),
        SYSTEM(R.string.sec_system, R.drawable.ic_settings),
    }

    private val settings: AppSettings by inject()
    private val themes by lazy { it.ron1n.tvos.player.ThemeStore(this) }
    private val weather: WeatherRepository by inject()
    private val football: it.ron1n.tvos.widgets.FootballRepository by inject()
    private val profile: DeviceProfile by inject()
    private val addonRepo: AddonRepository by inject()
    private val sourcesRepo: SourcesRepository by inject()
    private val pluginMgr: PluginManager by inject()
    private val iptvRepo: it.ron1n.tvos.iptv.IptvRepository by inject()
    private val sync: SyncRepository by inject()
    private val nuvio: it.ron1n.tvos.nuvio.NuvioLink by inject()
    private val catalogRows: it.ron1n.tvos.content.CatalogRows by inject()
    private val recs: it.ron1n.tvos.content.RecommendationsRepository by inject()
    private val appLog: it.ron1n.tvos.core.log.RotatingLog by inject()
    private val updates: it.ron1n.tvos.update.UpdateCoordinator by inject()
    private val scope = MainScope()
    private lateinit var content: LinearLayout
    private lateinit var pane: ScrollView
    private lateinit var sections: LinearLayout
    private val sectionPainters = HashMap<Section, (Boolean) -> Unit>()
    private var current = Section.HOME
    /** Sezione da aprire (es. IPTV dalla schermata TV senza account): nome di [Section]. */
    private val sectionViews = mutableMapOf<Section, View>()
    private var afterPermission: (() -> Unit)? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0E1222.toInt(), 0xFF151020.toInt())) }
        // Lo sfondo della home, sfocato, dietro al vetro.
        Surfaces.backdrop?.let { bmp ->
            root.addView(ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageBitmap(bmp) }, FrameLayout.LayoutParams(MATCH, MATCH))
            root.addView(View(this).apply { setBackgroundColor(0xCC000000.toInt()) }, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        val dm = resources.displayMetrics
        val columns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            setPadding((dm.widthPixels * 130 / 1920f).toInt(), (dm.heightPixels * 72 / 1080f).toInt(),
                (dm.widthPixels * 130 / 1920f).toInt(), (dm.heightPixels * 40 / 1080f).toInt())
        }
        sections = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false  // il focus ingrandisce la voce oltre il padding: non va tagliata
            setPadding(dp(14), dp(18), dp(14), dp(18))
        }
        val left = FrameLayout(this)
        left.clipChildren = false
        left.addView(sections, FrameLayout.LayoutParams(MATCH, MATCH))
        sections.addView(label(getString(R.string.settings), 26f, bold = true).apply { setPadding(dp(12), dp(2), 0, dp(14)); setShadowLayer(0f, 0f, 0f, 0) })
        Section.entries.forEach { sec -> sections.addView(sectionItem(sec).also { sectionViews[sec] = it }) }
        sections.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))
        sections.addView(label(getString(R.string.settings_hint), 12f, color = Palette.TEXT_DIM).apply { setPadding(dp(12), 0, dp(8), 0) })
        columns.addView(left, LinearLayout.LayoutParams(dp(300), MATCH).apply { rightMargin = dp(24) })

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            // Il margine serve alla scala del focus: lo ScrollView taglia ai suoi bordi.
            setPadding(dp(14), dp(8), dp(14), dp(40))
        }
        pane = it.ron1n.tvos.ui.MarginScrollView(this, 24).apply {
            clipChildren = false
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            isSmoothScrollingEnabled = true
            addView(content)
        }
        columns.addView(pane, LinearLayout.LayoutParams(0, MATCH, 1f))
        root.addView(columns, FrameLayout.LayoutParams(MATCH, MATCH))
        val bar = it.ron1n.tvos.ui.UpdateBar(this, updates)
        updateBar = bar
        bar.bind(scope)
        // La barra degli aggiornamenti si prende il suo spazio in alto e spinge giù il resto.
        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF000000.toInt()) }
        outer.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP))
        outer.addView(root, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(outer)
        scope.launch { settings.state.collect { applyStyle(it); render() } }
        if (intent.getBooleanExtra(EXTRA_NUVIO_LOGIN, false) && !nuvio.linked) root.post { nuvioLogin() }
        intent.getStringExtra(EXTRA_SECTION)?.let { name -> Section.entries.firstOrNull { it.name == name } }?.let { sec ->
            // Dopo un cambio che ridisegna tutto (carattere, zoom) il focus torna sulla sua voce.
            val row = intent.getStringExtra(EXTRA_ROW)
            intent.removeExtra(EXTRA_ROW)
            current = sec; render(); root.post { sectionViews[sec]?.requestFocus(); enterPane(); row?.let { content.findViewWithTag<View>(it)?.requestFocus() } }
        }
    }

    private fun applyStyle(s: Settings) {
        Surfaces.use(s.surface)
        Surfaces.setSidebar(s.sidebarStyle)
    }

    override fun onResume() {
        super.onResume()
        updates.resumed()
        render()
        if (currentFocus == null) sectionViews[current]?.requestFocus()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ primo livello: sezioni

    private fun sectionItem(sec: Section): View {
        val name = label(getString(sec.title), 17f).apply { setSingleLine(); setShadowLayer(0f, 0f, 0f, 0) }
        val glyph = ImageView(this).apply { setImageResource(sec.icon) }
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
            addView(glyph, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(name, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(14) })
            tag = sec
        }
        fun paint(focused: Boolean) {
            val selected = sec == current
            v.background = flat(focused, selected)
            name.setTextColor(if (focused || selected) Palette.TEXT else Palette.TEXT_DIM)
            name.typeface = if (focused || selected) it.ron1n.tvos.ui.Fonts.bold else it.ron1n.tvos.ui.Fonts.regular
            glyph.imageTintList = ColorStateList.valueOf(if (focused || selected) Palette.TEXT else Palette.TEXT_DIM)
        }
        paint(false)
        sectionPainters[sec] = { paint(it) }
        v.isFocusable = true
        val prev = v.onFocusChangeListener
        v.setOnFocusChangeListener { x, has ->
            prev?.onFocusChange(x, has)
            // Come nel launcher: basta passarci sopra per vedere la sezione.
            // Mentre si ridisegna il focus può finire per caso sulla prima sezione: non deve cambiare pagina.
            if (has && current != sec && !rendering) { current = sec; render() }
            // Tutte grigie tranne la sezione scelta (bianca): si ridipingono tutte, non solo quella che ha il focus.
            sectionViews.forEach { (k, view) -> if (view !== x) sectionPainters[k]?.invoke(false) }
            paint(has)
        }
        v.setOnClickListener { enterPane() }
        v.layoutParams = LinearLayout.LayoutParams(MATCH, dp(46)).apply { bottomMargin = dp(4) }
        return v
    }

    /** Sfondo piatto delle voci (niente pillole): una barretta a sinistra per la voce scelta, un velo chiaro col focus. */
    private fun flat(focused: Boolean, selected: Boolean): android.graphics.drawable.Drawable {
        val fill = GradientDrawable().apply { cornerRadius = dp(6f).toFloat(); setColor(if (focused) 0x2EFFFFFF else 0) }
        val bar = GradientDrawable().apply { cornerRadius = dp(2f).toFloat(); setColor(if (selected) Palette.TEXT else 0) }
        return android.graphics.drawable.LayerDrawable(arrayOf(fill, bar)).apply { setLayerInset(1, 0, dp(10), dp(300), dp(10)) }
    }

    private fun enterPane() { content.getChildAt(firstRow())?.requestFocus() }

    private fun firstRow(): Int = (0 until content.childCount).firstOrNull { content.getChildAt(it).isFocusable } ?: 0

    private fun View.isInside(parent: View): Boolean {
        var v: View? = this
        while (v != null) { if (v === parent) return true; v = v.parent as? View }
        return false
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val focus = currentFocus
        if (event.action == KeyEvent.ACTION_DOWN && focus != null) {
            val inPane = focus.isInside(content)
            when (event.keyCode) {
                // Su e giù scorrono le righe e si fermano alle estremità: non escono verso le sezioni.
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (inPane) {
                    val rows = (0 until content.childCount).map { content.getChildAt(it) }.filter { it.isFocusable }
                    var row: View? = focus
                    while (row != null && row.parent !== content) row = row.parent as? View
                    val at = rows.indexOf(row)
                    val to = (at + if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1).coerceIn(0, rows.lastIndex)
                    if (at >= 0 && to != at) rows[to].requestFocus()
                    // Dalla prima riga, ↑ porta alla barra degli aggiornamenti (prima «Installa» e «Più tardi» non si raggiungevano).
                    else if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP && at == 0) updateBar?.takeIf { it.visibility == View.VISIBLE && it.height > 0 }?.requestFocus()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> if (inPane) { sectionViews[current]?.requestFocus(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (!inPane) { enterPane(); return true }
                KeyEvent.KEYCODE_BACK -> if (inPane) { sectionViews[current]?.requestFocus(); return true }
            }
        }
        // Il rilascio di Indietro dopo essere tornati alle sezioni non deve chiudere la schermata.
        if (event.action == KeyEvent.ACTION_UP && event.keyCode == KeyEvent.KEYCODE_BACK && swallowBackUp) { swallowBackUp = false; return true }
        return super.dispatchKeyEvent(event)
    }

    private var swallowBackUp = false
    private var updateBar: View? = null

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val focus = currentFocus
        if (focus != null && focus.isInside(content)) { sectionViews[current]?.requestFocus(); return }
        super.onBackPressed()
    }

    // ------------------------------------------------------------------ secondo livello: opzioni

    private var rendering = false
    /** L'ultima riga delle opzioni che ha avuto il focus. */
    private var paneTag: Any? = null

    private fun render() {
        if (!::content.isInitialized || rendering) return
        // Ridisegnare toglie il focus e può far scattare un altro render: senza questa guardia le righe uscivano doppie.
        rendering = true
        try { renderNow() } finally { rendering = false }
    }

    private fun renderNow() {
        // Con una finestra aperta sopra (QR, dialogo) l'Activity non ha focus: si torna alla riga di prima, non alla prima voce.
        val focusedTag = currentFocus?.takeIf { it.isInside(content) }?.tag ?: if (currentFocus == null) paneTag else null
        val s = settings.current
        content.removeAllViews()
        content.addView(label(getString(current.title), 30f, bold = true), LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = dp(14); leftMargin = dp(6) })
        when (current) {
            Section.HOME -> home()
            Section.PAGES -> pagesSection(s)
            Section.LOOK -> { look(s); glass(s) }
            Section.CONTENT -> contentSection()
            Section.ADDONS -> addonsSection()
            Section.PLUGINS -> pluginsSection()
            Section.PLAYER -> {
                // Riordinate per argomento: comandi, sottotitoli (in una tendina), salti, episodi.
                choice("playerLayout", R.string.set_player_layout, listOf(0, 1), s.playerLayout, { getString(if (it == 1) R.string.player_layout_center else R.string.player_layout_left) }) { v -> settings.edit { it.copy(playerLayout = v) } }
                item("liveBlur", R.string.set_live_blur, "", s.liveBlur) { settings.edit { it.copy(liveBlur = !it.liveBlur) } }
                item("seekThumbs", R.string.set_seek_thumbs, "", s.seekThumbs) { settings.edit { it.copy(seekThumbs = !it.seekThumbs) } }
                val colors = listOf(R.string.sub_white, R.string.sub_yellow, R.string.sub_cyan, R.string.sub_green, R.string.sub_grey)
                val bgs = listOf(R.string.sub_outline, R.string.sub_shadow, R.string.sub_box, R.string.sub_box_solid)
                val subColor = getString(colors[s.subtitleColor.mod(colors.size)])
                val subBg = getString(bgs[s.subtitleBg.mod(bgs.size)])
                group("subtitles", getString(R.string.player_subtitles), "${s.subtitleSize}% · $subColor · $subBg") {
                    choice("subSize", R.string.player_sub_size, (50..200 step 10).toList(), s.subtitleSize, { "$it%" }) { v -> settings.edit { it.copy(subtitleSize = v) } }
                    indentLast(18)
                    choice("subColor", R.string.player_sub_color, colors.indices.toList(), s.subtitleColor.mod(colors.size), { getString(colors[it]) }) { v -> settings.edit { it.copy(subtitleColor = v) } }
                    indentLast(18)
                    choice("subBg", R.string.player_sub_bg, bgs.indices.toList(), s.subtitleBg.mod(bgs.size), { getString(bgs[it]) }) { v -> settings.edit { it.copy(subtitleBg = v) } }
                    indentLast(18)
                }
                // I salti automatici in una tendina: la sigla, il riassunto e la fine (titoli di coda), ciascuno per sé.
                group("autoSkip", getString(R.string.set_auto_skip), listOfNotNull(if (s.autoSkip) getString(R.string.skip_start_short) else null, if (s.autoSkipRecap == true) getString(R.string.skip_recap_short) else null, if (s.autoSkipEnd) getString(R.string.skip_end_short) else null).joinToString(" · ").ifEmpty { getString(R.string.off) }) {
                    item("autoSkipStart", R.string.set_skip_start, "", s.autoSkip) { settings.edit { it.copy(autoSkip = !it.autoSkip) } }
                    indentLast(18)
                    item("autoSkipRecap", R.string.set_skip_recap, "", s.autoSkipRecap == true) { settings.edit { it.copy(autoSkipRecap = it.autoSkipRecap != true) } }
                    indentLast(18)
                    item("autoSkipEnd", R.string.set_skip_end, "", s.autoSkipEnd) { settings.edit { it.copy(autoSkipEnd = !it.autoSkipEnd) } }
                    indentLast(18)
                }
                // La sigla riconosciuta dall'audio (ADR 0049).
                group("theme", getString(R.string.set_theme), if (!s.themeListen) getString(R.string.off) else listOfNotNull(getString(R.string.on), if (s.themeAuto) getString(R.string.theme_auto_short) else null).joinToString(" · ")) {
                    val cares = listOf(R.string.theme_care_safe, R.string.theme_care_normal, R.string.theme_care_quick)
                    item("themeListen", R.string.set_theme_listen, "", s.themeListen) { settings.edit { it.copy(themeListen = !it.themeListen) } }
                    indentLast(18)
                    if (s.themeListen) {
                        item("themeAuto", R.string.set_theme_auto, "", s.themeAuto) { settings.edit { it.copy(themeAuto = !it.themeAuto) } }
                        indentLast(18)
                        item("themeDolby", R.string.set_theme_dolby, "", s.themeDolby) { settings.edit { it.copy(themeDolby = !it.themeDolby) } }
                        indentLast(18)
                        choice("themeCare", R.string.set_theme_care, cares.indices.toList(), s.themeCare.coerceIn(cares.indices), { getString(cares[it]) }) { v -> settings.edit { it.copy(themeCare = v) } }
                        indentLast(18)
                    }
                    val known = themes.count()
                    if (known > 0) {
                        item("themeClear", R.string.set_theme_clear, resources.getQuantityString(R.plurals.theme_series, known, known)) { themes.clear(); render() }
                        indentLast(18)
                    }
                }
                choice("skipFill", R.string.set_skip_fill, SKIP_FILLS, s.skipFillSeconds, { "$it s" }) { v -> settings.edit { it.copy(skipFillSeconds = v) } }
                // Il prossimo episodio: avvio automatico e pulsante con anteprima.
                group("nextEp", getString(R.string.set_next_group), listOfNotNull(if (s.autoNext) getString(R.string.next_auto_short) else null, if (s.nextExtended) getString(R.string.next_preview_short) else null).joinToString(" · ").ifEmpty { getString(R.string.off) }) {
                    item("autoNext", R.string.set_auto_next, "", s.autoNext) { settings.edit { it.copy(autoNext = !it.autoNext) } }
                    indentLast(18)
                    item("nextExtended", R.string.set_next_extended, "", s.nextExtended) { settings.edit { it.copy(nextExtended = !it.nextExtended) } }
                    indentLast(18)
                }
            }
            Section.MEDIA -> media(s)
            Section.IPTV -> iptvSection()
            Section.WIDGETS -> {
        item("widgetsAlways", R.string.set_widgets_always, "", s.widgetsAlways) { settings.edit { it.copy(widgetsAlways = !it.widgetsAlways) } }
                item("city", R.string.set_city, s.weatherPlace?.name ?: getString(R.string.city_auto)) { chooseCity() }
                item("leagues", R.string.set_leagues, football.activeLeagues().joinToString(", ") { FootballRepository.LEAGUE_NAMES[it] ?: it }) { chooseLeagues() }
                item("teams", R.string.set_teams, s.footballTeams.joinToString(", ")) { chooseTeams() }
                val autoName = { on: Boolean -> getString(if (on) R.string.sport_auto_focus else R.string.sport_auto_ok) }
                choice("weatherAuto", R.string.set_weather_auto, listOf(true, false), s.weatherAutoExpand, autoName) { v -> settings.edit { it.copy(weatherAutoExpand = v) } }
                choice("sportAuto", R.string.set_sport_auto, listOf(true, false), s.sportAutoExpand, autoName) { v -> settings.edit { it.copy(sportAutoExpand = v) } }
                choice("footballStyle", R.string.set_football_style, it.ron1n.tvos.home.SportWidget.STYLES, s.footballStyle, { getString(footballStyleName(it)) }) { v -> settings.edit { it.copy(footballStyle = v) } }
            }
            Section.SYSTEM -> {
                system(s)
                item("version", R.string.set_version, "${BuildConfig.VERSION_NAME} · ${profile.type.label} ${profile.model}") { }
                item("updateNow", R.string.update_check_now, "") { checkUpdateNow() }
                item("restart", R.string.set_restart, "") { restartApp() }
            }
        }
        focusedTag?.let { content.findViewWithTag<View>(it)?.requestFocus() }
    }

    /** Chiude tutto il processo e riapre l'app dalla home, come dopo un'installazione. */
    private fun restartApp() {
        startActivity(android.content.Intent.makeRestartActivityTask(android.content.ComponentName(this, it.ron1n.tvos.home.HomeActivity::class.java)))
        Runtime.getRuntime().exit(0)
    }

    /** «Controlla ora»: se c'è una versione nuova la barra in alto si apre (anche qui) con Installa / Più tardi. */
    private fun checkUpdateNow() {
        Toast.makeText(this, R.string.update_checking, Toast.LENGTH_SHORT).show()
        scope.launch {
            val found = updates.check(manual = true)
            val r = (updates.ui.value as? it.ron1n.tvos.update.UpdateUi.Available)?.release
            Toast.makeText(this@SettingsActivity, if (found && r != null) getString(R.string.update_found, r.version) else getString(R.string.update_up_to_date), Toast.LENGTH_LONG).show()
        }
    }

    private fun fontName(f: FontChoice) = when (f) {
        FontChoice.INTER -> R.string.font_inter
        FontChoice.MANROPE -> R.string.font_manrope
        FontChoice.OUTFIT -> R.string.font_outfit
        FontChoice.SYSTEM -> R.string.font_system
    }

    /** Trailer nello sfondo e salvaschermo. */
    private fun media(s: Settings) {
        item("trailerAuto", R.string.set_trailer_auto, "", s.trailerAuto) { settings.edit { it.copy(trailerAuto = !it.trailerAuto) } }
        if (s.trailerAuto) {
            choice("trailerDelay", R.string.set_trailer_delay, listOf(3, 5, 7, 10, 15), s.trailerDelaySec, { "$it s" }) { v -> settings.edit { it.copy(trailerDelaySec = v) } }
            item("trailerSound", R.string.set_trailer_sound, "", s.trailerSound) { settings.edit { it.copy(trailerSound = !it.trailerSound) } }
        }
        // L'episodio di «Continua a guardare» nell'hero: anteprima sì/no e, se sì, passaggio al player dopo 10 s.
        item("heroPreview", R.string.set_hero_preview, "", s.heroEpisodePreview) { settings.edit { it.copy(heroEpisodePreview = !it.heroEpisodePreview) } }
        if (s.heroEpisodePreview) item("heroAutoPlayer", R.string.set_hero_auto_player, "", s.heroAutoPlayer) { settings.edit { it.copy(heroAutoPlayer = !it.heroAutoPlayer) } }
        item("screensaver", R.string.set_screensaver, "", s.screensaver) { settings.edit { it.copy(screensaver = !it.screensaver) } }
        if (s.screensaver) choice("screensaverMin", R.string.set_screensaver_min, listOf(1, 2, 5, 10, 15, 30), s.screensaverMinutes, { getString(R.string.minutes_n, it) }) { v -> settings.edit { it.copy(screensaverMinutes = v) } }
    }

    /** Le righe della home come in Nuvio: si riordinano e si nascondono da qui (OK su una riga). */
    private fun homeRows(s: Settings) {
        val layout = HomeLayouts.DEFAULT
        val prefs = s.rows[layout.id]
        group("homeRows", getString(R.string.set_home_rows), "${HomeLayouts.visibleRows(layout, prefs).size}/${HomeLayouts.orderedRows(layout, prefs).size}") {
        HomeLayouts.collapsedRows(layout, prefs).forEach { row ->
            val hidden = prefs?.hidden?.contains(row.name) == true
            // OK accende o spegne la riga; tenendo premuto si sposta su o giù.
            item("row:${row.name}", rowTitle(row), "", !hidden, onLong = {
                glassMenu(getString(rowTitle(row)), items = listOf(
                    MenuItem(getString(R.string.move_up), R.drawable.ic_chevron_left) { settings.edit { st -> st.copy(rows = st.rows + (layout.id to HomeLayouts.move(layout, st.rows[layout.id], row, -1))) }; render() },
                    MenuItem(getString(R.string.move_down), R.drawable.ic_chevron_right) { settings.edit { st -> st.copy(rows = st.rows + (layout.id to HomeLayouts.move(layout, st.rows[layout.id], row, 1))) }; render() },
                ))
            }) {
                settings.edit { st -> st.copy(rows = st.rows + (layout.id to HomeLayouts.toggleHidden(layout, st.rows[layout.id], row))) }
            }
        }
        }
    }

    /** I cataloghi degli addon installati: ognuno è una riga della home (nome · addon · tipo), con interruttore; tenendo premuto si sposta. */
    /**
     * I cataloghi raggruppati per addon (più di cento righe tutte insieme non si scorrevano): ogni addon è una tendina con
     * l'interruttore di tutti i suoi cataloghi e, sotto, quello di ciascuno. Tenendo premuto un catalogo lo si sposta.
     */
    private fun catalogRowsGroup() {
        val all = catalogRows.ordered()
        group("catalogRows", getString(R.string.set_catalogs_group), "${catalogRows.enabled().size}/${all.size}") {
            if (all.isEmpty()) { item("catalogsNone", R.string.catalogs_none, "") { }; return@group }
            item("catalogsHint", if (addonRepo.metadataBase() == all.first().addonBase) R.string.catalogs_hint_metadata else R.string.catalogs_hint, "") { }
            val position = all.withIndex().associate { (i, r) -> r.key to i + 1 }
            all.groupBy { it.addonBase }.forEach { (base, refs) ->
                val on = refs.count { catalogRows.isOn(it) }
                group("cat-addon:$base", refs.first().addonName.ifEmpty { base }, "$on/${refs.size}", indentDp = 18) {
                    itemText("cat-all:$base", getString(R.string.catalogs_all_of, refs.first().addonName), on == refs.size) {
                        catalogRows.setOnAll(refs, on != refs.size); scope.launch { recs.refresh() }
                    }
                    indentLast(36)
                    refs.forEach { ref ->
                        itemTextLong("cat:${ref.key}", "${position[ref.key]}. ${ref.title}", catalogRows.isOn(ref), onLong = {
                            glassMenu(ref.name.ifEmpty { ref.id }, "${ref.addonName} · ${ref.type}", listOf(
                                MenuItem(getString(R.string.move_up), R.drawable.ic_chevron_left) { catalogRows.move(ref, -1); render() },
                                MenuItem(getString(R.string.move_down), R.drawable.ic_chevron_right) { catalogRows.move(ref, 1); render() },
                            ))
                        }) { catalogRows.setOn(ref, !catalogRows.isOn(ref)); scope.launch { recs.refresh() } }
                        indentLast(36)
                    }
                }
            }
        }
    }

    /** Rientro a sinistra dell'ultima riga aggiunta (righe dentro una tendina). */
    private fun indentLast(dpLeft: Int) {
        val v = content.getChildAt(content.childCount - 1) ?: return
        (v.layoutParams as? LinearLayout.LayoutParams)?.let { it.leftMargin = dp(dpLeft); v.layoutParams = it }
    }

    private fun footballStyleName(id: String) = it.ron1n.tvos.home.SportWidget.styleName(id)


    private fun rowTitle(row: it.ron1n.tvos.home.RowType) = when (row) {
        it.ron1n.tvos.home.RowType.BANNER -> R.string.row_banner
        it.ron1n.tvos.home.RowType.CONTINUE -> R.string.row_continue
        it.ron1n.tvos.home.RowType.APPS -> R.string.row_apps
        it.ron1n.tvos.home.RowType.SOURCES -> R.string.row_sources
        it.ron1n.tvos.home.RowType.MOVIES -> R.string.row_movies
        it.ron1n.tvos.home.RowType.SERIES -> R.string.row_series
        it.ron1n.tvos.home.RowType.LIBRARY -> R.string.row_library
        it.ron1n.tvos.home.RowType.CHANNELS -> R.string.row_channels
        it.ron1n.tvos.home.RowType.UPCOMING -> R.string.row_upcoming
        it.ron1n.tvos.home.RowType.NEW_EPISODES -> R.string.row_new_episodes
        else -> R.string.row_recs
    }

    private fun look(s: Settings) {
        choice("focusStyle", R.string.set_focus_style, FocusStyle.entries, s.focusStyle, { getString(if (it == FocusStyle.WIDE) R.string.focus_style_wide else R.string.focus_style_apple) }) { v -> settings.edit { it.copy(focusStyle = v) } }
        choice("font", R.string.set_font, FontChoice.entries, s.font, { getString(fontName(it)) }) { v ->
            settings.edit { it.copy(font = v) }
            // Il carattere nuovo si vede ridisegnando la schermata.
            it.ron1n.tvos.ui.Fonts.use(this, v); redraw("font")
        }
        choice("uiZoom", R.string.set_ui_zoom, listOf(90, 100, 110, 120, 130), s.uiZoom, { "$it%" }) { v ->
            settings.edit { it.copy(uiZoom = v) }
            // La nuova misura si vede ridisegnando le schermate (la Home lo fa da sola).
            it.ron1n.tvos.AppLocale.zoom = v; redraw("uiZoom")
        }
        item("blurUnseen", R.string.set_blur_unseen, "", s.blurUnseen) { settings.edit { it.copy(blurUnseen = !it.blurUnseen) } }
        choice("cardDelay", R.string.set_card_delay, listOf(0, 300, 600, 1000, 1500), s.cardDelayMs, { if (it == 0) getString(R.string.instant) else "${it / 1000f} s" }) { v -> settings.edit { it.copy(cardDelayMs = v) } }
    }

    /** Home: le righe (ordine e nascoste) e i cataloghi degli addon che diventano righe, come le impostazioni della Home di Nuvio. */
    /**
     * Film e Serie: per ciascuna pagina il carosello e i cataloghi degli addon di quel tipo, raggruppati per addon come nella Home:
     * OK accende o spegne, tenendo premuto si sposta su o giù; in fondo il ripristino.
     */
    private fun pagesSection(s: Settings) {
        val types = listOf(it.ron1n.tvos.core.content.MediaType.MOVIE to R.string.nav_movies, it.ron1n.tvos.core.content.MediaType.SERIES to R.string.nav_series)
        types.forEach { (type, name) ->
            val prefs = s.pageRows[type.name] ?: it.ron1n.tvos.settings.PageRows()
            val all = it.ron1n.tvos.content.typeCatalogs(addonRepo, catalogRows, type, prefs, includeHidden = true)
            val on = all.count { it.key !in prefs.hidden }
            group("page:${type.name}", getString(name), "$on/${all.size}") {
                // Il carosello in cima alla pagina: i titoli di tendenza o un'altra riga di ron1n Metadata (di un addon, senza).
                val refs = catalogRows.available().filter { r -> it.ron1n.tvos.core.content.MediaType.fromStremio(r.type) == type }
                val label = if (type == it.ron1n.tvos.core.content.MediaType.MOVIE) R.string.set_carousel_movies else R.string.set_carousel_series
                // "" = in tendenza (anche se il catalogo scelto non c'è più).
                val cur = s.carousels[type.name].orEmpty().takeIf { k -> refs.any { it.key == k } }.orEmpty()
                choice("carousel${type.name}", label, listOf("") + refs.map { it.key }, cur, { k -> refs.firstOrNull { it.key == k }?.label ?: getString(R.string.carousel_trending) }) { v ->
                    settings.edit { st -> st.copy(carousels = st.carousels + (type.name to v)) }
                }
                indentLast(18)
                if (all.isEmpty()) { item("pageNone${type.name}", R.string.catalogs_none, "") { }; indentLast(18); return@group }
                fun edit(change: (it.ron1n.tvos.settings.PageRows) -> it.ron1n.tvos.settings.PageRows) =
                    settings.edit { st -> st.copy(pageRows = st.pageRows + (type.name to change(st.pageRows[type.name] ?: it.ron1n.tvos.settings.PageRows()))) }
                val keys = all.map { it.key }
                val position = all.withIndex().associate { (i, r) -> r.key to i + 1 }
                all.groupBy { it.addonBase }.forEach { (base, list) ->
                    val n = list.count { it.key !in prefs.hidden }
                    group("page:${type.name}:$base", list.first().addonName.ifEmpty { base }, "$n/${list.size}", indentDp = 18) {
                        itemText("page-all:${type.name}:$base", getString(R.string.catalogs_all_of, list.first().addonName), n == list.size) {
                            edit { p -> p.setAll(list.map { it.key }, n != list.size) }
                        }
                        indentLast(36)
                        list.forEach { ref ->
                            itemTextLong("page-cat:${type.name}:${ref.key}", "${position[ref.key]}. ${ref.title}", ref.key !in prefs.hidden, onLong = {
                                glassMenu(ref.title, ref.addonName, listOf(
                                    MenuItem(getString(R.string.move_up), R.drawable.ic_chevron_left) { edit { p -> p.move(keys, ref.key, -1) }; render() },
                                    MenuItem(getString(R.string.move_down), R.drawable.ic_chevron_right) { edit { p -> p.move(keys, ref.key, 1) }; render() },
                                ))
                            }) { edit { p -> p.toggle(ref.key) } }
                            indentLast(36)
                        }
                    }
                }
                item("pageReset${type.name}", R.string.set_rows_reset, "") {
                    settings.edit { st -> st.copy(pageRows = st.pageRows - type.name) }
                    Toast.makeText(this, R.string.rows_reset_done, Toast.LENGTH_SHORT).show()
                }
                indentLast(18)
            }
        }
    }

    private fun home() {
        homeRows(settings.current)
        catalogRowsGroup()
        item("rows", R.string.set_rows_reset, "") {
            val id = HomeLayouts.DEFAULT.id
            settings.edit { it.copy(rows = it.rows - id) }
            Toast.makeText(this, R.string.rows_reset_done, Toast.LENGTH_SHORT).show()
        }
    }

    // ------------------------------------------------------------------ account Nuvio (ADR 0033)

    private var nuvioJob: kotlinx.coroutines.Job? = null

    private fun nuvioRows() {
        val state = if (!nuvio.linked) getString(R.string.nuvio_not_linked) else if (nuvio.lastSyncMs == 0L) getString(R.string.nuvio_linked)
            else getString(R.string.nuvio_synced_at, android.text.format.DateFormat.format("d MMM HH:mm", nuvio.lastSyncMs))
        item("nuvio", R.string.set_nuvio, state) {
            if (!nuvio.linked) nuvioLogin()
            else GlassDialog.Builder(this).setTitle(R.string.set_nuvio)
                .setItems(arrayOf(getString(R.string.nuvio_sync_now), getString(R.string.nuvio_logout))) { _, which ->
                    if (which == 0) nuvioSync() else { nuvio.logout(); render() }
                }.show()
        }
        if (nuvio.linked) {
            val known = nuvio.knownProfiles()
            val current = known.firstOrNull { it.index == nuvio.profile }
            item("nuvioProfile", R.string.set_nuvio_profile, current?.name?.ifEmpty { null } ?: "${nuvio.profile}") { nuvioPickProfile() }
        }
    }

    /** Sceglie il profilo Nuvio da cui leggere (e su cui scrivere): l'elenco si rilegge dall'account. */
    private fun nuvioPickProfile() {
        Toast.makeText(this, R.string.nuvio_profile_loading, Toast.LENGTH_SHORT).show()
        scope.launch {
            val list = nuvio.refreshProfiles()
            if (list.isEmpty()) { Toast.makeText(this@SettingsActivity, R.string.nuvio_profile_none, Toast.LENGTH_SHORT).show(); return@launch }
            val names = list.mapIndexed { i, p -> (p.name.ifEmpty { "Profilo ${p.index}" }) + (if (i == 0) " (" + getString(R.string.nuvio_profile_main) + ")" else "") }
            GlassDialog.Builder(this@SettingsActivity).setTitle(R.string.nuvio_profile_pick).setSingleChoiceItems(names.toTypedArray(), list.indexOfFirst { it.index == nuvio.profile }) { _, which ->
                val p = list[which]
                nuvio.setProfile(p.index)
                Toast.makeText(this@SettingsActivity, getString(R.string.nuvio_profile_set, p.name.ifEmpty { "${p.index}" }), Toast.LENGTH_SHORT).show()
                nuvioSync()
            }.show()
        }
    }

    private fun nuvioSync() {
        Toast.makeText(this, R.string.nuvio_syncing, Toast.LENGTH_SHORT).show()
        scope.launch {
            nuvio.sync().fold(
                { Toast.makeText(this@SettingsActivity, getString(R.string.nuvio_sync_done, it.addons, it.plugins, it.library), Toast.LENGTH_LONG).show() },
                { Toast.makeText(this@SettingsActivity, getString(R.string.nuvio_sync_failed), Toast.LENGTH_LONG).show() },
            )
            render()
        }
    }

    /** Il collegamento a codice di Nuvio: QR e codice da inserire su nuvio.tv/link, poi si attende l'approvazione. */
    private fun nuvioLogin() {
        val nonce = ByteArray(24).also { java.security.SecureRandom().nextBytes(it) }.let { android.util.Base64.encodeToString(it, android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP) }
        val qr = ImageView(this)
        val code = label("…", 34f, bold = true).apply { gravity = Gravity.CENTER; setShadowLayer(0f, 0f, 0f, 0) }
        val status = label(getString(R.string.nuvio_preparing), 15f, color = Palette.TEXT_DIM).apply { gravity = Gravity.CENTER; setShadowLayer(0f, 0f, 0f, 0) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(16), dp(24), dp(8))
            addView(qr, LinearLayout.LayoutParams(dp(220), dp(220)))
            addView(label(nuvio.account.linkPage.removePrefix("https://"), 16f, color = Palette.TEXT_DIM).apply { setShadowLayer(0f, 0f, 0f, 0) }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(10) })
            addView(code, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) })
            addView(status, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
        }
        val dialog = GlassDialog.Builder(this).setTitle(R.string.set_nuvio).setView(box).setNegativeButton(android.R.string.cancel, null).create()
        dialog.setOnDismissListener { nuvioJob?.cancel() }
        dialog.show()
        nuvioJob = scope.launch {
            val login = nuvio.account.start(nonce, android.os.Build.MODEL).getOrElse { status.text = getString(R.string.nuvio_failed); return@launch }
            code.text = login.userCode
            runCatching { qr.setImageBitmap(it.ron1n.tvos.phone.PhoneLink.qr(login.verifyUrl.ifEmpty { nuvio.account.linkPage }, 360)) }
            status.text = getString(R.string.nuvio_waiting)
            val every = (login.pollSeconds.coerceAtLeast(2)) * 1000L
            repeat(200) {
                kotlinx.coroutines.delay(every)
                when (nuvio.account.poll(login.deviceCode, nonce).getOrDefault("")) {
                    "approved" -> {
                        nuvio.account.exchange(login.deviceCode, nonce).onSuccess { nuvio.save(it) }
                            .onFailure { status.text = getString(R.string.nuvio_failed); return@launch }
                        dialog.dismiss()
                        nuvioSync()
                        return@launch
                    }
                    "expired", "used", "cancelled" -> { status.text = getString(R.string.nuvio_expired); return@launch }
                }
            }
        }
    }

    private val webPanel by lazy { it.ron1n.tvos.phone.WebPanel(iptvRepo) { runOnUiThread { render() } } }

    /** Il pannello web dal telefono: solo la lista IPTV. */
    private fun openWebPanel() = PhoneLink.show(this, R.string.set_web_panel, R.string.phone_hint) { req -> webPanel.handle(req) to false }

    private fun contentSection() {
        // Il pannello web dal telefono si apre da IPTV.
        if (nuvio.available) nuvioRows()
        if (nuvio.linked) item("sync", R.string.nuvio_sync_now, if (nuvio.lastSyncMs == 0L) "" else getString(R.string.nuvio_synced_at, android.text.format.DateFormat.format("d MMM HH:mm", nuvio.lastSyncMs))) { nuvioSync() }
        item("userName", R.string.set_user_name, settings.current.userName.ifEmpty { "—" }) {
            editText(R.string.set_user_name, settings.current.userName) { n -> settings.edit { it.copy(userName = n.trim()) } }
        }
        item("wizard", R.string.set_wizard, "") { startActivity(Intent(this, it.ron1n.tvos.wizard.WizardActivity::class.java)) }
    }

    /** Addon come in Nuvio: aggiungi dall'indirizzo, poi l'elenco in ordine di priorità; OK su uno apre le azioni. */
    private fun addonsSection() {
        if (nuvio.linked) item("addonsNuvio", R.string.set_managed_by_nuvio, getString(R.string.set_managed_by_nuvio_hint)) { nuvioSync() }
        else {
            item("addonUrl", R.string.set_add_addon_url, "") {
                editText(R.string.set_add_addon_url, "", hint = R.string.addon_page_label) { url ->
                    scope.launch {
                        sourcesRepo.add(url)
                            .onSuccess { Toast.makeText(this@SettingsActivity, getString(R.string.addon_added, it), Toast.LENGTH_SHORT).show(); render() }
                            .onFailure { Toast.makeText(this@SettingsActivity, R.string.addon_failed, Toast.LENGTH_LONG).show() }
                    }
                }
            }
        }
        scope.launch { if (addonRepo.refresh()) render() }
        // Una volta per schermata: chi risponde e chi no (es. un addon con l'abbonamento scaduto risponde 401).
        if (addonHealth == null && !healthChecking) { healthChecking = true; scope.launch { addonHealth = addonRepo.check(); healthChecking = false; render() } }
        addonRepo.installedAll().forEachIndexed { n, m ->
            val default = addonRepo.isDefault(m.baseUrl)
            val on = addonRepo.isEnabled(m.baseUrl)
            // OK accende o spegne; tenendo premuto: ordine e rimozione.
            itemTextLong("addon:${m.id}", "${n + 1}. ${m.name}${if (m.version.isNotEmpty()) " ${m.version}" else ""}${if (default) "  ·  " + getString(R.string.addon_default) else ""}", on, onLong = {
                val items = mutableListOf<MenuItem>()
                if (!default && !nuvio.linked) {
                    items += MenuItem(getString(R.string.move_up), R.drawable.ic_chevron_left) { addonRepo.move(m.baseUrl, -1); render() }
                    items += MenuItem(getString(R.string.move_down), R.drawable.ic_chevron_right) { addonRepo.move(m.baseUrl, 1); render() }
                    items += MenuItem(getString(R.string.remove), R.drawable.ic_remove_circle) { addonRepo.remove(m.baseUrl); render() }
                }
                if (items.isNotEmpty()) glassMenu(m.name, listOf(m.types.joinToString(", "), m.resources.joinToString(", ")).filter { it.isNotEmpty() }.joinToString(" · "), items)
            }, deferred = nuvio.linked) {
                if (nuvio.linked) scope.launch {
                    nuvio.setAddonEnabled(m.baseUrl, !on).onFailure { Toast.makeText(this@SettingsActivity, R.string.nuvio_no_confirm, Toast.LENGTH_LONG).show() }
                    render()
                } else addonRepo.setEnabled(m.baseUrl, !on)
            }
            serviceBadges(m.baseUrl, m.name)
        }
    }

    private var addonHealth: Map<String, Boolean>? = null
    private var healthChecking = false

    /**
     * Sotto il nome dell'addon i servizi a cui è collegato (TMDB, Trakt, un debrid…): verde se la chiave c'è e l'addon risponde,
     * rosso se manca la chiave o l'addon non risponde. Senza servizi riconosciuti, solo se non risponde («Non risponde» in rosso).
     */
    private fun serviceBadges(baseUrl: String, name: String) {
        val row = content.getChildAt(content.childCount - 1) as? FrameLayout ?: return
        val line = row.getChildAt(0) as? LinearLayout ?: return
        val title = line.getChildAt(0) ?: return
        val ok = addonHealth?.get(it.ron1n.tvos.core.content.StremioAddonClient.normalize(baseUrl))
        val services = it.ron1n.tvos.core.content.AddonServices.detect(baseUrl, name)
        val badges = services.map { s -> s.name to (s.configured && ok != false) } + if (services.isEmpty() && ok == false) listOf(getString(R.string.addon_unreachable) to false) else emptyList()
        if (badges.isEmpty()) return
        line.removeView(title)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(title, LinearLayout.LayoutParams(MATCH, WRAP))
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        badges.forEach { (text, good) ->
            chips.addView(label(text, 12f, bold = true, color = if (good) 0xFF7CF29A.toInt() else 0xFFFF8A80.toInt()).apply {
                setShadowLayer(0f, 0f, 0f, 0); setPadding(dp(8), dp(2), dp(8), dp(2))
                background = GradientDrawable().apply { cornerRadius = dp(8f).toFloat(); setColor(if (good) 0x3322C55E else 0x33EF4444); setStroke(dp(1), if (good) 0x9922C55E.toInt() else 0x99EF4444.toInt()) }
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = dp(6) })
        }
        if (ok == null) chips.addView(label("…", 12f, color = Palette.TEXT_DIM))
        col.addView(chips, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
        line.addView(col, 0, LinearLayout.LayoutParams(0, WRAP, 1f))
    }

    private fun itemTextLong(tag: String, title: String, on: Boolean, onLong: () -> Unit, deferred: Boolean = false, onToggle: () -> Unit) {
        itemText(tag, title, on, deferred, onToggle)
        content.getChildAt(content.childCount - 1).setOnLongClickListener { onLong(); true }
    }

    /** Plugin come in Nuvio: interruttore generale, repository (a tendina, con i loro plugin) e ogni plugin con il suo interruttore. */
    private fun pluginsSection() {
        val s = settings.current
        item("pluginsOn", R.string.set_plugins_on, "", s.pluginsOn) {
            val on = !settings.current.pluginsOn
            settings.edit { it.copy(pluginsOn = on) }; pluginMgr.enabled = on
        }
        if (nuvio.linked) item("reposNuvio", R.string.set_managed_by_nuvio, getString(R.string.set_managed_by_nuvio_hint)) { nuvioSync() }
        else {
            item("repoUrl", R.string.set_add_repo_url, "") {
                editText(R.string.set_add_repo_url, "", hint = R.string.addon_page_label) { url ->
                    scope.launch {
                        pluginMgr.addRepo(url)
                            .onSuccess { Toast.makeText(this@SettingsActivity, getString(R.string.addon_added, it.name), Toast.LENGTH_SHORT).show(); render() }
                            .onFailure { Toast.makeText(this@SettingsActivity, R.string.addon_failed, Toast.LENGTH_LONG).show() }
                    }
                }
            }
        }
        item("repoRefresh", R.string.set_refresh_repos, "") {
            Toast.makeText(this, R.string.widget_refreshing, Toast.LENGTH_SHORT).show()
            scope.launch { pluginMgr.refresh(); render() }
        }
        pluginMgr.repos().forEach { repo ->
            val on = repo.scrapers.count { it.enabled }
            group("repo:${repo.url}", repo.name, (if (repo.enabled) "" else getString(R.string.repo_off) + " · ") + "$on/${repo.scrapers.size}") {
                // Il repository intero acceso/spento: con Nuvio collegato si cambia su Nuvio e qui solo a conferma avvenuta.
                itemText("rs:${repo.url}", getString(R.string.repo_active), repo.enabled, deferred = nuvio.linked) {
                    if (nuvio.linked) scope.launch {
                        nuvio.setRepoEnabled(repo.url, !repo.enabled).onFailure { Toast.makeText(this@SettingsActivity, R.string.nuvio_no_confirm, Toast.LENGTH_LONG).show() }
                        render()
                    } else { pluginMgr.setRepoEnabled(repo.url, !repo.enabled); render() }
                }
                glassRowActions(repo)
                repo.scrapers.forEach { sc ->
                    val name = "${sc.name}${if (sc.version.isNotEmpty()) " ${sc.version}" else ""}  ·  ${sc.supportedTypes.joinToString("/")}"
                    itemText("sc:${repo.url}:${sc.id}", name, sc.enabled) { pluginMgr.setScraperEnabled(repo.url, sc.id, !sc.enabled) }
                }
            }
        }
    }

    /** Le azioni del repository (aggiorna, attiva o disattiva tutti, rimuovi) come righe dentro la tendina. */
    private fun glassRowActions(repo: it.ron1n.tvos.plugins.PluginRepo) {
        item("ra:${repo.url}", R.string.refresh, "") { scope.launch { pluginMgr.refreshRepo(repo.url); render() } }
        item("re:${repo.url}", R.string.enable_all, "") { pluginMgr.setAllEnabled(repo.url, true); render() }
        item("rd:${repo.url}", R.string.disable_all, "") { pluginMgr.setAllEnabled(repo.url, false); render() }
        if (!nuvio.linked) item("rr:${repo.url}", R.string.remove, "") { pluginMgr.removeRepo(repo.url); render() }
    }

    /** Come [item] ma con un titolo già pronto (non una risorsa): per nomi di plugin, addon, ecc. */
    /** [deferred]: l'interruttore non cambia al click ma solo a conferma avvenuta (con Nuvio: finché non risponde non si salva nulla). */
    private fun itemText(tag: String, title: String, on: Boolean, deferred: Boolean = false, onToggle: () -> Unit) {
        val row = FrameLayout(this).apply { this.tag = tag; isFocusable = true }
        val name = label(title, 17f).apply { setShadowLayer(0f, 0f, 0f, 0) }
        val sw = it.ron1n.tvos.ui.SwitchView(this).apply { set(on) }
        row.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), dp(14), dp(22), dp(14))
            addView(name, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(sw, LinearLayout.LayoutParams(dp(46), dp(26)).apply { leftMargin = dp(16) })
        })
        fun paint(has: Boolean) {
            row.background = android.graphics.drawable.LayerDrawable(arrayOf(
                GradientDrawable().apply { cornerRadius = dp(8f).toFloat(); setColor(if (has) 0x2EFFFFFF else 0) },
                GradientDrawable().apply { setColor(if (has) 0 else 0x14FFFFFF) },
            )).apply { setLayerInset(1, dp(10), 0, dp(10), 0); setLayerGravity(1, Gravity.BOTTOM); setLayerHeight(1, dp(1)) }
            name.typeface = if (has) it.ron1n.tvos.ui.Fonts.bold else it.ron1n.tvos.ui.Fonts.regular
            sw.onLight = has
        }
        paint(false)
        row.setOnFocusChangeListener { v, has -> if (has) paneTag = v.tag; paint(has) }
        row.setOnClickListener {
            if (deferred) {
                // In attesa della conferma di Nuvio: la riga si attenua e non si può ripremere; la schermata si ridisegna con lo stato vero.
                row.alpha = 0.5f; row.isEnabled = false; row.isClickable = false
            } else sw.checked = !sw.checked
            onToggle()
        }
        content.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(2) })
    }

    /** IPTV (ADR 0023): account Xtream o playlist M3U, dal telefono o dall'indirizzo. La password resta solo sulla TV. */
    private fun iptvSection() {
        val a = iptvRepo.account()
        val summary = when { a != null -> "Xtream · ${a.host.removePrefix("http://")} · ${a.user}"; iptvRepo.m3uUrl() != null -> "M3U"; else -> getString(R.string.iptv_off_short) }
        item("iptvState", R.string.set_iptv_account, summary) { }
        item("iptvPhone", R.string.set_iptv_phone, "") { openWebPanel() }
        if (iptvRepo.configured()) {
            item("iptvRefresh", R.string.set_iptv_refresh, "") {
                Toast.makeText(this, R.string.widget_refreshing, Toast.LENGTH_SHORT).show()
                scope.launch { runCatching { iptvRepo.refresh(force = true) }; Toast.makeText(this@SettingsActivity, getString(R.string.iptv_count, iptvRepo.all().size), Toast.LENGTH_SHORT).show() }
            }
            item("iptvGuide", R.string.set_iptv_guide, iptvRepo.epg.count().let { if (it > 0) getString(R.string.iptv_guide_count, it.toInt()) else getString(R.string.iptv_guide_none) }) {
                Toast.makeText(this, R.string.widget_refreshing, Toast.LENGTH_SHORT).show()
                scope.launch { val n = runCatching { iptvRepo.refreshGuide(force = true) }.getOrDefault(-1); Toast.makeText(this@SettingsActivity, if (n >= 0) getString(R.string.iptv_guide_count, n) else getString(R.string.detail_error), Toast.LENGTH_LONG).show(); render() }
            }
            item("iptvXmltv", R.string.set_iptv_xmltv, iptvRepo.extraXmltv().orEmpty()) {
                editText(R.string.set_iptv_xmltv, iptvRepo.extraXmltv().orEmpty(), hint = R.string.set_iptv_xmltv) { iptvRepo.setExtraXmltv(it); render() }
            }
            if (a != null) item("iptvBackup", R.string.set_iptv_backup, iptvRepo.backupHosts().joinToString(", ") { it.substringAfter("//") }.ifEmpty { getString(R.string.set_iptv_backup_none) }) {
                editText(R.string.set_iptv_backup, iptvRepo.backupHosts().joinToString(", "), hint = R.string.set_iptv_backup_hint) { iptvRepo.setBackupHosts(it); render() }
            }
            item("iptvRemove", R.string.set_iptv_remove, "") {
                GlassDialog.Builder(this).setMessage(R.string.set_iptv_remove)
                    .setPositiveButton(R.string.remove) { _, _ -> iptvRepo.clear(); render() }.setNegativeButton(android.R.string.cancel, null).show()
            }
        }
    }

    /** Una sola scelta (prima rifrazione, bordo e tinta una per una): Liquid glass chiaro, Liquid glass scuro o Scuro. */
    private fun glass(s: Settings) {
        choice("surface", R.string.set_surface, listOf(SurfaceKind.GLASS, SurfaceKind.GLASS_DARK, SurfaceKind.DARK), s.surface,
            { getString(when (it) { SurfaceKind.GLASS -> R.string.surface_glass; SurfaceKind.GLASS_DARK -> R.string.surface_glass_dark; SurfaceKind.DARK -> R.string.surface_dark }) }) { v ->
            settings.edit { it.copy(surface = v, glass = GlassPrefs()) }
        }
        choice("sidebarStyle", R.string.set_sidebar_style, SidebarStyle.entries, s.sidebarStyle ?: SidebarStyle.FADE,
            { getString(when (it) { SidebarStyle.FADE -> R.string.sidebar_dark; SidebarStyle.GLASS -> R.string.surface_glass; SidebarStyle.GLASS_DARK -> R.string.surface_glass_dark }) }) { v ->
            settings.edit { it.copy(sidebarStyle = v) }
        }
    }

    /** File di sync su chiavetta USB (Fase 5): nella cartella dell'app sul disco esterno, che si scrive senza permessi. */
    private fun usbDirs(): List<File> = getExternalFilesDirs(null).drop(1).filterNotNull()
        .filter { android.os.Environment.getExternalStorageState(it) == android.os.Environment.MEDIA_MOUNTED }

    private fun usbRows() {
        item("usbExport", R.string.set_usb_export, "") {
            val dir = usbDirs().firstOrNull()
            if (dir == null) { Toast.makeText(this, R.string.usb_none, Toast.LENGTH_LONG).show(); return@item }
            runCatching { File(dir, SYNC_FILE).writeText(sync.export()) }
                .onSuccess { Toast.makeText(this, getString(R.string.usb_exported, File(dir, SYNC_FILE).path), Toast.LENGTH_LONG).show() }
                .onFailure { Toast.makeText(this, R.string.usb_failed, Toast.LENGTH_LONG).show() }
        }
        item("usbImport", R.string.set_usb_import, "") {
            // Prima la cartella dell'app sulla chiavetta, poi la radice della chiavetta (se leggibile).
            val candidates = usbDirs().flatMap { d -> listOfNotNull(File(d, SYNC_FILE), d.parentFile?.parentFile?.parentFile?.parentFile?.let { File(it, SYNC_FILE) }) }
            val f = candidates.firstOrNull { runCatching { it.canRead() && it.length() > 0 }.getOrDefault(false) }
            if (f == null) { Toast.makeText(this, R.string.usb_not_found, Toast.LENGTH_LONG).show(); return@item }
            val n = runCatching { sync.import(f.readText()) }.getOrDefault(-1)
            Toast.makeText(this, if (n >= 0) getString(R.string.sync_done, n) else getString(R.string.usb_failed), Toast.LENGTH_LONG).show()
            render()
        }
    }

    private val homePanel: it.ron1n.tvos.homepanel.HomePanelLink by inject()

    private val adbKeeper: it.ron1n.tvos.firetv.AdbKeeper by inject()

    private fun showAdbHowTo() {
        GlassDialog.Builder(this).setTitle(R.string.set_keep_adb).setMessage(getString(R.string.keep_adb_how, packageName)).setNegativeButton(android.R.string.ok, null).show()
    }

    private fun backupRows() {
        item("backup", R.string.set_backup, "") {
            PhoneLink.show(this, R.string.set_backup, R.string.phone_hint) { req ->
                fun page(msg: String = "") = HttpResponse(body = PhoneLink.backupPage(getString(R.string.set_backup), msg))
                when {
                    req.method == "GET" && req.path == "/sync.json" -> HttpResponse(body = sync.export(), contentType = "application/json; charset=utf-8") to false
                    req.method == "GET" && req.path == "/log.txt" -> HttpResponse(body = appLog.read(), contentType = "text/plain; charset=utf-8") to false
                    req.method == "POST" && req.path == "/import" -> { val n = sync.import(req.form["value"].orEmpty()); runOnUiThread { render() }; page(getString(R.string.sync_done, n)) to false }
                    else -> page() to false
                }
            }
        }
    }

    private fun system(s: Settings) {
        choice("safeMargin", R.string.set_safe_scale, listOf(100, 96, 92, 88, 84), s.safeMargin, { "$it%" }) { v ->
            settings.edit { it.copy(safeMargin = v) }
            Toast.makeText(this, R.string.safe_scale_hint, Toast.LENGTH_SHORT).show()
        }
        backupRows()
        usbRows()
        item("homePanel", R.string.set_home_panel, getString(if (homePanel.address != null) R.string.home_panel_linked else R.string.off)) {
            PhoneLink.show(this, R.string.set_home_panel, R.string.phone_hint) { req ->
                val ok = req.method == "POST" && homePanel.setAddress(req.form["value"].orEmpty())
                if (ok) runOnUiThread { adbKeeper.checkSoon(); render() }
                val msg = getString(when { req.method != "POST" -> R.string.home_panel_help; !ok -> R.string.home_panel_wrong; homePanel.address != null -> R.string.home_panel_linked; else -> R.string.off })
                HttpResponse(body = PhoneLink.page(getString(R.string.set_home_panel), getString(R.string.home_panel_label), "/", msg)) to false
            }
        }
        // Home Assistant vede e comanda la TV via ADB, che la TV a volte spegne (ADR 0057).
        if (homePanel.address != null) {
            val adb = getString(when { !s.keepAdb -> R.string.off; adbKeeper.allowed -> R.string.on; else -> R.string.keep_adb_needs_permission })
            item("keepAdb", R.string.set_keep_adb, adb, onLong = { showAdbHowTo() }) {
                settings.edit { it.copy(keepAdb = !it.keepAdb) }
                if (settings.current.keepAdb) { adbKeeper.checkSoon(); if (!adbKeeper.allowed) showAdbHowTo() }
                render()
            }
        }
        // «Forza tasto Home» su tutte le TV (ADR 0042): OK accende e spegne; tenuto premuto spiega come attivare il servizio.
        val service = HomeKey.working(this)
        val status = getString(when {
            !s.forceHome -> R.string.off
            service -> R.string.on
            else -> R.string.homefix_needs_service
        })
        item("homefix", R.string.set_homefix, status, onLong = { HomeKey.showHowTo(this) }) { toggleHomeFix() }
        item("tv", R.string.set_tv_settings, "") {
            HomeFixService.allowStockHome(5_000)
            runCatching { startActivity(Intent(SystemSettings.ACTION_SETTINGS)) }
        }
    }

    /** Riga di opzione: titolo a sinistra (anche su più righe) e valore a destra, mai tagliati. */
    /** Gruppi a tendina aperti (si ricordano finché la schermata resta aperta). */
    private val openGroups = mutableSetOf<String>()

    /** Intestazione che apre e chiude un elenco lungo; [rows] disegna le righe solo se è aperto. */
    private fun group(tag: String, title: String, summary: String, indentDp: Int = 0, rows: () -> Unit) {
        val open = tag in openGroups
        val row = FrameLayout(this).apply { this.tag = "g:$tag"; isFocusable = true }
        val name = label(title, 17f, bold = true).apply { setShadowLayer(0f, 0f, 0f, 0); setSingleLine() }
        val sum = label(summary, 15f, color = Palette.TEXT_DIM).apply { setShadowLayer(0f, 0f, 0f, 0); setSingleLine(); gravity = Gravity.END }
        val chev = ImageView(this).apply { setImageResource(R.drawable.ic_chevron_right); rotation = if (open) 90f else 0f; imageTintList = ColorStateList.valueOf(Palette.TEXT) }
        row.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), dp(14), dp(18), dp(14))
            addView(chev, LinearLayout.LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(12) })
            addView(name, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(sum, LinearLayout.LayoutParams(0, WRAP, 1f))
        })
        fun paint(has: Boolean) { row.background = GradientDrawable().apply { cornerRadius = dp(8f).toFloat(); setColor(if (has) 0x2EFFFFFF else 0x14FFFFFF) }; chev.imageTintList = ColorStateList.valueOf(Palette.TEXT) }
        paint(false)
        row.setOnFocusChangeListener { v, has -> if (has) paneTag = v.tag; paint(has) }
        row.setOnClickListener { if (open) openGroups -= tag else openGroups += tag; render() }
        content.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(4); leftMargin = dp(indentDp) })
        if (open) rows()
    }

    /**
     * Una voce con più valori: OK apre l'elenco, con quello attuale segnato e col focus; OK sceglie, Indietro lascia tutto com'era e in
     * tutti e due i casi il focus torna sulla voce. Mai valori che girano a ogni pressione. [name]: come si scrive un valore.
     */
    private fun <T> choice(tag: String, title: Int, values: List<T>, current: T, name: (T) -> String, onPick: (T) -> Unit) {
        // Un valore salvato fuori elenco (di una versione di prima) compare lo stesso.
        val all = if (current in values) values else listOf(current) + values
        item(tag, title, name(current)) {
            GlassDialog.Builder(this).setTitle(title).setSingleChoiceItems(all.map(name).toTypedArray(), all.indexOf(current)) { d, i ->
                d.dismiss()
                if (all[i] != current) onPick(all[i])
            }.show()
        }
    }

    /** Ridisegna la schermata tornando sulla voce [row]. */
    private fun redraw(row: String) { intent.putExtra(EXTRA_SECTION, current.name).putExtra(EXTRA_ROW, row); recreate() }

    private fun item(tag: String, title: Int, value: String, switch: Boolean? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
        // Righe piatte (niente pillole): testo e valore, un velo chiaro col focus e una linea sottile tra una e l'altra.
        val row = FrameLayout(this)
        row.tag = tag
        val name = label(getString(title), 17f).apply { setShadowLayer(0f, 0f, 0f, 0) }
        val sw = it.ron1n.tvos.ui.SwitchView(this).apply { if (switch != null) set(switch) }
        val valueView = label(value, 16f, color = Palette.TEXT_DIM).apply { maxLines = 2; gravity = Gravity.END; setShadowLayer(0f, 0f, 0f, 0) }
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), dp(14), dp(22), dp(14))
            addView(name, LinearLayout.LayoutParams(0, WRAP, 1f))
            if (switch != null) addView(sw, LinearLayout.LayoutParams(dp(46), dp(26)).apply { leftMargin = dp(16) })
            else if (value.isNotEmpty()) addView(valueView, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(16) })
        }
        row.addView(line)
        row.contentDescription = if (value.isEmpty()) getString(title) else "${getString(title)}: $value"
        row.isFocusable = true
        fun paint(has: Boolean) {
            row.background = android.graphics.drawable.LayerDrawable(arrayOf(
                GradientDrawable().apply { cornerRadius = dp(8f).toFloat(); setColor(if (has) 0x2EFFFFFF else 0) },
                GradientDrawable().apply { setColor(if (has) 0 else 0x14FFFFFF) },
            )).apply { setLayerInset(1, dp(10), 0, dp(10), 0); setLayerGravity(1, Gravity.BOTTOM); setLayerHeight(1, dp(1)) }
            name.typeface = if (has) it.ron1n.tvos.ui.Fonts.bold else it.ron1n.tvos.ui.Fonts.regular
            valueView.setTextColor(if (has) Palette.TEXT else Palette.TEXT_DIM)
            sw.onLight = has
        }
        paint(false)
        row.setOnFocusChangeListener { v, has ->
            if (has) paneTag = v.tag
            paint(has)
        }
        row.setOnClickListener { if (switch != null) sw.checked = !sw.checked; onClick() }
        if (onLong != null) row.setOnLongClickListener { onLong(); true }
        content.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(2) })
    }

    // ------------------------------------------------------------------ widget

    private fun chooseCity() = editText(R.string.set_city, "", hint = R.string.city_hint) { query ->
        if (query.isBlank()) return@editText settings.edit { it.copy(weatherPlace = null) }
        scope.launch {
            val found = runCatching { weather.search(query) }.getOrDefault(emptyList())
            if (found.isEmpty()) return@launch Toast.makeText(this@SettingsActivity, R.string.city_not_found, Toast.LENGTH_SHORT).show()
            GlassDialog.Builder(this@SettingsActivity)
                .setTitle(R.string.set_city)
                .setItems(found.map { it.name }.toTypedArray()) { _, which -> settings.edit { it.copy(weatherPlace = found[which]) } }
                .show()
        }
    }

    /** Campionati del widget sport: si accendono e si spengono (come nel tvOS-Launcher). */
    private fun chooseLeagues() {
        val all = FootballRepository.LEAGUES
        val on = football.activeLeagues().toSet()
        val checked = BooleanArray(all.size) { all[it] in on }
        GlassDialog.Builder(this).setTitle(R.string.set_leagues)
            .setMultiChoiceItems(all.map { FootballRepository.LEAGUE_NAMES[it] ?: it }.toTypedArray(), checked) { _, i, v -> checked[i] = v }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val sel = all.filterIndexed { i, _ -> checked[i] }.toSet()
                settings.edit { it.copy(leagues = if (sel.size == all.size) emptySet() else sel) }
                scope.launch { runCatching { football.refresh(force = true) }; render() }
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    /** Squadre preferite scelte tra quelle dei campionati accesi (Napoli compreso). */
    private fun chooseTeams() {
        Toast.makeText(this, R.string.widget_refreshing, Toast.LENGTH_SHORT).show()
        scope.launch {
            val teams = (runCatching { football.teams() }.getOrDefault(emptyList()) + settings.current.footballTeams).distinct().sorted()
            if (teams.isEmpty()) return@launch editTeams()
            val fav = settings.current.footballTeams
            val checked = BooleanArray(teams.size) { i -> fav.any { teams[i].contains(it, true) } }
            GlassDialog.Builder(this@SettingsActivity).setTitle(R.string.set_teams)
                .setMultiChoiceItems(teams.toTypedArray(), checked) { _, i, v -> checked[i] = v }
                .setPositiveButton(android.R.string.ok) { _, _ -> settings.edit { it.copy(footballTeams = teams.filterIndexed { i, _ -> checked[i] }) }; render() }
                .setNeutralButton(R.string.set_teams_type) { _, _ -> editTeams() }
                .setNegativeButton(android.R.string.cancel, null).show()
        }
    }

    private fun editTeams() = editText(R.string.set_teams, settings.current.footballTeams.joinToString(", ")) { text ->
        settings.edit { it.copy(footballTeams = text.split(',').map { t -> t.trim() }.filter { t -> t.isNotEmpty() }) }
    }

    private fun editText(title: Int, value: String, hint: Int? = null, then: (String) -> Unit) {
        val input = EditText(this).apply {
            setText(value)
            setSingleLine()
            if (hint != null) setHint(hint)
            setSelection(text.length)
        }
        GlassDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ -> then(input.text.toString()) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------------ sistema

    private fun toggleHomeFix() {
        val on = !settings.current.forceHome
        settings.edit { it.copy(forceHome = on) }
        render()
        if (on && !HomeKey.working(this)) HomeKey.turnOn(this) { render() }
    }

    companion object {
        const val EXTRA_NUVIO_LOGIN = "nuvioLogin"
        /** Apre direttamente una sezione: «IPTV». */
        const val EXTRA_SECTION = "section"
        private const val EXTRA_ROW = "row"
        const val SECTION_IPTV = "IPTV"
        private const val REQ_STORAGE = 7
        private const val SYNC_FILE = "ron1n-tvos-sync.json"
        /** Le durate dell'animazione dei pulsanti di salto, in secondi. */
        val SKIP_FILLS = listOf(5, 8, 10, 15, 20)
    }
}
