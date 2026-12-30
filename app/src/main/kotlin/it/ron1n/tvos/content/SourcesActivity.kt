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
import it.ron1n.tvos.core.content.AddonStream
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.SourcesUpdate
import it.ron1n.tvos.core.content.StreamRank
import it.ron1n.tvos.player.PlayerActivity
import it.ron1n.tvos.player.WatchEntry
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
 * Le fonti di un film o di un episodio (ADR 0018): a sinistra del pannello tutti i fornitori interrogati, da subito e ognuno col suo
 * caricamento; a destra le sorgenti di quello scelto, ordinate (italiano, poi qualità). OK su una sorgente la avvia.
 */
class SourcesActivity : Activity() {

    private val addons: AddonRepository by inject()
    private val sources: SourcesRepository by inject()
    private val content: ContentRepository by inject()
    private val search by lazy { SourcesSearch(addons, sources, content) }
    private val scope = MainScope()
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private var job: Job? = null
    private var title = ""
    private var type = MediaType.MOVIE

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    /** Le voci a sinistra: «Tutte» e un fornitore per riga. */
    private lateinit var names: LinearLayout
    private lateinit var nameScroll: ScrollView
    private lateinit var scroll: ScrollView
    private val defaults by lazy { DefaultSources(this) }
    private var defaultName: String? = null
    private var renderQueued = false
    private var lastRender = 0L
    private var all: List<AddonStream> = emptyList()
    /** L'ultimo aggiornamento della ricerca: chi è stato interrogato, chi non ha ancora risposto, chi ha già sorgenti. */
    private var progress = SourcesUpdate(emptyList(), emptySet(), emptyList())
    private val pending get() = progress.pending
    /** Il fornitore scelto a sinistra; `null` = tutte le fonti. */
    private var filter: String? = null
    /** Le voci già costruite a sinistra, per nome (`null` = «Tutte»). */
    private val nameViews = LinkedHashMap<String?, NameRow>()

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
        val last = WatchEntry.fromText(intent.getStringExtra(EXTRA_LAST))
        if (preUrl.isNotEmpty()) {
            @Suppress("UNCHECKED_CAST")
            val preAddon = intent.getStringExtra(EXTRA_PRE_ADDON).orEmpty()
            // Nome e descrizione della fonte salvata: servono a ritrovarla se l'indirizzo è scaduto, e si salvano di nuovo.
            val label = last?.label.orEmpty()
            val s = AddonStream(addon = preAddon, name = label.substringBefore('|').ifEmpty { preAddon }, title = label.substringAfter('|', ""), url = preUrl,
                headers = (intent.getSerializableExtra(EXTRA_PRE_HEADERS) as? HashMap<String, String>).orEmpty(),
                subtitleUrls = intent.getStringArrayListExtra(EXTRA_PRE_SUBS).orEmpty(), subtitleLangs = intent.getStringArrayListExtra(EXTRA_PRE_SUBLANGS).orEmpty(),
                audioDelayMs = intent.getIntExtra(EXTRA_PRE_DELAY, 0))
            startPlayer(s, s.url, torrent = false, auto = true, saved = intent.getBooleanExtra(EXTRA_PRE_SAVED, false))
            overridePendingTransition(0, 0); finish(); return
        }
        // Senza predefinita, da «Continua a guardare»: il fornitore dell'ultima fonte riprodotta.
        val resolve = def ?: last?.addon?.ifEmpty { null }
        if (!intent.getBooleanExtra(EXTRA_MANUAL, false) && resolve != null) {
            startPlayer(null, "", torrent = false, auto = true, resolve = resolve)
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
        // A sinistra i fornitori, con sopra il pulsante di ricarica; a destra, in un riquadro a parte che ritaglia, le sorgenti di quello scelto.
        refreshBtn = glassRound(R.drawable.ic_swap, getString(R.string.sources_reload), 38) { reload() }
        inner.addView(FrameLayout(this).apply { clipChildren = false; clipToPadding = false; setPadding(dp(14), dp(4), dp(14), dp(10)); addView(refreshBtn) }, LinearLayout.LayoutParams(WRAP, WRAP))
        fun column(l: LinearLayout, s: ScrollView) = FrameLayout(this).apply {
            clipChildren = true
            addView(s.apply { isFocusable = false; clipChildren = false; isVerticalScrollBarEnabled = false; isSmoothScrollingEnabled = true; addView(l) }, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(dp(6), dp(4), dp(6), dp(24)) }
        nameScroll = ScrollView(this)
        // La lista non ritaglia ai suoi margini: la card col focus si ingrandisce e prima ne perdeva bordi e angoli.
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(dp(12), dp(12), dp(12), dp(28)) }
        scroll = ScrollView(this)
        val columns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
        columns.addView(column(names, nameScroll), LinearLayout.LayoutParams(dp(178), MATCH).apply { rightMargin = dp(8) })
        columns.addView(column(list, scroll).apply { background = GradientDrawable().apply { cornerRadius = dp(20f).toFloat(); setColor(0x33000000) } }, LinearLayout.LayoutParams(0, MATCH, 1f))
        inner.addView(columns, LinearLayout.LayoutParams(MATCH, 0, 1f))
        panel.addView(inner, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(panel, FrameLayout.LayoutParams(panelW, MATCH, Gravity.END).apply { setMargins(0, safeY, safeX, safeY) })
        setContentView(root)
        reload()
    }

    private lateinit var refreshBtn: View
    private var videoIdArg = ""

    /** Avvia (o rifà) la ricerca: i fornitori si vedono tutti subito, col cerchio che gira finché non rispondono. */
    private fun reload() {
        job?.cancel()
        val tmdb = intent.getIntExtra(EXTRA_TMDB_ID, 0)
        val query = SourcesQuery(type, videoIdArg, tmdb, intent.getIntExtra(EXTRA_SEASON, -1).takeIf { it >= 0 }, intent.getIntExtra(EXTRA_EPISODE, -1).takeIf { it >= 0 },
            intent.getStringExtra(EXTRA_SHOW) ?: title.substringBefore(" · S"), intent.getStringExtra(EXTRA_YEAR).orEmpty())
        defaultName = defaults.get(type, tmdb)
        all = emptyList(); rowViews.clear()
        status.text = getString(R.string.sources_searching)
        val asked = search.providers(query)
        progress = SourcesUpdate(asked, asked.toSet(), emptyList())
        showNames()
        renderNow()
        // Il focus parte da sinistra e da lì non si muove da solo: né quando arrivano le sorgenti, né quando un altro fornitore finisce prima.
        nameViews[filter]?.view?.requestFocus()
        job = scope.launch {
            search.updates(query).collect { show(it) }
            progress = progress.copy(pending = emptySet())
            showNames()
            status.text = if (all.isEmpty()) getString(R.string.sources_none) else ""
            renderNow()
        }
    }

    private fun skeletonRow(): View = it.ron1n.tvos.ui.SkeletonView(this, 18f, base = 0x24FFFFFF)

    override fun onResume() {
        super.onResume()
        // Il player è passato al prossimo episodio: questa selezione è di quello di prima, Indietro non deve tornarci.
        if (playerLaunched && PlayerActivity.lastVideoId.let { it != null && it != videoIdArg }) { finish(); overridePendingTransition(0, 0); return }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun show(u: SourcesUpdate) {
        all = SourcesSearch.defaultFirst(u.streams, defaultName)
        progress = u
        if (all.isNotEmpty()) status.text = ""
        showNames()
        // Le fonti arrivano a raffica: la lista si ridisegna al più ogni 700 ms, così le righe non «ballano» mentre si carica.
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastRender > 700) renderNow()
        else if (!renderQueued) { renderQueued = true; list.postDelayed({ renderQueued = false; renderNow() }, 700) }
    }

    private fun renderNow() { list.removeCallbacks(renderPicked); lastRender = android.os.SystemClock.uptimeMillis(); renderList() }

    /** Una voce a sinistra: il nome e, a destra, il cerchio mentre cerca o quante sorgenti ha trovato. */
    private inner class NameRow(val name: String?) {
        private val text = label(name ?: getString(R.string.sources_all), 16f, bold = true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setShadowLayer(0f, 0f, 0f, 0) }
        private val note = label(getString(R.string.sources_favorite), 12f, color = Palette.TEXT_DIM).apply { setSingleLine(); setShadowLayer(0f, 0f, 0f, 0) }
        private val count = label("", 14f, bold = true, color = Palette.TEXT_DIM).apply { setSingleLine(); setShadowLayer(0f, 0f, 0f, 0) }
        private val spinner = it.ron1n.tvos.player.SpinnerView(this@SourcesActivity)
        private val dark = android.graphics.Paint().apply { colorFilter = android.graphics.PorterDuffColorFilter(Tv.DARK, android.graphics.PorterDuff.Mode.SRC_IN) }
        val view = LinearLayout(this@SourcesActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(14), dp(9), dp(12), dp(9))
            addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; addView(text, LinearLayout.LayoutParams(MATCH, WRAP)); addView(note, LinearLayout.LayoutParams(MATCH, WRAP)) }, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(count, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(8) })
            addView(spinner, LinearLayout.LayoutParams(dp(20), dp(20)).apply { leftMargin = dp(8) })
            isFocusable = true; isFocusableInTouchMode = false
            setOnFocusChangeListener { v, has ->
                v.animate().scaleX(if (has) 1.03f else 1f).scaleY(if (has) 1.03f else 1f).setDuration(140).start()
                if (has) { pick(name); centerName(v) }
                paint()
            }
            // Come →: si entra nelle sorgenti, se ci sono; mentre carica si resta qui.
            setOnClickListener { enterList() }
        }

        fun paint() {
            val has = view.hasFocus()
            val n = if (name == null) all.size else all.count { it.addon == name }
            val loading = if (name == null) pending.isNotEmpty() else name in pending
            view.background = GradientDrawable().apply { cornerRadius = dp(16f).toFloat(); setColor(if (has) Tv.FOCUS_FILL else if (filter == name) 0x40FFFFFF else 0x14FFFFFF) }
            text.setTextColor(Tv.ink(has))
            listOf(note, count).forEach { it.setTextColor(if (has) 0xB3101218.toInt() else Palette.TEXT_DIM) }
            note.visibility = if (name != null && name == defaultName) View.VISIBLE else View.GONE
            spinner.visibility = if (loading) View.VISIBLE else View.GONE
            // Il cerchio è bianco: sulla voce col focus, bianca, si tinge di scuro.
            spinner.setLayerType(if (has) View.LAYER_TYPE_HARDWARE else View.LAYER_TYPE_NONE, if (has) dark else null)
            count.text = if (n > 0 || !loading) n.toString() else ""
            view.alpha = if (n == 0 && !loading && !has) 0.55f else 1f
            view.contentDescription = "${text.text} ${count.text}"
        }
    }

    private fun centerName(v: View) = nameScroll.smoothScrollTo(0, (v.top - (nameScroll.height - v.height) / 2).coerceAtLeast(0))

    private fun paintNames() = nameViews.values.forEach { it.paint() }

    /**
     * «Tutte», poi i fornitori con sorgenti, uno dopo l'altro come arrivano (il predefinito per primo); in fondo chi cerca ancora e chi non ha
     * trovato niente. Il focus segue la sua voce: quella non si stacca mai, si spostano le altre.
     */
    private fun showNames() = settle {
        val order = listOf<String?>(null) + progress.ordered(defaultName)
        var moved = false
        if (filter !in order) filter = null
        nameViews.keys.toList().filter { it !in order }.forEach { k -> nameViews.remove(k)?.let { names.removeView(it.view) } }
        order.forEachIndexed { i, n ->
            val v = nameViews.getOrPut(n) { NameRow(n) }.view
            if (names.getChildAt(i) === v) return@forEachIndexed
            moved = true
            if (v.hasFocus()) {
                // Sale lei: quelle davanti passano in coda e i prossimi giri le rimettono in ordine.
                while (names.getChildAt(i) !== v) { val o = names.getChildAt(i); names.removeViewAt(i); names.addView(o) }
                return@forEachIndexed
            }
            (v.parent as? android.view.ViewGroup)?.removeView(v)
            names.addView(v, i, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(6) })
        }
        paintNames()
        if (moved) names.focusedChild?.let { v -> names.post { if (v.hasFocus()) centerName(v) } }
    }

    /** Il fornitore le cui sorgenti sono a destra adesso (resta indietro di un attimo rispetto a [filter]). */
    private var shown: String? = null
    /** Spostando una riga col focus, Android lo dà per un attimo a un'altra voce: in quel momento non vale come scelta. */
    private var settling = false
    private inline fun settle(block: () -> Unit) { val was = settling; settling = true; try { block() } finally { settling = was } }

    private val renderPicked = Runnable { renderNow() }

    /** Sceglie un fornitore: le sue sorgenti a destra. Scorrendo in fretta l'elenco si disegna solo dove ci si ferma. */
    private fun pick(name: String?) {
        if (settling || filter == name) return
        filter = name
        paintNames()
        list.removeCallbacks(renderPicked); list.postDelayed(renderPicked, 80)
    }

    /** Il focus passa alle sorgenti del fornitore scelto; se non ce ne sono (ancora) resta dov'è. */
    private fun enterList() {
        if (shown != filter) renderPicked.run()
        (0 until list.childCount).map { list.getChildAt(it) }.firstOrNull { it.isFocusable }?.requestFocus()
    }

    /** Le righe già costruite, per fonte: si riusano a ogni aggiornamento (prima la lista si svuotava e ricostruiva, e la card col focus tremolava). */
    private val rowViews = HashMap<String, View>()

    private fun renderList() = settle {
        if (shown != filter) scroll.scrollTo(0, 0)
        shown = filter
        val focused = (0 until list.childCount).map { list.getChildAt(it) }.firstOrNull { it.hasFocus() }
        val wanted = all.filter { filter == null || it.addon == filter }.distinctBy { SourcesSearch.keyOf(it) }
        val loading = if (filter == null) pending.isNotEmpty() else filter in pending
        // Senza sorgenti: segnaposto finché il fornitore sta cercando, poi una riga che lo dice.
        if (wanted.isEmpty()) {
            list.removeAllViews()
            if (loading) repeat(6) { list.addView(skeletonRow(), LinearLayout.LayoutParams(MATCH, dp(84)).apply { bottomMargin = dp(8) }) }
            else list.addView(label(getString(R.string.sources_none), 16f, color = Palette.TEXT_DIM).apply { setPadding(dp(8), dp(12), dp(8), 0) }, LinearLayout.LayoutParams(MATCH, WRAP))
            if (focused != null) nameViews[filter]?.view?.requestFocus()
            return@settle
        }
        val views = wanted.map { s -> rowViews.getOrPut(SourcesSearch.keyOf(s)) { row(s) } }
        val keep = views.toHashSet()
        // Le righe tolte dalla lista (segnaposto, altro fornitore) vanno via; quelle che restano non si staccano se non serve.
        (0 until list.childCount).map { list.getChildAt(it) }.filter { it !in keep }.forEach { list.removeView(it) }
        views.forEachIndexed { i, v ->
            if (list.getChildAt(i) === v) return@forEachIndexed
            (v.parent as? android.view.ViewGroup)?.removeView(v)
            list.addView(v, i, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
        }
        // Il focus resta sulla stessa sorgente (non sulla stessa posizione), al centro anche quando ne arrivano altre sopra.
        if (focused != null) {
            val target = if (focused.parent === list) focused else list.getChildAt(0)
            if (!target.hasFocus()) target.requestFocus()
            list.post { if (target.hasFocus()) center(target) }
        }
    }

    private fun center(v: View) = scroll.smoothScrollTo(0, (v.top - (scroll.height - v.height) / 2).coerceAtLeast(0))

    /** ← e → passano tra le due colonne: ← torna sempre al fornitore scelto, non a quello alla stessa altezza; su e giù restano nella colonna. */
    private fun moveBetween(e: android.view.KeyEvent): Boolean {
        if (e.action != android.view.KeyEvent.ACTION_DOWN || !::names.isInitialized) return false
        val row = (0 until list.childCount).firstOrNull { list.getChildAt(it).hasFocus() }
        return when (e.keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> if (row != null) { nameViews[filter]?.view?.requestFocus(); true } else names.hasFocus()
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> if (names.hasFocus()) { enterList(); true } else row != null
            android.view.KeyEvent.KEYCODE_DPAD_UP -> row == 0
            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> if (refreshBtn.hasFocus()) { nameViews[filter]?.view?.requestFocus(); true }
                else row == list.childCount - 1 || (names.hasFocus() && names.getChildAt(names.childCount - 1).hasFocus())
            else -> false
        }
    }

    /** Fonte come in Nuvio: nome, dettagli e fornitore, senza cornice; col focus diventa bianca. */
    private fun row(s: AddonStream): View {
        val badges = SourcesSearch.badges(this, s)
        val name = label(s.name.ifEmpty { s.addon }, 17f, bold = true).apply { maxLines = 2; setShadowLayer(0f, 0f, 0f, 0) }
        val badge = label(badges, 14f, bold = true, color = Palette.ACCENT).apply { maxLines = 1; setShadowLayer(0f, 0f, 0f, 0); gravity = Gravity.END }
        // Come Nuvio: sotto la qualità il peso del file.
        val sizeText = SourcesSearch.size(s)
        val size = label(sizeText, 13f, bold = true, color = Palette.TEXT_DIM).apply { maxLines = 1; setShadowLayer(0f, 0f, 0f, 0); gravity = Gravity.END }
        // Tutte le righe che la fonte dà (prima al più 4: le fonti On Demand e alcuni addon ne perdevano metà).
        val details = label(SourcesSearch.details(s), 14f, color = Palette.TEXT_DIM).apply { maxLines = 12; setShadowLayer(0f, 0f, 0f, 0) }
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
            if (has) center(v)
        }
        card.setOnClickListener { play(s) }
        card.setOnLongClickListener {
            val isDef = defaultName == s.addon
            glassMenu(s.name.ifEmpty { s.addon }, s.addon, listOf(
                MenuItem(getString(R.string.episodes_play), R.drawable.ic_play) { play(s) },
                MenuItem(getString(if (isDef) R.string.default_source_clear else R.string.default_source_set, s.addon), R.drawable.ic_check) {
                    val tmdb = intent.getIntExtra(EXTRA_TMDB_ID, 0)
                    if (isDef) { defaults.clear(type, tmdb); defaultName = null } else { defaults.set(type, tmdb, s.addon); defaultName = s.addon }
                    all = SourcesSearch.defaultFirst(StreamRank.sorted(all), defaultName)
                    showNames(); renderNow()
                },
            ))
            true
        }
        return card
    }

    private val torrent: it.ron1n.tvos.core.torrent.TorrentEngine by inject()
    private val torrents by lazy { TorrentStarter(this, scope, torrent) }

    /** Il logo arrivato dal dettaglio (da «Continua a guardare» non c'è nell'intent). */
    private var shownLogo = ""

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean = torrents.handleBack(event) || moveBetween(event) || super.dispatchKeyEvent(event)

    /** Avvia un torrent (vedi [TorrentStarter]), poi il player. */
    private fun playTorrent(s: AddonStream) {
        torrents.start(s, intent.getStringExtra(EXTRA_BACKDROP).orEmpty(), intent.getStringExtra(EXTRA_LOGO).orEmpty().ifEmpty { shownLogo }, intent.getStringExtra(EXTRA_SHOW) ?: title,
            onReady = { url ->
                startPlayer(s, url, torrent = true)
                overridePendingTransition(0, 0)
                // Il player riprende la stessa schermata dallo stesso punto: questa si toglie quando non si vede più.
                list.postDelayed({ torrents.hide() }, 1500)
            },
            onEnd = { failed -> if (failed) status.text = getString(R.string.torrent_failed) })
    }

    private fun play(s: AddonStream, auto: Boolean = false) {
        if (!StreamRank.playable(s)) return
        if (StreamRank.isTorrent(s)) return playTorrent(s)
        startPlayer(s, s.url, torrent = false, auto = auto)
    }

    private var playerLaunched = false

    private fun startPlayer(s: AddonStream?, url: String, torrent: Boolean, auto: Boolean = false, resolve: String? = null, saved: Boolean = false) {
        playerLaunched = true
        startActivity(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_TITLE, title)
            .putExtra(PlayerActivity.EXTRA_DEFAULT_TRY, auto).putExtra(PlayerActivity.EXTRA_SAVED_SOURCE, saved)
            .putExtra(PlayerActivity.EXTRA_LAST, intent.getStringExtra(EXTRA_LAST).takeIf { auto })
            .putExtra(PlayerActivity.EXTRA_KEY, intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty())
            .putExtra(PlayerActivity.EXTRA_VIDEO_ID, intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty())
            .putExtra(PlayerActivity.EXTRA_TYPE, type.name)
            .putExtra(PlayerActivity.EXTRA_TMDB_ID, intent.getIntExtra(EXTRA_TMDB_ID, 0))
            .putExtra(PlayerActivity.EXTRA_SEASON, intent.getIntExtra(EXTRA_SEASON, -1))
            .putExtra(PlayerActivity.EXTRA_EPISODE, intent.getIntExtra(EXTRA_EPISODE, -1))
            .putExtra(PlayerActivity.EXTRA_SHOW, intent.getStringExtra(EXTRA_SHOW) ?: title)
            .putExtra(PlayerActivity.EXTRA_BACKDROP, intent.getStringExtra(EXTRA_BACKDROP).orEmpty())
            .putExtra(PlayerActivity.EXTRA_YEAR, intent.getStringExtra(EXTRA_YEAR).orEmpty()).putExtra(PlayerActivity.EXTRA_RESOLVE, resolve)
            .putExtra(PlayerActivity.EXTRA_FROM_SOURCES, true).putExtra(PlayerActivity.EXTRA_START_MS, intent.getLongExtra(EXTRA_PRE_START, -1L)).putExtra(PlayerActivity.EXTRA_LOGO, intent.getStringExtra(EXTRA_LOGO).orEmpty().ifEmpty { shownLogo })
            .also { PlayerActivity.putSource(it, s, url, torrent) })
    }

    companion object {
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
        /** L'ultima fonte riprodotta del titolo ([WatchEntry.toText]): senza predefinita si riparte da lì. */
        const val EXTRA_LAST = "last"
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
