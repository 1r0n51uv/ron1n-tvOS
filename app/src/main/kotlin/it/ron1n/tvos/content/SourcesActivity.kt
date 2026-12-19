package it.ron1n.tvos.content

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.ui.GlassDialog
import android.app.Dialog
import kotlinx.coroutines.delay
import it.ron1n.tvos.core.content.AddonStream
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.StreamRank
import it.ron1n.tvos.player.PlayerActivity
import it.ron1n.tvos.ui.GlassFrame
import it.ron1n.tvos.ui.Tv
import android.widget.ImageView
import coil3.load
import it.ron1n.tvos.ui.loadBackdrop
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.glassRound
import it.ron1n.tvos.ui.MenuItem
import it.ron1n.tvos.ui.glassMenu
import it.ron1n.tvos.ui.label
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * Le fonti di un film o di un episodio (ADR 0018): chiede a tutti gli addon insieme, la lista si
 * riempie man mano e resta ordinata (italiano, poi qualità). OK avvia la fonte.
 */
class SourcesActivity : Activity() {

    private val addons: AddonRepository by inject()
    private val sources: SourcesRepository by inject()
    private val content: ContentRepository by inject()
    private val scope = MainScope()
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private var job: Job? = null
    private var title = ""
    private var type = MediaType.MOVIE

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    private lateinit var chips: LinearLayout
    private lateinit var scroll: ScrollView
    private val defaults by lazy { DefaultSources(this) }
    private var defaultName: String? = null
    private var autoTried = false
    private var focusedOnce = false
    private var renderQueued = false
    private var lastRender = 0L
    /** Finché gli addon e i plugin rispondono, in fondo alla lista restano dei segnaposto che luccicano. */
    private var loadingDone = false
    private var all: List<AddonStream> = emptyList()
    /** Il fornitore scelto nei filtri in alto; `null` = tutte le fonti. */
    private var filter: String? = null
    private var chipsFor: List<String> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        type = runCatching { MediaType.valueOf(intent.getStringExtra(EXTRA_TYPE).orEmpty()) }.getOrDefault(MediaType.MOVIE)
        title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val videoId = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty()
        videoIdArg = videoId
        // Prima di disegnare qualunque cosa: con la fonte pronta o la predefinita questa schermata non si vede nemmeno (si passa dritti al player,
        // es. «Continua a guardare» che va a tutto schermo da solo). Fonte pronta (dal player) o fonte predefinita: la selezione si salta del tutto. Si passa subito al player, che mostra il suo caricamento
        // (un'unica schermata di caricamento) e, se la predefinita non c'è o non parte, riapre la lista.
        val tmdbArg = intent.getIntExtra(EXTRA_TMDB_ID, 0)
        val preUrl = intent.getStringExtra(EXTRA_PRE_URL).orEmpty()
        val def = defaults.get(type, tmdbArg)
        if (preUrl.isNotEmpty()) {
            @Suppress("UNCHECKED_CAST")
            val s = AddonStream(addon = intent.getStringExtra(EXTRA_PRE_ADDON).orEmpty(), name = intent.getStringExtra(EXTRA_PRE_ADDON).orEmpty(), title = "", url = preUrl,
                headers = (intent.getSerializableExtra(EXTRA_PRE_HEADERS) as? HashMap<String, String>).orEmpty(),
                subtitleUrls = intent.getStringArrayListExtra(EXTRA_PRE_SUBS).orEmpty(), subtitleLangs = intent.getStringArrayListExtra(EXTRA_PRE_SUBLANGS).orEmpty(),
                audioDelayMs = intent.getIntExtra(EXTRA_PRE_DELAY, 0))
            startPlayer(s, s.url, torrent = false, auto = true, saved = intent.getBooleanExtra(EXTRA_PRE_SAVED, false))
            overridePendingTransition(0, 0); finish(); return
        }
        if (!intent.getBooleanExtra(EXTRA_MANUAL, false) && def != null) {
            startPlayer(null, "", torrent = false, auto = true, resolve = def)
            overridePendingTransition(0, 0); finish(); return
        }
        val dm = resources.displayMetrics
        val safeX = (dm.widthPixels * 130 / 1920f).toInt()
        val safeY = (dm.heightPixels * 72 / 1080f).toInt()
        // Come Nuvio (ADR 0032): sfondo del titolo, logo a sinistra, pannello di vetro con le fonti a destra.
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        val bg = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        root.addView(bg, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(View(this).apply { setBackgroundColor(0x8C000000.toInt()) }, FrameLayout.LayoutParams(MATCH, MATCH))
        // Il vetro del pannello prende i colori dello sfondo del titolo.
        bg.loadBackdrop(intent.getStringExtra(EXTRA_BACKDROP).orEmpty(), scope, gain = 0.38f)

        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
        val logoUrl = intent.getStringExtra(EXTRA_LOGO).orEmpty()
        val logoView = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true; visibility = View.GONE }
        left.addView(logoView, LinearLayout.LayoutParams(dp(360), dp(120)))
        if (logoUrl.isNotEmpty()) { logoView.visibility = View.VISIBLE; logoView.load(logoUrl) }
        // Dal dettaglio il logo già caricato «vola» dalla sua posizione a questa (niente vuoto tra una schermata e l'altra).
        intent.getIntArrayExtra(EXTRA_LOGO_RECT)?.takeIf { it.size == 4 && logoUrl.isNotEmpty() }?.let { r ->
            logoView.alpha = 0f
            logoView.post {
                val loc = IntArray(2).also { logoView.getLocationOnScreen(it) }
                val w = logoView.width.coerceAtLeast(1)
                val k = (r[2].toFloat() / w).coerceIn(0.4f, 2.5f)
                logoView.pivotX = 0f; logoView.pivotY = 0f
                logoView.scaleX = k; logoView.scaleY = k
                logoView.translationX = (r[0] - loc[0]).toFloat(); logoView.translationY = (r[1] - loc[1]).toFloat()
                logoView.alpha = 1f
                logoView.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f).setDuration(420).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            }
        }
        // Il nome in grande resta finché non arriva il logo; da «Continua a guardare» il logo non viene con l'intent e si prende dal dettaglio.
        val logoName = label(intent.getStringExtra(EXTRA_SHOW) ?: title, 34f, bold = true).apply { maxLines = 3; visibility = if (logoUrl.isNotEmpty()) View.GONE else View.VISIBLE }
        left.addView(logoName)
        if (logoUrl.isEmpty()) scope.launch {
            val l = runCatching { content.detail(type, intent.getIntExtra(EXTRA_TMDB_ID, 0)).logo }.getOrDefault("")
            if (l.isNotEmpty()) { shownLogo = l; logoView.visibility = View.VISIBLE; logoView.load(l); logoName.visibility = View.GONE }
        }
        val sn = intent.getIntExtra(EXTRA_SEASON, -1); val en = intent.getIntExtra(EXTRA_EPISODE, -1)
        if (sn >= 0 && en >= 0) {
            val epTitle = intent.getStringExtra(EXTRA_EPISODE_TITLE).orEmpty()
            left.addView(label(getString(R.string.detail_season, sn) + "  ·  " + getString(R.string.detail_episode_n, en), 20f, bold = true), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(14) })
            if (epTitle.isNotEmpty()) left.addView(label(epTitle, 17f, color = Palette.TEXT_DIM).apply { maxLines = 2 }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) })
        } else if (title.contains(" · ")) left.addView(label(title.substringAfter(" · "), 20f, bold = true), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(14) })
        // Sotto il titolo dell'episodio: la sua trama e il voto (come nella card dell'episodio), non il genere della serie.
        if (sn >= 0 && en >= 0) {
            val epDesc = label("", 16f, color = 0xD9F2F4F8.toInt()).apply { maxLines = 7; ellipsize = android.text.TextUtils.TruncateAt.END; visibility = View.GONE }
            // Finché non arriva la trama dell'episodio, al suo posto luccicano dei segnaposto.
            val descSkel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(it.ron1n.tvos.ui.SkeletonView(this@SourcesActivity, 6f), LinearLayout.LayoutParams(dp(110), dp(14)).apply { bottomMargin = dp(12) })
                listOf(380, 380, 300).forEach { w -> addView(it.ron1n.tvos.ui.SkeletonView(this@SourcesActivity, 6f), LinearLayout.LayoutParams(dp(w), dp(14)).apply { bottomMargin = dp(8) }) }
            }
            left.addView(descSkel, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(14) })
            val epRating = it.ron1n.tvos.ui.MetaRow(this, 16f).apply { visibility = View.GONE }
            left.addView(epRating, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(14) })
            left.addView(epDesc, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
            scope.launch {
                val ep = runCatching { content.episodes(intent.getIntExtra(EXTRA_TMDB_ID, 0), sn).firstOrNull { it.number == en } }.getOrNull()
                descSkel.visibility = View.GONE
                if (ep == null) return@launch
                if (ep.rating > 0) { epRating.set(listOf(it.ron1n.tvos.ui.prettyDate(ep.airDate)).filter { d -> d.isNotEmpty() }, "", ep.rating); epRating.visibility = View.VISIBLE }
                if (ep.overview.isNotEmpty()) { epDesc.text = ep.overview; epDesc.visibility = View.VISIBLE }
            }
        }
        // Film: sotto il logo i dati (generi, durata, uscita, voti) e la trama, come per l'episodio di una serie.
        if (sn < 0 || en < 0) {
            val meta = it.ron1n.tvos.ui.MetaRow(this, 16f).apply { visibility = View.GONE }
            val rating = it.ron1n.tvos.ui.MetaRow(this, 16f).apply { visibility = View.GONE }
            val desc = label("", 16f, color = 0xD9F2F4F8.toInt()).apply { maxLines = 7; ellipsize = android.text.TextUtils.TruncateAt.END; visibility = View.GONE }
            val skel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                listOf(260, 180).forEach { w -> addView(it.ron1n.tvos.ui.SkeletonView(this@SourcesActivity, 6f), LinearLayout.LayoutParams(dp(w), dp(14)).apply { bottomMargin = dp(12) }) }
                listOf(380, 380, 300).forEach { w -> addView(it.ron1n.tvos.ui.SkeletonView(this@SourcesActivity, 6f), LinearLayout.LayoutParams(dp(w), dp(14)).apply { bottomMargin = dp(8) }) }
            }
            left.addView(skel, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(16) })
            left.addView(meta, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(16) })
            left.addView(rating, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
            left.addView(desc, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })
            scope.launch {
                val tmdbId = intent.getIntExtra(EXTRA_TMDB_ID, 0)
                val d = if (tmdbId > 0) runCatching { content.detail(type, tmdbId) }.getOrNull() else null
                skel.visibility = View.GONE
                if (d == null) return@launch
                val parts = listOf(d.genres.take(2).joinToString(", "), it.ron1n.tvos.ui.prettyRuntime(d.runtimeMin)).filter { p -> p.isNotEmpty() }
                if (parts.isNotEmpty()) { meta.set(parts); meta.visibility = View.VISIBLE }
                rating.set(listOf(it.ron1n.tvos.ui.prettyDate(d.releaseDate).ifEmpty { d.title.year }).filter { p -> p.isNotEmpty() }, "", d.title.rating, d.certification)
                rating.visibility = View.VISIBLE
                if (d.title.overview.isNotEmpty()) { desc.text = d.title.overview; desc.visibility = View.VISIBLE }
            }
        }
        status = label(getString(R.string.sources_searching), 16f, color = Palette.TEXT_DIM)
        left.addView(status, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(10) })
        // La colonna a sinistra finisce prima del pannello delle fonti (prima era larga il 34% e la trama finiva sotto il vetro).
        val panelW = (dm.widthPixels * 0.56f).toInt()
        root.addView(left, FrameLayout.LayoutParams(dm.widthPixels - 2 * safeX - panelW - dp(40), MATCH, Gravity.START).apply { leftMargin = safeX })

        val panel = GlassFrame(this, 28f, lensDp = 12f).apply { shade = 0xB3000000.toInt() }
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(dp(18), dp(16), dp(18), dp(8)) }
        chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(dp(6), dp(6), dp(6), dp(6)) }
        // In alto i filtri e il pulsante di ricarica (fissi); sotto, in un riquadro a parte che ritaglia, le fonti: scorrendo non finiscono mai sotto i filtri.
        refreshBtn = glassRound(R.drawable.ic_swap, getString(R.string.sources_reload), 38) { reload() }
        spinner = it.ron1n.tvos.player.SpinnerView(this).apply { visibility = View.GONE }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
        top.addView(FrameLayout(this).apply { clipChildren = false; addView(refreshBtn); addView(spinner, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)); setPadding(dp(14), dp(12), dp(14), dp(12)) }, LinearLayout.LayoutParams(dp(78), dp(68)))
        // I filtri scorrono dentro il loro spazio: senza ritaglio, andando a destra, finivano sopra il pulsante di ricarica e il cerchio che gira.
        top.addView(android.widget.HorizontalScrollView(this).apply { isFocusable = false; isHorizontalScrollBarEnabled = false; clipChildren = true; clipToPadding = true
            isHorizontalFadingEdgeEnabled = true; setFadingEdgeLength(dp(28)); addView(chips) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        inner.addView(top)
        // La lista non ritaglia ai suoi margini: la card col focus si ingrandisce e prima ne perdeva bordi e angoli.
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(dp(18), dp(16), dp(18), dp(28)) }
        val box = FrameLayout(this).apply {
            clipChildren = true
            background = GradientDrawable().apply { cornerRadius = dp(20f).toFloat(); setColor(0x33000000) }
            addView(ScrollView(this@SourcesActivity).also { scroll = it }.apply { isFocusable = false; clipChildren = false
                isVerticalScrollBarEnabled = false
                isSmoothScrollingEnabled = true
                addView(list)
            }, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        inner.addView(box, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(8) })
        panel.addView(inner, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(panel, FrameLayout.LayoutParams(panelW, MATCH, Gravity.END).apply { setMargins(0, safeY, safeX, safeY) })
        setContentView(root)
        reload()
    }

    /** Il caricamento a tutto schermo che copre la selezione quando parte una fonte predefinita. */
    private var loader: View? = null
    private lateinit var refreshBtn: View
    private lateinit var spinner: View
    private var videoIdArg = ""

    /** Avvia (o rifà) la ricerca delle fonti: mentre va, il pulsante mostra il cerchio che gira. */
    private fun reload() {
        job?.cancel()
        all = emptyList(); loadingDone = false; filter = null; chipsFor = emptyList()
        showLoading()
        refreshBtn.visibility = View.INVISIBLE; spinner.visibility = View.VISIBLE
        val videoId = videoIdArg
        job = scope.launch {
            addons.refresh()
            var last = emptyList<AddonStream>()
            val tmdb = intent.getIntExtra(EXTRA_TMDB_ID, 0)
            val season = intent.getIntExtra(EXTRA_SEASON, -1).takeIf { it >= 0 }
            val episode = intent.getIntExtra(EXTRA_EPISODE, -1).takeIf { it >= 0 }
            defaultName = defaults.get(type, tmdb)
            // Numero assoluto dell'episodio (serie lunghe: i provider On Demand lo usano al posto di stagione + episodio).
            val absolute = if (season != null && episode != null) content.cachedDetail(type, tmdb)?.seasons?.filter { it.number in 1 until season }?.sumOf { it.episodeCount }?.plus(episode) else null
            val manual = intent.getBooleanExtra(EXTRA_MANUAL, false)
            val title0 = intent.getStringExtra(EXTRA_SHOW) ?: title.substringBefore(" · S")
            // Fonte predefinita: si cerca solo lì, e appena c'è una fonte riproducibile parte (senza lista); se non ne esce nulla si passa alla ricerca completa.
            val def0 = defaultName
            if (!manual && !autoTried && def0 != null) {
                var picked = false
                sources.streams(type, videoId, tmdb, season, episode, title0, intent.getStringExtra(EXTRA_YEAR).orEmpty(), absolute, only = def0).collect { found ->
                    val pick = StreamRank.sorted(found).firstOrNull { s -> s.addon == def0 && StreamRank.playable(s) && !StreamRank.isTorrent(s) }
                    if (pick != null && !picked) { picked = true; autoTried = true; status.text = getString(R.string.sources_default_playing, def0); show(StreamRank.sorted(found)); play(pick, auto = true) }
                }
                if (!picked) loader?.visibility = View.GONE
            } else if (loader != null && autoTried) { /* la fonte pronta sta già partendo */ } else loader?.visibility = View.GONE
            sources.streams(type, videoId, tmdb, season, episode, intent.getStringExtra(EXTRA_SHOW) ?: title.substringBefore(" · S"), intent.getStringExtra(EXTRA_YEAR).orEmpty(), absolute).collect {
                last = it
                // Con una sorgente predefinita si prova solo quella: appena c'è una fonte sua riproducibile parte, senza lista.
                val def = defaultName
                if (!manual && !autoTried && def != null) {
                    val pick = StreamRank.sorted(it).firstOrNull { s -> s.addon == def && StreamRank.playable(s) && !StreamRank.isTorrent(s) }
                    if (pick != null) { autoTried = true; status.text = getString(R.string.sources_default_playing, def); show(StreamRank.sorted(it)); play(pick, auto = true); return@collect }
                }
                show(StreamRank.sorted(it))
            }
            autoTried = true
            loadingDone = true
            refreshBtn.visibility = View.VISIBLE; spinner.visibility = View.GONE
            status.text = if (last.isEmpty()) getString(R.string.sources_none) else ""
            if (all.isEmpty()) { list.removeAllViews(); chips.removeAllViews() } else { renderNow() }
        }
    }

    /** Prima della prima fonte: il pannello è già pieno di righe-segnaposto e di filtri che luccicano, non vuoto. */
    private fun showLoading() {
        chips.removeAllViews()
        listOf(70, 120, 150, 110).forEach { w -> chips.addView(it.ron1n.tvos.ui.SkeletonView(this, 20f), LinearLayout.LayoutParams(dp(w), dp(40)).apply { rightMargin = dp(10) }) }
        list.removeAllViews()
        repeat(7) { list.addView(skeletonRow(), LinearLayout.LayoutParams(MATCH, dp(84)).apply { bottomMargin = dp(8) }) }
    }

    private fun skeletonRow(): View = it.ron1n.tvos.ui.SkeletonView(this, 18f, base = 0x24FFFFFF)

    override fun onResume() {
        super.onResume()
        // Il player è passato al prossimo episodio: questa selezione è di quello di prima, Indietro non deve tornarci.
        if (playerLaunched && PlayerActivity.lastVideoId.let { it != null && it != videoIdArg }) { finish(); overridePendingTransition(0, 0); return }
        // Tornando dal player (errore o Indietro) si vede la selezione, non il caricamento.
        if (playerLaunched) loader?.visibility = View.GONE
    }

    override fun onDestroy() {
        torrentJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun show(streams: List<AddonStream>) {
        // La sorgente predefinita sta prima di tutte (l'ordine delle altre resta quello di prima).
        val def = defaultName
        all = if (def == null) streams else streams.filter { it.addon == def } + streams.filter { it.addon != def }
        status.text = ""
        // Filtri: la preferita (se c'è), «Tutte» e un fornitore per addon/plugin, nell'ordine in cui compaiono.
        val names = streams.map { it.addon }.filter { it.isNotEmpty() }.distinct()
        if (names != chipsFor) {
            chipsFor = names
            chips.removeAllViews()
            val firsts: List<String?> = (if (def != null && def in names) listOf<String?>(FAV) else emptyList()) + listOf<String?>(null)
            (firsts + names).forEach { n ->
                chips.addView(chip(n), LinearLayout.LayoutParams(WRAP, dp(40)).apply { rightMargin = dp(10) })
            }
        }
        // Le fonti arrivano a raffica: la lista si ridisegna al più ogni 700 ms, così le righe non «ballano» mentre si carica.
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastRender > 700) renderNow()
        else if (!renderQueued) { renderQueued = true; list.postDelayed({ renderQueued = false; renderNow() }, 700) }
    }

    private fun renderNow() { lastRender = android.os.SystemClock.uptimeMillis(); renderList() }

    private fun chip(name: String?): View {
        val text = if (name == FAV) getString(R.string.sources_favorite) else name ?: getString(R.string.sources_all)
        val v = label(text, 15f, bold = true).apply { gravity = Gravity.CENTER; setPadding(dp(18), 0, dp(18), 0); setSingleLine(); setShadowLayer(0f, 0f, 0f, 0) }
        fun paint(focused: Boolean) {
            val selected = filter == name
            v.background = GradientDrawable().apply { cornerRadius = dp(20f).toFloat(); setColor(if (focused) Tv.FOCUS_FILL else if (selected) 0x40FFFFFF else 0x14FFFFFF) }
            v.setTextColor(if (focused) Tv.DARK else Palette.TEXT)
        }
        v.tag = "chip"
        paint(false)
        // Solo ingrandito, senza alzarlo (translationZ): un filtro «alzato» si disegnava sopra il pulsante di ricarica e sopra i
        // filtri vicini mentre la fila scorreva in orizzontale.
        v.isFocusable = true; v.isFocusableInTouchMode = false
        v.setOnFocusChangeListener { x, has ->
            x.animate().scaleX(if (has) 1.06f else 1f).scaleY(if (has) 1.06f else 1f).setDuration(140).start()
            paint(has)
        }
        v.setOnClickListener {
            filter = name
            (0 until chips.childCount).forEach { i -> chips.getChildAt(i).let { c -> c.onFocusChangeListener?.onFocusChange(c, c.hasFocus()) } }
            renderList()
            list.getChildAt(0)?.requestFocus()
        }
        return v
    }

    /** Le righe già costruite, per fonte: si riusano a ogni aggiornamento (prima la lista si svuotava e ricostruiva, e la card col focus tremolava). */
    private val rowViews = HashMap<String, View>()
    private fun keyOf(s: AddonStream) = "${s.addon}|${s.name}|${s.title}|${s.url}"

    private fun renderList() {
        val chipFocused = chips.hasFocus()
        val focusedRow = (0 until list.childCount).map { list.getChildAt(it) }.firstOrNull { it.hasFocus() }
        val wanted = all.filter { filter == null || (if (filter == FAV) it.addon == defaultName else it.addon == filter) }
        val views = wanted.map { s -> rowViews.getOrPut(keyOf(s)) { row(s) } }
        // Finché la ricerca non è finita, senza fonti restano i segnaposto (prima per un attimo il pannello restava vuoto).
        if (views.isEmpty() && !loadingDone) return
        // Le righe tolte dalla lista (segnaposto, altro filtro) vanno via; quelle che restano non si staccano se non serve.
        (0 until list.childCount).map { list.getChildAt(it) }.filter { it !in views }.forEach { list.removeView(it) }
        views.forEachIndexed { i, v ->
            if (list.getChildAt(i) === v) return@forEachIndexed
            (v.parent as? android.view.ViewGroup)?.removeView(v)
            list.addView(v, i, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
        }
        // Il focus resta sulla stessa fonte (non sulla stessa posizione); la prima volta va sulla migliore.
        if (!chipFocused && list.childCount > 0 && list.getChildAt(0).isFocusable) {
            if (focusedRow != null && focusedRow.parent === list) { if (!focusedRow.hasFocus()) focusedRow.requestFocus() }
            // Appena c'è la prima fonte vera prende il focus (prima solo a ricerca finita: per 20-30 s la schermata restava senza focus).
            else if (!focusedOnce && (loadingDone || currentFocus == null)) { focusedOnce = true; list.getChildAt(0)?.requestFocus() }
        }
    }

    /** Fonte come in Nuvio: nome, dettagli e fornitore, senza cornice; col focus diventa bianca. */
    private fun row(s: AddonStream): View {
        val q = StreamRank.quality(s)
        val badges = listOfNotNull(q.label.ifEmpty { null }, if (StreamRank.italian(s)) "ITA" else null, if (!StreamRank.playable(s)) getString(R.string.sources_torrent) else null)
        val name = label(s.name.ifEmpty { s.addon }, 17f, bold = true).apply { maxLines = 2; setShadowLayer(0f, 0f, 0f, 0) }
        val badge = label(badges.joinToString("  ·  "), 14f, bold = true, color = Palette.ACCENT).apply { maxLines = 1; setShadowLayer(0f, 0f, 0f, 0); gravity = Gravity.END }
        // Come Nuvio: sotto la qualità il peso del file.
        val sizeText = it.ron1n.tvos.core.content.StreamSize.label(s)
        val size = label(sizeText, 13f, bold = true, color = Palette.TEXT_DIM).apply { maxLines = 1; setShadowLayer(0f, 0f, 0f, 0); gravity = Gravity.END }
        // Tutte le righe che la fonte dà (prima al più 4: le fonti On Demand e alcuni addon ne perdevano metà).
        // Righe ripetute (alcuni addon ripetono la stessa informazione) una volta sola.
        val details = label(s.title.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n"), 14f, color = Palette.TEXT_DIM).apply { maxLines = 12; setShadowLayer(0f, 0f, 0f, 0) }
        val provider = label(s.addon, 12f, color = Palette.TEXT_DIM).apply { maxLines = 1; setShadowLayer(0f, 0f, 0f, 0) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(14))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(name, LinearLayout.LayoutParams(0, WRAP, 1f))
                if (badges.isNotEmpty() || sizeText.isNotEmpty()) addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                    if (badges.isNotEmpty()) addView(badge, LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.END })
                    if (sizeText.isNotEmpty()) addView(size, LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.END; topMargin = dp(2) })
                }, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(12) })
            })
            if (s.title.isNotEmpty()) addView(details, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
            addView(provider, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
        }
        fun paint(focused: Boolean) {
            card.background = GradientDrawable().apply { cornerRadius = dp(18f).toFloat(); setColor(if (focused) Tv.FOCUS_FILL else 0x26FFFFFF) }
            name.setTextColor(Tv.ink(focused))
            details.setTextColor(if (focused) 0xB3101218.toInt() else Palette.TEXT_DIM)
            provider.setTextColor(if (focused) 0x99101218.toInt() else Palette.TEXT_DIM)
            badge.setTextColor(if (focused) 0xFF0A5BD3.toInt() else Palette.ACCENT)
            size.setTextColor(if (focused) 0xB3101218.toInt() else Palette.TEXT_DIM)
        }
        paint(false)
        card.alpha = if (StreamRank.playable(s)) 1f else 0.55f
        card.contentDescription = "${s.name} ${s.title}"
        card.focusScale(1.02f)
        val prev = card.onFocusChangeListener
        card.setOnFocusChangeListener { v, has ->
            prev?.onFocusChange(v, has); paint(has)
            // La riga col focus resta al centro del pannello: scorrendo non finisce sotto i bordi.
            if (has) scroll.smoothScrollTo(0, (v.top - (scroll.height - v.height) / 2).coerceAtLeast(0))
        }
        card.setOnClickListener { play(s) }
        card.setOnLongClickListener {
            val isDef = defaultName == s.addon
            glassMenu(s.name.ifEmpty { s.addon }, s.addon, listOf(
                MenuItem(getString(R.string.episodes_play), R.drawable.ic_play) { play(s) },
                MenuItem(getString(if (isDef) R.string.default_source_clear else R.string.default_source_set, s.addon), R.drawable.ic_check) {
                    val tmdb = intent.getIntExtra(EXTRA_TMDB_ID, 0)
                    if (isDef) { defaults.clear(type, tmdb); defaultName = null } else { defaults.set(type, tmdb, s.addon); defaultName = s.addon }
                    chipsFor = emptyList(); show(all)
                },
            ))
            true
        }
        return card
    }

    private val torrent: it.ron1n.tvos.core.torrent.TorrentEngine by inject()
    private var torrentJob: Job? = null

    /** Il caricamento del torrent a tutto schermo (come Nuvio): il logo grigio si colora man mano; Indietro lo annulla. */
    private var torrentLoading: it.ron1n.tvos.player.LoadingView? = null
    /** Il logo arrivato dal dettaglio (da «Continua a guardare» non c'è nell'intent). */
    private var shownLogo = ""

    private fun hideTorrentLoading() { torrentLoading?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }; torrentLoading = null }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (torrentLoading != null && event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP) { torrentJob?.cancel(); scope.launch { runCatching { torrent.stopAndClear() } }; hideTorrentLoading() }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** Avvia un torrent: schermata col logo che si colora, peer e velocità; dopo 30 s senza partire chiede se aspettare o cambiare fonte (ADR 0022). */
    private fun playTorrent(s: AddonStream) {
        torrentJob?.cancel()
        val shownTitle = status.text
        hideTorrentLoading()
        val lv = it.ron1n.tvos.player.LoadingView(this).apply {
            setFillMode(true)
            setArt(intent.getStringExtra(EXTRA_BACKDROP).orEmpty(), intent.getStringExtra(EXTRA_LOGO).orEmpty().ifEmpty { shownLogo }, intent.getStringExtra(EXTRA_SHOW) ?: title)
            setStatus(getString(R.string.torrent_connecting))
            isClickable = true; isFocusable = true
        }
        (window.decorView as android.view.ViewGroup).addView(lv, android.view.ViewGroup.LayoutParams(MATCH, MATCH))
        lv.requestFocus()
        torrentLoading = lv
        val started = android.os.SystemClock.uptimeMillis()
        torrentJob = scope.launch {
            val watcher = launch {
                // Avanzamento stimato: fino a metà col tempo (metadati, peer), poi con i primi MB scaricati; il resto lo fa il player col buffer.
                launch { while (true) { lv.setProgress(TorrentFill.byTime(android.os.SystemClock.uptimeMillis() - started)); delay(500) } }
                torrent.stats.collect { st ->
                    status.text = getString(R.string.torrent_loading, st.peers, st.downloadBps / 1024)
                    lv.setStatus(getString(R.string.torrent_loading, st.peers, st.downloadBps / 1024))
                    lv.setProgress(TorrentFill.byBytes(st.downloadedBytes))
                }
            }
            val asker = launch {
                delay(30_000)
                if (!isFinishing) GlassDialog.Builder(this@SourcesActivity).setTitle(R.string.torrent_slow)
                    .setPositiveButton(R.string.torrent_wait, null)
                    .setNegativeButton(R.string.torrent_change) { _, _ -> torrentJob?.cancel(); scope.launch { torrent.stopAndClear() }; status.text = shownTitle }
                    .show()
            }
            val url = runCatching { torrent.start(s.infoHash, s.fileIdx, null) }.onFailure { e -> if (e !is kotlinx.coroutines.CancellationException) status.text = getString(R.string.torrent_failed) }.getOrNull()
            watcher.cancel(); asker.cancel()
            if (url != null) {
                status.text = shownTitle
                lv.setProgress(TorrentFill.READY)
                startPlayer(s, url, torrent = true)
                overridePendingTransition(0, 0)
                // Il player riprende la stessa schermata dallo stesso punto: questa si toglie quando non si vede più.
                lv.postDelayed({ hideTorrentLoading() }, 1500)
            } else hideTorrentLoading()
        }
    }

    private fun play(s: AddonStream, auto: Boolean = false) {
        if (!StreamRank.playable(s)) return
        if (StreamRank.isTorrent(s)) return playTorrent(s)
        startPlayer(s, s.url, torrent = false, auto = auto)
    }

    private var playerLaunched = false

    private fun startPlayer(s: AddonStream?, url: String, torrent: Boolean, auto: Boolean = false, resolve: String? = null, saved: Boolean = false) {
        playerLaunched = true
        startActivity(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_URL, url).putExtra(PlayerActivity.EXTRA_TORRENT, torrent).putExtra(PlayerActivity.EXTRA_TITLE, title)
            .putExtra(PlayerActivity.EXTRA_HEADERS, HashMap(s?.headers.orEmpty())).putExtra(PlayerActivity.EXTRA_DEFAULT_TRY, auto).putExtra(PlayerActivity.EXTRA_SAVED_SOURCE, saved)
            .putExtra(PlayerActivity.EXTRA_KEY, intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty())
            .putExtra(PlayerActivity.EXTRA_VIDEO_ID, intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty())
            .putExtra(PlayerActivity.EXTRA_TYPE, type.name)
            .putExtra(PlayerActivity.EXTRA_TMDB_ID, intent.getIntExtra(EXTRA_TMDB_ID, 0))
            .putExtra(PlayerActivity.EXTRA_SEASON, intent.getIntExtra(EXTRA_SEASON, -1))
            .putExtra(PlayerActivity.EXTRA_EPISODE, intent.getIntExtra(EXTRA_EPISODE, -1))
            .putExtra(PlayerActivity.EXTRA_SHOW, intent.getStringExtra(EXTRA_SHOW) ?: title)
            .putExtra(PlayerActivity.EXTRA_BACKDROP, intent.getStringExtra(EXTRA_BACKDROP).orEmpty())
            .putExtra(PlayerActivity.EXTRA_ADDON, s?.addon.orEmpty()).putExtra(PlayerActivity.EXTRA_RESOLVE, resolve)
            .putExtra(PlayerActivity.EXTRA_QUALITY, (s?.let { StreamRank.quality(it) } ?: StreamRank.Quality.UNKNOWN).name)
            .putExtra(PlayerActivity.EXTRA_FROM_SOURCES, true).putExtra(PlayerActivity.EXTRA_START_MS, intent.getLongExtra(EXTRA_PRE_START, -1L)).putExtra(PlayerActivity.EXTRA_LOGO, intent.getStringExtra(EXTRA_LOGO).orEmpty().ifEmpty { shownLogo })
            .putExtra(PlayerActivity.EXTRA_AUDIO_DELAY, s?.audioDelayMs ?: 0).putExtra(PlayerActivity.EXTRA_AUDIO_DELAY_LANG, s?.audioDelayLanguage.orEmpty())
            .putStringArrayListExtra(PlayerActivity.EXTRA_SUBTITLES, ArrayList(s?.subtitleUrls.orEmpty())).putStringArrayListExtra(PlayerActivity.EXTRA_SUBTITLE_LANGS, ArrayList(s?.subtitleLangs.orEmpty())))
    }

    companion object {
        const val FAV = "\u0000fav"
        const val EXTRA_TYPE = "type"
        const val EXTRA_TITLE = "title"
        const val EXTRA_VIDEO_ID = "videoId"
        const val EXTRA_TMDB_ID = "tmdbId"
        const val EXTRA_SEASON = "season"
        const val EXTRA_EPISODE = "episode"
        const val EXTRA_SHOW = "show"
        const val EXTRA_YEAR = "year"
        const val EXTRA_BACKDROP = "backdrop"
        const val EXTRA_LOGO = "logo"
        const val EXTRA_EPISODE_TITLE = "episodeTitle"
        const val EXTRA_LOGO_URL = "logoUrl"
        /** La fonte già pronta del prossimo episodio (dal player): parte subito, senza aspettare la ricerca. */
        const val EXTRA_PRE_URL = "preUrl"; const val EXTRA_PRE_ADDON = "preAddon"; const val EXTRA_PRE_HEADERS = "preHeaders"
        const val EXTRA_PRE_SUBS = "preSubs"; const val EXTRA_PRE_SUBLANGS = "preSubLangs"; const val EXTRA_PRE_DELAY = "preDelay"
        /** La fonte pronta è quella salvata in «Continua a guardare» (può essere scaduta). */
        const val EXTRA_PRE_SAVED = "preSaved"
        /** Il punto da cui riprendere (ms) quando si arriva dall'anteprima dell'hero, al posto di quello salvato. */
        const val EXTRA_PRE_START = "preStart"
        /** Dove stava il logo nella schermata di prima (x, y, larghezza, altezza in pixel): il logo si sposta da lì. */
        const val EXTRA_LOGO_RECT = "logoRect"
        /** Ignora la sorgente predefinita e mostra sempre la lista («Riproduci manualmente»). */
        const val EXTRA_MANUAL = "manual"
    }
}

/** Quanto colorare il logo mentre un torrent si prepara (stima: il motore non dice quanto manca). */
object TorrentFill {
    /** Pronto da riprodurre: il resto (fino a 1) lo colora il player mentre riempie il buffer. */
    const val READY = 0.8f
    /** Col solo tempo si arriva al più a metà (metadati e primi peer). */
    fun byTime(ms: Long): Float = (0.5f * (1f - kotlin.math.exp(-ms / 9000f)))
    /** Con i primi 12 MB scaricati da metà a [READY]. */
    fun byBytes(bytes: Long): Float = if (bytes <= 0) 0f else 0.5f + (READY - 0.5f) * (bytes / (12f * 1024 * 1024)).coerceAtMost(1f)
}
