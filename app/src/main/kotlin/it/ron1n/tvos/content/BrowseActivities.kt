package it.ron1n.tvos.content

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
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.Title
import it.ron1n.tvos.iptv.IptvRepository
import it.ron1n.tvos.iptv.LiveSession
import it.ron1n.tvos.player.PlayerActivity
import it.ron1n.tvos.ui.posterFocus
import it.ron1n.tvos.ui.rounded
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
        setPadding((dm.widthPixels * 90 / 1920f).toInt(), (dm.heightPixels * 60 / 1080f).toInt(), (dm.widthPixels * 90 / 1920f).toInt(), 0)
    }
    root.addView(body, FrameLayout.LayoutParams(MATCH, MATCH))
    return root to body
}

/** Griglia di locandine, con la voce in cima. OK apre il dettaglio. */
private class PosterGrid(private val c: Context, private val onOpen: (Title) -> Unit, private val onEnd: () -> Unit) {
    val items = mutableListOf<Title>()
    val view = RecyclerView(c).apply {
        layoutManager = GridLayoutManager(c, COLUMNS)
        clipChildren = false
        clipToPadding = false
        setPadding(c.dp(8), c.dp(12), c.dp(8), c.dp(60))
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
                frame.layoutParams = RecyclerView.LayoutParams(c.dp(CARD_W), c.dp(CARD_H)).apply { setMargins(c.dp(8), c.dp(8), c.dp(8), c.dp(8)) }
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
    Intent(this, DetailActivity::class.java).putExtra(DetailActivity.EXTRA_TYPE, t.type.name).putExtra(DetailActivity.EXTRA_ID, t.id),
)

/** Tutti i film o tutte le serie popolari, a pagine che si caricano scorrendo. */
class CatalogActivity : Activity() {
    private val content: ContentRepository by inject()
    private val scope = MainScope()
    private var page = 0
    private var loading = false
    private lateinit var grid: PosterGrid
    private lateinit var type: MediaType

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        type = runCatching { MediaType.valueOf(intent.getStringExtra(EXTRA_TYPE).orEmpty()) }.getOrDefault(MediaType.MOVIE)
        val (root, body) = browseRoot()
        body.addView(label(getString(if (type == MediaType.MOVIE) R.string.nav_movies else R.string.nav_series), 30f, bold = true))
        grid = PosterGrid(this, ::openTitle, ::more)
        body.addView(grid.view, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(root)
        more()
    }

    private fun more() {
        if (loading || page >= 25) return
        loading = true
        scope.launch {
            runCatching { content.tmdb.popular(type, page + 1) }.onSuccess {
                page++
                val first = grid.items.isEmpty()
                grid.add(it)
                if (first) grid.view.post { grid.view.getChildAt(0)?.requestFocus() }
            }
            loading = false
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object { const val EXTRA_TYPE = "type" }
}

/** Ricerca di film e serie su TMDB (la ricerca negli addon e nei canali arriva dopo). */
class SearchActivity : Activity() {
    private val content: ContentRepository by inject()
    private val iptv: IptvRepository by inject()
    private lateinit var channelsBox: LinearLayout
    private lateinit var channelsLabel: android.widget.TextView
    private lateinit var channelsScroll: android.widget.HorizontalScrollView
    private val scope = MainScope()
    private var job: Job? = null
    private lateinit var grid: PosterGrid
    private lateinit var status: android.widget.TextView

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
        channelsScroll = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; visibility = View.GONE; addView(channelsBox) }
        body.addView(channelsScroll, LinearLayout.LayoutParams(MATCH, WRAP))
        grid = PosterGrid(this, ::openTitle) {}
        body.addView(grid.view, LinearLayout.LayoutParams(MATCH, 0, 1f))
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
            status.text = getString(R.string.detail_loading)
            // Film e serie alternati, ciascuno nell'ordine di pertinenza di TMDB (ordinare per voto mette in cima titoli sconosciuti).
            runCatching {
                val movies = content.tmdb.search(q.trim(), MediaType.MOVIE)
                val series = content.tmdb.search(q.trim(), MediaType.SERIES)
                (0 until maxOf(movies.size, series.size)).flatMap { i -> listOfNotNull(movies.getOrNull(i), series.getOrNull(i)) }
            }
                .onSuccess { r -> grid.clear(); grid.add(r); status.text = if (r.isEmpty()) getString(R.string.search_none) else "" }
                .onFailure { status.text = getString(R.string.detail_error) }
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
