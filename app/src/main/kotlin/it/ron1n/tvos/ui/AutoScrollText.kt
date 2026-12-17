package it.ron1n.tvos.ui

import android.animation.ValueAnimator
import android.content.Context
import android.view.MotionEvent
import android.view.animation.LinearInterpolator
import android.widget.ScrollView
import android.widget.TextView

/**
 * Una trama in un riquadro di [lines] righe che scorre da sola (pausa, scorrimento lento fino in fondo, pausa, ritorno)
 * quando è più lunga: si legge tutta anche se il focus è su una card e non sul testo.
 */
class AutoScrollText(context: Context, private val lines: Int = 3, sizeSp: Float = 16f) : ScrollView(context) {
    private val tv: TextView = context.label(sizeSp = sizeSp).apply { setLineSpacing(0f, 1.15f) }
    private var anim: ValueAnimator? = null

    init {
        isVerticalScrollBarEnabled = false
        isFocusable = false
        overScrollMode = OVER_SCROLL_NEVER
        addView(tv)
    }

    fun setText(text: CharSequence) {
        tv.text = text
        anim?.cancel(); scrollTo(0, 0)
        post { restart() }
    }

    override fun onMeasure(w: Int, h: Int) {
        val lineH = (tv.paint.fontMetrics.let { it.bottom - it.top } * 1.15f).toInt()
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(lineH * lines + dp(4), MeasureSpec.EXACTLY))
    }

    override fun onTouchEvent(ev: MotionEvent?) = false

    private fun restart() {
        anim?.cancel()
        val range = (tv.height - height).coerceAtLeast(0)
        if (range <= 0 || !isAttachedToWindow) return
        // ~28 px/s: abbastanza lento per leggere; pausa di 2,5 s in cima e in fondo.
        val ms = (range * 1000L / 28).coerceAtLeast(1500)
        anim = ValueAnimator.ofInt(0, range).apply {
            duration = ms; startDelay = 2500; interpolator = LinearInterpolator()
            addUpdateListener { scrollTo(0, it.animatedValue as Int) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(a: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(a: android.animation.Animator) {
                    if (cancelled) return
                    postDelayed({ scrollTo(0, 0); restart() }, 2500)
                }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }
}
