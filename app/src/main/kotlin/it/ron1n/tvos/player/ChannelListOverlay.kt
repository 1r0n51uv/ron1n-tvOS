package it.ron1n.tvos.player

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil3.load
import it.ron1n.tvos.R
import it.ron1n.tvos.iptv.EpgEntry
import it.ron1n.tvos.iptv.IptvChannel
import it.ron1n.tvos.iptv.LiveTvActivity
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Tv
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label

/**
 * I canali sopra il video in diretta (0.19.1, come nel layout di riferimento): a sinistra, su una sfumatura scura, numero, logo e
 * programma in onda con l'avanzamento; il canale scelto al centro, più grande, col logo bianco e accanto «Guida TV».
 * ↑ ↓ scorrono, OK cambia canale, → va su «Guida TV» (OK la apre), ← torna ai canali, Indietro chiude.
 */
class ChannelListOverlay(private val c: Context, private val onPick: (Int) -> Unit, private val onGuide: () -> Unit) : FrameLayout(c) {
    private val rows = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private val guide = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        isFocusable = true
    }
    private val guideIcon = ImageView(c).apply { setImageResource(R.drawable.ic_list); setPadding(c.dp(14), c.dp(10), c.dp(14), c.dp(10)) }
    private var channels: List<IptvChannel> = emptyList()
    private var now: Map<String, EpgEntry> = emptyMap()
    private var sel = 0
    private var onGuideButton = false
    val showing get() = visibility == View.VISIBLE

    init {
        visibility = View.GONE
        // Sfumatura da sinistra: il video resta visibile a destra.
        addView(View(c).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xF2000000.toInt(), 0xB3000000.toInt(), 0x00000000)) },
            LayoutParams(MATCH, MATCH))
        val dm = c.resources.displayMetrics
        addView(rows, LayoutParams((dm.widthPixels * 0.42f).toInt(), WRAP, Gravity.CENTER_VERTICAL or Gravity.START).apply { leftMargin = dm.widthPixels * 100 / 1920 })
        guide.addView(guideIcon, LinearLayout.LayoutParams(c.dp(64), c.dp(52)))
        guide.addView(c.label(c.getString(R.string.live_guide).uppercase(), 13f, bold = true).apply { setShadowLayer(c.dp(3f).toFloat(), 0f, 0f, 0xCC000000.toInt()) },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = c.dp(6) })
        addView(guide, LayoutParams(WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.START).apply { leftMargin = (dm.widthPixels * 0.42f).toInt() + dm.widthPixels * 100 / 1920 + c.dp(24) })
        paintGuide()
    }

    fun show(list: List<IptvChannel>, current: Int, onAir: Map<String, EpgEntry>) {
        channels = list; now = onAir; sel = current.coerceIn(0, (list.size - 1).coerceAtLeast(0)); onGuideButton = false
        render(); paintGuide()
        visibility = View.VISIBLE; alpha = 0f; animate().alpha(1f).setDuration(180).start()
    }

    fun updateNow(onAir: Map<String, EpgEntry>) { now = onAir; if (showing) render() }

    fun hide() { animate().alpha(0f).setDuration(160).withEndAction { visibility = View.GONE }.start() }

    /** I tasti mentre la lista è aperta; vero se gestiti. */
    fun handle(e: KeyEvent): Boolean {
        if (!showing) return false
        // Anche il rilascio dei tasti resta qui (altrimenti Indietro rilasciato chiudeva il player).
        if (e.action != KeyEvent.ACTION_DOWN) return true
        when (e.keyCode) {
            KeyEvent.KEYCODE_BACK -> hide()
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> if (!onGuideButton && sel > 0) { sel--; render() }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> if (!onGuideButton && sel < channels.lastIndex) { sel++; render() }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { onGuideButton = true; paintGuide() }
            KeyEvent.KEYCODE_DPAD_LEFT -> { onGuideButton = false; paintGuide() }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { hide(); if (onGuideButton) onGuide() else onPick(sel) }
            else -> return false
        }
        return true
    }

    private fun paintGuide() {
        guideIcon.background = GradientDrawable().apply { cornerRadius = c.dp(12f).toFloat(); setColor(if (onGuideButton) Tv.FOCUS_FILL else 0x33000000); setStroke(c.dp(2), 0xE6FFFFFF.toInt()) }
        guideIcon.imageTintList = android.content.res.ColorStateList.valueOf(Tv.ink(onGuideButton))
        guide.animate().scaleX(if (onGuideButton) 1.08f else 1f).scaleY(if (onGuideButton) 1.08f else 1f).setDuration(150).start()
    }

    /** Il canale scelto e cinque sopra e sotto; più ci si allontana, più sfumano. */
    private fun render() {
        rows.removeAllViews()
        val from = (sel - 5).coerceAtLeast(0); val to = (sel + 5).coerceAtMost(channels.lastIndex)
        // Spazio vuoto in cima quando il canale è tra i primi: resta comunque al centro.
        repeat(5 - (sel - from)) { rows.addView(View(c), LinearLayout.LayoutParams(MATCH, c.dp(ROW_H))) }
        for (i in from..to) rows.addView(row(channels[i], i, i == sel))
        repeat(5 - (to - sel)) { rows.addView(View(c), LinearLayout.LayoutParams(MATCH, c.dp(ROW_H))) }
    }

    private fun row(ch: IptvChannel, i: Int, selected: Boolean): View {
        val ms = System.currentTimeMillis()
        val cur = now[ch.epgId.ifEmpty { ch.id }]
        val num = c.label((i + 1).toString(), if (selected) 30f else 19f, bold = selected, color = if (selected) 0xFFFFFFFF.toInt() else 0xB3FFFFFF.toInt()).apply { gravity = Gravity.END }
        val logo = ImageView(c).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(c.dp(5), c.dp(5), c.dp(5), c.dp(5))
            background = GradientDrawable().apply { cornerRadius = c.dp(10f).toFloat(); setColor(if (selected) 0xFFFFFFFF.toInt() else 0xCCE9EAEE.toInt()) }
            if (ch.logo.isNotEmpty()) load(ch.logo)
        }
        val text = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        if (selected) {
            text.addView(c.label(ch.name, 26f, bold = true).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END })
            text.addView(c.label(cur?.title ?: "", 17f, color = 0xE6FFFFFF.toInt()).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END })
        } else text.addView(c.label(cur?.title ?: ch.name, 18f, color = 0xCCFFFFFF.toInt()).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END })
        if (cur != null) text.addView(LiveTvActivity.ProgressLine(c).apply { progress = ((ms - cur.startMs).toFloat() / (cur.endMs - cur.startMs).coerceAtLeast(1)).coerceIn(0f, 1f) },
            LinearLayout.LayoutParams(c.dp(300), c.dp(3)).apply { topMargin = c.dp(6) })
        val h = if (selected) ROW_SEL_H else ROW_H
        return LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(num, LinearLayout.LayoutParams(c.dp(56), WRAP))
            addView(logo, LinearLayout.LayoutParams(c.dp(if (selected) 60 else 44), c.dp(if (selected) 60 else 44)).apply { leftMargin = c.dp(16) })
            addView(text, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = c.dp(18) })
            alpha = when (kotlin.math.abs(i - sel)) { 0 -> 1f; 1 -> 0.9f; 2 -> 0.75f; 3 -> 0.55f; else -> 0.35f }
            layoutParams = LinearLayout.LayoutParams(MATCH, c.dp(h))
        }
    }

    private companion object { const val ROW_H = 66; const val ROW_SEL_H = 96 }
}
