package it.ron1n.tvos.player

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import coil3.load
import coil3.request.crossfade
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label

/**
 * Mentre il video parte, come in Nuvio: lo sfondo del titolo scurito e il logo che pulsa al
 * centro, niente scritte «Caricamento». Sparisce al primo fotogramma.
 */
class LoadingView(c: Context) : FrameLayout(c) {
    private val back = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0.55f }
    private val logo = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; adjustViewBounds = true; visibility = View.GONE }
    private val name = c.label(sizeSp = 44f, bold = true).apply { gravity = Gravity.CENTER; maxLines = 2 }
    private var pulse: ValueAnimator? = null

    init {
        setBackgroundColor(0xFF000000.toInt())
        addView(back, LayoutParams(MATCH, MATCH))
        addView(android.view.View(c).apply { setBackgroundColor(0x66000000) }, LayoutParams(MATCH, MATCH))
        addView(logo, LayoutParams(c.dp(460), c.dp(180), Gravity.CENTER))
        addView(name, LayoutParams(c.dp(900), WRAP, Gravity.CENTER))
    }

    /** Il logo nella posizione e misura date (x, y, larghezza, altezza in px) invece che al centro: continuità con la schermata di prima. */
    fun anchorLogo(rect: IntArray) {
        // Il logo parte dalla posizione e misura di prima e va al centro, poi pulsa (caricamento).
        logo.post {
            val loc = IntArray(2).also { logo.getLocationOnScreen(it) }
            val w = logo.width.coerceAtLeast(1)
            val k = (rect[2].toFloat() / w).coerceIn(0.3f, 3f)
            logo.pivotX = 0f; logo.pivotY = 0f
            logo.scaleX = k; logo.scaleY = k
            logo.translationX = (rect[0] - loc[0]).toFloat(); logo.translationY = (rect[1] - loc[1]).toFloat()
            logo.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f).setDuration(450).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
    }

    fun setArt(backdrop: String, logoUrl: String, title: String) {
        if (backdrop.isNotEmpty()) back.load(backdrop) { crossfade(true) }
        if (logoUrl.isNotEmpty()) { logo.visibility = View.VISIBLE; name.visibility = View.GONE; logo.load(logoUrl) { crossfade(true) } }
        else { logo.visibility = View.GONE; name.visibility = View.VISIBLE; name.text = title }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        pulse = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1300
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                val f = it.animatedValue as Float
                val a = 0.45f + 0.55f * f
                val sc = 0.94f + 0.08f * f
                listOf<View>(logo, name).forEach { v -> v.alpha = a; v.scaleX = sc; v.scaleY = sc }
            }
            start()
        }
    }

    override fun onDetachedFromWindow() { pulse?.cancel(); pulse = null; super.onDetachedFromWindow() }

    /** Sparisce con una dissolvenza e si toglie dal mezzo. */
    fun dismiss() {
        if (visibility != View.VISIBLE) return
        animate().alpha(0f).setDuration(350).withEndAction { visibility = View.GONE; pulse?.cancel() }.start()
    }
}

/** Piccolo cerchio che ruota, per quando il video si ferma a metà a caricare (senza testo). */
class SpinnerView(c: Context) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFFFFFF.toInt(); strokeCap = Paint.Cap.ROUND; strokeWidth = c.dp(4f).toFloat() }
    private val rect = RectF()
    private var angle = 0f
    private var anim: ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 900; repeatCount = ValueAnimator.INFINITE; interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { angle = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        val pad = paint.strokeWidth
        rect.set(pad, pad, width - pad, height - pad)
        canvas.drawArc(rect, angle, 270f, false, paint)
    }
}
