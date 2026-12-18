package it.ron1n.tvos.wizard

import android.app.Activity
import it.ron1n.tvos.ui.GlassDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.content.AddonRepository
import it.ron1n.tvos.content.SourcesRepository
import it.ron1n.tvos.iptv.IptvRepository
import it.ron1n.tvos.phone.PhoneLink
import it.ron1n.tvos.phone.WebPanel
import it.ron1n.tvos.plugins.PluginManager
import it.ron1n.tvos.settings.AppSettings
import it.ron1n.tvos.settings.SettingsActivity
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
import it.ron1n.tvos.widgets.WeatherRepository
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * La configurazione guidata: un elenco di passaggi (nome, città, squadre, Nuvio, IPTV, addon e plugin)
 * ciascuno con il suo valore e un'azione. Per scrivere molto si usa il pannello web dal telefono
 * (la pagina di Nuvio). Parte da sola la prima volta e si riapre da Impostazioni → Contenuti.
 */
class WizardActivity : Activity() {
    private val settings: AppSettings by inject()
    private val weather: WeatherRepository by inject()
    private val sources: SourcesRepository by inject()
    private val addons: AddonRepository by inject()
    private val plugins: PluginManager by inject()
    private val iptv: IptvRepository by inject()
    private val nuvio: it.ron1n.tvos.nuvio.NuvioLink by inject()
    private val scope = MainScope()
    private lateinit var list: LinearLayout
    private val panel by lazy { WebPanel(this, plugins, settings, weather, sources, addons, iptv) { runOnUiThread { render() } } }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0E1222.toInt(), 0xFF151020.toInt())) }
        val dm = resources.displayMetrics
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((dm.widthPixels * 0.2f).toInt(), (dm.heightPixels * 0.09f).toInt(), (dm.widthPixels * 0.2f).toInt(), dp(30))
        }
        col.addView(label(getString(R.string.wizard_title), 34f, bold = true))
        col.addView(label(getString(R.string.wizard_sub), 17f, color = Palette.TEXT_DIM), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8); bottomMargin = dp(18) })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(dp(8), dp(4), dp(8), dp(8)) }
        col.addView(ScrollView(this).apply { isFocusable = false; clipChildren = false; clipToPadding = false; isVerticalScrollBarEnabled = false; addView(list) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
        render()
    }

    override fun onResume() { super.onResume(); render() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun render() {
        if (!::list.isInitialized) return
        val keep = (0 until list.childCount).firstOrNull { list.getChildAt(it).hasFocus() } ?: 0
        list.removeAllViews()
        val s = settings.current
        step(R.string.wizard_name, s.userName.ifEmpty { "—" }) { edit(R.string.wizard_name, s.userName) { n -> settings.edit { it.copy(userName = n.trim()) } } }
        step(R.string.wizard_city, s.weatherPlace?.name ?: getString(R.string.city_auto)) {
            edit(R.string.wizard_city, "") { q ->
                if (q.isBlank()) { settings.edit { it.copy(weatherPlace = null) }; render() }
                else scope.launch {
                    val found = runCatching { weather.search(q) }.getOrDefault(emptyList())
                    if (found.isEmpty()) Toast.makeText(this@WizardActivity, R.string.city_not_found, Toast.LENGTH_SHORT).show()
                    else GlassDialog.Builder(this@WizardActivity).setTitle(R.string.wizard_city).setItems(found.map { it.name }.toTypedArray()) { _, i -> settings.edit { it.copy(weatherPlace = found[i]) }; render() }.show()
                }
            }
        }
        step(R.string.wizard_team, s.footballTeams.joinToString(", ")) {
            edit(R.string.wizard_team, s.footballTeams.joinToString(", ")) { t -> settings.edit { it.copy(footballTeams = t.split(',').map { x -> x.trim() }.filter { x -> x.isNotEmpty() }) } }
        }
        if (nuvio.available) step(R.string.wizard_nuvio, getString(if (nuvio.linked) R.string.nuvio_linked else R.string.nuvio_not_linked)) {
            startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_NUVIO_LOGIN, true))
        }
        val iptvOn = iptv.configured()
        step(R.string.wizard_iptv, getString(if (iptvOn) R.string.on else R.string.iptv_off_short)) { web() }
        step(R.string.wizard_addons, "${addons.installedAll().size} · ${plugins.repos().size}") { web() }
        list.addView(glassPill(getString(R.string.wizard_done), R.drawable.ic_check, 52) {
            settings.edit { it.copy(wizardDone = true) }; finish()
        }, LinearLayout.LayoutParams(WRAP, dp(52)).apply { topMargin = dp(18); leftMargin = dp(8) })
        list.getChildAt(keep.coerceAtMost(list.childCount - 1))?.requestFocus()
    }

    private fun web() = PhoneLink.show(this, R.string.set_web_panel, R.string.phone_hint) { req -> panel.handle(req) to false }

    private fun step(title: Int, value: String, action: () -> Unit) {
        val row = GlassButton(this, 18f)
        val name = label(getString(title), 19f, bold = true).apply { setShadowLayer(0f, 0f, 0f, 0) }
        val v = label(value, 17f, color = Palette.TEXT_DIM).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.END; setShadowLayer(0f, 0f, 0f, 0) }
        row.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(16))
            addView(name, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(v, LinearLayout.LayoutParams(0, WRAP, 1f))
        })
        row.focusScale(1.02f)
        val prev = row.onFocusChangeListener
        row.setOnFocusChangeListener { x, has -> prev?.onFocusChange(x, has); name.setTextColor(Tv.ink(has)); v.setTextColor(if (has) 0xB3101218.toInt() else Palette.TEXT_DIM); x.invalidate() }
        row.setOnClickListener { action() }
        list.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })
    }

    private fun edit(title: Int, value: String, then: (String) -> Unit) {
        val input = EditText(this).apply { setText(value); setSingleLine(); setSelection(text.length) }
        GlassDialog.Builder(this).setTitle(title).setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ -> then(input.text.toString()); render() }.setNegativeButton(android.R.string.cancel, null).show()
    }
}
