package it.ron1n.tvos.iptv

import it.ron1n.tvos.settings.SettingsActivity
import it.ron1n.tvos.ui.glassPill
import it.ron1n.tvos.ui.railInset
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.player.PlayerActivity
import it.ron1n.tvos.ui.GlassFrame
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.label
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Canali live (ADR 0023): a sinistra le categorie, a destra i canali della categoria. OK guarda,
 * OK tenuto premuto aggiunge o toglie dai preferiti; sotto, il programma in onda e il successivo
 * del canale selezionato. Su e giù nel player cambiano canale tra quelli della categoria aperta.
 */
class LiveTvActivity : Activity() {
    private lateinit var sidebar: it.ron1n.tvos.ui.AppSidebar

    override fun dispatchKeyEvent(event: android.view.KeyEvent) = sidebar.handleKey(event) || super.dispatchKeyEvent(event)


    private val repo: IptvRepository by inject()
    private val scope = MainScope()
    private lateinit var cats: LinearLayout
    private lateinit var list: RecyclerView
    private lateinit var epg: TextView
    private lateinit var status: TextView
    private lateinit var setupButton: View
    private var shown: List<IptvChannel> = emptyList()
    private var group = FAVORITES
    private var epgJob: Job? = null
    private val adapter = Rows()

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        it.ron1n.tvos.ui.Surfaces.setNeutral()
        val dm = resources.displayMetrics
        val root = FrameLayout(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0E1222.toInt(), 0xFF151020.toInt())) }
        val cols = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            setPadding(railInset(), (dm.heightPixels * 72 / 1080f).toInt(), (dm.widthPixels * 130 / 1920f).toInt(), (dm.heightPixels * 40 / 1080f).toInt())
        }
        val left = GlassFrame(this, 24f)
        cats = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(dp(12), dp(14), dp(12), dp(14)) }
        left.addView(android.widget.ScrollView(this).apply { isFocusable = false; isVerticalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(28)); addView(cats) }, FrameLayout.LayoutParams(MATCH, MATCH))
        cols.addView(left, LinearLayout.LayoutParams(dp(280), MATCH).apply { rightMargin = dp(24) })
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        right.addView(label(getString(R.string.nav_tv), 30f, bold = true))
        status = label("", 15f, color = Palette.TEXT_DIM)
        right.addView(status, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4); bottomMargin = dp(6) })
        // Senza account la schermata era un vicolo cieco («aggiungilo in Impostazioni → IPTV»): un pulsante porta lì.
        setupButton = glassPill(getString(R.string.iptv_open_settings), R.drawable.ic_settings, 46) {
            startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_SECTION, SettingsActivity.SECTION_IPTV))
        }.apply { visibility = View.GONE }
        right.addView(setupButton, LinearLayout.LayoutParams(WRAP, dp(46)).apply { topMargin = dp(12) })
        list = RecyclerView(this).apply {
            // Vuoto (in caricamento o senza dati) non deve prendere il focus: sarebbe un focus invisibile; i suoi elementi sì.
            isFocusable = false
            layoutManager = LinearLayoutManager(this@LiveTvActivity)
            adapter = this@LiveTvActivity.adapter
            // Le righe non devono uscire dalla lista: sotto c'è il programma in onda e verrebbero disegnate sopra.
            clipChildren = true
            clipToPadding = true
            setPadding(dp(10), dp(8), dp(10), dp(8))
            itemAnimator = null
            // Le righe a metà in alto e in basso sfumano invece di apparire tagliate di netto.
            isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(36))
        }
        right.addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
        epg = label("", 16f, color = Palette.TEXT).apply { maxLines = 2 }
        right.addView(epg, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
        cols.addView(right, LinearLayout.LayoutParams(0, MATCH, 1f))
        root.addView(cols, FrameLayout.LayoutParams(MATCH, MATCH))
        sidebar = it.ron1n.tvos.ui.AppSidebar(this, root, 4)
        setContentView(root)
        scope.launch { repo.channels.state.collect { buildCategories(); showGroup(group) } }
        scope.launch { runCatching { repo.refresh() }.onFailure { status.text = getString(R.string.detail_error) } }
        if (!repo.configured()) status.text = getString(R.string.iptv_not_configured)
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun buildCategories() {
        cats.removeAllViews()
        val groups = repo.all().map { it.group.ifEmpty { getString(R.string.iptv_other) } }.distinct().sorted()
        (listOf(FAVORITES, ALL) + groups).forEach { g ->
            val name = when (g) { FAVORITES -> getString(R.string.iptv_favorites); ALL -> getString(R.string.iptv_all); else -> g }
            cats.addView(category(name, g), LinearLayout.LayoutParams(MATCH, dp(44)).apply { bottomMargin = dp(3) })
        }
        cats.getChildAt(0)?.requestFocus()
    }

    private fun category(name: String, g: String): View {
        val t = label(name, 16f).apply { setSingleLine(); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0); setShadowLayer(0f, 0f, 0f, 0) }
        fun bg(f: Boolean) = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setColor(if (f) 0xFFECECEC.toInt() else if (g == group) 0x26FFFFFF else 0) }
        t.background = bg(false)
        t.focusScale(1.03f)
        val prev = t.onFocusChangeListener
        t.setOnFocusChangeListener { v, has ->
            prev?.onFocusChange(v, has)
            v.background = bg(has)
            t.setTextColor(if (has) 0xFF101218.toInt() else Palette.TEXT)
            if (has && g != group) showGroup(g)
        }
        t.setOnClickListener { list.post { list.getChildAt(0)?.requestFocus() } }
        return t
    }

    private fun showGroup(g: String) {
        group = g
        val all = repo.all()
        shown = when (g) {
            FAVORITES -> repo.favorites()
            ALL -> all
            else -> all.filter { it.group.ifEmpty { getString(R.string.iptv_other) } == g }
        }
        setupButton.visibility = if (repo.configured()) View.GONE else View.VISIBLE
        status.text = if (!repo.configured()) getString(R.string.iptv_not_configured)
        else if (shown.isEmpty() && g == FAVORITES) getString(R.string.iptv_no_favorites) else getString(R.string.iptv_count, shown.size)
        adapter.notifyDataSetChanged()
    }

    private fun play(i: Int) {
        LiveSession.channels = shown
        LiveSession.index = i
        startActivity(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_LIVE, true))
    }

    private fun loadEpg(ch: IptvChannel) {
        epgJob?.cancel()
        epg.text = ""
        epgJob = scope.launch {
            delay(300)
            val e = repo.nowNext(ch)
            val now = System.currentTimeMillis()
            val f = SimpleDateFormat("HH:mm", Locale.getDefault())
            val cur = e.firstOrNull { it.isNow(now) }
            val nxt = e.firstOrNull { it.startMs >= (cur?.endMs ?: now) }
            epg.text = listOfNotNull(cur?.let { "${getString(R.string.iptv_now)}: ${it.title} (${f.format(Date(it.startMs))}–${f.format(Date(it.endMs))})" },
                nxt?.let { "${getString(R.string.iptv_next)}: ${it.title} (${f.format(Date(it.startMs))})" }).joinToString("\n")
        }
    }

    private inner class Rows : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = shown.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val c = parent.context
            // Riga senza cornice come le fonti (ADR 0032): col focus diventa bianca con testo scuro.
            val card = FrameLayout(c)
            val logo = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            val name = c.label("", 18f, bold = true).apply { maxLines = 1 }
            val group = c.label("", 13f, color = Palette.TEXT_DIM).apply { maxLines = 1 }
            val star = c.label("★", 20f, color = 0xFFFFC857.toInt()).apply { visibility = View.GONE }
            card.addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(c.dp(16), c.dp(8), c.dp(16), c.dp(8))
                addView(logo, LinearLayout.LayoutParams(c.dp(64), c.dp(40)))
                addView(LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; addView(name); addView(group) }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = c.dp(16) })
                addView(star)
            })
            card.focusScale(1.02f)
            fun paint(f: Boolean) {
                card.background = GradientDrawable().apply { cornerRadius = c.dp(16f).toFloat(); setColor(if (f) it.ron1n.tvos.ui.Tv.FOCUS_FILL else 0x14FFFFFF) }
                name.setTextColor(it.ron1n.tvos.ui.Tv.ink(f)); name.setShadowLayer(0f, 0f, 0f, 0)
                group.setTextColor(if (f) 0x99101218.toInt() else Palette.TEXT_DIM); group.setShadowLayer(0f, 0f, 0f, 0)
            }
            paint(false)
            val prev = card.onFocusChangeListener
            card.setOnFocusChangeListener { v, has -> prev?.onFocusChange(v, has); paint(has) }
            card.layoutParams = RecyclerView.LayoutParams(MATCH, c.dp(64)).apply { bottomMargin = c.dp(6) }
            card.tag = arrayOf(logo, name, group, star)
            return object : RecyclerView.ViewHolder(card) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
            val ch = shown[i]
            @Suppress("UNCHECKED_CAST") val v = h.itemView.tag as Array<View>
            (v[0] as ImageView).apply { if (ch.logo.isNotEmpty()) load(ch.logo) else setImageDrawable(null) }
            (v[1] as TextView).text = ch.name
            (v[2] as TextView).text = ch.group
            v[3].visibility = if (repo.isFavorite(ch.id)) View.VISIBLE else View.GONE
            h.itemView.contentDescription = ch.name
            h.itemView.setOnClickListener { play(h.bindingAdapterPosition) }
            h.itemView.setOnLongClickListener {
                val on = repo.toggleFavorite(ch.id)
                Toast.makeText(this@LiveTvActivity, if (on) R.string.iptv_fav_added else R.string.iptv_fav_removed, Toast.LENGTH_SHORT).show()
                if (group == FAVORITES && !on) showGroup(FAVORITES) else notifyItemChanged(h.bindingAdapterPosition)
                true
            }
            h.itemView.setOnFocusChangeListener { _, has -> if (has) loadEpg(ch) }
        }
    }

    private companion object { const val FAVORITES = "\u0000fav"; const val ALL = "\u0000all" }
}
