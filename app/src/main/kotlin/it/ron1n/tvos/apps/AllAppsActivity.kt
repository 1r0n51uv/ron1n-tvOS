package it.ron1n.tvos.apps

// Idea presa da tvOS-Launcher (AllAppsOverlay.java): tutte le app in griglia, OK tenuto premuto
// per metterle o toglierle dal dock. Qui è un'Activity semplice invece di un overlay.

import it.ron1n.tvos.ui.railInset
import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.settings.AppSettings
import it.ron1n.tvos.ui.posterFocus
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Surfaces
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.label
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/** "Altre app": tutte le app installate. OK apre, OK tenuto premuto aggiunge o toglie dal dock. */
class AllAppsActivity : Activity() {
    private lateinit var sidebar: it.ron1n.tvos.ui.AppSidebar

    override fun dispatchKeyEvent(event: android.view.KeyEvent) = sidebar.handleKey(event) || super.dispatchKeyEvent(event)


    private val repo: AppsRepository by inject()
    private val settings: AppSettings by inject()
    private val scope = MainScope()
    private val adapter = Grid()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        it.ron1n.tvos.ui.Surfaces.setNeutral()
        val dm = resources.displayMetrics
        val frame = FrameLayout(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0E1222.toInt(), 0xFF151020.toInt())) }
        // Lo sfondo della home, sfocato, dietro al vetro (come Impostazioni).
        Surfaces.backdrop?.let { bmp ->
            frame.addView(ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageBitmap(bmp) }, FrameLayout.LayoutParams(MATCH, MATCH))
            frame.addView(View(this).apply { setBackgroundColor(0x99000000.toInt()) }, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // L'icona col focus si ingrandisce oltre il margine: senza questi due veniva tagliata a sinistra.
            clipChildren = false; clipToPadding = false
            // Area sicura di tvOS: 90 px ai lati, 60 px sopra.
            setPadding(railInset(), (dm.heightPixels * 72 / 1080f).toInt(), (dm.widthPixels * 130 / 1920f).toInt(), 0)
        }
        frame.addView(root, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(label(getString(R.string.nav_apps), 28f, bold = true))
        root.addView(label(getString(R.string.all_apps_hint), 14f, color = 0x99FFFFFF.toInt()),
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6); bottomMargin = dp(12) })
        val grid = RecyclerView(this).apply {
            // Vuoto (in caricamento o senza dati) non deve prendere il focus: sarebbe un focus invisibile; i suoi elementi sì.
            isFocusable = false
            layoutManager = GridLayoutManager(this@AllAppsActivity, COLUMNS)
            adapter = this@AllAppsActivity.adapter
            clipToPadding = false
            clipChildren = false
            // La prima colonna parte sotto il titolo (prima le icone erano centrate nelle celle, più a destra del titolo).
            setPadding(0, dp(12), 0, dp(48))
            itemAnimator = null
        }
        root.addView(grid, LinearLayout.LayoutParams(MATCH, 0, 1f))
        sidebar = it.ron1n.tvos.ui.AppSidebar(this, frame, 7)
        setContentView(frame)
        scope.launch {
            repo.apps.collect {
                adapter.items = it; adapter.notifyDataSetChanged()
                // La griglia non prende il focus da vuota: appena ci sono le app, il focus va sulla prima.
                if (currentFocus == null) grid.post { grid.getChildAt(0)?.requestFocus() }
            }
        }
        scope.launch { settings.state.collect { adapter.notifyDataSetChanged() } }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun toggleDock(app: AppEntry) {
        val inDock = app.packageName in settings.current.dock.orEmpty()
        if (inDock) repo.removeFromDock(app.packageName) else repo.addToDock(app.packageName)
        Toast.makeText(this, if (inDock) R.string.dock_removed else R.string.dock_added, Toast.LENGTH_SHORT).show()
    }

    private inner class Grid : RecyclerView.Adapter<Grid.Holder>() {
        var items: List<AppEntry> = emptyList()

        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(parent.context)
        override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(items[position])

        inner class Holder(c: Context) : RecyclerView.ViewHolder(LinearLayout(c)) {
            private val tile = FrameLayout(c).apply { background = GradientDrawable().apply { cornerRadius = c.dp(12f).toFloat(); setColor(0x24FFFFFF) } }
            private val banner = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            private val icon = ImageView(c)
            private val pin = View(c).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF6EA8FE.toInt()) }
            }
            private val name = c.label(sizeSp = 13f).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
            private var app: AppEntry? = null

            init {
                (itemView as LinearLayout).apply {
                    orientation = LinearLayout.VERTICAL
                    clipChildren = false
                    layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { bottomMargin = c.dp(18) }
                    addView(tile, LinearLayout.LayoutParams(c.dp(160), c.dp(90)))
                    addView(name, LinearLayout.LayoutParams(c.dp(160), WRAP).apply { topMargin = c.dp(8) })
                }
                tile.clipToOutline = true
                tile.outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) =
                        outline.setRoundRect(0, 0, view.width, view.height, view.dp(14f).toFloat())
                }
                tile.addView(banner, FrameLayout.LayoutParams(MATCH, MATCH))
                tile.addView(icon, FrameLayout.LayoutParams(c.dp(48), c.dp(48), Gravity.CENTER))
                tile.addView(pin, FrameLayout.LayoutParams(c.dp(10), c.dp(10), Gravity.TOP or Gravity.END).apply {
                    setMargins(0, c.dp(8), c.dp(8), 0)
                })
                tile.posterFocus({ it.ron1n.tvos.settings.FocusStyle.APPLE }, 0, 0)
                tile.setOnClickListener { app?.let { if (!repo.launch(it)) Toast.makeText(c, R.string.app_open_failed, Toast.LENGTH_SHORT).show() } }
                tile.setOnLongClickListener { app?.let(::toggleDock); true }
            }

            fun bind(a: AppEntry) {
                app = a
                banner.setImageDrawable(a.banner)
                banner.visibility = if (a.banner != null) View.VISIBLE else View.GONE
                icon.setImageDrawable(if (a.banner == null) a.icon else null)
                name.text = a.label
                tile.contentDescription = a.label
                pin.visibility = if (a.packageName in settings.current.dock.orEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private companion object { const val COLUMNS = 5 }
}
