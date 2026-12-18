package it.ron1n.tvos.content

import it.ron1n.tvos.ui.railInset
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import it.ron1n.tvos.ui.glassPill
import it.ron1n.tvos.ui.glassRound
import it.ron1n.tvos.ui.prettyRuntime
import it.ron1n.tvos.ui.prettyDate
import coil3.request.crossfade
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.Title
import it.ron1n.tvos.iptv.IptvRepository
import it.ron1n.tvos.iptv.LiveSession
import it.ron1n.tvos.player.PlayerActivity
import it.ron1n.tvos.ui.posterFocus
import it.ron1n.tvos.ui.rounded
import it.ron1n.tvos.ui.SkeletonView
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

/** Sfondo e margini comuni alle pagine di elenco (area sicura di tvOS). */
private fun Activity.browseRoot(): Pair<FrameLayout, LinearLayout> {
    val dm = resources.displayMetrics
    // Nero come Nuvio e Apple TV (ADR 0032): i contenuti danno il colore.
    val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
    val body = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
        setPadding(railInset(), (dm.heightPixels * 72 / 1080f).toInt(), (dm.widthPixels * 130 / 1920f).toInt(), 0)
    }
    root.addView(body, FrameLayout.LayoutParams(MATCH, MATCH))
    return root to body
}

/** Griglia di locandine, con la voce in cima. OK apre il dettaglio. */
private class PosterGrid(private val c: Context, private val onOpen: (Title) -> Unit, private val onEnd: () -> Unit) {
    val items = mutableListOf<Title>()
    val view = RecyclerView(c).apply {
        // Vuoto (in caricamento o senza dati) non deve prendere il focus: sarebbe un focus invisibile; i suoi elementi sì.
        isFocusable = false
        layoutManager = GridLayoutManager(c, COLUMNS)
        clipChildren = false
        clipToPadding = false
        // La prima colonna parte alla x del titolo e del campo di ricerca (prima 16 dp più a destra).
        setPadding(0, c.dp(12), 0, c.dp(60))
        itemAnimator = null
    }

    init {
        view.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = items.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                // Locandina senza cornice (ADR 0032): col focus si ingrandisce con il filo bianco.
                val frame = FrameLayout(c).apply { setBackgroundColor(0x1FFFFFFF); rounded(12f) }
                val image = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                frame.addView(image, FrameLayout.LayoutParams(MATCH, MATCH))
                frame.posterFocus({ it.ron1n.tvos.settings.FocusStyle.APPLE }, 0, 0)
                frame.layoutParams = RecyclerView.LayoutParams(c.dp(CARD_W), c.dp(CARD_H)).apply { setMargins(0, c.dp(8), c.dp(16), c.dp(8)) }
                frame.tag = image
                return object : RecyclerView.ViewHolder(frame) {}
            }
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val t = items[position]
                (holder.itemView.tag as ImageView).load(t.poster)
                holder.itemView.contentDescription = t.name
                holder.itemView.setOnClickListener { onOpen(t) }
                if (position >= items.size - COLUMNS) onEnd()
            }
        }
    }

    fun add(more: List<Title>) {
        val start = items.size
        items += more.filter { n -> items.none { it.id == n.id && it.type == n.type } }
        view.adapter?.notifyItemRangeInserted(start, items.size - start)
    }

    fun clear() { val n = items.size; items.clear(); view.adapter?.notifyItemRangeRemoved(0, n) }

    companion object { const val COLUMNS = 7; const val CARD_W = 128; const val CARD_H = 192 }
}

private fun Activity.openTitle(t: Title) = startActivity(
    Intent(this, DetailActivity::class.java).putExtra(DetailActivity.EXTRA_TYPE, t.type.name).putExtra(DetailActivity.EXTRA_ID, t.id)
        .apply { if (t.imdbId.isNotEmpty()) putExtra(DetailActivity.EXTRA_IMDB, t.imdbId) },
)

/** Gli elementi di un catalogo di un addon come titoli: locandina dall'addon, dettaglio da TMDB tramite l'id IMDb. */
private fun List<it.ron1n.tvos.core.content.AddonItem>.asTitles() = filter { it.poster.isNotEmpty() }.map {
    Title(id = 0, type = it.type, name = it.name, year = it.year, poster = it.poster, backdrop = it.background, imdbId = it.id)
}

