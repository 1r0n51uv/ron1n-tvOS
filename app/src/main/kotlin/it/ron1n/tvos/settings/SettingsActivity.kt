package it.ron1n.tvos.settings

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings as SystemSettings
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.BuildConfig
import it.ron1n.tvos.R
import it.ron1n.tvos.core.device.DeviceProfile
import it.ron1n.tvos.firetv.HomeFixService
import it.ron1n.tvos.home.HomeLayouts
import it.ron1n.tvos.ui.GlassFrame
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.wallpaper.WallpaperRepository
import it.ron1n.tvos.widgets.WeatherRepository
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import java.io.File

/**
 * Impostazioni della Fase 1: Aspetto (layout, stile, sfondo, righe), Widget e Sistema.
 * La schermata completa con le sezioni laterali arriva in Fase 6 (ADR 0025).
 */
class SettingsActivity : Activity() {

    private val settings: AppSettings by inject()
    private val wallpapers: WallpaperRepository by inject()
    private val weather: WeatherRepository by inject()
    private val profile: DeviceProfile by inject()
    private val scope = MainScope()
    private lateinit var content: LinearLayout
    private var afterPermission: (() -> Unit)? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(120), dp(36), dp(120), dp(60))
            clipChildren = false
            clipToPadding = false
        }
        setContentView(ScrollView(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0E1222.toInt(), 0xFF151020.toInt()))
            clipChildren = false
            isVerticalScrollBarEnabled = false
            addView(content)
        })
        scope.launch { settings.state.collect { render() } }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun render() {
        val focusedTag = currentFocus?.tag
        val s = settings.current
        content.removeAllViews()
        content.addView(label(getString(R.string.settings), 30f, bold = true), LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = dp(18) })

        section(R.string.section_look)
        item("layout", R.string.set_layout, getString(layoutName(s.layout))) { chooseLayout() }
        item("surface", R.string.set_surface, getString(if (s.surface == SurfaceKind.GLASS) R.string.surface_glass else R.string.surface_dark)) {
            settings.edit { it.copy(surface = if (it.surface == SurfaceKind.GLASS) SurfaceKind.DARK else SurfaceKind.GLASS) }
        }
        item("wallpaper", R.string.set_wallpaper, wallpaperSummary(s.wallpaper)) { chooseWallpaper() }
        if (s.wallpaper.mode == WallpaperMode.REDDIT) {
            item("subs", R.string.set_subreddits, s.wallpaper.subreddits.joinToString(", ") { "r/$it" }) { editSubreddits() }
        }
        if (s.wallpaper.mode == WallpaperMode.FOLDER || s.wallpaper.mode == WallpaperMode.REDDIT) {
            item("next", R.string.set_wallpaper_next, "") {
                Toast.makeText(this, R.string.wallpaper_loading, Toast.LENGTH_SHORT).show()
                scope.launch {
                    val ok = wallpapers.refresh(force = true)
                    Toast.makeText(this@SettingsActivity, if (ok) R.string.wallpaper_changed else R.string.wallpaper_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
        item("rows", R.string.set_rows_reset, "") {
            val id = HomeLayouts.byId(s.layout).id
            settings.edit { it.copy(rows = it.rows - id) }
            Toast.makeText(this, R.string.rows_reset_done, Toast.LENGTH_SHORT).show()
        }

        section(R.string.section_widgets)
        item("city", R.string.set_city, s.weatherPlace?.name ?: getString(R.string.city_auto)) { chooseCity() }
        item("teams", R.string.set_teams, s.footballTeams.joinToString(", ")) { editTeams() }

        section(R.string.section_system)
        if (profile.isFireTv) {
            val status = when {
                !s.homeFix -> getString(R.string.off)
                homeFixEnabled() -> getString(R.string.on)
                else -> getString(R.string.homefix_needs_service)
            }
            item("homefix", R.string.set_homefix, status) { toggleHomeFix() }
        }
        item("tv", R.string.set_tv_settings, "") {
            HomeFixService.allowStockHome(5_000)
            runCatching { startActivity(Intent(SystemSettings.ACTION_SETTINGS)) }
        }
        item("version", R.string.set_version, "${BuildConfig.VERSION_NAME} · ${profile.type.label} ${profile.model}") { }

        (content.findViewWithTag<View>(focusedTag) ?: content.findViewWithTag("layout"))?.requestFocus()
    }

    private fun section(title: Int) {
        content.addView(label(getString(title), 15f, bold = true, color = Palette.ACCENT), LinearLayout.LayoutParams(WRAP, WRAP).apply {
            topMargin = dp(18)
            bottomMargin = dp(8)
            leftMargin = dp(6)
        })
    }

    private fun item(tag: String, title: Int, value: String, onClick: () -> Unit) {
        val row = GlassFrame(this, 14f)
        row.tag = tag
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(22), dp(14), dp(22), dp(14))
            addView(label(getString(title), 17f), LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(label(value, 16f, color = Palette.TEXT_DIM).apply { maxLines = 1 })
        }
        row.addView(line)
        row.focusScale(1.02f)
        row.setOnClickListener { onClick() }
        content.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
    }

    private fun layoutName(id: String) = when (HomeLayouts.byId(id)) {
        HomeLayouts.TV -> R.string.layout_tv
        HomeLayouts.WIDGET -> R.string.layout_widget
        HomeLayouts.SCENE -> R.string.layout_scene
        else -> R.string.layout_cinema
    }

    private fun chooseLayout() {
        val layouts = HomeLayouts.ALL
        val current = layouts.indexOf(HomeLayouts.byId(settings.current.layout))
        AlertDialog.Builder(this)
            .setTitle(R.string.set_layout)
            .setSingleChoiceItems(layouts.map { getString(layoutName(it.id)) }.toTypedArray(), current) { d, which ->
                settings.edit { it.copy(layout = layouts[which].id) }
                d.dismiss()
            }
            .show()
    }

    // ------------------------------------------------------------------ sfondo

    private fun wallpaperSummary(w: WallpaperPrefs): String = when (w.mode) {
        WallpaperMode.DEFAULT -> getString(R.string.wallpaper_default)
        WallpaperMode.IMAGE -> getString(R.string.wallpaper_image) + " · " + File(w.image).name
        WallpaperMode.FOLDER -> getString(R.string.wallpaper_folder) + " · " + File(w.folder).name
        WallpaperMode.REDDIT -> getString(R.string.wallpaper_reddit)
    }

    private fun chooseWallpaper() {
        val modes = WallpaperMode.entries
        val names = listOf(R.string.wallpaper_default, R.string.wallpaper_image, R.string.wallpaper_folder, R.string.wallpaper_reddit)
        AlertDialog.Builder(this)
            .setTitle(R.string.set_wallpaper)
            .setSingleChoiceItems(names.map(::getString).toTypedArray(), modes.indexOf(settings.current.wallpaper.mode)) { d, which ->
                d.dismiss()
                when (modes[which]) {
                    WallpaperMode.DEFAULT -> setWallpaper { it.copy(mode = WallpaperMode.DEFAULT) }
                    WallpaperMode.REDDIT -> setWallpaper { it.copy(mode = WallpaperMode.REDDIT) }
                    WallpaperMode.FOLDER -> withStorage { pickFolder { f -> setWallpaper { it.copy(mode = WallpaperMode.FOLDER, folder = f.path) } } }
                    WallpaperMode.IMAGE -> withStorage { pickFolder { f -> pickImage(f) } }
                }
            }
            .show()
    }

    private fun setWallpaper(change: (WallpaperPrefs) -> WallpaperPrefs) {
        settings.edit { it.copy(wallpaper = change(it.wallpaper)) }
        if (settings.current.wallpaper.mode != WallpaperMode.DEFAULT) {
            Toast.makeText(this, R.string.wallpaper_loading, Toast.LENGTH_SHORT).show()
        }
    }

    private fun pickFolder(then: (File) -> Unit) {
        val folders = wallpapers.folders()
        if (folders.isEmpty()) return Toast.makeText(this, R.string.no_folders, Toast.LENGTH_LONG).show()
        AlertDialog.Builder(this)
            .setTitle(R.string.pick_folder)
            .setItems(folders.map { "${it.name}  (${wallpapers.images(it).size})" }.toTypedArray()) { _, which -> then(folders[which]) }
            .show()
    }

    private fun pickImage(folder: File) {
        val files = wallpapers.images(folder)
        if (files.isEmpty()) return Toast.makeText(this, R.string.no_images, Toast.LENGTH_LONG).show()
        AlertDialog.Builder(this)
            .setTitle(folder.name)
            .setItems(files.map { it.name }.toTypedArray()) { _, which ->
                setWallpaper { it.copy(mode = WallpaperMode.IMAGE, image = files[which].path) }
            }
            .show()
    }

    private fun editSubreddits() = editText(R.string.set_subreddits, settings.current.wallpaper.subreddits.joinToString(", ")) { text ->
        val subs = text.split(',', ' ').map { it.trim().removePrefix("r/") }.filter { it.isNotEmpty() }
        if (subs.isNotEmpty()) setWallpaper { it.copy(subreddits = subs) }
    }

    /** Su Android 13+ serve READ_MEDIA_IMAGES, prima READ_EXTERNAL_STORAGE. */
    private fun withStorage(then: () -> Unit) {
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) return then()
        afterPermission = then
        requestPermissions(arrayOf(perm), REQ_STORAGE)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_STORAGE) return
        val next = afterPermission
        afterPermission = null
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) next?.invoke()
        else Toast.makeText(this, R.string.storage_denied, Toast.LENGTH_LONG).show()
    }

    // ------------------------------------------------------------------ widget

    private fun chooseCity() = editText(R.string.set_city, "", hint = R.string.city_hint) { query ->
        if (query.isBlank()) return@editText settings.edit { it.copy(weatherPlace = null) }
        scope.launch {
            val found = runCatching { weather.search(query) }.getOrDefault(emptyList())
            if (found.isEmpty()) return@launch Toast.makeText(this@SettingsActivity, R.string.city_not_found, Toast.LENGTH_SHORT).show()
            AlertDialog.Builder(this@SettingsActivity)
                .setTitle(R.string.set_city)
                .setItems(found.map { it.name }.toTypedArray()) { _, which -> settings.edit { it.copy(weatherPlace = found[which]) } }
                .show()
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
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ -> then(input.text.toString()) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------------ sistema

    private fun homeFixEnabled(): Boolean {
        val enabled = SystemSettings.Secure.getString(contentResolver, SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val me = ComponentName(this, HomeFixService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private fun toggleHomeFix() {
        val on = !settings.current.homeFix
        settings.edit { it.copy(homeFix = on) }
        if (on && !homeFixEnabled()) {
            AlertDialog.Builder(this)
                .setTitle(R.string.set_homefix)
                .setMessage(getString(R.string.homefix_how, "$packageName/${HomeFixService::class.java.name}"))
                .setPositiveButton(R.string.open_accessibility) { _, _ ->
                    runCatching { startActivity(Intent(SystemSettings.ACTION_ACCESSIBILITY_SETTINGS)) }
                        .onFailure { Toast.makeText(this, R.string.accessibility_missing, Toast.LENGTH_LONG).show() }
                }
                .setNegativeButton(android.R.string.ok, null)
                .show()
        }
    }

    private companion object {
        const val REQ_STORAGE = 7
    }
}

