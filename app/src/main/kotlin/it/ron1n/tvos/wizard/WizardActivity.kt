package it.ron1n.tvos.wizard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings as SystemSettings
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.core.device.DeviceProfile
import it.ron1n.tvos.firetv.HomeKey
import it.ron1n.tvos.iptv.IptvRepository
import it.ron1n.tvos.phone.PhoneLink
import it.ron1n.tvos.phone.WebPanel
import it.ron1n.tvos.settings.AppSettings
import it.ron1n.tvos.settings.GlassPrefs
import it.ron1n.tvos.settings.SettingsActivity
import it.ron1n.tvos.settings.SurfaceKind
import it.ron1n.tvos.ui.GlassDialog
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.Surfaces
import it.ron1n.tvos.ui.Tv
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.widgets.FootballRepository
import it.ron1n.tvos.widgets.WeatherRepository
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * La configurazione guidata a passi, come quella di tvOS-Launcher: una pagina per volta con titolo e sottotitolo al centro,
 * le scelte in pillole di vetro (bianche col focus, ✓ verde su quella attiva), i puntini dell'avanzamento in basso e lo
 * scorrimento tra le pagine; Indietro torna al passo prima. Passi: benvenuto, nome, aspetto, meteo, calcio (campionati e
 * squadre), account Nuvio, lista IPTV, tasto Home, fine. Parte da sola la prima volta e si riapre da Impostazioni → Account.
 * Nuvio e IPTV vanno configurati: si possono lasciare indietro solo confermandolo. Il link IPTV si incolla dal telefono
 * (pannello web) o si scrive qui.
 */
class WizardActivity : Activity() {
    private val settings: AppSettings by inject()
    private val weather: WeatherRepository by inject()
    private val football: FootballRepository by inject()
    private val iptv: IptvRepository by inject()
    private val profile: DeviceProfile by inject()
    private val nuvio: it.ron1n.tvos.nuvio.NuvioLink by inject()
    private val scope = MainScope()
    private val handler = Handler(Looper.getMainLooper())
    private val panel by lazy { WebPanel(iptv) { runOnUiThread { show(index, 0) } } }

    private lateinit var page: LinearLayout
    private var index = 0
    /** Sotto-pagina del calcio: 0 campionati, 1 squadre. */
    private var footballSub = 0
    /** Le città trovate cercando, mostrate come scelte nella pagina del meteo. */
    private var cityResults: List<it.ron1n.tvos.settings.Place> = emptyList()
    private var teams: List<String>? = null

