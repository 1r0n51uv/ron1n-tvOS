package it.ron1n.tvos.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

fun Context.dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun View.dp(v: Float): Int = context.dp(v)
fun Context.dp(v: Int): Int = dp(v.toFloat())
fun View.dp(v: Int): Int = context.dp(v.toFloat())

val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

object Palette {
    const val TEXT = 0xFFF2F4F8.toInt()
    const val TEXT_DIM = 0x99F2F4F8.toInt()
    const val ACCENT = 0xFF6EA8FE.toInt()
    const val LIVE = 0xFFFF453A.toInt()
}

fun Context.label(text: CharSequence = "", sizeSp: Float = 16f, bold: Boolean = false, color: Int = Palette.TEXT) =
    TextView(this).apply {
        this.text = text
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        includeFontPadding = false
        setShadowLayer(dp(4f).toFloat(), 0f, dp(1f).toFloat(), Color.argb(120, 0, 0, 0))
    }

/**
 * Effetto focus comune a tile e card: si ingrandisce un po' e si alza. Il bordo lo disegna
 * [GlassFrame] quando la view è selezionata.
 */
fun View.focusScale(scale: Float = 1.08f) {
    isFocusable = true
    isFocusableInTouchMode = false
    val previous = onFocusChangeListener
    setOnFocusChangeListener { v, has ->
        previous?.onFocusChange(v, has)
        v.animate().scaleX(if (has) scale else 1f).scaleY(if (has) scale else 1f)
            .translationZ(if (has) v.dp(16f).toFloat() else 0f).setDuration(140).start()
    }
}