/**
 * I cataloghi di un tipo per le pagine Film e Serie, come in ron1n-tv: tutti quelli degli addon attivi di quel tipo (anche se
 * spenti in Home), tranne quelli che chiedono un parametro; nell'ordine delle righe scelto nelle Impostazioni.
 */
private fun typeCatalogs(addons: AddonRepository, rows: CatalogRows, type: MediaType): List<CatalogRef> {
    val all = addons.installed().flatMap { m ->
        m.catalogs.filter { !it.needsExtra && it.id.isNotEmpty() && MediaType.fromStremio(it.type) == type }.map { CatalogRef(m.baseUrl, m.name, it.type, it.id, it.name) }
    }.distinctBy { it.key }
    val order = rows.ordered().map { it.key }
    return all.sortedBy { r -> order.indexOf(r.key).let { if (it < 0) Int.MAX_VALUE else it } }
}

/**
 * Le pagine Film e Serie con lo stesso layout della home: in alto lo sfondo del titolo col focus con
 * logo, dati, voti e trama; sotto le righe dei cataloghi degli addon di quel tipo, come in ron1n-tv (prima erano sezioni
 * fisse di TMDB, diverse da Nuvio). L'ultima card di ogni riga è «Vedi tutto» e apre la griglia completa.
 */
class CatalogActivity : Activity() {
    private val content: ContentRepository by inject()
    private val cinemeta: it.ron1n.tvos.core.content.Cinemeta by inject()
    private val addons: AddonRepository by inject()
    private val rows: CatalogRows by inject()
    private val client: it.ron1n.tvos.core.content.StremioAddonClient by inject()
    private val scope = MainScope()
    private lateinit var type: MediaType
    private val column = it.ron1n.tvos.ui.ColumnFocus()
    private lateinit var page: LinearLayout
    private lateinit var scroll: android.widget.ScrollView
    private lateinit var backdrop: ImageView
    private lateinit var heroLogo: ImageView
    private lateinit var heroName: android.widget.TextView
    private lateinit var heroMeta: it.ron1n.tvos.ui.MetaRow
    private var heroTitle: Title? = null
    private lateinit var heroOverview: android.widget.TextView
    private var heroJob: Job? = null
    private var shownBackdrop = ""

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    private lateinit var sidebar: it.ron1n.tvos.ui.AppSidebar

