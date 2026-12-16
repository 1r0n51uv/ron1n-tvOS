package it.ron1n.tvos.content

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import coil3.load
import coil3.request.crossfade
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.core.content.CastMember
import it.ron1n.tvos.core.content.Episode
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.TitleDetail
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.ui.GlassFrame
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.label
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * Pagina dettaglio (ADR 0016): sfondo, locandina, trama, cast e, per le serie, stagioni ed episodi.
 * Le fonti arrivano nel passo 5 della Fase 2 e la riproduzione nella Fase 3.
 */
class DetailActivity : Activity() {

    private val content: ContentRepository by inject()
    private val log: RotatingLog by inject()
    private val favorites: FavoritesRepository by inject()
    private val scope = MainScope()
    private lateinit var body: LinearLayout
    private lateinit var backdrop: ImageView
    private lateinit var status: TextView
    private var episodesBox: LinearLayout? = null
    private var type = MediaType.MOVIE
    private var id = 0
    private var detail: TitleDetail? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        type = runCatching { MediaType.valueOf(intent.getStringExtra(EXTRA_TYPE).orEmpty()) }.getOrDefault(MediaType.MOVIE)
        id = intent.getIntExtra(EXTRA_ID, 0)
        val imdb = intent.getStringExtra(EXTRA_IMDB).orEmpty()
        val dm = resources.displayMetrics
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF0A0C14.toInt()) }
        backdrop = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        root.addView(backdrop, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xF2080A12.toInt(), 0xCC080A12.toInt(), 0x66080A12))
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xE6080A12.toInt()))
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            // Area sicura di tvOS: 90 px ai lati, 60 sopra.
            setPadding((dm.widthPixels * 90 / 1920f).toInt(), (dm.heightPixels * 60 / 1080f).toInt(),
                (dm.widthPixels * 90 / 1920f).toInt(), dp(60))
        }
        status = label(getString(R.string.detail_loading), 18f, color = Palette.TEXT_DIM)
        body.addView(status)
        root.addView(ScrollView(this).apply {
            clipChildren = false
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            isSmoothScrollingEnabled = true
            addView(body)
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
        scope.launch {
            runCatching {
                // Dai consigli di un addon arriva solo l'id IMDb: si abbina prima a TMDB.
                if (id == 0 && imdb.isNotEmpty()) id = content.tmdb.findByImdb(imdb, type)?.id ?: error("titolo non trovato su TMDB")
                content.detail(type, id)
            }
                .onSuccess(::show)
                .onFailure { log.w(TAG, "dettaglio $type $id: ${it.message}"); status.text = getString(R.string.detail_error) }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** Apre le fonti: [videoId] è `tt123` per un film e `tt123:1:2` per un episodio. */
    private fun openSources(label: String, videoId: String?, season: Int? = null, episode: Int? = null) {
        val d = detail ?: return
        startActivity(Intent(this, SourcesActivity::class.java)
            .putExtra(SourcesActivity.EXTRA_TYPE, type.name).putExtra(SourcesActivity.EXTRA_TITLE, label)
            .putExtra(SourcesActivity.EXTRA_VIDEO_ID, videoId ?: d.imdbId).putExtra(SourcesActivity.EXTRA_TMDB_ID, d.title.id)
            .putExtra(SourcesActivity.EXTRA_SHOW, d.title.name).putExtra(SourcesActivity.EXTRA_YEAR, d.title.year).putExtra(SourcesActivity.EXTRA_BACKDROP, d.title.backdrop).putExtra(SourcesActivity.EXTRA_SEASON, season ?: -1).putExtra(SourcesActivity.EXTRA_EPISODE, episode ?: -1))
    }

    private fun show(d: TitleDetail) {
        detail = d
        body.removeAllViews()
        backdrop.load(d.title.backdrop) { crossfade(true) }

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
        val poster = GlassFrame(this, 14f).apply {
            clipToOutline = true
            addView(ImageView(this@DetailActivity).apply { scaleType = ImageView.ScaleType.CENTER_CROP; load(d.title.poster) { crossfade(true) } },
                FrameLayout.LayoutParams(MATCH, MATCH))
        }
        top.addView(poster, LinearLayout.LayoutParams(dp(150), dp(225)).apply { rightMargin = dp(28) })

        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        info.addView(label(d.title.name, 36f, bold = true).apply { maxLines = 2 })
        val meta = listOfNotNull(
            d.title.year.ifEmpty { null },
            d.runtimeMin.takeIf { it > 0 }?.let { getString(R.string.detail_minutes, it) },
            d.genres.take(3).joinToString(", ").ifEmpty { null },
            d.title.rating.takeIf { it > 0 }?.let { "★ %.1f".format(it) },
        ).joinToString("  ·  ")
        info.addView(label(meta, 16f, color = Palette.TEXT_DIM), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })
        if (d.tagline.isNotEmpty()) info.addView(label(d.tagline, 15f, color = Palette.TEXT_DIM).apply { maxLines = 2 },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })
        info.addView(label(d.title.overview.ifEmpty { getString(R.string.detail_no_overview) }, 16f).apply { maxLines = 5; ellipsize = android.text.TextUtils.TruncateAt.END },
            LinearLayout.LayoutParams(dp(560), WRAP).apply { topMargin = dp(12) })
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(dp(6), dp(6), dp(6), dp(6)) }
        buttons.addView(pill(getString(R.string.detail_play)) { openSources(d.title.name, if (type == MediaType.SERIES) "${d.imdbId}:1:1" else null, if (type == MediaType.SERIES) 1 else null, if (type == MediaType.SERIES) 1 else null) },
            LinearLayout.LayoutParams(WRAP, dp(44)))
        lateinit var fav: TextView
        fav = pill(getString(if (favorites.isFavorite(d.title)) R.string.detail_unfav else R.string.detail_fav)) {
            val on = favorites.toggle(d.title)
            fav.text = getString(if (on) R.string.detail_unfav else R.string.detail_fav)
            Toast.makeText(this, if (on) R.string.detail_fav_added else R.string.detail_fav_removed, Toast.LENGTH_SHORT).show()
        } as TextView
        buttons.addView(fav, LinearLayout.LayoutParams(WRAP, dp(44)).apply { leftMargin = dp(14) })
        info.addView(buttons, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(14); leftMargin = -dp(6) })
        top.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f))
        body.addView(top)

        if (d.cast.isNotEmpty()) {
            section(R.string.detail_cast)
            body.addView(strip(d.cast.map { castCard(it) }))
        }
        if (type == MediaType.SERIES && d.seasons.isNotEmpty()) {
            section(R.string.detail_seasons)
            body.addView(strip(d.seasons.map { s ->
                pill(getString(R.string.detail_season, s.number)) { loadEpisodes(s.number) }
            }, gap = 12, height = 48))
            section(R.string.detail_episodes)
            episodesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
            body.addView(episodesBox)
            loadEpisodes(d.seasons.first().number)
        }
        buttons.getChildAt(0).requestFocus()
    }

    private fun loadEpisodes(season: Int) {
        val box = episodesBox ?: return
        box.removeAllViews()
        box.addView(label(getString(R.string.detail_loading), 15f, color = Palette.TEXT_DIM))
        scope.launch {
            runCatching { content.episodes(id, season) }
                .onSuccess { eps -> box.removeAllViews(); box.addView(strip(eps.map(::episodeCard), gap = 16, height = 200)) }
                .onFailure { log.w(TAG, "episodi $id S$season: ${it.message}"); box.removeAllViews(); box.addView(label(getString(R.string.detail_error), 15f, color = Palette.TEXT_DIM)) }
        }
    }

    private fun section(title: Int) {
        body.addView(label(getString(title), 18f, bold = true, color = Palette.TEXT_DIM),
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(26); bottomMargin = dp(6) })
    }

    /** Fila orizzontale scorrevole; il margine serve alla scala del focus, che altrimenti verrebbe tagliata. */
    private fun strip(cards: List<View>, gap: Int = 14, height: Int = WRAP): View = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        clipChildren = false
        clipToPadding = false
        setPadding(dp(8), dp(10), dp(8), dp(14))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            cards.forEach { addView(it, (it.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(WRAP, if (height > 0) dp(height) else WRAP)).apply { rightMargin = dp(gap) }) }
        })
    }

    private fun castCard(m: CastMember): View {
        val card = GlassFrame(this, 14f)
        card.contentDescription = m.name
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, o: android.graphics.Outline) = o.setOval(0, 0, v.width, v.height)
                }
                setBackgroundColor(0x33FFFFFF)
                if (m.photo.isNotEmpty()) load(m.photo)
            }, LinearLayout.LayoutParams(dp(64), dp(64)))
            addView(label(m.name, 13f, bold = true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(100), WRAP).apply { topMargin = dp(8) })
            if (m.role.isNotEmpty()) addView(label(m.role.substringBefore(" / "), 12f, color = Palette.TEXT_DIM).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(100), WRAP))
        })
        card.focusScale()
        card.layoutParams = LinearLayout.LayoutParams(dp(116), dp(150))
        return card
    }

    private fun episodeCard(e: Episode): View {
        val card = GlassFrame(this, 14f)
        card.contentDescription = "${e.number}. ${e.name}"
        card.clipToOutline = true
        card.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, v.dp(14f).toFloat())
        }
        card.addView(ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; if (e.still.isNotEmpty()) load(e.still) },
            FrameLayout.LayoutParams(MATCH, MATCH))
        card.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xE6000000.toInt()))
        }, FrameLayout.LayoutParams(MATCH, dp(90), Gravity.BOTTOM))
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("${e.number}. ${e.name}", 14f, bold = true).apply { maxLines = 2 })
            if (e.runtimeMin > 0) addView(label(getString(R.string.detail_minutes, e.runtimeMin), 12f, color = Palette.TEXT_DIM))
        }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(10)) })
        card.focusScale()
        card.setOnClickListener { openSources("${detail?.title?.name.orEmpty()} · S${e.season}E${e.number}", "${detail?.imdbId}:${e.season}:${e.number}", e.season, e.number) }
        card.layoutParams = LinearLayout.LayoutParams(dp(260), dp(146))
        return card
    }

    /** Pulsante come in tvOS: grigio traslucido; col focus riquadro chiaro con testo scuro. */
    private fun pill(text: String, onClick: () -> Unit): View {
        val v = label(text, 17f, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(26), 0, dp(26), 0)
            setSingleLine()
        }
        fun bg(focused: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(14f).toFloat()
            setColor(if (focused) 0xFFECECEC.toInt() else 0xA6707070.toInt())
        }
        v.background = bg(false)
        v.focusScale(1.1f)
        val prev = v.onFocusChangeListener
        v.setOnFocusChangeListener { x, has ->
            prev?.onFocusChange(x, has)
            x.background = bg(has)
            (x as TextView).setTextColor(if (has) 0xFF101218.toInt() else Palette.TEXT)
        }
        v.setOnClickListener { onClick() }
        v.layoutParams = LinearLayout.LayoutParams(WRAP, dp(44))
        return v
    }

    companion object {
        const val EXTRA_TYPE = "type"
        const val EXTRA_ID = "id"
        const val EXTRA_IMDB = "imdb"
        private const val TAG = "Dettaglio"
    }
}
