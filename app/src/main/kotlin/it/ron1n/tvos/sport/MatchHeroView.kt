package it.ron1n.tvos.sport

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil3.load
import it.ron1n.tvos.R
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.widgets.FootballRepository
import it.ron1n.tvos.widgets.Match

/**
 * L'hero di una partita (0.19.3): i due loghi grandi con i nomi e in mezzo l'ora (o il risultato e il minuto), sopra competizione,
 * giorno e stadio e il conto alla rovescia; per ogni squadra le ultime cinque (V N P colorati) e la classifica; sotto le notizie.
 * Forma, classifica e notizie arrivano dopo (ESPN «summary»), con [setSummary].
 */
class MatchHeroView(c: Context) : LinearLayout(c) {
    private val top = c.label("", 17f, bold = true)
    private val meta = c.label("", 16f, color = 0xCCFFFFFF.toInt()).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }
    private val homeLogo = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val awayLogo = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val homeName = c.label("", 26f, bold = true).apply { gravity = Gravity.CENTER; maxLines = 2 }
    private val awayName = c.label("", 26f, bold = true).apply { gravity = Gravity.CENTER; maxLines = 2 }
    private val center = c.label("", 38f, bold = true).apply { gravity = Gravity.CENTER }
    private val homeSide = side(homeLogo, homeName)
    private val awaySide = side(awayLogo, awayName)
    private val homeInfo = LinearLayout(c).apply { orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
    private val awayInfo = LinearLayout(c).apply { orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
    private val news = LinearLayout(c).apply { orientation = VERTICAL }
    var matchId = ""
        private set

    init {
        orientation = VERTICAL
        addView(top, LayoutParams(WRAP, WRAP))
        addView(meta, LayoutParams(c.dp(820), WRAP).apply { topMargin = c.dp(4) })
        addView(LinearLayout(c).apply {
            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(homeSide, LayoutParams(c.dp(230), WRAP))
            addView(center, LayoutParams(c.dp(200), WRAP))
            addView(awaySide, LayoutParams(c.dp(230), WRAP))
        }, LayoutParams(WRAP, WRAP).apply { topMargin = c.dp(16) })
        addView(LinearLayout(c).apply {
            orientation = HORIZONTAL
            addView(homeInfo, LayoutParams(c.dp(230), WRAP))
            addView(View(c), LayoutParams(c.dp(200), 1))
            addView(awayInfo, LayoutParams(c.dp(230), WRAP))
        }, LayoutParams(WRAP, WRAP).apply { topMargin = c.dp(10) })
        addView(news, LayoutParams(c.dp(820), WRAP).apply { topMargin = c.dp(16) })
    }

    private fun side(logo: ImageView, name: TextView) = LinearLayout(context).apply {
        orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        addView(logo, LayoutParams(context.dp(84), context.dp(84)))
        addView(name, LayoutParams(WRAP, WRAP).apply { topMargin = context.dp(8) })
    }

    fun bind(m: Match, top: String, meta: String) {
        matchId = m.id
        this.top.text = top; this.top.visibility = if (top.isEmpty()) GONE else VISIBLE
        this.meta.text = meta
        homeName.text = m.home; awayName.text = m.away
        if (m.homeLogo.isNotEmpty()) homeLogo.load(m.homeLogo) else homeLogo.setImageDrawable(null)
        if (m.awayLogo.isNotEmpty()) awayLogo.load(m.awayLogo) else awayLogo.setImageDrawable(null)
        center.text = if (m.live || m.finished) "${m.homeScore} - ${m.awayScore}" else MatchUi.hm(m.startMs)
        center.setTextColor(if (m.live) 0xFFFF5A5F.toInt() else 0xFFFFFFFF.toInt())
        homeInfo.removeAllViews(); awayInfo.removeAllViews(); news.removeAllViews()
    }

    /** Forma, classifica e notizie, quando arrivano. */
    fun setSummary(s: FootballRepository.Summary) {
        fill(homeInfo, s.homeForm, s.homeRank)
        fill(awayInfo, s.awayForm, s.awayRank)
        news.removeAllViews()
        s.news.take(2).forEach { h -> news.addView(context.label("📰  $h", 15f, color = 0xD9FFFFFF.toInt()).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END },
            LayoutParams(WRAP, WRAP).apply { topMargin = context.dp(4) }) }
    }

    private fun fill(box: LinearLayout, form: List<String>, st: FootballRepository.Standing?) {
        box.removeAllViews()
        if (form.isNotEmpty()) box.addView(LinearLayout(context).apply {
            orientation = HORIZONTAL; gravity = Gravity.CENTER
            form.forEach { r ->
                addView(context.label(r, 12f, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply { cornerRadius = context.dp(6f).toFloat(); setColor(when (r) { "V" -> 0xFF22A559.toInt(); "P" -> 0xFFD64545.toInt(); else -> 0xFF8A8F98.toInt() }) }
                }, LayoutParams(context.dp(24), context.dp(22)).apply { leftMargin = context.dp(2); rightMargin = context.dp(2) })
            }
        })
        if (st != null) box.addView(context.label(context.getString(R.string.hero_rank, st.rank, st.points), 14f, color = 0xCCFFFFFF.toInt()).apply { gravity = Gravity.CENTER },
            LayoutParams(WRAP, WRAP).apply { topMargin = context.dp(6) })
    }
}