    override fun dispatchKeyEvent(event: android.view.KeyEvent) = sidebar.handleKey(event) || (!sidebar.open && column.handle(this, event)) || super.dispatchKeyEvent(event)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        type = runCatching { MediaType.valueOf(intent.getStringExtra(EXTRA_TYPE).orEmpty()) }.getOrDefault(MediaType.MOVIE)
        val dm = resources.displayMetrics
        val safeX = (dm.widthPixels * 130 / 1920f).toInt()
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        backdrop = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        root.addView(backdrop, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xF2000000.toInt(), 0xB3000000.toInt(), 0x33000000, 0x00000000)) }, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0x00000000, 0xCC000000.toInt(), 0xF7000000.toInt())) }, FrameLayout.LayoutParams(MATCH, MATCH))
        heroLogo = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true; visibility = View.GONE }
        heroName = label(sizeSp = 40f, bold = true).apply { maxLines = 2 }
        heroMeta = it.ron1n.tvos.ui.MetaRow(this)
        heroOverview = label(sizeSp = 16f).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.15f) }
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            addView(heroLogo, LinearLayout.LayoutParams(dp(400), dp(120)))
            addView(heroName, LinearLayout.LayoutParams(dp(760), WRAP).apply { topMargin = dp(6) })
            addView(heroMeta, LinearLayout.LayoutParams(dp(900), WRAP).apply { topMargin = dp(14) })
            addView(heroOverview, LinearLayout.LayoutParams(dp(720), WRAP).apply { topMargin = dp(10) })
            // Come nella home: Riproduci e Altre info sul titolo mostrato.
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(0, dp(10), dp(10), dp(8))
                addView(glassPill(getString(R.string.detail_play), R.drawable.ic_play, 46) { heroTitle?.let(::openTitle) })
                addView(glassRound(R.drawable.ic_info, getString(R.string.more_info), 46) { heroTitle?.let(::openTitle) }, LinearLayout.LayoutParams(dp(46), dp(46)).apply { leftMargin = dp(16) })
            })
        }
        // Stessa posizione della home: a sinistra dopo la barra, appoggiato sopra le righe.
        val inset = dp(84) + dp(28)
        // Nome, dati e pulsanti allineati tra loro e con le righe (prima il testo stava 10 dp più a sinistra dei pulsanti).
        root.addView(hero, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply { setMargins(inset, 0, 0, (dm.heightPixels * 0.5f).toInt() + dp(6)) })
        page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(dp(84) + dp(20), 0, 0, dp(80)) }
        scroll = android.widget.ScrollView(this).apply { clipChildren = false; clipToPadding = false; isVerticalScrollBarEnabled = false; isSmoothScrollingEnabled = true; addView(page) }
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, (dm.heightPixels * 0.50f).toInt(), Gravity.BOTTOM))
        sidebar = it.ron1n.tvos.ui.AppSidebar(this, root, if (type == MediaType.MOVIE) 2 else 3)
        setContentView(root)
        scope.launch {
            runCatching { addons.refresh() }
            val sections = typeCatalogs(addons, rows, type)
            if (sections.isEmpty()) { page.addView(label(getString(R.string.catalogs_none_type), 18f, color = it.ron1n.tvos.ui.Palette.TEXT_DIM)); return@launch }
            val holders = sections.map { sec -> sectionView(sec).also { page.addView(it.root, LinearLayout.LayoutParams(MATCH, WRAP)) } }
            val manifests = addons.installed().associateBy { it.baseUrl }
            var focused = false
            // Il focus va sulla prima riga in alto che ha qualcosa, appena quelle sopra sono pronte (prima andava su quella che finiva prima).
            val loaded = arrayOfNulls<List<Title>>(holders.size)
            fun focusTop() {
                if (focused) return
                for (i in holders.indices) {
                    val l = loaded[i] ?: return
                    if (l.isNotEmpty()) { focused = true; page.post { holders[i].firstTile()?.requestFocus() }; return }
                }
            }
            val gate = kotlinx.coroutines.sync.Semaphore(3)
            holders.forEachIndexed { idx, h ->
                launch {
                    gate.acquire()
                    try {
                        val ref = sections[idx]
                        val list = manifests[ref.addonBase]?.let { m -> runCatching { client.catalog(m, ref.type, ref.id).asTitles() }.getOrDefault(emptyList()) }.orEmpty()
                        h.fill(list.take(SECTION_ITEMS), ref)
                        loaded[idx] = list
                        focusTop()
                    } finally { gate.release() }
                }
            }
        }
    }

    private class SectionHolder(val root: LinearLayout, val fill: (List<Title>, CatalogRef) -> Unit, val firstTile: () -> View?)

    private fun sectionView(sec: CatalogRef): SectionHolder {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        root.addView(label(sec.title, 18f, bold = true), LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(8) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(dp(0), dp(8), dp(0), dp(10)) }
        val hs = android.widget.HorizontalScrollView(this).apply { isFocusable = false; isHorizontalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; addView(row) }
        root.addView(hs)
        repeat(9) { row.addView(SkeletonView(this, 12f), LinearLayout.LayoutParams(dp(CARD_W), dp(CARD_H)).apply { setMargins(dp(8), 0, dp(8), 0) }) }
        var first: View? = null
        val fill = { list: List<Title>, s: CatalogRef ->
            row.removeAllViews()
            if (list.isEmpty()) root.visibility = View.GONE
            else {
                val tiles = list.map { posterTile(it) } + seeAllTile(s)
                tiles.forEach { row.addView(it) }
                first = tiles.firstOrNull()
            }
        }
        return SectionHolder(root, fill) { first }
    }

    private fun posterTile(t: Title): View {
        val frame = FrameLayout(this).apply { setBackgroundColor(0x1FFFFFFF); rounded(12f) }
        frame.addView(ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; load(t.poster) }, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.posterFocus({ it.ron1n.tvos.settings.FocusStyle.APPLE }, 0, 0)
        frame.layoutParams = LinearLayout.LayoutParams(dp(CARD_W), dp(CARD_H)).apply { setMargins(dp(8), 0, dp(8), 0) }
        frame.contentDescription = t.name
        val prev = frame.onFocusChangeListener
        frame.setOnFocusChangeListener { v, has ->
            prev?.onFocusChange(v, has)
            if (has) { showHero(t); scroll.smoothScrollTo(0, (v.parent.parent.parent as View).top) }
        }
        frame.setOnClickListener { openTitle(t) }
        return frame
    }

    /** Lo sfondo in alto segue la card col focus; logo, generi e voti arrivano dal dettaglio se il focus resta lì. */
    private fun showHero(t: Title) {
        heroTitle = t
        heroName.text = t.name
        heroName.visibility = View.VISIBLE
        heroLogo.visibility = View.GONE
        heroOverview.text = t.overview
        heroMeta.set(listOf(getString(if (t.type == MediaType.MOVIE) R.string.kind_movie else R.string.kind_series), t.year), tmdb = t.rating)
        if (t.backdrop.isNotEmpty() && t.backdrop != shownBackdrop) {
            shownBackdrop = t.backdrop
            backdrop.load(t.backdrop) { crossfade(300); listener(onSuccess = { _, _ -> backdrop.animate().alpha(1f).setDuration(250).start() }) }
        }
        heroJob?.cancel()
        heroJob = scope.launch {
            kotlinx.coroutines.delay(300)
            // I titoli degli addon hanno solo l'id IMDb: si trova quello TMDB per logo, generi e voti.
            val tmdbId = if (t.id > 0) t.id else runCatching { content.tmdb.findByImdb(t.imdbId, t.type)?.id }.getOrNull() ?: return@launch
            val d = runCatching { content.detail(t.type, tmdbId) }.getOrNull() ?: return@launch
            if (d.logo.isNotEmpty()) { heroLogo.visibility = View.VISIBLE; heroName.visibility = View.GONE; heroLogo.load(d.logo) { crossfade(true) } }
            // I titoli degli addon non hanno la trama: arriva dal dettaglio.
            if (heroOverview.text.isNullOrEmpty()) heroOverview.text = d.title.overview
            fun parts() = listOf(getString(if (t.type == MediaType.MOVIE) R.string.kind_movie else R.string.kind_series), d.genres.take(2).joinToString(", "), prettyRuntime(d.runtimeMin), prettyDate(d.releaseDate).ifEmpty { t.year })
            heroMeta.set(parts(), cinemeta.cached(d.imdbId).orEmpty(), d.title.rating, d.certification)
            if (d.imdbId.isNotEmpty() && cinemeta.cached(d.imdbId) == null) { val r = cinemeta.imdbRating(t.type, d.imdbId); if (r.isNotEmpty()) heroMeta.set(parts(), r, d.title.rating, d.certification) }
        }
    }

    private fun seeAllTile(s: CatalogRef): View {
        val frame = it.ron1n.tvos.ui.GlassButton(this, 16f)
        val txt = label(getString(R.string.see_all), 16f, bold = true).apply { gravity = Gravity.CENTER; setShadowLayer(0f, 0f, 0f, 0) }
        val icon = ImageView(this).apply { setImageResource(R.drawable.ic_chevron_right) }
        frame.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            addView(icon, LinearLayout.LayoutParams(dp(30), dp(30)))
            addView(txt, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.focusScale(1.06f)
        val prev = frame.onFocusChangeListener
        frame.setOnFocusChangeListener { v, has -> prev?.onFocusChange(v, has); txt.setTextColor(it.ron1n.tvos.ui.Tv.ink(has)); icon.imageTintList = android.content.res.ColorStateList.valueOf(it.ron1n.tvos.ui.Tv.ink(has)); v.invalidate() }
        frame.layoutParams = LinearLayout.LayoutParams(dp(CARD_W), dp(CARD_H)).apply { setMargins(dp(8), 0, dp(8), 0) }
        frame.contentDescription = getString(R.string.see_all)
        frame.setOnClickListener {
            startActivity(Intent(this, CatalogGridActivity::class.java).putExtra(EXTRA_TYPE, type.name)
                .putExtra(CatalogGridActivity.EXTRA_ADDON, s.addonBase).putExtra(CatalogGridActivity.EXTRA_CATALOG, s.id)
                .putExtra(CatalogGridActivity.EXTRA_CATALOG_TYPE, s.type).putExtra(CatalogGridActivity.EXTRA_NAME, s.title))
        }
        return frame
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        const val EXTRA_TYPE = "type"
        private const val CARD_W = 118
        private const val CARD_H = 177
        private const val SECTION_ITEMS = 14
    }
}

