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
import it.ron1n.tvos.ui.GlassButton
import it.ron1n.tvos.ui.glassPill
import it.ron1n.tvos.ui.glassRound
import it.ron1n.tvos.ui.loadBackdrop
import it.ron1n.tvos.ui.MetaRow
import it.ron1n.tvos.ui.countryNames
import it.ron1n.tvos.ui.prettyDate
import it.ron1n.tvos.ui.prettyRuntime
import it.ron1n.tvos.ui.rounded
import it.ron1n.tvos.ui.setRoundIcon
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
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
    private val positions: it.ron1n.tvos.player.PlaybackPositions by inject()
    private val cinemeta: it.ron1n.tvos.core.content.Cinemeta by inject()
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
        // Come Nuvio (ADR 0032): sfondo a tutto schermo, scurito a sinistra e in basso; testo e comandi a sinistra.
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        backdrop = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        root.addView(backdrop, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xF5000000.toInt(), 0xCC000000.toInt(), 0x40000000, 0x00000000))
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0x00000000, 0xB3000000.toInt(), 0xF2000000.toInt()))
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            // Il titolo parte a un terzo dello schermo, come in Nuvio; sotto c'è spazio per scorrere.
            setPadding((dm.widthPixels * 90 / 1920f).toInt(), (dm.heightPixels * 0.30f).toInt(),
                (dm.widthPixels * 90 / 1920f).toInt(), dp(80))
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
            .putExtra(SourcesActivity.EXTRA_SHOW, d.title.name).putExtra(SourcesActivity.EXTRA_YEAR, d.title.year).putExtra(SourcesActivity.EXTRA_BACKDROP, d.title.backdrop)
            .putExtra(SourcesActivity.EXTRA_LOGO, d.logo).putExtra(SourcesActivity.EXTRA_SEASON, season ?: -1).putExtra(SourcesActivity.EXTRA_EPISODE, episode ?: -1))
    }

    private fun show(d: TitleDetail) {
        detail = d
        body.removeAllViews()
        // Lo sfondo del titolo fa anche da base al vetro dei pulsanti.
        backdrop.loadBackdrop(d.title.backdrop.ifEmpty { d.title.poster }, scope)

        // Logo del titolo (o il nome in grande se TMDB non ce l'ha).
        if (d.logo.isNotEmpty()) {
            body.addView(ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true; contentDescription = d.title.name; load(d.logo) },
                LinearLayout.LayoutParams(dp(440), dp(130)))
        } else {
            body.addView(label(d.title.name, 44f, bold = true).apply { maxLines = 2 }, LinearLayout.LayoutParams(dp(700), WRAP))
        }

        // Riproduci a pillola e pulsanti rotondi in vetro.
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        val play = glassPill(getString(R.string.detail_play), R.drawable.ic_play, 52) {
            openSources(d.title.name, if (type == MediaType.SERIES) "${d.imdbId}:1:1" else null, if (type == MediaType.SERIES) 1 else null, if (type == MediaType.SERIES) 1 else null)
        }
        buttons.addView(play)
        lateinit var fav: GlassButton
        fav = glassRound(if (favorites.isFavorite(d.title)) R.drawable.ic_check else R.drawable.ic_add,
            getString(if (favorites.isFavorite(d.title)) R.string.detail_unfav else R.string.detail_fav), 52) {
            val on = favorites.toggle(d.title)
            fav.setRoundIcon(if (on) R.drawable.ic_check else R.drawable.ic_add)
            fav.contentDescription = getString(if (on) R.string.detail_unfav else R.string.detail_fav)
            Toast.makeText(this, if (on) R.string.detail_fav_added else R.string.detail_fav_removed, Toast.LENGTH_SHORT).show()
        }
        buttons.addView(fav, LinearLayout.LayoutParams(dp(52), dp(52)).apply { leftMargin = dp(16) })
        // Visto / da vedere (solo film: per le serie lo dicono gli episodi), come l'occhio di Nuvio.
        if (type == MediaType.MOVIE && d.imdbId.isNotEmpty()) {
            fun watched() = positions.get(d.imdbId)?.let { it.durationMs > 0 && it.fraction >= 0.9f } == true
            lateinit var eye: GlassButton
            eye = glassRound(if (watched()) R.drawable.ic_check else R.drawable.ic_eye, getString(if (watched()) R.string.detail_unwatched else R.string.detail_watched), 52) {
                if (watched()) positions.forget(d.imdbId)
                else positions.save(it.ron1n.tvos.player.WatchEntry(key = d.imdbId, title = d.title.name, type = type.name, tmdbId = d.title.id,
                    positionMs = 1, durationMs = 1, backdrop = d.title.backdrop))
                eye.setRoundIcon(if (watched()) R.drawable.ic_check else R.drawable.ic_eye)
                eye.contentDescription = getString(if (watched()) R.string.detail_unwatched else R.string.detail_watched)
                if (watched()) Toast.makeText(this, R.string.detail_watched_done, Toast.LENGTH_SHORT).show()
            }
            buttons.addView(eye, LinearLayout.LayoutParams(dp(52), dp(52)).apply { leftMargin = dp(16) })
        }
        // Trailer su YouTube.
        if (d.trailer.isNotEmpty()) buttons.addView(glassRound(R.drawable.ic_trailer, getString(R.string.detail_trailer), 52) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/watch?v=${d.trailer}"))) }
                .onFailure { Toast.makeText(this, R.string.app_open_failed, Toast.LENGTH_SHORT).show() }
        }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { leftMargin = dp(16) })
        body.addView(buttons, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(18); leftMargin = -dp(8) })

        // Come Nuvio: regia, trama, poi generi e anno, poi durata, paese, divieto e voti.
        if (d.directors.isNotEmpty()) body.addView(label(getString(if (type == MediaType.MOVIE) R.string.detail_directed else R.string.detail_created, d.directors.joinToString(", ")), 16f),
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(14) })
        body.addView(label(d.title.overview.ifEmpty { getString(R.string.detail_no_overview) }, 16f).apply {
            maxLines = 4; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.15f)
        }, LinearLayout.LayoutParams(dp(620), WRAP).apply { topMargin = dp(10) })
        body.addView(MetaRow(this).apply { set(listOf(d.genres.take(3).joinToString(", "), prettyDate(d.releaseDate).ifEmpty { d.title.year })) },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(14) })
        val second = MetaRow(this)
        fun fillSecond(imdb: String) = second.set(listOf(prettyRuntime(d.runtimeMin), countryNames(d.countries)), imdb, d.title.rating, d.certification)
        fillSecond(cinemeta.cached(d.imdbId).orEmpty())
        body.addView(second, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })
        if (d.imdbId.isNotEmpty() && cinemeta.cached(d.imdbId) == null) scope.launch { fillSecond(cinemeta.imdbRating(type, d.imdbId)) }

        if (type == MediaType.SERIES && d.seasons.isNotEmpty()) {
            section(R.string.detail_episodes)
            if (d.seasons.size > 1) body.addView(strip(d.seasons.map { s ->
                glassPill(getString(R.string.detail_season, s.number), heightDp = 40) { loadEpisodes(s.number) }
            }, gap = 12))
            episodesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
            body.addView(episodesBox)
            loadEpisodes(d.seasons.first().number)
        }
        if (d.cast.isNotEmpty()) {
            section(R.string.detail_cast)
            body.addView(strip(d.cast.map { castCard(it) }, gap = 22))
        }
        play.requestFocus()
    }

    private fun loadEpisodes(season: Int) {
        val box = episodesBox ?: return
        box.removeAllViews()
        box.addView(label(getString(R.string.detail_loading), 15f, color = Palette.TEXT_DIM))
        scope.launch {
            runCatching { content.episodes(id, season) }
                .onSuccess { eps -> box.removeAllViews(); box.addView(strip(eps.map(::episodeCard), gap = 20)) }
                .onFailure { log.w(TAG, "episodi $id S$season: ${it.message}"); box.removeAllViews(); box.addView(label(getString(R.string.detail_error), 15f, color = Palette.TEXT_DIM)) }
        }
    }

    private fun section(title: Int) {
        body.addView(label(getString(title), 20f, bold = true),
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(30); bottomMargin = dp(4) })
    }

    /** Fila orizzontale scorrevole; il margine serve alla scala del focus, che altrimenti verrebbe tagliata. */
    private fun strip(cards: List<View>, gap: Int = 14): View = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        clipChildren = false
        clipToPadding = false
        setPadding(dp(8), dp(12), dp(8), dp(14))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            cards.forEach { addView(it, (it.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(WRAP, WRAP)).apply { rightMargin = dp(gap) }) }
        })
    }

    /** Attore come in Nuvio: foto rotonda, nome e ruolo sotto, nessun riquadro. */
    private fun castCard(m: CastMember): View {
        val photo = FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF) }
            rounded(0f, oval = true)
            if (m.photo.isNotEmpty()) addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; load(m.photo) }, FrameLayout.LayoutParams(MATCH, MATCH))
            else addView(label(m.name.take(1), 30f, bold = true).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        val ring = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(dp(3), 0xFFFFFFFF.toInt()); setColor(0) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            addView(photo, LinearLayout.LayoutParams(dp(92), dp(92)))
            addView(label(m.name, 14f, bold = true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(120), WRAP).apply { topMargin = dp(10) })
            if (m.role.isNotEmpty()) addView(label(m.role.substringBefore(" / "), 12f, color = Palette.TEXT_DIM).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(120), WRAP))
            contentDescription = m.name
            isFocusable = true
            setOnFocusChangeListener { _, has ->
                photo.foreground = if (has) ring else null
                photo.animate().scaleX(if (has) 1.1f else 1f).scaleY(if (has) 1.1f else 1f).setDuration(150).start()
            }
        }
        card.layoutParams = LinearLayout.LayoutParams(dp(120), WRAP)
        return card
    }

    /** Episodio come in Apple TV: immagine arrotondata senza cornice, numero e titolo sotto. */
    private fun episodeCard(e: Episode): View {
        val still = FrameLayout(this).apply { setBackgroundColor(0x1FFFFFFF); rounded(12f) }
        still.addView(ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; if (e.still.isNotEmpty()) load(e.still) }, FrameLayout.LayoutParams(MATCH, MATCH))
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            addView(still, LinearLayout.LayoutParams(dp(260), dp(146)))
            addView(label("${e.number}. ${e.name}", 15f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(dp(260), WRAP).apply { topMargin = dp(10) })
            if (e.runtimeMin > 0) addView(label(getString(R.string.detail_minutes, e.runtimeMin), 13f, color = Palette.TEXT_DIM), LinearLayout.LayoutParams(dp(260), WRAP).apply { topMargin = dp(2) })
        }
        card.contentDescription = "${e.number}. ${e.name}"
        card.isFocusable = true
        val ring = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setStroke(dp(3), 0xFFFFFFFF.toInt()); setColor(0) }
        card.setOnFocusChangeListener { _, has ->
            still.foreground = if (has) ring else null
            still.animate().scaleX(if (has) 1.06f else 1f).scaleY(if (has) 1.06f else 1f).translationZ(if (has) dp(14f).toFloat() else 0f).setDuration(150).start()
        }
        card.setOnClickListener { openSources("${detail?.title?.name.orEmpty()} · S${e.season}E${e.number}", "${detail?.imdbId}:${e.season}:${e.number}", e.season, e.number) }
        card.layoutParams = LinearLayout.LayoutParams(dp(260), WRAP)
        return card
    }

    companion object {
        const val EXTRA_TYPE = "type"
        const val EXTRA_ID = "id"
        const val EXTRA_IMDB = "imdb"
        private const val TAG = "Dettaglio"
    }
}
