package it.ron1n.tvos.iptv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.crossfade
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.player.PlayerActivity
import it.ron1n.tvos.settings.SettingsActivity
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.Tv
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.glassPill
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.ui.railInset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * La guida TV (ADR 0023, ridisegnata nel 0.19.1): a sinistra i canali con numero, logo e programma in onda (con l'avanzamento);
 * il canale scelto sta al centro, allargato, con la fila dei suoi programmi (prima, ora, dopo) da scorrere con ← →. A destra il
 * dettaglio del programma: canale e LIVE, titolo, orari con l'avanzamento, trama, divieto · paese · anno · genere, regia e cast.
 * ↑ ↓ cambiano canale; ↑ dal primo porta alle categorie in alto; OK guarda; OK tenuto premuto aggiunge o toglie dai preferiti.
 */
class LiveTvActivity : Activity() {
    private lateinit var sidebar: it.ron1n.tvos.ui.AppSidebar
    private val repo: IptvRepository by inject()
    private val scope = MainScope()
    private val hm = SimpleDateFormat("HH:mm", Locale.getDefault())

    private lateinit var cats: LinearLayout
    private lateinit var catsScroll: HorizontalScrollView
    private lateinit var list: RecyclerView
    private lateinit var status: TextView
    private lateinit var setupButton: View
    private lateinit var back: ImageView
    // Dettaglio a destra.
    private lateinit var dLogo: ImageView
    private lateinit var dChannel: TextView
    private lateinit var dLive: TextView
    private lateinit var dTitle: TextView
    private lateinit var dSub: TextView
    private lateinit var dTime: TextView
    private lateinit var dBar: ProgressLine
    private lateinit var dDesc: TextView
    private lateinit var dMeta: TextView
    private lateinit var dCredits: TextView
    private lateinit var detail: View

    private var shown: List<IptvChannel> = emptyList()
    /** Il numero di ogni canale: la sua posizione nella lista completa (come i numeri del telecomando). */
    private var numbers: Map<String, Int> = emptyMap()
    /** I canali di ogni categoria, preparati una volta sola quando arriva l'elenco (sono migliaia: prima si ripassavano a ogni categoria). */
    private var byGroup: Map<String, List<IptvChannel>> = emptyMap()
    private var groupNames: List<String> = emptyList()
    private var clock: Job? = null
    private var nowMap: Map<String, EpgEntry> = emptyMap()
    private var group = FAVORITES
    private var sel = 0
    private var programs: List<EpgEntry> = emptyList()
    private var prog = 0
    private var progJob: Job? = null
    private val adapter = Rows()

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        it.ron1n.tvos.ui.Surfaces.setNeutral()
        val dm = resources.displayMetrics
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF07080C.toInt()) }
        // Sullo sfondo l'immagine del programma scelto, scura e sfumata verso sinistra (come nel layout di riferimento).
        back = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        root.addView(back, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xF207080C.toInt(), 0xCC07080C.toInt(), 0xE607080C.toInt()))
        }, FrameLayout.LayoutParams(MATCH, MATCH))

        val top = (dm.heightPixels * 50 / 1080f).toInt()
        val left = railInset()
        val listW = (dm.widthPixels * 0.50f).toInt()
        // In alto: titolo, stato e categorie (si raggiungono con ↑ dal primo canale).
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        head.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
            addView(label(getString(R.string.nav_tv), 30f, bold = true))
            status = label("", 15f, color = Palette.TEXT_DIM)
            addView(status, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(16); bottomMargin = dp(5) })
        })
        cats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(dp(4), dp(8), dp(4), dp(8)) }
        catsScroll = HorizontalScrollView(this).apply { isFocusable = false; isHorizontalScrollBarEnabled = false; clipChildren = true; isHorizontalFadingEdgeEnabled = true; setFadingEdgeLength(dp(28)); addView(cats) }
        head.addView(catsScroll, LinearLayout.LayoutParams(listW, WRAP).apply { topMargin = dp(6) })
        setupButton = glassPill(getString(R.string.iptv_open_settings), R.drawable.ic_settings, 46) {
            startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_SECTION, SettingsActivity.SECTION_IPTV))
        }.apply { visibility = View.GONE }
        head.addView(setupButton, LinearLayout.LayoutParams(WRAP, dp(46)).apply { topMargin = dp(12) })
        root.addView(head, FrameLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = left; topMargin = top })

        list = RecyclerView(this).apply {
            // La lista tiene il focus e i tasti li gestisce la schermata: il canale scelto resta al centro, allargato.
            isFocusable = true; descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            layoutManager = LinearLayoutManager(this@LiveTvActivity)
            adapter = this@LiveTvActivity.adapter
            itemAnimator = null
            clipChildren = true; clipToPadding = false
            isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(60))
        }
        root.addView(list, FrameLayout.LayoutParams(listW, MATCH).apply { leftMargin = left - dp(8); topMargin = top + dp(118) })

        detail = buildDetail()
        val detailW = dm.widthPixels - left - listW - (dm.widthPixels * 130 / 1920f).toInt() - dp(40)
        root.addView(detail, FrameLayout.LayoutParams(detailW, MATCH, Gravity.END).apply { rightMargin = (dm.widthPixels * 130 / 1920f).toInt(); topMargin = top + dp(40); bottomMargin = dp(30) })

        sidebar = it.ron1n.tvos.ui.AppSidebar(this, root, 4)
        setContentView(root)
        // Senza preferiti si parte da tutti i canali (prima la schermata restava vuota).
        scope.launch { repo.channels.state.collect { index(); buildCategories(); if (group == FAVORITES && repo.favorites().isEmpty()) group = ALL; showGroup(group); if (shown.isEmpty()) cats.getChildAt(categoryIndex())?.let(sidebar::focusContent) } }
        scope.launch { runCatching { repo.refresh() }.onFailure { status.text = getString(R.string.detail_error) } }
        if (!repo.configured()) status.text = getString(R.string.iptv_not_configured)
    }

    override fun onStart() {
        super.onStart()
        // L'avanzamento dei programmi si aggiorna da solo, finché la guida si vede (non dietro al player).
        clock = scope.launch {
            if (shown.isNotEmpty()) refreshNow()
            while (true) { delay(30_000); refreshNow() }
        }
    }

    override fun onStop() { clock?.cancel(); super.onStop() }

    /** I programmi in onda adesso, riletti, e le barre delle sole righe a schermo. */
    private suspend fun refreshNow() {
        val chs = shown
        if (chs.isEmpty()) return
        val m = withContext(Dispatchers.IO) { runCatching { repo.nowFor(chs) }.getOrNull() }
        if (shown !== chs) return
        if (m != null) nowMap = m
        val lm = list.layoutManager as LinearLayoutManager
        val first = lm.findFirstVisibleItemPosition(); val last = lm.findLastVisibleItemPosition()
        if (first >= 0) adapter.notifyItemRangeChanged(first, last - first + 1)
        showDetail()
    }

    private suspend fun index() {
        val all = repo.all()
        val other = getString(R.string.iptv_other)
        withContext(Dispatchers.Default) {
            val n = HashMap<String, Int>(all.size * 2)
            all.forEachIndexed { i, c -> n[c.id] = i + 1 }
            val g = all.groupBy { it.group.ifEmpty { other } }
            Triple(n, g, g.keys.sorted())
        }.let { (n, g, names) -> numbers = n; byGroup = g; groupNames = names }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    // ------------------------------------------------------------------ tasti

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (sidebar.handleKey(event)) return true
        if (!list.hasFocus() || shown.isEmpty()) {
            // Dalle categorie ↓ torna ai canali.
            if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && cats.hasFocus() && shown.isNotEmpty()) { list.requestFocus(); return true }
            return super.dispatchKeyEvent(event)
        }
        val down = event.action == KeyEvent.ACTION_DOWN
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> { if (down) { if (sel > 0) select(sel - 1) else cats.getChildAt(categoryIndex())?.requestFocus() }; return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (down && sel < shown.lastIndex) select(sel + 1); return true }
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> { if (down) select((sel - 8).coerceAtLeast(0)); return true }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> { if (down) select((sel + 8).coerceAtMost(shown.lastIndex)); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down && prog < programs.lastIndex) { prog++; programChanged() }; return true }
            // ← dal primo programma apre la barra laterale.
            KeyEvent.KEYCODE_DPAD_LEFT -> { if (down && prog > 0) { prog--; programChanged(); return true }; return super.dispatchKeyEvent(event) }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (down && event.repeatCount == 1) toggleFavorite()
                if (!down && !event.isCanceled && (event.flags and KeyEvent.FLAG_CANCELED_LONG_PRESS) == 0 && event.eventTime - event.downTime < 500) watch()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun categoryIndex(): Int = groups().indexOf(group).coerceAtLeast(0)

    // ------------------------------------------------------------------ dati

    private fun groups(): List<String> = listOf(FAVORITES, ALL) + groupNames

    private fun buildCategories() {
        cats.removeAllViews()
        groups().forEach { g ->
            val name = when (g) { FAVORITES -> getString(R.string.iptv_favorites); ALL -> getString(R.string.iptv_all); else -> g }
            cats.addView(category(name, g), LinearLayout.LayoutParams(WRAP, dp(40)).apply { rightMargin = dp(8) })
        }
    }

    private fun category(name: String, g: String): View {
        val t = label(name, 15f, bold = true).apply { setSingleLine(); gravity = Gravity.CENTER; setPadding(dp(16), 0, dp(16), 0); setShadowLayer(0f, 0f, 0f, 0); isFocusable = true }
        fun paint(f: Boolean) {
            t.background = GradientDrawable().apply { cornerRadius = dp(20f).toFloat(); setColor(if (f) Tv.FOCUS_FILL else if (g == group) 0x40FFFFFF else 0x14FFFFFF) }
            t.setTextColor(if (f) 0xFF101218.toInt() else Palette.TEXT)
        }
        paint(false)
        t.setOnFocusChangeListener { _, has -> paint(has); if (has && g != group) showGroup(g) }
        t.setOnClickListener { if (shown.isNotEmpty()) list.requestFocus() }
        return t
    }

    private fun showGroup(g: String) {
        group = g
        shown = when (g) {
            FAVORITES -> repo.favorites()
            ALL -> repo.all()
            else -> byGroup[g].orEmpty()
        }
        setupButton.visibility = if (repo.configured()) View.GONE else View.VISIBLE
        status.text = if (!repo.configured()) getString(R.string.iptv_not_configured)
        else if (shown.isEmpty() && g == FAVORITES) getString(R.string.iptv_no_favorites) else getString(R.string.iptv_count, shown.size)
        sel = 0
        nowMap = emptyMap()
        // La categoria attiva resta evidenziata.
        (0 until cats.childCount).forEach { i -> cats.getChildAt(i).let { c -> c.onFocusChangeListener?.onFocusChange(c, c.hasFocus()) } }
        adapter.notifyDataSetChanged()
        detail.visibility = if (shown.isEmpty()) View.INVISIBLE else View.VISIBLE
        if (shown.isNotEmpty()) {
            if (!cats.hasFocus()) sidebar.focusContent(list)
            loadPrograms()
            val chs = shown
            scope.launch { val m = withContext(Dispatchers.IO) { runCatching { repo.nowFor(chs) }.getOrDefault(emptyMap()) }; if (shown === chs) { nowMap = m; adapter.notifyDataSetChanged() } }
        }
        list.post { center() }
    }

    private fun select(i: Int) {
        val old = sel
        sel = i
        adapter.notifyItemChanged(old); adapter.notifyItemChanged(sel)
        center()
        loadPrograms()
    }

    /** Il canale scelto a metà altezza (come nel layout): righe sopra e sotto. */
    private fun center() {
        val lm = list.layoutManager as LinearLayoutManager
        lm.scrollToPositionWithOffset(sel, (list.height / 2 - dp(EXPANDED_H) / 2).coerceAtLeast(0))
    }

    private fun epgKey(ch: IptvChannel) = ch.epgId.ifEmpty { ch.id }

    /** I programmi del canale scelto, da 4 ore fa alle prossime 12; si parte da quello in onda. */
    private fun loadPrograms() {
        progJob?.cancel()
        val ch = shown.getOrNull(sel) ?: return
        val now = System.currentTimeMillis()
        programs = listOfNotNull(nowMap[epgKey(ch)]); prog = 0
        showDetail(); adapter.notifyItemChanged(sel)
        progJob = scope.launch {
            delay(120)
            val list = withContext(Dispatchers.IO) { runCatching { repo.programs(ch, now - 4 * 3_600_000L, now + 12 * 3_600_000L) }.getOrDefault(emptyList()) }
            if (shown.getOrNull(sel) !== ch) return@launch
            programs = list.take(16)
            prog = programs.indexOfFirst { it.isNow(now) }.let { if (it < 0) programs.indexOfFirst { e -> e.startMs > now }.coerceAtLeast(0) else it }
            adapter.notifyItemChanged(sel)
            showDetail()
        }
    }

    private fun programChanged() { adapter.notifyItemChanged(sel); showDetail() }

    private fun watch() {
        val p = programs.getOrNull(prog)
        val now = System.currentTimeMillis()
        if (p != null && p.startMs > now) { Toast.makeText(this, getString(R.string.guide_starts_at, hm.format(Date(p.startMs))), Toast.LENGTH_SHORT).show(); return }
        LiveSession.open(shown, sel)
        startActivity(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_LIVE, true))
    }

    private fun toggleFavorite() {
        val ch = shown.getOrNull(sel) ?: return
        val on = repo.toggleFavorite(ch.id)
        Toast.makeText(this, if (on) R.string.iptv_fav_added else R.string.iptv_fav_removed, Toast.LENGTH_SHORT).show()
        if (group == FAVORITES && !on) showGroup(FAVORITES) else adapter.notifyItemChanged(sel)
    }

    // ------------------------------------------------------------------ dettaglio

    private fun buildDetail(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        dLogo = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(dp(5), dp(5), dp(5), dp(5)); background = GradientDrawable().apply { cornerRadius = dp(10f).toFloat(); setColor(0xFFFFFFFF.toInt()) } }
        dChannel = label("", 22f, bold = true).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END }
        dLive = label("●  LIVE", 13f, bold = true, color = 0xFFFF5A5F.toInt())
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(dLogo, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(dChannel, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(14) })
            addView(dLive, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(10) })
        })
        dTitle = label("", 34f, bold = true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        col.addView(dTitle, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(24) })
        dSub = label("", 18f, color = 0xCCFFFFFF.toInt()).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        col.addView(dSub, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(2) })
        dTime = label("", 18f, bold = true)
        dBar = ProgressLine(this)
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(dTime)
            addView(dBar, LinearLayout.LayoutParams(0, dp(4), 1f).apply { leftMargin = dp(18) })
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
        dDesc = label("", 17f).apply { maxLines = 7; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.1f) }
        col.addView(dDesc, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(24) })
        dMeta = label("", 15f, color = 0xCCFFFFFF.toInt()).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        col.addView(dMeta, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(18) })
        dCredits = label("", 14f, color = 0xB3FFFFFF.toInt()).apply { maxLines = 5; ellipsize = android.text.TextUtils.TruncateAt.END }
        col.addView(dCredits, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(16) })
        return col
    }

    private fun showDetail() {
        val ch = shown.getOrNull(sel) ?: return
        val p = programs.getOrNull(prog)
        val now = System.currentTimeMillis()
        if (ch.logo.isNotEmpty()) { dLogo.visibility = View.VISIBLE; dLogo.load(ch.logo) } else dLogo.visibility = View.GONE
        dChannel.text = ch.name
        dLive.visibility = if (p == null || p.isNow(now)) View.VISIBLE else View.GONE
        dTitle.text = p?.title ?: getString(R.string.guide_no_info)
        dSub.text = p?.subTitle.orEmpty(); dSub.visibility = if (dSub.text.isEmpty()) View.GONE else View.VISIBLE
        dTime.text = p?.let { "${hm.format(Date(it.startMs))} – ${hm.format(Date(it.endMs))}" }.orEmpty()
        dBar.progress = p?.let { progressOf(it, now) } ?: 0f
        dBar.visibility = if (p != null && p.startMs <= now) View.VISIBLE else View.INVISIBLE
        dDesc.text = p?.desc.orEmpty(); dDesc.visibility = if (dDesc.text.isEmpty()) View.GONE else View.VISIBLE
        dMeta.text = p?.let { listOf(it.rating, it.country, it.year, it.category).filter { s -> s.isNotEmpty() }.joinToString(" · ") }.orEmpty()
        dMeta.visibility = if (dMeta.text.isEmpty()) View.GONE else View.VISIBLE
        dCredits.text = p?.let { listOfNotNull(it.directors.takeIf { d -> d.isNotEmpty() }?.let { d -> getString(R.string.guide_direction, d) },
            it.actors.takeIf { a -> a.isNotEmpty() }?.let { a -> getString(R.string.guide_cast, a) }).joinToString("  ·  ") }.orEmpty()
        dCredits.visibility = if (dCredits.text.isEmpty()) View.GONE else View.VISIBLE
        val img = p?.icon.orEmpty()
        if (img.isNotEmpty() && back.tag != img) { back.tag = img; back.load(img) { crossfade(400) }; back.animate().alpha(0.5f).setDuration(400).start() }
        else if (img.isEmpty() && back.tag != null) { back.tag = null; back.animate().alpha(0f).setDuration(300).start() }
    }

    private fun progressOf(e: EpgEntry, now: Long): Float = ((now - e.startMs).toFloat() / (e.endMs - e.startMs).coerceAtLeast(1)).coerceIn(0f, 1f)

    // ------------------------------------------------------------------ righe

    private inner class Rows : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = shown.size
        override fun getItemViewType(position: Int) = if (position == sel) 1 else 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v = if (viewType == 1) expandedRow() else compactRow()
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
            val ch = shown[i]
            if (getItemViewType(i) == 1) bindExpanded(h.itemView, ch, i) else bindCompact(h.itemView, ch, i)
        }
    }

    private fun logoBox(sizeDp: Int, bright: Boolean) = ImageView(this).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(dp(5), dp(5), dp(5), dp(5))
        background = GradientDrawable().apply { cornerRadius = dp(10f).toFloat(); setColor(if (bright) 0xFFFFFFFF.toInt() else 0xD9E9EAEE.toInt()) }
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    /** Canale non scelto: numero, logo, programma in onda con l'avanzamento sotto. */
    private fun compactRow(): View {
        val num = label("", 20f, color = 0x99FFFFFF.toInt()).apply { gravity = Gravity.END }
        val logo = logoBox(46, false)
        val title = label("", 19f, color = 0xCCFFFFFF.toInt()).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END }
        val bar = ProgressLine(this)
        val star = label("★", 15f, color = 0xFFFFC857.toInt())
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, dp(8), 0)
            addView(num, LinearLayout.LayoutParams(dp(54), WRAP))
            addView(logo.apply { (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(16) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; addView(title, LinearLayout.LayoutParams(0, WRAP, 1f)); addView(star) })
                addView(bar, LinearLayout.LayoutParams(dp(300), dp(3)).apply { topMargin = dp(8) })
            }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(18) })
            layoutParams = RecyclerView.LayoutParams(MATCH, dp(COMPACT_H))
        }
        row.tag = arrayOf(num, logo, title, bar, star)
        return row
    }

    private fun bindCompact(v: View, ch: IptvChannel, i: Int) {
        @Suppress("UNCHECKED_CAST") val t = v.tag as Array<View>
        (t[0] as TextView).text = (numbers[ch.id] ?: i + 1).toString()
        (t[1] as ImageView).apply { if (ch.logo.isNotEmpty()) load(ch.logo) else setImageDrawable(null) }
        val now = nowMap[epgKey(ch)]
        (t[2] as TextView).text = now?.title ?: ch.name
        (t[3] as ProgressLine).apply { visibility = if (now != null) View.VISIBLE else View.INVISIBLE; progress = now?.let { progressOf(it, System.currentTimeMillis()) } ?: 0f }
        t[4].visibility = if (repo.isFavorite(ch.id)) View.VISIBLE else View.GONE
        // Più si è lontani dal canale scelto, più la riga sfuma (come nel layout).
        v.alpha = when (kotlin.math.abs(i - sel)) { 1 -> 0.95f; 2 -> 0.8f; 3 -> 0.6f; else -> 0.45f }
    }

    /** Il canale scelto: numero e logo grandi, nome e «Ora hh:mm – hh:mm», sotto la fila dei programmi. */
    private fun expandedRow(): View {
        val num = label("", 34f, bold = true).apply { gravity = Gravity.END }
        val logo = logoBox(62, true)
        val name = label("", 30f, bold = true).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END }
        val now = label("", 18f, color = 0xE6FFFFFF.toInt()).apply { setSingleLine() }
        val cards = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(dp(4), dp(8), dp(40), dp(8)) }
        val scroll = HorizontalScrollView(this).apply { isFocusable = false; isHorizontalScrollBarEnabled = false; clipChildren = true; clipToPadding = false; addView(cards) }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(10), 0, dp(10))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(num, LinearLayout.LayoutParams(dp(54), WRAP))
                addView(logo.apply { (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(12) })
                addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; addView(name); addView(now) }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(16) })
            })
            addView(scroll, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })
            layoutParams = RecyclerView.LayoutParams(MATCH, dp(EXPANDED_H))
        }
        col.tag = arrayOf(num, logo, name, now, cards, scroll)
        return col
    }

    private fun bindExpanded(v: View, ch: IptvChannel, i: Int) {
        @Suppress("UNCHECKED_CAST") val t = v.tag as Array<View>
        v.alpha = 1f
        (t[0] as TextView).text = (numbers[ch.id] ?: i + 1).toString()
        (t[1] as ImageView).apply { if (ch.logo.isNotEmpty()) load(ch.logo) else setImageDrawable(null) }
        (t[2] as TextView).text = ch.name
        val nowMs = System.currentTimeMillis()
        val cur = programs.firstOrNull { it.isNow(nowMs) } ?: nowMap[epgKey(ch)]
        (t[3] as TextView).text = cur?.let { getString(R.string.guide_now_range, hm.format(Date(it.startMs)), hm.format(Date(it.endMs))) } ?: getString(R.string.guide_no_info)
        val cards = t[4] as LinearLayout
        cards.removeAllViews()
        programs.forEachIndexed { k, p -> cards.addView(programCard(p, ch, k == prog, nowMs)) }
        val scroll = t[5] as HorizontalScrollView
        scroll.post { cards.getChildAt(prog)?.let { c -> scroll.smoothScrollTo((c.left - dp(120)).coerceAtLeast(0), 0) } }
    }

    /** Una card della fila: immagine del programma (o il logo del canale), titolo e avanzamento; quella scelta col bordo bianco. */
    private fun programCard(p: EpgEntry, ch: IptvChannel, selected: Boolean, now: Long): View {
        val w = dp(CARD_W); val imgH = dp(CARD_W * 9 / 16)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setColor(0xFF15171D.toInt()); if (selected) setStroke(dp(3), Color.WHITE) }
            clipToOutline = true
            setPadding(if (selected) dp(3) else 0, if (selected) dp(3) else 0, if (selected) dp(3) else 0, dp(8))
        }
        val img = ImageView(this).apply {
            scaleType = if (p.icon.isNotEmpty()) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(0xFF22252D.toInt())
            if (p.icon.isNotEmpty()) load(p.icon) else if (ch.logo.isNotEmpty()) { setPadding(dp(40), dp(24), dp(40), dp(24)); load(ch.logo) }
        }
        card.addView(img, LinearLayout.LayoutParams(MATCH, imgH))
        val when_ = if (p.isNow(now)) getString(R.string.iptv_now) else hm.format(Date(p.startMs))
        card.addView(label("$when_  ·  ${p.title}", 14f, bold = selected).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(10), dp(8), dp(10), 0) })
        val bar = ProgressLine(this).apply { progress = progressOf(p, now); visibility = if (p.startMs <= now) View.VISIBLE else View.INVISIBLE }
        card.addView(bar, LinearLayout.LayoutParams(MATCH, dp(3)).apply { setMargins(dp(10), dp(6), dp(10), 0) })
        card.layoutParams = LinearLayout.LayoutParams(w, WRAP).apply { rightMargin = dp(12) }
        if (selected) { card.scaleX = 1.04f; card.scaleY = 1.04f }
        return card
    }

    /** Barra sottile dell'avanzamento: binario grigio e parte vista rossa (come nel layout di riferimento). */
    class ProgressLine(c: Context) : View(c) {
        private val track = android.graphics.Paint().apply { color = 0x40FFFFFF }
        private val fill = android.graphics.Paint().apply { color = 0xFFE5484D.toInt() }
        var progress = 0f
            set(v) { field = v; invalidate() }
        override fun onDraw(canvas: android.graphics.Canvas) {
            val r = height / 2f
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, track)
            if (progress > 0f) canvas.drawRoundRect(0f, 0f, width * progress.coerceIn(0f, 1f), height.toFloat(), r, r, fill)
        }
    }

    private companion object {
        const val FAVORITES = "\u0000fav"; const val ALL = "\u0000all"
        const val COMPACT_H = 76
        const val EXPANDED_H = 300
        const val CARD_W = 230
    }
}
