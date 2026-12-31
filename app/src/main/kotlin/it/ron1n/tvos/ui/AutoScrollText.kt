package it.ron1n.tvos.ui

import android.animation.ValueAnimator
import android.content.Context
import android.view.MotionEvent
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Una trama in un riquadro di [lines] righe che scorre da sola (pausa, scorrimento lento fino in fondo, pausa, ritorno)
 * quando è più lunga: si legge tutta anche se il focus è su una card e non sul testo.
 */
class AutoScrollText(context: Context, private val lines: Int = 3, private val sizeSp: Float = 16f, private val pxPerSec: Int = 16) : FrameLayout(context) {
    // Il ScrollView sta dentro un FrameLayout che ritaglia: se il genitore non ritaglia (clipChildren = false) il testo non esce dal riquadro.
    // Mentre scorre le righe sui bordi sfumano: prima comparivano tagliate a metà di netto e sembrava un errore.
    private val sv = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false; isFocusable = false; overScrollMode = OVER_SCROLL_NEVER
        isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(context.dp(18))
    }
    /** Altezza del riquadro in pixel: [lines] righe (con l'interlinea 1,15 e un po' d'aria). */
    fun boxHeight(): Int = tv.lineHeight * lines + dp(2)

    private val tv: TextView = context.label(sizeSp = sizeSp).apply { setLineSpacing(0f, 1.15f) }
    private var anim: ValueAnimator? = null
    private val start = Runnable { restart() }
    private val again = Runnable { sv.scrollTo(0, 0); restart() }
    /** Se il testo è a schermo: nascosto, o con un'altra schermata davanti (HDMI, player), non scorre. */
    private var shown = false

    init {
        clipChildren = true
        sv.addView(tv)
        addView(sv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setText(text: CharSequence) {
        // Lo stesso testo (dati aggiornati, voto IMDb arrivato dopo) non ricomincia lo scorrimento da capo.
        if (text.toString() == tv.text.toString() && (anim != null || tv.height <= sv.height)) return
        tv.text = text
        halt(); sv.scrollTo(0, 0)
        post(start)
    }

    override fun onTouchEvent(ev: MotionEvent?) = false

    private fun halt() { removeCallbacks(start); removeCallbacks(again); anim?.cancel(); anim = null }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (shown == isVisible) return
        shown = isVisible
        halt()
        if (isVisible) { sv.scrollTo(0, 0); post(start) }
    }

    private fun restart() {
        halt()
        val range = (tv.height - sv.height).coerceAtLeast(0)
        if (range <= 0 || !isAttachedToWindow || !shown) return
        // Lento (16 px/s di default, prima 28: non si riusciva a leggere); pausa di 4 s in cima e in fondo.
        val ms = (range * 1000L / pxPerSec).coerceAtLeast(2500)
        anim = ValueAnimator.ofInt(0, range).apply {
            duration = ms; startDelay = 4000; interpolator = LinearInterpolator()
            addUpdateListener { sv.scrollTo(0, it.animatedValue as Int) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(a: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(a: android.animation.Animator) {
                    if (cancelled) return
                    postDelayed(again, 4000)
                }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() { halt(); super.onDetachedFromWindow() }
}