/** La griglia completa di una sezione, a pagine che si caricano scorrendo. OK apre il dettaglio. */
class CatalogGridActivity : Activity() {
    private lateinit var sidebar: it.ron1n.tvos.ui.AppSidebar

    override fun dispatchKeyEvent(event: android.view.KeyEvent) = sidebar.handleKey(event) || super.dispatchKeyEvent(event)

    private val addons: AddonRepository by inject()
    private val client: it.ron1n.tvos.core.content.StremioAddonClient by inject()
    private val scope = MainScope()
    private var skip = 0
    private var loading = false
    private var ended = false
    private lateinit var grid: PosterGrid
    private lateinit var type: MediaType

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        type = runCatching { MediaType.valueOf(intent.getStringExtra(CatalogActivity.EXTRA_TYPE).orEmpty()) }.getOrDefault(MediaType.MOVIE)
        val (root, body) = browseRoot()
        body.addView(label(intent.getStringExtra(EXTRA_NAME).orEmpty(), 30f, bold = true))
        grid = PosterGrid(this, ::openTitle, ::more)
        body.addView(grid.view, LinearLayout.LayoutParams(MATCH, 0, 1f))
        sidebar = it.ron1n.tvos.ui.AppSidebar(this, root, if (type == MediaType.MOVIE) 2 else 3)
        setContentView(root)
        more()
    }

    /** La pagina dopo del catalogo (`skip=N`, come Stremio); finisce quando l'addon non manda più niente di nuovo. */
    private fun more() {
        if (loading || ended) return
        val m = addons.installedAll().firstOrNull { it.baseUrl == intent.getStringExtra(EXTRA_ADDON) } ?: return
        loading = true
        scope.launch {
            runCatching { client.catalog(m, intent.getStringExtra(EXTRA_CATALOG_TYPE).orEmpty(), intent.getStringExtra(EXTRA_CATALOG).orEmpty(), if (skip > 0) "skip=$skip" else "") }.onSuccess { raw ->
                val before = grid.items.size
                skip += raw.size
                val first = grid.items.isEmpty()
                grid.add(raw.asTitles())
                if (raw.isEmpty() || grid.items.size == before) ended = true
                if (first) grid.view.post { grid.view.getChildAt(0)?.requestFocus() }
            }.onFailure { ended = true }
            loading = false
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object { const val EXTRA_ADDON = "addon"; const val EXTRA_CATALOG = "catalog"; const val EXTRA_CATALOG_TYPE = "catalogType"; const val EXTRA_NAME = "name" }
}

/** Ricerca di film e serie su TMDB (la ricerca negli addon e nei canali arriva dopo). */
class SearchActivity : Activity() {
    private lateinit var sidebar: it.ron1n.tvos.ui.AppSidebar

    override fun dispatchKeyEvent(event: android.view.KeyEvent) = sidebar.handleKey(event) || super.dispatchKeyEvent(event)

    private val content: ContentRepository by inject()
    private val iptv: IptvRepository by inject()
    private lateinit var channelsBox: LinearLayout
    private lateinit var channelsLabel: android.widget.TextView
    private lateinit var channelsScroll: android.widget.HorizontalScrollView
    private val scope = MainScope()
    private var job: Job? = null
    private lateinit var grid: PosterGrid
    private lateinit var status: android.widget.TextView
    private lateinit var searchSkeleton: View

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (root, body) = browseRoot()
        val input = EditText(this).apply {
            hint = getString(R.string.search_hint)
            setSingleLine()
            textSize = 22f
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.TEXT_DIM)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = GradientDrawable().apply { cornerRadius = dp(28f).toFloat(); setColor(0x26FFFFFF) }
            typeface = it.ron1n.tvos.ui.Fonts.regular
            setPadding(dp(20), dp(12), dp(20), dp(12))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) = search(s?.toString().orEmpty())
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            })
        }
        body.addView(input, LinearLayout.LayoutParams(MATCH, WRAP))
        status = label("", 15f, color = Palette.TEXT_DIM)
        body.addView(status, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })
        // Canali IPTV che corrispondono (ADR 0018): una fila sopra le locandine, solo se ce ne sono.
        channelsLabel = label(getString(R.string.search_channels), 16f, bold = true, color = Palette.TEXT_DIM).apply { visibility = View.GONE }
        body.addView(channelsLabel, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
        channelsBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        channelsScroll = android.widget.HorizontalScrollView(this).apply { isFocusable = false; isHorizontalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; visibility = View.GONE; addView(channelsBox) }
        body.addView(channelsScroll, LinearLayout.LayoutParams(MATCH, WRAP))
        searchSkeleton = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; visibility = View.GONE; setPadding(0, dp(20), 0, 0); repeat(7) { addView(SkeletonView(context, 12f), LinearLayout.LayoutParams(dp(128), dp(192)).apply { rightMargin = dp(16) }) } }
        body.addView(searchSkeleton)
        grid = PosterGrid(this, ::openTitle) {}
        body.addView(grid.view, LinearLayout.LayoutParams(MATCH, 0, 1f))
        sidebar = it.ron1n.tvos.ui.AppSidebar(this, root, 1)
        setContentView(root)
        input.requestFocus()
    }

    private fun showChannels(q: String) {
        val found = if (q.trim().length < 2) emptyList() else iptv.all().filter { it.name.contains(q.trim(), ignoreCase = true) }.take(24)
        channelsBox.removeAllViews()
        val vis = if (found.isEmpty()) View.GONE else View.VISIBLE
        channelsLabel.visibility = vis; channelsScroll.visibility = vis
        found.forEachIndexed { i, ch ->
            val card = FrameLayout(this).apply { background = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setColor(0x24FFFFFF) }; rounded(12f) }
            card.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                addView(ImageView(this@SearchActivity).apply { scaleType = ImageView.ScaleType.FIT_CENTER; if (ch.logo.isNotEmpty()) load(ch.logo) }, LinearLayout.LayoutParams(dp(48), dp(34)))
                addView(label(ch.name, 14f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(10) })
            })
            card.contentDescription = ch.name
            card.posterFocus({ it.ron1n.tvos.settings.FocusStyle.APPLE }, 0, 0)
            card.setOnClickListener {
                LiveSession.channels = found
                LiveSession.index = i
                startActivity(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_LIVE, true))
            }
            channelsBox.addView(card, LinearLayout.LayoutParams(dp(210), dp(56)).apply { rightMargin = dp(12) })
        }
    }

    private fun search(q: String) {
        job?.cancel()
        showChannels(q)
        if (q.trim().length < 2) { grid.clear(); status.text = ""; return }
        job = scope.launch {
            delay(450)
            status.text = ""
            searchSkeleton.visibility = View.VISIBLE
            // Film e serie alternati, ciascuno nell'ordine di pertinenza di TMDB (ordinare per voto mette in cima titoli sconosciuti).
            runCatching {
                val movies = content.tmdb.search(q.trim(), MediaType.MOVIE)
                val series = content.tmdb.search(q.trim(), MediaType.SERIES)
                (0 until maxOf(movies.size, series.size)).flatMap { i -> listOfNotNull(movies.getOrNull(i), series.getOrNull(i)) }
            }
                .onSuccess { r -> searchSkeleton.visibility = View.GONE; grid.clear(); grid.add(r); status.text = if (r.isEmpty()) getString(R.string.search_none) else "" }
                .onFailure { searchSkeleton.visibility = View.GONE; status.text = getString(R.string.detail_error) }
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
