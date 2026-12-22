package it.ron1n.tvos.sport

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil3.load
import it.ron1n.tvos.R
import it.ron1n.tvos.clips.ClipSearchActivity
import it.ron1n.tvos.clips.ClipUi
import it.ron1n.tvos.clips.ClipsRepository
import it.ron1n.tvos.home.SportWidget
import it.ron1n.tvos.iptv.IptvRepository
import it.ron1n.tvos.iptv.LiveSession
import it.ron1n.tvos.player.PlayerActivity
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.MenuItem
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.glassMenu
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.ui.posterFocus
import it.ron1n.tvos.ui.rounded
import it.ron1n.tvos.widgets.FootballRepository
import it.ron1n.tvos.widgets.Match
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Card, righe, etichette della data e popup dei canali di una partita: gli stessi nella pagina Sport, in «In arrivo» e nel Calendario. */
object MatchUi {

    /** La card come in ron1n-tv: competizione ed etichetta della data in alto, le squadre su fasce dei loro colori, ora e stadio sotto. */
    fun card(c: Context, m: Match, teams: List<String>, onClick: (Match) -> Unit): View {
        val card = FrameLayout(c).apply { background = GradientDrawable().apply { cornerRadius = c.dp(14f).toFloat(); setColor(0xFF15171C.toInt()); setStroke(c.dp(1), 0x26FFFFFF) }; rounded(14f) }
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(c.dp(14), 0, c.dp(12), 0) }
        head.addView(c.label(m.league, 13f, color = Palette.TEXT_DIM).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(badge(c, m))
        col.addView(head, LinearLayout.LayoutParams(MATCH, c.dp(30)))
        col.addView(band(c, m.home, m.homeLogo, m.homeScore, m.homeColor, m, teams), LinearLayout.LayoutParams(MATCH, 0, 1f))
        col.addView(band(c, m.away, m.awayLogo, m.awayScore, m.awayColor, m, teams), LinearLayout.LayoutParams(MATCH, 0, 1f))
        col.addView(c.label(listOf(whenText(c, m), m.venue).filter { it.isNotEmpty() }.joinToString("  ·  "), 13f, color = 0xCCF2F4F8.toInt()).apply {
            setSingleLine(); ellipsize = TextUtils.TruncateAt.END; setPadding(c.dp(14), 0, c.dp(14), 0); gravity = Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(MATCH, c.dp(30)))
        card.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        card.tag = "match:${m.id}"
        card.contentDescription = "${m.home} - ${m.away}"
        card.posterFocus({ it.ron1n.tvos.settings.FocusStyle.APPLE }, 0, 0)
        card.setOnClickListener { onClick(m) }
        return card
    }

    private fun band(c: Context, name: String, logo: String, score: String, color: String, m: Match, teams: List<String>): View = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(c.dp(14), 0, c.dp(16), 0)
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(SportWidget.shade(color, 0xE6), SportWidget.shade(color, 0x59)))
        addView(ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; if (logo.isNotEmpty()) load(logo) }, LinearLayout.LayoutParams(c.dp(26), c.dp(26)).apply { rightMargin = c.dp(12) })
        val star = if (teams.any { name.contains(it, true) }) " ★" else ""
        addView(c.label(name + star, 17f, bold = true).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (m.state != "pre" && score.isNotEmpty()) addView(c.label(score, 19f, bold = true))
    }

    /**
     * Una partita in un elenco: etichetta della data, le due squadre con i loghi e una striscia dei loro colori, risultato o ora.
     * La preferita in oro; le dirette col minuto in rosso.
     */
    fun row(c: Context, m: Match, teams: List<String>, onClick: (Match) -> Unit): View {
        val fav = FootballRepository.isFavorite(m, teams)
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(c.dp(12), 0, c.dp(16), 0)
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(SportWidget.shade(m.homeColor, 0x66), 0x14FFFFFF, 0x14FFFFFF, SportWidget.shade(m.awayColor, 0x66))).apply {
                cornerRadius = c.dp(12f).toFloat(); if (fav) setStroke(c.dp(2), GOLD)
            }
            isFocusable = true
            tag = "match:${m.id}"
            contentDescription = "${m.home} - ${m.away}"
        }
        row.addView(FrameLayout(c).apply { addView(badge(c, m), FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.START)) }, LinearLayout.LayoutParams(c.dp(96), WRAP))
        row.addView(c.label(m.home, 16f, bold = true).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.END }, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(logo(c, m.homeLogo, 24), LinearLayout.LayoutParams(c.dp(24), c.dp(24)).apply { leftMargin = c.dp(10) })
        val mid = if (m.live || m.finished) "${m.homeScore} - ${m.awayScore}" else hm(m.startMs)
        row.addView(c.label(mid, 16f, bold = true, color = if (m.live) Palette.LIVE else Palette.TEXT).apply { gravity = Gravity.CENTER; setSingleLine() }, LinearLayout.LayoutParams(c.dp(70), WRAP))
        row.addView(logo(c, m.awayLogo, 24), LinearLayout.LayoutParams(c.dp(24), c.dp(24)).apply { rightMargin = c.dp(10) })
        row.addView(c.label(m.away, 16f, bold = true).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f))
        val ring = GradientDrawable().apply { cornerRadius = c.dp(12f).toFloat(); setStroke(c.dp(3), Color.WHITE); setColor(0) }
        row.setOnFocusChangeListener { v, has -> v.foreground = if (has) ring else null; v.animate().scaleX(if (has) 1.02f else 1f).scaleY(if (has) 1.02f else 1f).setDuration(140).start() }
        row.setOnClickListener { onClick(m) }
        return row
    }

    private fun logo(c: Context, url: String, sizeDp: Int) = ImageView(c).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = LinearLayout.LayoutParams(c.dp(sizeDp), c.dp(sizeDp))
        if (url.isNotEmpty()) load(url)
    }

    /** L'etichetta con la data: «OGGI», «DOMANI», «SAB 20», il minuto se è in corso (rossa), «FINALE». */
    fun badge(c: Context, m: Match): TextView {
        val (text, fill) = when {
            m.live -> m.detail.ifEmpty { c.getString(R.string.sport_live) }.uppercase() to Palette.LIVE
            m.finished -> c.getString(R.string.sport_final) to 0x66000000
            sameDay(m.startMs, 0) -> c.getString(R.string.sport_today) to 0x66000000
            sameDay(m.startMs, 1) -> c.getString(R.string.sport_tomorrow) to 0x66000000
            else -> SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(m.startMs)).uppercase() to 0x66000000
        }
        return c.label(text, 11f, bold = true).apply {
            setShadowLayer(0f, 0f, 0f, 0); setSingleLine(); setPadding(c.dp(8), c.dp(2), c.dp(8), c.dp(2))
            background = GradientDrawable().apply { cornerRadius = c.dp(9f).toFloat(); setColor(fill); setStroke(c.dp(1), 0x66FFFFFF) }
        }
    }

    fun sameDay(ms: Long, plusDays: Int): Boolean {
        val a = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, plusDays) }
        val b = Calendar.getInstance().apply { timeInMillis = ms }
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    fun hm(ms: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

    fun whenText(c: Context, m: Match): String {
        if (m.live) return m.detail
        return when {
            m.finished -> SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(m.startMs))
            sameDay(m.startMs, 0) -> c.getString(R.string.sport_today_at, hm(m.startMs))
            sameDay(m.startMs, 1) -> c.getString(R.string.sport_tomorrow_at, hm(m.startMs))
            else -> SimpleDateFormat("EEE d MMM HH:mm", Locale.getDefault()).format(Date(m.startMs))
        }
    }

    /** La data della partita come nel calendario (`yyyy-MM-dd`, ora locale). */
    fun dayKey(m: Match): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(m.startMs))

    /** OK su una partita: i canali dove vederla o, se è finita, i suoi highlights. */
    fun open(a: Activity, scope: CoroutineScope, iptv: IptvRepository, m: Match) = if (m.finished) openHighlights(a, scope, iptv, m) else openChannels(a, scope, iptv, m)

    /** Il popup degli highlights di una partita finita (ADR 0045); in fondo la ricerca di altri video e i canali. */
    private fun openHighlights(a: Activity, scope: CoroutineScope, iptv: IptvRepository, m: Match) {
        val clips = org.koin.java.KoinJavaComponent.get<ClipsRepository>(ClipsRepository::class.java)
        val loader = showLoader(a)
        scope.launch {
            val found = try { clips.forMatch(m) } catch (e: CancellationException) { throw e } catch (e: Exception) { android.util.Log.w("ron1n", "W/Highlights: ${e.message}"); emptyList() }
            val sub = if (found.isEmpty()) a.getString(R.string.clips_none) else listOf(m.league, whenText(a, m)).filter { it.isNotEmpty() }.joinToString(" · ")
            val items = found.map { c -> MenuItem(c.title, R.drawable.ic_play, c.thumb) { ClipUi.play(a, c) } } +
                MenuItem(a.getString(R.string.clips_search_on, clips.sourceName), R.drawable.ic_search) { ClipSearchActivity.open(a, ClipsRepository.query(m)) } +
                MenuItem(a.getString(R.string.clips_channels), R.drawable.ic_live_tv) { openChannels(a, scope, iptv, m) }
            a.glassMenu("${m.home} – ${m.away}", sub, items).setOnDismissListener { hideLoader(loader) }
        }
    }

    /**
     * Il popup dei canali di una partita (ADR 0039, 0040): prima la guida TV, poi i canali della squadra preferita (o di casa) e poi
     * dell'altra, ciascuno col suo logo. In cima il canale usato l'ultima volta ([MatchMemory]). Mentre li cerca la schermata si sfoca e gira un cerchio (la ricerca può durare un attimo).
     * OK su un canale lo apre nel player live; su e giù nel player passano agli altri canali dell'elenco.
     */
    private fun openChannels(a: Activity, scope: CoroutineScope, iptv: IptvRepository, m: Match) {
        val title = "${m.home} – ${m.away}"
        val sub = listOf(m.league, whenText(a, m)).filter { it.isNotEmpty() }.joinToString(" · ")
        if (!iptv.configured()) {
            a.glassMenu(title, sub, listOf(MenuItem(a.getString(R.string.sport_no_iptv), R.drawable.ic_settings) {
                a.startActivity(Intent(a, it.ron1n.tvos.settings.SettingsActivity::class.java).putExtra(it.ron1n.tvos.settings.SettingsActivity.EXTRA_SECTION, it.ron1n.tvos.settings.SettingsActivity.SECTION_IPTV))
            }))
            return
        }
        val teams = runCatching { org.koin.java.KoinJavaComponent.get<it.ron1n.tvos.settings.AppSettings>(it.ron1n.tvos.settings.AppSettings::class.java).current.footballTeams }.getOrDefault(emptyList())
        val first = teams.firstOrNull { FootballRepository.isFavorite(m, listOf(it)) }
        val memory = MatchMemory(a)
        val keys = MatchMemory.keys(m, first)
        val last = memory.last(keys)
        val loader = showLoader(a)
        scope.launch {
            val picks = runCatching {
                withContext(Dispatchers.IO) {
                    val words = listOf(MatchChannels.teamKey(m.home), MatchChannels.teamKey(m.away))
                    // Il programma deve essere in onda dal calcio d'inizio (con qualche minuto di margine) per almeno mezz'ora.
                    val guide = runCatching { iptv.epg.search(m.startMs + 30 * 60_000L, m.startMs + 10 * 60_000L, words) }.getOrDefault(emptyList())
                    MatchMemory.lastFirst(MatchChannels.find(m, iptv.all(), guide, first), last)
                }
            }.getOrDefault(emptyList())
            val dialog = if (picks.isEmpty()) a.glassMenu(title, sub, listOf(MenuItem(a.getString(R.string.sport_no_channels), R.drawable.ic_live_tv) {
                a.startActivity(Intent(a, it.ron1n.tvos.iptv.LiveTvActivity::class.java))
            }))
            else {
                val channels = picks.map { it.channel }
                a.glassMenu(title, sub, picks.mapIndexed { i, p ->
                    // Il canale col suo logo; per quelli della guida anche il titolo del programma.
                    // Solo il primo: per la partita e per la squadra si possono ricordare due canali diversi.
                    val mark = if (i == 0 && p.channel.id in last) a.getString(R.string.sport_last_used) else ""
                    MenuItem(listOf(p.channel.name, mark, if (p.fromGuide) p.why else "").filter { it.isNotEmpty() }.joinToString("  ·  "), R.drawable.ic_live_tv, p.channel.logo) {
                        LiveSession.open(channels, i, keys)
                        a.startActivity(Intent(a, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_LIVE, true))
                    }
                })
            }
            // Il velo resta sotto il popup e se ne va con lui.
            dialog.setOnDismissListener { hideLoader(loader) }
        }
    }

    /**
     * La schermata sfocata con il cerchio che gira. Subito un velo scuro con il cerchio; la copia dello schermo (PixelCopy: le
     * immagini di Coil sono bitmap hardware e non si ridisegnano su una tela normale) arriva un attimo dopo, sfocata, sotto il velo.
     */
    private fun showLoader(a: Activity): View? = runCatching {
        val decor = a.window.decorView as android.view.ViewGroup
        // Ricorda dov'era il focus: tornerà lì quando il velo va via.
        val overlay = FrameLayout(a).apply { isClickable = true; isFocusable = true; isFocusableInTouchMode = false; tag = a.currentFocus }
        val blur = ImageView(a).apply { scaleType = ImageView.ScaleType.FIT_XY; alpha = 0f }
        overlay.addView(blur, FrameLayout.LayoutParams(MATCH, MATCH))
        overlay.addView(View(a).apply { setBackgroundColor(0x40000000) }, FrameLayout.LayoutParams(MATCH, MATCH))
        overlay.addView(it.ron1n.tvos.player.SpinnerView(a), FrameLayout.LayoutParams(a.dp(56), a.dp(56), Gravity.CENTER))
        val w = (decor.width / 4).coerceAtLeast(1); val h = (decor.height / 4).coerceAtLeast(1)
        val shot = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        android.view.PixelCopy.request(a.window, shot, { result ->
            if (result != android.view.PixelCopy.SUCCESS) return@request
            blur.setImageBitmap(it.ron1n.tvos.ui.Blur.soft(shot, radius = 10, factor = 1))
            blur.animate().alpha(1f).setDuration(120).start()
        }, android.os.Handler(android.os.Looper.getMainLooper()))
        decor.addView(overlay, FrameLayout.LayoutParams(MATCH, MATCH))
        overlay.alpha = 0f
        overlay.animate().alpha(1f).setDuration(120).start()
        // Il focus sul velo: i tasti premuti mentre carica non spostano niente sotto.
        overlay.requestFocus()
        overlay
    }.getOrNull()

    private fun hideLoader(v: View?) {
        v ?: return
        (v.tag as? View)?.takeIf { it.isAttachedToWindow }?.requestFocus()
        v.animate().alpha(0f).setDuration(150).withEndAction { (v.parent as? android.view.ViewGroup)?.removeView(v) }.start()
    }

    /** Le prossime partite delle squadre preferite (anche in corso), entro [days] giorni. */
    fun favoriteMatches(all: List<Match>, teams: List<String>, days: Int, now: Long = System.currentTimeMillis()): List<Match> =
        all.filter { !it.finished && FootballRepository.isFavorite(it, teams) && it.startMs in (now - 3 * 3_600_000L)..(now + days * 86_400_000L) }.sortedBy { it.startMs }

    const val GOLD = 0xFFFFD54F.toInt()
}
