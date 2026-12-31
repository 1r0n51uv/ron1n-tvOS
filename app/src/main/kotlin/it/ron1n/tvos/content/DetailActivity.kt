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
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import coil3.load
import coil3.request.crossfade
import coil3.request.transformations
import it.ron1n.tvos.ui.SoftBlurTransformation

import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.core.content.CastMember
import it.ron1n.tvos.core.content.Episode
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.TitleDetail
import it.ron1n.tvos.core.content.StreamRank
import it.ron1n.tvos.ui.setPillText
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.ui.GlassButton
import it.ron1n.tvos.ui.MenuItem
import it.ron1n.tvos.ui.glassMenu
import it.ron1n.tvos.ui.glassPill
import it.ron1n.tvos.ui.glassRound
import it.ron1n.tvos.ui.loadBackdrop
import it.ron1n.tvos.ui.MetaRow
import it.ron1n.tvos.ui.chip
import it.ron1n.tvos.ui.countryNames
import it.ron1n.tvos.ui.prettyDate
import it.ron1n.tvos.ui.prettyRuntime
import it.ron1n.tvos.ui.rounded
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.setRoundIcon
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.ui.SkeletonView
import it.ron1n.tvos.ui.skeletonLines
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
    private val settings: it.ron1n.tvos.settings.AppSettings by inject()
    private val sourcesRepo: SourcesRepository by inject()
    private val scope = MainScope()
    /** Solo IPTV: le fonti On Demand già trovate, per video id (`tt1` o `tt1:1:2`). */
    private val vodCache = HashMap<String, List<it.ron1n.tvos.core.content.AddonStream>>()
    private lateinit var body: LinearLayout
    private lateinit var backdrop: ImageView
    private lateinit var status: TextView
    private var episodesBox: LinearLayout? = null
    private lateinit var skeleton: View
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
        // Dalla Home: l'immagine dell'hero resta dov'era e sfuma quando lo sfondo della pagina è pronto (vedi HomeActivity.openTitle).
        if (savedInstanceState == null) it.ron1n.tvos.player.PreviewHandoff.take()?.let { bmp ->
            still = it.ron1n.tvos.ui.FadedImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageBitmap(bmp) }
            root.addView(still, FrameLayout.LayoutParams((dm.widthPixels * 0.62f).toInt(), (dm.heightPixels * 0.82f).toInt(), Gravity.TOP or Gravity.END))
        }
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
            val anchor = intent.getIntArrayExtra(EXTRA_LOGO_RECT)?.takeIf { it.size == 4 && !intent.getStringExtra(EXTRA_LOGO_URL).isNullOrEmpty() }
            setPadding(anchor?.get(0) ?: railInset(), anchor?.get(1) ?: (dm.heightPixels * 0.17f).toInt(),
                (dm.widthPixels * 130 / 1920f).toInt(), dp(260))
        }
        status = label("", 18f, color = Palette.TEXT_DIM).apply { visibility = View.GONE }
        body.addView(status)
        skeleton = buildSkeleton()
        body.addView(skeleton)
        root.addView(it.ron1n.tvos.ui.MarginScrollView(this).also { pageScroll = it }.apply {
            clipChildren = false
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            isSmoothScrollingEnabled = true
            addView(body)
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        sidebar = it.ron1n.tvos.ui.AppSidebar(this, root, if (type == MediaType.MOVIE) 2 else 3)
        setContentView(root)
        showBackdrop(heroBackdrop)
        // Dalla Home: il logo sta già nella posizione e misura che aveva nell'hero (il dettaglio si dispone attorno a lui): nessuno spostamento, il resto scompare e luccicano i segnaposto.
        val flyRect = intent.getIntArrayExtra(EXTRA_LOGO_RECT)?.takeIf { it.size == 4 }
        val flyUrl = intent.getStringExtra(EXTRA_LOGO_URL).orEmpty()
        if (flyRect != null && flyUrl.isNotEmpty()) {
            // Un'unica ImageView, già nel punto del dettaglio dove resterà (prima un logo «in volo» sopra e poi quello vero: si vedeva uno scatto a sinistra e a destra).
            // Senza dissolvenza: con la dissolvenza di Coil l'immagine è centrata e non allineata a sinistra finché la transizione non finisce.
            val fly = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true; load(flyUrl) { crossfade(false) } }
            flyLogo = fly
            body.addView(fly, 0, LinearLayout.LayoutParams(flyRect[2], flyRect[3]))
            (skeleton as? ViewGroup)?.getChildAt(0)?.visibility = View.GONE
        }
        scope.launch {
            runCatching {
                // Dai consigli di un addon arriva solo l'id IMDb: si abbina prima a TMDB.
                if (id == 0 && imdb.isNotEmpty()) id = content.metadata.findByImdb(imdb, type)?.id ?: error("titolo non trovato su TMDB")
                content.detail(type, id).also { d ->
                    // Il «prossimo episodio» si calcola sugli episodi veri (vedi ContentRepository.nextEpisode).
                    if (type == MediaType.SERIES && d.imdbId.isNotEmpty()) {
                        val last = positions.all().filter { it.key.startsWith(d.imdbId + ":") && it.season > 0 }.maxByOrNull { it.savedAt }
                        if (last != null && last.durationMs > 0 && last.fraction >= 0.9f) resolvedNext = last.key to content.nextEpisode(id, last.season, last.episode, d.seasons)
                    }
                }
            }
                .onSuccess(::show)
                .onFailure { log.w(TAG, "dettaglio $type $id: ${it.message}"); skeleton.visibility = View.GONE; status.visibility = View.VISIBLE; status.text = getString(R.string.detail_error) }
        }
    }

    private val column = it.ron1n.tvos.ui.ColumnFocus()

    private lateinit var sidebar: it.ron1n.tvos.ui.AppSidebar

    override fun dispatchKeyEvent(event: android.view.KeyEvent) = sidebar.handleKey(event) || (!sidebar.open && column.handle(this, event)) || super.dispatchKeyEvent(event)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** Segnaposto luccicanti al posto di logo, pulsanti, trama e righe mentre il dettaglio arriva (come Nuvio). */
    private fun buildSkeleton(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        addView(SkeletonView(context, 12f), LinearLayout.LayoutParams(dp(380), dp(86)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(SkeletonView(context, 26f), LinearLayout.LayoutParams(dp(210), dp(52)))
            repeat(3) { addView(SkeletonView(context, 26f), LinearLayout.LayoutParams(dp(52), dp(52)).apply { leftMargin = dp(16) }) }
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(26) })
        addView(skeletonLines(listOf(300), 16, 10), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(24) })
        addView(skeletonLines(listOf(620, 620, 620, 380), 14, 10))
        addView(skeletonLines(listOf(420, 360), 16, 10), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(10) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            repeat(4) { addView(SkeletonView(context, 14f), LinearLayout.LayoutParams(dp(340), dp(204)).apply { rightMargin = dp(20) }) }
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(30) })
    }

    /** Le fonti On Demand dell'IPTV per il film o l'episodio (una volta sola per video id). */
    private suspend fun onDemand(d: TitleDetail, videoId: String, season: Int?, episode: Int?): List<it.ron1n.tvos.core.content.AddonStream> {
        vodCache[videoId]?.let { return it }
        // Numero assoluto dell'episodio, come nella selezione delle fonti (i provider On Demand a volte numerano così le serie lunghe).
        val absolute = if (season != null && episode != null) d.seasons.filter { it.number in 1 until season }.sumOf { it.episodeCount } + episode else null
        val list = runCatching { sourcesRepo.iptvVod(d.title.id, d.title.name, d.title.year, type == MediaType.SERIES, season, episode, absolute) }.getOrDefault(emptyList())
        vodCache[videoId] = list
        return list
    }

    /**
     * Apre le fonti: [videoId] è `tt123` per un film e `tt123:1:2` per un episodio. Con le sole fonti On Demand dell'IPTV (nessun addon
     * o plugin che dia fonti) la selezione non si apre: parte l'unica fonte o quella con la risoluzione più alta; «Riproduci manualmente» la apre.
     */
    private fun openSources(label: String, videoId: String?, season: Int? = null, episode: Int? = null, backdropUrl: String = "", manual: Boolean = false, episodeTitle: String = "") {
        val d = detail ?: return
        if (!manual && sourcesRepo.onlyIptv()) {
            val vid = videoId ?: d.imdbId
            scope.launch {
                val best = StreamRank.best(onDemand(d, vid, season, episode))
                if (best == null) Toast.makeText(this@DetailActivity, R.string.sources_none, Toast.LENGTH_SHORT).show()
                else launchSources(label, videoId, season, episode, backdropUrl, false, episodeTitle, best)
            }
            return
        }
        launchSources(label, videoId, season, episode, backdropUrl, manual, episodeTitle, null)
    }

    /** La selezione delle fonti; con [pre] la fonte già scelta parte subito e la selezione non si vede. */
    private fun launchSources(label: String, videoId: String?, season: Int?, episode: Int?, backdropUrl: String, manual: Boolean, episodeTitle: String, pre: it.ron1n.tvos.core.content.AddonStream?) {
        val d = detail ?: return
        startActivity(Intent(this, SourcesActivity::class.java)
            .putExtra(SourcesActivity.EXTRA_TYPE, type.name).putExtra(SourcesActivity.EXTRA_TITLE, label)
            .putExtra(SourcesActivity.EXTRA_VIDEO_ID, videoId ?: d.imdbId).putExtra(SourcesActivity.EXTRA_TMDB_ID, d.title.id)
            .putExtra(SourcesActivity.EXTRA_SHOW, d.title.name).putExtra(SourcesActivity.EXTRA_YEAR, d.title.year).putExtra(SourcesActivity.EXTRA_BACKDROP, backdropUrl.ifEmpty { d.title.backdrop })
            .putExtra(SourcesActivity.EXTRA_LOGO, d.logo).putExtra(SourcesActivity.EXTRA_SEASON, season ?: -1).putExtra(SourcesActivity.EXTRA_EPISODE, episode ?: -1)
            .putExtra(SourcesActivity.EXTRA_MANUAL, manual).putExtra(SourcesActivity.EXTRA_EPISODE_TITLE, episodeTitle)
            .apply { pre?.let { s -> putExtra(SourcesActivity.EXTRA_PRE_URL, s.url).putExtra(SourcesActivity.EXTRA_PRE_ADDON, s.addon).putExtra(SourcesActivity.EXTRA_PRE_HEADERS, HashMap(s.headers)) } }
            .apply { logoImage?.takeIf { it.isShown && it.width > 0 }?.let { v -> val l = IntArray(2).also { v.getLocationOnScreen(it) }; putExtra(SourcesActivity.EXTRA_LOGO_RECT, intArrayOf(l[0], l[1], v.width, v.height)) } })
    }

    private var logoImage: ImageView? = null
    /** Il logo «in volo» dalla Home: sparisce quando il dettaglio ha messo il suo, nello stesso punto. */
    private var flyLogo: ImageView? = null

    private fun show(d: TitleDetail) {
        detail = d
        logoImage = null
        // Il logo arrivato dalla Home resta dov'è (stesso URL): sparisce solo il resto e compare il dettaglio.
        val keep = flyLogo?.takeIf { d.logo.isNotEmpty() && d.logo == intent.getStringExtra(EXTRA_LOGO_URL) }
        flyLogo = null
        body.removeAllViews()
        val fadeFrom = if (keep != null) 1 else 0
        // Lo sfondo del titolo fa anche da base al vetro dei pulsanti.
        showBackdrop(heroBackdrop.ifEmpty { d.title.backdrop.ifEmpty { d.title.poster } })

        // Logo del titolo (o il nome in grande se TMDB non ce l'ha).
        if (keep != null) {
            body.addView(keep.apply { contentDescription = d.title.name; logoImage = this })
        } else if (d.logo.isNotEmpty()) {
            body.addView(ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true; contentDescription = d.title.name; load(d.logo); logoImage = this },
                intent.getIntArrayExtra(EXTRA_LOGO_RECT)?.takeIf { it.size == 4 && !intent.getStringExtra(EXTRA_LOGO_URL).isNullOrEmpty() }?.let { LinearLayout.LayoutParams(it[2], it[3]) } ?: LinearLayout.LayoutParams(dp(440), dp(130)))
        } else {
            body.addView(label(d.title.name, 44f, bold = true).apply { maxLines = 2 }, LinearLayout.LayoutParams(dp(700), WRAP))
        }

        // Sotto il logo: 1) tipo, generi, durata, data; 2) divieto, stato e voti con le icone; 3) la trama, che scorre.
        body.addView(MetaRow(this).apply { set(listOf(getString(if (type == MediaType.MOVIE) R.string.kind_movie else R.string.kind_series), d.genres.take(3).joinToString(", "), prettyRuntime(d.runtimeMin), prettyDate(d.releaseDate).ifEmpty { d.title.year }, countryNames(d.countries))) },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(10) })
        val second = MetaRow(this)
        fun fillSecond(imdb: String) = second.set(emptyList(), imdb, d.title.rating, d.certification, statusLabel(d.status))
        fillSecond(cinemeta.cached(d.imdbId).orEmpty())
        body.addView(second, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })
        if (d.imdbId.isNotEmpty() && cinemeta.cached(d.imdbId) == null) scope.launch { fillSecond(cinemeta.imdbRating(type, d.imdbId)) }
        // La trama è solo testo (non si seleziona) e si legge tutta.
        body.addView(label(d.title.overview.ifEmpty { getString(R.string.detail_no_overview) }, 16f).apply { setLineSpacing(0f, 1.15f) }, LinearLayout.LayoutParams(dp(760), WRAP).apply { topMargin = dp(10) })
        if (d.directors.isNotEmpty()) body.addView(label(getString(if (type == MediaType.MOVIE) R.string.detail_directed else R.string.detail_created, d.directors.joinToString(", ")), 15f, color = Palette.TEXT_DIM),
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })

        // Riproduci a pillola e pulsanti rotondi in vetro.
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        // Serie: come Nuvio «Riproduci S1 E1», o l'episodio da cui riprendere / il successivo a quello finito.
        val target = if (type == MediaType.SERIES) seriesTarget(d) else null
        targetEp = target?.let { it.first to it.second }
        val playLabel = when {
            target == null -> getString(R.string.detail_play)
            target.third -> getString(R.string.detail_resume_ep, target.first, target.second)
            else -> getString(R.string.detail_play_ep, target.first, target.second)
        }
        // Solo IPTV On Demand: Riproduci si attiva quando il provider ha almeno una fonte (prima è attenuato e non fa nulla).
        val onlyIptv = sourcesRepo.onlyIptv()
        var ready = !onlyIptv
        // Chiesto dal pannello di casa: parte da solo, una volta (ADR 0051).
        val autoPlay = intent.getBooleanExtra(EXTRA_PLAY, false)
        intent.removeExtra(EXTRA_PLAY)
        val play = glassPill(playLabel, R.drawable.ic_play, 52) {
            if (!ready) return@glassPill
            if (target == null) openSources(d.title.name, null)
            else openSources("${d.title.name} · S${target.first}E${target.second}", "${d.imdbId}:${target.first}:${target.second}", target.first, target.second)
        }
        if (onlyIptv) {
            play.alpha = 0.5f
            scope.launch {
                val found = if (target == null) onDemand(d, d.imdbId, null, null) else onDemand(d, "${d.imdbId}:${target.first}:${target.second}", target.first, target.second)
                if (StreamRank.best(found) != null) { ready = true; play.animate().alpha(1f).setDuration(200).start(); if (autoPlay) play.performClick() }
                else play.setPillText(getString(R.string.sources_none))
            }
        }
        play.setOnLongClickListener {
            val def = defaults.get(type, d.title.id)
            val items = mutableListOf(MenuItem(getString(R.string.play_manually), R.drawable.ic_list) {
                if (target == null) openSources(d.title.name, null, manual = true)
                else openSources("${d.title.name} · S${target.first}E${target.second}", "${d.imdbId}:${target.first}:${target.second}", target.first, target.second, manual = true)
            })
            if (def != null) items += MenuItem(getString(R.string.default_source_clear), R.drawable.ic_swap) { defaults.clear(type, d.title.id); Toast.makeText(this, R.string.default_source_cleared, Toast.LENGTH_SHORT).show() }
            // Serie: il ritardo dei salti (intro, riassunto, titoli) quando i tempi forniti non combaciano con le fonti che si guardano.
            if (type == MediaType.SERIES) {
                items += MenuItem(getString(R.string.skip_delay_intro_item, skipDelayText(defaults.skipDelay(type, d.title.id, DefaultSources.START))), R.drawable.ic_fast_forward) { skipDelayMenu(d.title.name, d.title.id, DefaultSources.START) }
                items += MenuItem(getString(R.string.skip_delay_recap_item, skipDelayText(defaults.skipDelay(type, d.title.id, DefaultSources.RECAP))), R.drawable.ic_fast_forward) { skipDelayMenu(d.title.name, d.title.id, DefaultSources.RECAP) }
                items += MenuItem(getString(R.string.skip_delay_end_item, skipDelayText(defaults.skipDelay(type, d.title.id, DefaultSources.END))), R.drawable.ic_fast_forward) { skipDelayMenu(d.title.name, d.title.id, DefaultSources.END) }
            }
            // Il salto automatico solo per questo titolo; un film ha solo i titoli di coda.
            items += MenuItem(getString(R.string.auto_skip_item), R.drawable.ic_fast_forward) { autoSkipMenu(d.title.name, d.title.id) }
            glassMenu(d.title.name, def?.let { getString(R.string.default_source_is, it) }.orEmpty(), items)
            true
        }
        buttons.addView(play)
        lateinit var fav: GlassButton
        fav = glassRound(if (favorites.isFavorite(d.title)) R.drawable.ic_delete else R.drawable.ic_add,
            getString(if (favorites.isFavorite(d.title)) R.string.detail_unfav else R.string.detail_fav), 52) {
            val on = favorites.toggle(d.title)
            fav.setRoundIcon(if (on) R.drawable.ic_delete else R.drawable.ic_add)
            fav.contentDescription = getString(if (on) R.string.detail_unfav else R.string.detail_fav)
            Toast.makeText(this, if (on) R.string.detail_fav_added else R.string.detail_fav_removed, Toast.LENGTH_SHORT).show()
        }
        buttons.addView(fav, LinearLayout.LayoutParams(dp(52), dp(52)).apply { leftMargin = dp(16) })
        // Visto / da vedere (solo film: per le serie lo dicono gli episodi), come l'occhio di Nuvio.
        if (type == MediaType.MOVIE && d.imdbId.isNotEmpty()) {
            fun watched() = positions.get(d.imdbId)?.let { it.durationMs > 0 && it.fraction >= 0.9f } == true
            lateinit var eye: GlassButton
            // Visto: l'azione è «segna come non visto», con l'occhio barrato.
            eye = glassRound(if (watched()) R.drawable.ic_eye_off else R.drawable.ic_eye, getString(if (watched()) R.string.detail_unwatched else R.string.detail_watched), 52) {
                if (watched()) positions.forget(d.imdbId)
                else positions.save(it.ron1n.tvos.player.WatchEntry(key = d.imdbId, title = d.title.name, type = type.name, tmdbId = d.title.id,
                    positionMs = 1, durationMs = 1, backdrop = d.title.backdrop))
                eye.setRoundIcon(if (watched()) R.drawable.ic_eye_off else R.drawable.ic_eye)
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
        // ⋮: lo stesso menu di «Riproduci» tenuto premuto (riproduci manualmente, sorgente predefinita, ritardo dei salti, salto automatico).
        buttons.addView(glassRound(R.drawable.ic_more_vert, getString(R.string.detail_more), 52) { play.performLongClick() },
            LinearLayout.LayoutParams(dp(52), dp(52)).apply { leftMargin = dp(16) })
        body.addView(buttons, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(2); leftMargin = -dp(8) })

        if (type == MediaType.SERIES && d.seasons.isNotEmpty()) {
            section(R.string.detail_episodes)
            // Con le copertine delle stagioni (se TMDB le ha) si scelgono da quelle, altrimenti dai pulsanti.
            if (d.seasons.size > 1) body.addView(strip(d.seasons.map { s ->
                (if (d.seasons.count { it.poster.isNotEmpty() } >= d.seasons.size / 2 + 1) seasonCard(s) else glassPill(getString(R.string.detail_season, s.number), heightDp = 40) { loadEpisodes(s.number, changeBackdrop = true) }).also { seasonPills[s.number] = it }
            }, gap = 12))
            episodesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
            body.addView(episodesBox)
            // Valutazioni degli episodi della stagione mostrata, a riquadri colorati come in Nuvio.
            ratingsTitle = label(getString(R.string.detail_ratings), 20f, bold = true)
            body.addView(ratingsTitle, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(30); bottomMargin = dp(4) })
            ratingsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            body.addView(ratingsBox)
            loadEpisodes(target?.first ?: d.seasons.first().number)
        }
        if (d.cast.isNotEmpty()) {
            section(R.string.detail_cast)
            body.addView(strip(d.cast.map { castCard(it) }, gap = 22))
        }
        // Contenuti simili, come in ron1n-tv: i consigli di TMDB in locandine; OK apre il loro dettaglio.
        if (d.similar.isNotEmpty()) {
            section(R.string.detail_similar)
            body.addView(strip(d.similar.map { similarCard(it) }, gap = 18))
        }
        for (i in fadeFrom until body.childCount) body.getChildAt(i).let { v -> v.alpha = 0f; v.animate().alpha(1f).setDuration(280).start() }
        // Se intanto si è aperta la barra laterale il focus resta lì: a «Riproduci» ci si arriva chiudendola.
        sidebar.focusContent(play)
        if (autoPlay && ready) play.performClick()
    }

    /** La trama in un riquadro di tre righe: col focus ↑/↓ la fanno scorrere per leggerla tutta, poi il focus prosegue. */
    private fun scrollableText(text: String): View {
        val tv = label(text, 16f).apply { setLineSpacing(0f, 1.15f); setPadding(dp(10), dp(6), dp(10), dp(6)) }
        return android.widget.ScrollView(this).apply {
            tag = "scrollText"
            isFocusable = true
            isVerticalScrollBarEnabled = false
            isSmoothScrollingEnabled = true
            addView(tv)
            val ring = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setStroke(dp(2), 0xCCFFFFFF.toInt()); setColor(0) }
            setOnFocusChangeListener { v, has -> v.background = if (has) ring else null }
            setOnKeyListener { v, code, e ->
                if (e.action != android.view.KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                val dir = when (code) { android.view.KeyEvent.KEYCODE_DPAD_DOWN -> 1; android.view.KeyEvent.KEYCODE_DPAD_UP -> -1; else -> 0 }
                if (dir != 0 && v.canScrollVertically(dir)) { (v as android.widget.ScrollView).smoothScrollBy(0, dir * dp(48)); true } else false
            }
            contentDescription = text
        }
    }

    private var currentSeason = -1
    private val defaults by lazy { DefaultSources(this) }

    private fun skipDelayText(s: Int): String = if (s == 0) getString(R.string.skip_delay_none) else getString(R.string.skip_delay_value, (if (s > 0) "+" else "−") + kotlin.math.abs(s))

    /** Da −30 a +30 secondi, a passi di 1 vicino allo zero e di 5 oltre; quello attuale è segnato. [part]: intro o fine episodio. */
    private fun skipDelayMenu(name: String, tmdbId: Int, part: Int) {
        val now = defaults.skipDelay(MediaType.SERIES, tmdbId, part)
        val steps = listOf(-30, -25, -20, -15, -10, -5, -3, -2, -1, 0, 1, 2, 3, 5, 10, 15, 20, 25, 30)
        val saved = when (part) { DefaultSources.END -> R.string.skip_delay_end_saved; DefaultSources.RECAP -> R.string.skip_delay_recap_saved; else -> R.string.skip_delay_intro_saved }
        val items = steps.map { v -> MenuItem(skipDelayText(v), if (v == now) R.drawable.ic_check else 0) {
            defaults.setSkipDelay(MediaType.SERIES, tmdbId, part, v)
            Toast.makeText(this, getString(saved, skipDelayText(v)), Toast.LENGTH_SHORT).show()
        } }
        glassMenu(name, getString(when (part) { DefaultSources.END -> R.string.skip_delay_end_hint; DefaultSources.RECAP -> R.string.skip_delay_recap_hint; else -> R.string.skip_delay_intro_hint }), items)
    }

    /** Il salto automatico di questo titolo: ogni tratto segue le impostazioni finché non se ne sceglie uno suo. In una serie la fine è anche il prossimo episodio. */
    private fun autoSkipMenu(name: String, tmdbId: Int) {
        val general = settings.current
        fun yesNo(on: Boolean) = getString(if (on) R.string.on else R.string.off)
        fun asGeneral(kind: String) = getString(R.string.auto_skip_general, yesNo(if (kind == "outro") general.autoNext || general.autoSkipEnd else general.autoSkips(kind)))
        val parts = if (type == MediaType.MOVIE) listOf(Triple(DefaultSources.END, R.string.set_skip_end, "movie-credits"))
            else listOf(Triple(DefaultSources.START, R.string.set_skip_start, "intro"), Triple(DefaultSources.RECAP, R.string.set_skip_recap, "recap"), Triple(DefaultSources.END, R.string.auto_skip_end_series, "outro"))
        glassMenu(name, getString(R.string.auto_skip_item), parts.map { (part, label, kind) ->
            val now = defaults.autoSkip(type, tmdbId, part)
            MenuItem("${getString(label)}: ${now?.let(::yesNo) ?: asGeneral(kind)}") {
                glassMenu(name, "${getString(R.string.auto_skip_item)} · ${getString(label)}", listOf(null, true, false).map { v ->
                    MenuItem(v?.let(::yesNo) ?: asGeneral(kind), if (v == now) R.drawable.ic_check else 0) {
                        defaults.setAutoSkip(type, tmdbId, part, v)
                        // Si torna all'elenco, per scegliere anche gli altri.
                        autoSkipMenu(name, tmdbId)
                    }
                })
            }
        })
    }
    private var targetEp: Pair<Int, Int>? = null
    private lateinit var pageScroll: ScrollView
    private val detailPrefs by lazy { getSharedPreferences("dettaglio", MODE_PRIVATE) }
    private val seasonLabels = mutableListOf<View>()
    private var currentEps: List<Episode> = emptyList()

    /** Il popup di un episodio come in Nuvio: riproduci, ricomincia, visto / non visto, stagione, episodi precedenti. */
    private fun episodeMenu(e: Episode) {
        val d = detail ?: return
        val imdb = d.imdbId
        if (imdb.isEmpty()) return
        fun key(s: Int, n: Int) = "$imdb:$s:$n"
        fun mark(s: Int, n: Int) = positions.markWatched(key(s, n), "${d.title.name} · S${s}E$n", "SERIES", d.title.id, d.title.name, s, n, d.title.backdrop)
        val seen = positions.isWatched(key(e.season, e.number))
        val items = mutableListOf<MenuItem>()
        items += MenuItem(getString(R.string.episodes_play), R.drawable.ic_play) { openSources("${d.title.name} · S${e.season}E${e.number}", key(e.season, e.number), e.season, e.number, e.stillLarge, episodeTitle = e.name) }
        items += MenuItem(getString(R.string.play_manually), R.drawable.ic_list) { openSources("${d.title.name} · S${e.season}E${e.number}", key(e.season, e.number), e.season, e.number, e.stillLarge, manual = true, episodeTitle = e.name) }
        if (positions.get(key(e.season, e.number)) != null && !seen) items += MenuItem(getString(R.string.cw_start_over), R.drawable.ic_replay) {
            positions.forget(key(e.season, e.number)); openSources("${d.title.name} · S${e.season}E${e.number}", key(e.season, e.number), e.season, e.number, e.stillLarge)
        }
        items += MenuItem(getString(if (seen) R.string.episodes_mark_unwatched else R.string.episodes_mark_watched), if (seen) R.drawable.ic_eye_off else R.drawable.ic_eye) {
            if (seen) positions.forget(key(e.season, e.number)) else mark(e.season, e.number); loadEpisodes(e.season)
        }
        val seasonSeen = currentEps.isNotEmpty() && currentEps.all { positions.isWatched(key(it.season, it.number)) }
        items += MenuItem(getString(if (seasonSeen) R.string.episodes_mark_season_unwatched else R.string.episodes_mark_season_watched), R.drawable.ic_check) {
            if (seasonSeen) currentEps.forEach { positions.forget(key(it.season, it.number)) } else positions.markSeen(currentEps.map { key(it.season, it.number) }); loadEpisodes(e.season)
        }
        items += MenuItem(getString(R.string.episodes_mark_previous_watched), R.drawable.ic_list) {
            scope.launch {
                val keys = currentEps.filter { it.number < e.number }.map { key(it.season, it.number) }.toMutableList()
                d.seasons.filter { it.number < e.season }.forEach { s -> runCatching { content.episodes(id, s.number) }.getOrDefault(emptyList()).forEach { keys += key(it.season, it.number) } }
                positions.markSeen(keys)
                loadEpisodes(e.season)
                Toast.makeText(this@DetailActivity, R.string.detail_watched_done, Toast.LENGTH_SHORT).show()
            }
        }
        glassMenu(e.name, getString(R.string.detail_season, e.season) + " · " + getString(R.string.detail_episode_n, e.number), items)
    }

    /** Il popup di una stagione come in Nuvio: vista / non vista, precedenti viste, e nascondere l'etichetta «Stagione N» se la locandina ce l'ha già. */
    private fun seasonMenu(number: Int) {
        val d = detail ?: return
        val imdb = d.imdbId
        if (imdb.isEmpty()) return
        val hide = detailPrefs.getBoolean("hideSeasonLabel", false)
        fun mark(eps: List<Episode>, on: Boolean) = eps.forEach {
            val k = "$imdb:${it.season}:${it.number}"
            if (!on) positions.forget(k)
        }.also { if (on) positions.markSeen(eps.map { "$imdb:${it.season}:${it.number}" }) }
        val items = listOf(
            MenuItem(getString(R.string.season_mark_watched), R.drawable.ic_check) { scope.launch { mark(runCatching { content.episodes(id, number) }.getOrDefault(emptyList()), true); loadEpisodes(currentSeason) } },
            MenuItem(getString(R.string.season_mark_unwatched), R.drawable.ic_eye_off) { scope.launch { mark(runCatching { content.episodes(id, number) }.getOrDefault(emptyList()), false); loadEpisodes(currentSeason) } },
            MenuItem(getString(R.string.season_mark_previous), R.drawable.ic_list) {
                scope.launch { val keys = mutableListOf<String>(); d.seasons.filter { it.number < number }.forEach { sn -> runCatching { content.episodes(id, sn.number) }.getOrDefault(emptyList()).forEach { keys += "$imdb:${it.season}:${it.number}" } }; positions.markSeen(keys); loadEpisodes(currentSeason); Toast.makeText(this@DetailActivity, R.string.detail_watched_done, Toast.LENGTH_SHORT).show() }
            },
            MenuItem(getString(if (hide) R.string.season_show_label else R.string.season_hide_label), R.drawable.ic_info) {
                detailPrefs.edit().putBoolean("hideSeasonLabel", !hide).apply()
                seasonLabels.forEach { it.visibility = if (!hide) View.GONE else View.VISIBLE }
            },
        )
        glassMenu(getString(R.string.detail_season, number), d.title.name, items)
    }

    /** La stagione come copertina: locandina e «Stagione N» sotto; col focus il filo bianco, la scelta resta in evidenza. */
    private fun seasonCard(s: it.ron1n.tvos.core.content.Season): View {
        val frame = FrameLayout(this).apply { setBackgroundColor(0x1FFFFFFF); rounded(12f) }
        frame.addView(ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; if (s.poster.isNotEmpty()) load(s.poster) }, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xE6000000.toInt())) }, FrameLayout.LayoutParams(MATCH, dp(50), Gravity.BOTTOM))
        val seasonLabel = label(getString(R.string.detail_season, s.number), 13f, bold = true).apply { gravity = Gravity.CENTER; setSingleLine(); visibility = if (detailPrefs.getBoolean("hideSeasonLabel", false)) View.GONE else View.VISIBLE }
        seasonLabels += seasonLabel
        frame.addView(seasonLabel, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { bottomMargin = dp(8) })
        frame.isFocusable = true
        val ring = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setStroke(dp(3), 0xFFFFFFFF.toInt()); setColor(0) }
        val sel = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setStroke(dp(2), 0x99FFFFFF.toInt()); setColor(0) }
        frame.setOnFocusChangeListener { v, has ->
            v.foreground = if (has) ring else if (v.tag == "seasonSel") sel else null
            v.animate().scaleX(if (has) 1.06f else 1f).scaleY(if (has) 1.06f else 1f).setDuration(140).start()
        }
        frame.setOnClickListener { loadEpisodes(s.number, changeBackdrop = true) }
        frame.setOnLongClickListener { seasonMenu(s.number); true }
        frame.contentDescription = getString(R.string.detail_season, s.number)
        frame.layoutParams = LinearLayout.LayoutParams(dp(96), dp(144))
        return frame
    }
    /** (chiave dell'ultimo episodio finito, prossimo episodio calcolato sugli episodi veri). */
    private var resolvedNext: Pair<String, Pair<Int, Int>?>? = null
    private val seasonPills = HashMap<Int, View>()
    private var ratingsBox: LinearLayout? = null
    private var ratingsTitle: View? = null

    /** La stagione e l'episodio del pulsante principale e se si riprende (true) o si inizia (false). */
    private fun seriesTarget(d: TitleDetail): Triple<Int, Int, Boolean>? {
        if (d.imdbId.isEmpty()) return null
        val last = positions.all().filter { it.key.startsWith(d.imdbId + ":") && it.season > 0 }.maxByOrNull { it.savedAt }
            ?: return Triple(d.seasons.firstOrNull()?.number ?: 1, 1, false)
        if (last.durationMs > 0 && last.fraction < 0.9f) return Triple(last.season, last.episode, true)
        val next = (if (resolvedNext?.first == last.key) resolvedNext?.second else it.ron1n.tvos.core.content.NextEpisode.after(last.season, last.episode, d.seasons))
            ?: return Triple(last.season, last.episode, false)
        return Triple(next.first, next.second, false)
    }

    private fun statusLabel(status: String) = when (status) {
        "Returning Series", "In Production", "Planned" -> getString(R.string.status_ongoing)
        "Ended" -> getString(R.string.status_ended)
        "Canceled" -> getString(R.string.status_canceled)
        else -> ""
    }

    /** Lo sfondo della pagina diventa l'immagine dell'episodio col focus (o del primo della stagione scelta). */
    private fun showBackdrop(url: String) {
        if (url.isEmpty() || url == shownBackdrop) return
        shownBackdrop = url
        backdrop.loadBackdrop(url, scope) { blurred -> it.ron1n.tvos.ui.Surfaces.setBackdrop(blurred); dropStill() }
    }

    /** L'immagine arrivata dall'hero della Home, finché non c'è lo sfondo della pagina. */
    private var still: ImageView? = null

    private fun dropStill() {
        val v = still ?: return
        still = null
        v.animate().alpha(0f).setDuration(350).withEndAction { (v.parent as? ViewGroup)?.removeView(v) }.start()
    }

    private var shownBackdrop = ""
    /** Lo sfondo che si vedeva nell'hero della Home: resta quello. */
    private val heroBackdrop: String get() = intent.getStringExtra(EXTRA_BACKDROP).orEmpty()

    private fun loadEpisodes(season: Int, changeBackdrop: Boolean = false) {
        val box = episodesBox ?: return
        currentSeason = season
        seasonPills.forEach { (n, v) -> v.tag = if (n == season) "seasonSel" else null }
        box.removeAllViews()
        box.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(12), dp(8), dp(14))
            repeat(4) { addView(SkeletonView(context, 14f), LinearLayout.LayoutParams(dp(340), dp(204)).apply { rightMargin = dp(20) }) }
        })
        scope.launch {
            runCatching { content.episodes(id, season) }
                .onSuccess { eps ->
                    currentEps = eps
                    box.removeAllViews(); box.addView(strip(eps.map(::episodeCard), gap = 20).also(::fillNear))
                    if (changeBackdrop) eps.firstOrNull()?.stillLarge?.let(::showBackdrop)
                    showRatings(season, eps)
                }
                .onFailure { log.w(TAG, "episodi $id S$season: ${it.message}"); box.removeAllViews(); box.addView(label(getString(R.string.detail_error), 15f, color = Palette.TEXT_DIM)) }
        }
    }

    /** Un riquadro per episodio col voto, colorato dal rosso (basso) al blu (altissimo). */
    private fun showRatings(season: Int, eps: List<Episode>) {
        val box = ratingsBox ?: return
        box.removeAllViews()
        val rated = eps.filter { it.rating > 0 }
        ratingsTitle?.visibility = if (rated.isEmpty()) View.GONE else View.VISIBLE
        if (rated.isEmpty()) return
        box.addView(label(getString(R.string.detail_ratings_season, season, eps.size), 13f, color = Palette.TEXT_DIM), LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = dp(8) })
        val grid = android.widget.GridLayout(this).apply { columnCount = 12 }
        rated.forEach { e ->
            val color = when {
                e.rating >= 9 -> 0xFF1E90FF.toInt()
                e.rating >= 8 -> 0xFF1E8E4E.toInt()
                e.rating >= 7 -> 0xFF2FA866.toInt()
                e.rating >= 6 -> 0xFFC9A227.toInt()
                else -> 0xFFC0392B.toInt()
            }
            grid.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { cornerRadius = dp(10f).toFloat(); setColor(color) }
                addView(label("E${e.number}", 11f).apply { setShadowLayer(0f, 0f, 0f, 0); gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP))
                addView(label("%.1f".format(e.rating), 15f, bold = true).apply { setShadowLayer(0f, 0f, 0f, 0); gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP))
            }, android.widget.GridLayout.LayoutParams().apply { width = dp(62); height = dp(46); setMargins(0, 0, dp(8), dp(8)) })
        }
        box.addView(grid)
    }

    private fun section(title: Int) {
        body.addView(label(getString(title), 20f, bold = true),
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(30); bottomMargin = dp(4) })
    }

    /** Fila orizzontale scorrevole; il margine serve alla scala del focus, che altrimenti verrebbe tagliata. */
    private fun strip(cards: List<View>, gap: Int = 14): View = HorizontalScrollView(this).apply { isFocusable = false
        isHorizontalScrollBarEnabled = false
        clipChildren = false
        clipToPadding = false
        // La prima card alla x del titolo della sezione (prima 8 dp più a destra).
        setPadding(0, dp(12), dp(8), dp(14))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            cards.forEach { addView(it, (it.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(WRAP, WRAP)).apply { rightMargin = dp(gap) }) }
        })
    }

    /** Un titolo simile: locandina arrotondata e nome sotto; col focus si ingrandisce. */
    private fun similarCard(t: it.ron1n.tvos.core.content.Title): View {
        val poster = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setColor(0x22FFFFFF) }
            rounded(12f)
            load(t.poster)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            contentDescription = t.name
            addView(poster, LinearLayout.LayoutParams(dp(150), dp(225)))
            addView(label(t.name, 14f).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(dp(150), WRAP).apply { topMargin = dp(8) })
            setOnFocusChangeListener { _, has -> poster.foreground = if (has) GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setStroke(dp(3), 0xFFFFFFFF.toInt()) } else null }
            focusScale(1.06f)
            isClickable = true
            setOnClickListener {
                startActivity(Intent(this@DetailActivity, DetailActivity::class.java).putExtra(EXTRA_TYPE, t.type.name).putExtra(EXTRA_ID, t.id))
            }
            layoutParams = LinearLayout.LayoutParams(WRAP, WRAP)
        }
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

    /**
     * Episodio come in Nuvio: immagine grande con «Episodio N», titolo, trama, voto e data sopra
     * una sfumatura; in alto a destra se è visto (spunta) o a che punto è (barra). Col focus lo
     * sfondo della pagina diventa l'immagine dell'episodio.
     */
    private fun episodeCard(e: Episode): View {
        val card = EpisodeCard().apply { setBackgroundColor(0x1FFFFFFF); rounded(14f) }
        // Immagine e testi arrivano quando la card è vicina allo schermo: una stagione di centinaia di episodi (anime) bloccava l'app per secondi.
        card.fill = { fillEpisode(card, e) }
        // L'episodio in corso (o il prossimo) è quello su cui si arriva scendendo dalla stagione.
        if (targetEp == (e.season to e.number)) card.tag = "episodeSel"
        card.contentDescription = "${e.number}. ${e.name}"
        card.isFocusable = true
        val ring = GradientDrawable().apply { cornerRadius = dp(14f).toFloat(); setStroke(dp(3), 0xFFFFFFFF.toInt()); setColor(0) }
        card.setOnFocusChangeListener { v, has ->
            v.foreground = if (has) ring else null
            v.animate().scaleX(if (has) 1.05f else 1f).scaleY(if (has) 1.05f else 1f).translationZ(if (has) dp(14f).toFloat() else 0f).setDuration(150).start()
            if (has) { showBackdrop(e.stillLarge); val r = android.graphics.Rect(); v.getDrawingRect(r); pageScroll.offsetDescendantRectToMyCoords(v, r); pageScroll.smoothScrollTo(0, (r.top - (resources.displayMetrics.heightPixels * 0.34f)).toInt().coerceAtLeast(0)) }
        }
        card.setOnLongClickListener { episodeMenu(e); true }
        card.setOnClickListener { openSources("${detail?.title?.name.orEmpty()} · S${e.season}E${e.number}", "${detail?.imdbId}:${e.season}:${e.number}", e.season, e.number, e.stillLarge, episodeTitle = e.name) }
        card.layoutParams = LinearLayout.LayoutParams(dp(340), dp(204))
        return card
    }

    private inner class EpisodeCard : FrameLayout(this@DetailActivity) { var fill: (() -> Unit)? = null }

    /** Riempie le card sullo schermo e quelle subito prima e dopo, adesso e a ogni scorrimento della riga. */
    private fun fillNear(strip: View) {
        val row = strip as HorizontalScrollView
        val cards = row.getChildAt(0) as ViewGroup
        fun fill() {
            val screen = resources.displayMetrics.widthPixels
            for (i in 0 until cards.childCount) {
                val c = cards.getChildAt(i) as? EpisodeCard ?: continue
                if (c.fill == null || c.right < row.scrollX - screen / 2) continue
                if (c.left > row.scrollX + screen * 3 / 2) break
                c.fill?.invoke(); c.fill = null
            }
        }
        // Dopo la misura (le posizioni non ci sono ancora) e fuori dal passaggio di layout.
        cards.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> row.post { fill() } }
        row.setOnScrollChangeListener { _, _, _, _, _ -> fill() }
    }

    private fun fillEpisode(card: FrameLayout, e: Episode) {
        val w = dp(340); val h = dp(204)
        // Opzione «Sfoca le anteprime non viste»: sfocatura morbida come in Nuvio (niente spoiler).
        val unseen = settings.current.blurUnseen && !positions.isWatched("${detail?.imdbId}:${e.season}:${e.number}")
        card.addView(ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; if (e.still.isNotEmpty()) { if (unseen) load(e.stillLarge.ifEmpty { e.still }) { transformations(SoftBlurTransformation()) } else load(e.stillLarge.ifEmpty { e.still }) } }, FrameLayout.LayoutParams(MATCH, MATCH))
        card.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0x99000000.toInt(), 0xF2000000.toInt()))
        }, FrameLayout.LayoutParams(MATCH, (h * 0.78f).toInt(), Gravity.BOTTOM))
        val text = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(chip(getString(R.string.detail_episode_n, e.number).uppercase(), fill = 0x66000000), LinearLayout.LayoutParams(WRAP, WRAP))
            addView(label(e.name, 17f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
            if (e.overview.isNotEmpty()) addView(label(e.overview, 12f, color = 0xD9F2F4F8.toInt()).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END },
                LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(3) })
            // Prima durata e data, poi (a parte) il voto con l'icona.
            addView(label(listOf(prettyRuntime(e.runtimeMin), prettyDate(e.airDate)).filter { it.isNotEmpty() }.joinToString("  ·  "), 11f, color = Palette.TEXT_DIM).apply { setSingleLine() },
                LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
            if (e.rating > 0) addView(MetaRow(context, 12f).apply { set(emptyList(), tmdb = e.rating) }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(3) })
        }
        card.addView(text, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(14), 0, dp(14), dp(10)) })
        // Visto o a metà: dalle posizioni salvate.
        val epKey = "${detail?.imdbId}:${e.season}:${e.number}"
        val saved = detail?.imdbId?.let { positions.get(epKey) }
        if (positions.isWatched(epKey)) card.addView(ImageView(this).apply {
            // Bollino «visto»: cerchio bianco con la spunta scura, ben leggibile sopra qualsiasi immagine (anche per gli episodi segnati a mano).
            setImageResource(R.drawable.ic_check)
            imageTintList = android.content.res.ColorStateList.valueOf(0xFF111111.toInt())
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFFFFFFF.toInt()) }
            setPadding(dp(5), dp(5), dp(5), dp(5))
        }, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(12), dp(12), 0) })
        else if (saved != null && saved.durationMs > 0) {
            card.addView(View(this).apply { setBackgroundColor(0xFFFFFFFF.toInt()) },
                FrameLayout.LayoutParams((w * saved.fraction).toInt().coerceAtLeast(dp(6)), dp(4), Gravity.BOTTOM))
        }
    }

    companion object {
        const val EXTRA_TYPE = "type"
        const val EXTRA_ID = "id"
        const val EXTRA_IMDB = "imdb"
        const val EXTRA_PLAY = "riproduci"
        const val EXTRA_LOGO_RECT = "logoRect"
        const val EXTRA_BACKDROP = "backdrop"
        const val EXTRA_LOGO_URL = "logoUrl"
        private const val TAG = "Dettaglio"
    }
}
