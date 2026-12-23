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

/** Margine ai lati delle schermate a tutto schermo (area sicura di tvOS: 130 px su 1920). */
fun Context.safeX(): Int = (resources.displayMetrics.widthPixels * 130 / 1920f).toInt()

/**
 * Dove partono i contenuti nelle schermate con la barra laterale: subito dopo la colonna di icone, come nella Home.
 * Una sola misura per tutte (prima Home 149 px, le altre 130 px, attaccate alle icone).
 */
fun Context.railInset(): Int = dp(it.ron1n.tvos.home.HomeChrome.RAIL_W + 28)

val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/**
 * Il carattere scelto nelle impostazioni (ADR 0032): regolare e semibold, i due pesi che usa
 * Apple. Tutte le etichette fatte con [label] lo prendono da qui.
 */
object Fonts {
    var regular: Typeface = Typeface.DEFAULT
        private set
    var bold: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        private set
    var choice: it.ron1n.tvos.settings.FontChoice? = null
        private set

    fun use(c: Context, f: it.ron1n.tvos.settings.FontChoice) {
        if (choice == f) return
        choice = f
        fun font(id: Int) = runCatching { androidx.core.content.res.ResourcesCompat.getFont(c, id) }.getOrNull()
        val (r, b) = when (f) {
            it.ron1n.tvos.settings.FontChoice.INTER -> font(it.ron1n.tvos.R.font.inter_regular) to font(it.ron1n.tvos.R.font.inter_semibold)
            it.ron1n.tvos.settings.FontChoice.MANROPE -> font(it.ron1n.tvos.R.font.manrope_regular) to font(it.ron1n.tvos.R.font.manrope_semibold)
            it.ron1n.tvos.settings.FontChoice.OUTFIT -> font(it.ron1n.tvos.R.font.outfit_regular) to font(it.ron1n.tvos.R.font.outfit_semibold)
            it.ron1n.tvos.settings.FontChoice.SYSTEM -> null to null
        }
        regular = r ?: Typeface.DEFAULT
        bold = b ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
}

/** Mette il carattere scelto a una TextView fatta a mano (es. TextClock). */
fun TextView.useFont(bold: Boolean = false): TextView { typeface = if (bold) Fonts.bold else Fonts.regular; return this }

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
        typeface = if (bold) Fonts.bold else Fonts.regular
        includeFontPadding = false
        setShadowLayer(dp(4f).toFloat(), 0f, dp(1f).toFloat(), Color.argb(120, 0, 0, 0))
    }

/**
 * Effetto focus comune a tile e card: si ingrandisce un po' e si alza. Il bordo lo disegna
 * [GlassFrame] quando la view è selezionata.
 */
fun View.focusScale(scale: Float = 1.08f, liftDp: Float = 16f) {
    isFocusable = true
    isFocusableInTouchMode = false
    val previous = onFocusChangeListener
    setOnFocusChangeListener { v, has ->
        previous?.onFocusChange(v, has)
        v.animate().scaleX(if (has) scale else 1f).scaleY(if (has) scale else 1f)
            .translationZ(if (has) v.dp(liftDp).toFloat() else 0f).setDuration(140).start()
    }
}
