package it.ron1n.tvos.ui

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import it.ron1n.tvos.R

/**
 * Il logo in cima alla barra laterale, come in ron1n-tv: chiusa solo il marchio (il samurai su rosso), aperta anche il nome
 * «ron1n» bianco e «tvOS» grigio nel carattere del logo di ron1n-tv (Chakra Petch Bold).
 */
class SidebarBrand(c: Context) : LinearLayout(c) {
    private val name = TextView(c).apply {
        typeface = font(c)
        textSize = 26f
        includeFontPadding = false
        setSingleLine()
        text = SpannableString("ron1n tvOS").apply {
            setSpan(ForegroundColorSpan(0xFFFFFFFF.toInt()), 0, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(0xFFA0A0A0.toInt()), 6, 10, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        visibility = View.GONE
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isFocusable = false
        addView(ImageView(c).apply { setImageResource(R.drawable.ron1n_mark); contentDescription = c.getString(R.string.app_name) }, LayoutParams(c.dp(32), c.dp(32)))
        addView(name, LayoutParams(WRAP, WRAP).apply { leftMargin = c.dp(14) })
    }

    fun setOpen(on: Boolean) { name.visibility = if (on) View.VISIBLE else View.GONE }

    companion object {
        private var cached: Typeface? = null
        fun font(c: Context): Typeface = cached ?: (runCatching { androidx.core.content.res.ResourcesCompat.getFont(c, R.font.chakra_petch_bold) }.getOrNull() ?: Typeface.DEFAULT_BOLD).also { cached = it }

        /** Il marchio è centrato sulle icone delle voci: (84 − 44) / 2 + 10 + 12 − 16 = 26 dp dal bordo. */
        fun layoutParams(c: Context) = android.widget.FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START).apply {
            leftMargin = c.dp((SidebarPanel.CLOSED - 44) / 2 + 10 + 12 - 16); topMargin = c.dp(34)
        }
    }
}