    private val steps: List<() -> Unit> by lazy {
        listOfNotNull(::hello, ::name, ::look, ::city, ::footballPage, ({ nuvioPage() }).takeIf { nuvio.available }, ::iptvPage, ::homeKey, ::done)
    }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        // Lo sfondo dell'app sfocato (come nelle impostazioni), con un velo scuro; senza sfondo, il gradiente di sempre.
        val back = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        Surfaces.backdrop?.let { back.setImageBitmap(it) } ?: back.setBackgroundDrawable(GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0E1222.toInt(), 0xFF151020.toInt())))
        root.addView(back, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(View(this).apply { setBackgroundColor(0x99000000.toInt()) }, FrameLayout.LayoutParams(MATCH, MATCH))
        page = LinearLayout(this).apply {
            // Ritaglia i figli: un ScrollView si ritaglia ai suoi bordi solo se lo fa il contenitore (altrimenti la lista usciva sotto i puntini).
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; clipChildren = true; clipToPadding = false
            val dm = resources.displayMetrics
            setPadding(0, (dm.heightPixels * 0.11f).toInt(), 0, (dm.heightPixels * 0.06f).toInt())
        }
        root.addView(page, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
        show(0, 0)
    }

    override fun onResume() {
        super.onResume()
        // Tornando dalle impostazioni di sistema o da Nuvio lo stato (✓) va riletto.
        if (::page.isInitialized && index > 0) show(index, 0)
    }

    override fun onDestroy() { handler.removeCallbacksAndMessages(null); scope.cancel(); super.onDestroy() }

    // ------------------------------------------------------------------ navigazione

    private fun show(i: Int, dir: Int) {
        handler.removeCallbacksAndMessages(null)
        index = i.coerceIn(0, steps.size - 1)
        page.animate().cancel()
        page.removeAllViews()
        steps[index]()
        page.alpha = if (dir == 0) 0.6f else 0f
        page.translationX = dp(30).toFloat() * dir
        page.animate().alpha(1f).translationX(0f).setDuration(if (dir == 0) 120 else 320).start()
    }

    private fun next() { footballSub = 0; cityResults = emptyList(); show(index + 1, 1) }

    override fun onBackPressed() {
        when {
            steps[index] == ::footballPage && footballSub == 1 -> { footballSub = 0; show(index, -1) }
            cityResults.isNotEmpty() -> { cityResults = emptyList(); show(index, -1) }
            index > 0 -> show(index - 1, -1)
            // Riaperta dalle impostazioni, dal primo passo Indietro chiude; la prima volta si esce solo finendo (o saltando).
            settings.current.wizardDone -> finish()
        }
    }

    // ------------------------------------------------------------------ mattoni

    private fun title(text: String, sizeSp: Float = 34f): TextView = label(text, sizeSp, bold = true).apply {
        gravity = Gravity.CENTER; setShadowLayer(0f, 0f, 0f, 0)
        page.addView(this, LinearLayout.LayoutParams(WRAP, WRAP))
    }

    private fun subtitle(text: String) = label(text, 16f, color = 0xB3FFFFFF.toInt()).apply {
        gravity = Gravity.CENTER; setLineSpacing(0f, 1.15f); setShadowLayer(0f, 0f, 0f, 0)
        page.addView(this, LinearLayout.LayoutParams(dp(620), WRAP).apply { topMargin = dp(10); bottomMargin = dp(26) })
    }

    /** La colonna delle scelte (larga come in tvOS-Launcher), che scorre se sono tante. */
    private fun list(): LinearLayout {
        // Il margine tiene dentro la pillola ingrandita dal focus (1.04): la ScrollView ritaglia ai suoi bordi.
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(dp(30), dp(10), dp(30), dp(10)) }
        page.addView(ScrollView(this).apply {
            isFocusable = false; isVerticalScrollBarEnabled = false; clipChildren = true; clipToPadding = true
            isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(24))
            addView(l)
        }, LinearLayout.LayoutParams(dp(608), 0, 1f))
        return l
    }

    /** Una scelta: titolo, dettaglio facoltativo e ✓; vetro chiaro, bianca col testo scuro quando ha il focus. */
    private fun option(list: LinearLayout, text: String, detail: String? = null, checked: Boolean = false, action: () -> Unit): View {
        val bg = GradientDrawable().apply { cornerRadius = dp(16f).toFloat(); setColor(0x26FFFFFF) }
        // Fino a due righe invece di una sola coi puntini: con lo zoom o i testi lunghi la scritta non si taglia.
        val name = label(text, 18f, bold = true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setShadowLayer(0f, 0f, 0f, 0) }
        val det = detail?.takeIf { it.isNotEmpty() }?.let { label(it, 14f, color = 0x99FFFFFF.toInt()).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setShadowLayer(0f, 0f, 0f, 0) } }
        val tick = label(if (checked) "✓" else "", 20f, bold = true, color = 0xFF30D158.toInt()).apply { setShadowLayer(0f, 0f, 0f, 0) }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isFocusable = true; isClickable = true
            background = bg; setPadding(dp(22), dp(12), dp(20), dp(12)); minimumHeight = dp(if (det == null) 58 else 70)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(name)
                det?.let { addView(it, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(2) }) }
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(tick, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(12) })
        }
        row.setOnFocusChangeListener { v, has ->
            bg.setColor(if (has) Tv.FOCUS_FILL else 0x26FFFFFF)
            name.setTextColor(Tv.ink(has)); det?.setTextColor(if (has) 0x99111114.toInt() else 0x99FFFFFF.toInt())
            tick.setTextColor(if (has) 0xFF1E9E48.toInt() else 0xFF30D158.toInt())
            v.animate().scaleX(if (has) 1.04f else 1f).scaleY(if (has) 1.04f else 1f).setDuration(180).start()
        }
        row.setOnClickListener { action() }
        list.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })
        if (list.childCount == 1) row.post { row.requestFocus() }
        return row
    }

    private fun continueRow(list: LinearLayout, text: Int = R.string.wizard_continue) = option(list, getString(text) + "  ›") { next() }

    /** I puntini dell'avanzamento (senza benvenuto e fine), quello attuale bianco. */
    private fun dots() {
        val d = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        for (i in 1 until steps.size - 1) d.addView(View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (i == index) 0xFFFFFFFF.toInt() else 0x59FFFFFF) }
        }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { leftMargin = dp(5); rightMargin = dp(5) })
        page.addView(d, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(14) })
    }

    private fun edit(title: Int, value: String, hint: Int? = null, then: (String) -> Unit) {
        val input = EditText(this).apply { setText(value); setSingleLine(); hint?.let { setHint(it) }; setSelection(text.length) }
        GlassDialog.Builder(this).setTitle(title).setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ -> then(input.text.toString()) }.setNegativeButton(android.R.string.cancel, null).show()
    }

    // ------------------------------------------------------------------ pagine

    /** Benvenuto, in più lingue una dopo l'altra (come tvOS-Launcher), poi Inizia o Salta. */
    private fun hello() {
        val hi = title(getString(R.string.wizard_welcome), 56f).apply { alpha = 0f; translationY = dp(12).toFloat(); animate().alpha(1f).translationY(0f).setDuration(700).start() }
        val words = resources.getStringArray(R.array.wizard_greetings)
        var k = 0
        val cycle = object : Runnable {
            override fun run() {
                k = (k + 1) % words.size
                hi.animate().alpha(0f).setDuration(350).withEndAction { hi.text = words[k]; hi.animate().alpha(1f).setDuration(450).start() }.start()
                handler.postDelayed(this, 2200)
            }
        }
        handler.postDelayed(cycle, 2400)
        subtitle(getString(R.string.wizard_hello_sub))
        val l = list()
        option(l, getString(R.string.wizard_start) + "  ›") { next() }
        // Saltare tutto si può solo con Nuvio e IPTV già configurati (si è riaperta la guida dalle impostazioni).
        if ((nuvio.linked || !nuvio.available) && iptv.configured()) option(l, getString(R.string.wizard_skip), getString(R.string.wizard_skip_hint)) { finishWizard() }
    }

    private fun name() {
        title(getString(R.string.wizard_name_title))
        subtitle(getString(R.string.wizard_name_sub))
        val l = list()
        val n = settings.current.userName
        option(l, n.ifEmpty { getString(R.string.wizard_name_set) }, if (n.isEmpty()) null else getString(R.string.wizard_tap_to_change), n.isNotEmpty()) {
            edit(R.string.wizard_name, n) { v -> settings.edit { it.copy(userName = v.trim()) }; show(index, 0) }
        }
        continueRow(l)
        dots()
    }

    /** Stile dei pannelli: le tre scelte delle impostazioni, il cambio si vede subito qui. */
    private fun look() {
        title(getString(R.string.wizard_look_title))
        subtitle(getString(R.string.wizard_look_sub))
        val l = list()
        val cur = settings.current.surface
        listOf(SurfaceKind.GLASS to R.string.surface_glass, SurfaceKind.GLASS_DARK to R.string.surface_glass_dark, SurfaceKind.DARK to R.string.surface_dark).forEachIndexed { i, (k, label) ->
            option(l, getString(label), if (k == SurfaceKind.GLASS) getString(R.string.wizard_default) else null, cur == k) {
                settings.edit { it.copy(surface = k, glass = GlassPrefs()) }; Surfaces.use(k); show(index, 0); focusRow(l, i)
            }
        }
        continueRow(l)
        dots()
    }

    /** Meteo: posizione automatica o una città cercata; i risultati compaiono come scelte qui sotto. */
    private fun city() {
        title(getString(R.string.wizard_city_title))
        subtitle(getString(R.string.wizard_city_sub))
        val l = list()
        val place = settings.current.weatherPlace
        if (cityResults.isNotEmpty()) {
            cityResults.forEach { p -> option(l, p.name, null, place?.name == p.name) { settings.edit { it.copy(weatherPlace = p) }; cityResults = emptyList(); show(index, 0) } }
            dots(); return
        }
        option(l, getString(R.string.city_auto), null, place == null) { settings.edit { it.copy(weatherPlace = null) }; show(index, 0) }
        option(l, place?.name ?: getString(R.string.wizard_city_search), if (place != null) getString(R.string.wizard_tap_to_change) else null, place != null) {
            edit(R.string.wizard_city, "", R.string.city_hint) { q ->
                if (q.isBlank()) return@edit
                scope.launch {
                    val found = runCatching { weather.search(q) }.getOrDefault(emptyList())
                    if (found.isEmpty()) Toast.makeText(this@WizardActivity, R.string.city_not_found, Toast.LENGTH_SHORT).show()
                    else { cityResults = found; show(index, 0) }
                }
            }
        }
        continueRow(l)
        dots()
    }

    /** Calcio: prima i campionati (si accendono e spengono), poi le squadre del cuore tra quelle dei campionati scelti. */
    private fun footballPage() {
        if (footballSub == 0) {
            title(getString(R.string.wizard_leagues_title))
            subtitle(getString(R.string.wizard_leagues_sub))
            val l = list()
            val on = football.activeLeagues().toSet()
            FootballRepository.LEAGUES.forEachIndexed { i, code ->
                option(l, FootballRepository.LEAGUE_NAMES[code] ?: code, null, code in on) {
                    val now = football.activeLeagues().toMutableSet()
                    if (code in now) { if (now.size > 1) now -= code } else now += code
                    settings.edit { it.copy(leagues = if (now.size == FootballRepository.LEAGUES.size) emptySet() else now) }
                    teams = null; show(index, 0); focusRow(l, i)
                }
            }
            option(l, getString(R.string.wizard_teams_next) + "  ›") { footballSub = 1; show(index, 1) }
            dots(); return
        }
        title(getString(R.string.wizard_teams_title))
        subtitle(getString(R.string.wizard_teams_sub))
        val l = list()
        val list = teams
        if (list == null) {
            option(l, getString(R.string.widget_refreshing)) { }
            scope.launch {
                val fav = settings.current.footballTeams
                // Le preferite in cima, poi le altre in ordine alfabetico.
                teams = (runCatching { football.teams() }.getOrDefault(emptyList()) + fav).distinct()
                    .sortedWith(compareBy<String> { t -> if (fav.any { t.contains(it, true) || it.contains(t, true) }) 0 else 1 }.thenBy { it })
                show(index, 0)
            }
            dots(); return
        }
        continueRow(l)
        val fav = settings.current.footballTeams
        list.forEachIndexed { i, t ->
            option(l, t, null, fav.any { t.contains(it, true) || it.contains(t, true) }) {
                val cur = settings.current.footballTeams
                val has = cur.any { t.contains(it, true) || it.contains(t, true) }
                settings.edit { it.copy(footballTeams = if (has) cur.filterNot { x -> t.contains(x, true) || x.contains(t, true) } else cur + t) }
                show(index, 0); focusRow(l, i + 1)
            }
        }
        dots()
    }

    /** Account Nuvio: va collegato; senza, si va avanti solo confermando. */
    private fun nuvioPage() {
        title(getString(R.string.wizard_nuvio_title))
        subtitle(getString(R.string.wizard_nuvio_sub))
        val l = list()
        option(l, getString(if (nuvio.linked) R.string.nuvio_linked else R.string.wizard_nuvio_link), if (nuvio.linked) null else getString(R.string.wizard_required), nuvio.linked) {
            startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_NUVIO_LOGIN, true))
        }
        if (nuvio.linked) continueRow(l)
        else option(l, getString(R.string.wizard_nuvio_skip)) { confirmSkip(R.string.wizard_nuvio_skip_title, R.string.wizard_nuvio_skip_msg) }
        dots()
    }

    /** Lista IPTV: il link M3U (o server, utente e password) dal telefono col QR, oppure il link scritto qui. Va configurata come Nuvio. */
    private fun iptvPage() {
        title(getString(R.string.wizard_iptv_title))
        subtitle(getString(R.string.wizard_iptv_sub))
        val l = list()
        val a = iptv.account()
        val state = when { a != null -> "Xtream · ${a.host.substringAfter("://")} · ${a.user}"; iptv.m3uUrl() != null -> "M3U"; else -> getString(R.string.wizard_required) }
        option(l, getString(R.string.wizard_iptv_phone), state, iptv.configured()) { web() }
        option(l, getString(R.string.wizard_iptv_link), getString(R.string.wizard_iptv_link_hint)) {
            edit(R.string.wizard_iptv_link, iptv.m3uUrl().orEmpty(), R.string.wizard_iptv_link_example) { link ->
                if (link.isBlank()) return@edit
                Toast.makeText(this, R.string.wizard_iptv_checking, Toast.LENGTH_SHORT).show()
                scope.launch {
                    val ok = runCatching { iptv.setM3u(link.trim()) }.getOrDefault(false)
                    if (!ok) Toast.makeText(this@WizardActivity, R.string.wizard_iptv_failed, Toast.LENGTH_LONG).show()
                    show(index, 0)
                }
            }
        }
        if (iptv.configured()) continueRow(l)
        else option(l, getString(R.string.wizard_iptv_skip)) { confirmSkip(R.string.wizard_iptv_skip_title, R.string.wizard_iptv_skip_msg) }
        dots()
    }

    /** Andare avanti senza un passo obbligatorio: lo si conferma, con dove ritrovarlo. */
    private fun confirmSkip(title: Int, message: Int) {
        GlassDialog.Builder(this).setTitle(title).setMessage(message)
            .setPositiveButton(R.string.wizard_skip_anyway) { _, _ -> next() }.setNegativeButton(android.R.string.cancel, null).show()
    }

    /**
     * Il tasto Home (ADR 0041, 0042): «Forza tasto Home» su tutte le TV, col servizio di accessibilità che riporta qui
     * la home di sistema; fuori da Fire TV anche la scelta dell'app Home predefinita, dove la TV la permette.
     */
    private fun homeKey() {
        title(getString(R.string.wizard_home_title))
        subtitle(getString(if (profile.isFireTv) R.string.wizard_home_sub_fire else R.string.wizard_home_sub))
        val l = list()
        val force = settings.current.forceHome
        val service = HomeKey.working(this)
        val detail = getString(when {
            !force -> R.string.wizard_force_home_off
            service -> R.string.on
            else -> R.string.wizard_home_off
        })
        option(l, getString(R.string.set_homefix), detail, force && service) {
            when {
                !force -> { settings.edit { it.copy(forceHome = true) }; if (!service) HomeKey.turnOn(this) { show(index, 0) } }
                !service -> HomeKey.turnOn(this) { show(index, 0) }
                else -> settings.edit { it.copy(forceHome = false) }
            }
            show(index, 0)
        }
        if (!profile.isFireTv) {
            option(l, getString(R.string.wizard_home_default)) {
                runCatching { startActivity(Intent(SystemSettings.ACTION_HOME_SETTINGS)) }.onFailure { runCatching { startActivity(Intent(SystemSettings.ACTION_SETTINGS)) } }
            }
        }
        continueRow(l)
        dots()
    }

    private fun done() {
        title(getString(R.string.wizard_done_title), 44f)
        subtitle(getString(R.string.wizard_done_sub))
        val l = list()
        option(l, getString(R.string.wizard_finish) + "  ›") { finishWizard() }
    }

    // ------------------------------------------------------------------ varie

    private fun finishWizard() { settings.edit { it.copy(wizardDone = true) }; finish() }

    private fun focusRow(l: LinearLayout, i: Int) { l.post { l.getChildAt(i.coerceIn(0, l.childCount - 1))?.requestFocus() } }

    private fun web() = PhoneLink.show(this, R.string.set_web_panel, R.string.phone_hint) { req -> panel.handle(req) to false }


}
