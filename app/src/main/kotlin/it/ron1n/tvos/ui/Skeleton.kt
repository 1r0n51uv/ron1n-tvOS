package it.ron1n.tvos.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout

/**
 * Un segnaposto che luccica mentre il contenuto arriva (come Nuvio): al posto del testo e delle
 * immagini che non ci sono ancora, così le descrizioni non compaiono di scatto. Un solo
 * animatore condiviso fa muovere tutti i segnaposto in sincrono.
 */
class SkeletonView(context: Context, private val radiusDp: Float = 8f, private val base: Int = 0x1FFFFFFF) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val matrix = Matrix()
    private val tick: () -> Unit = { invalidate() }

    // Solo mentre si vede davvero: i segnaposto dell'hero restano nella schermata, nascosti, e tenevano l'animazione accesa per sempre,
    // anche dietro un ingresso HDMI o il player.
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) Shimmer.attach(tick) else Shimmer.detach(tick)
    }
    override fun onDetachedFromWindow() { Shimmer.detach(tick); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = dp(radiusDp).toFloat().coerceAtMost(h / 2)
        rect.set(0f, 0f, w, h)
        paint.shader = null
        paint.color = base
        canvas.drawRoundRect(rect, r, r, paint)
        // La fascia di luce scorre da sinistra a destra su tutta la larghezza dello schermo.
        val span = (rootView.width.takeIf { it > 0 } ?: width).toFloat()
        val loc = IntArray(2); getLocationInWindow(loc)
        val x = -span * 0.3f + (span * 1.6f) * Shimmer.phase - loc[0]
        paint.shader = LinearGradient(0f, 0f, span * 0.3f, 0f, intArrayOf(0x00FFFFFF, 0x2EFFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            .also { matrix.setTranslate(x, 0f); it.setLocalMatrix(matrix) }
        canvas.drawRoundRect(rect, r, r, paint)
    }
}

object Shimmer {
    var phase = 0f
        private set
    private val users = mutableSetOf<() -> Unit>()
    private var anim: ValueAnimator? = null

    fun attach(u: () -> Unit) {
        users += u
        if (anim == null) {
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1400
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { phase = it.animatedValue as Float; users.toList().forEach { f -> f() } }
                start()
            }
        }
    }

    fun detach(u: () -> Unit) {
        users -= u
        if (users.isEmpty()) { anim?.cancel(); anim = null }
    }
}

/** Una colonna di righe-segnaposto: ogni numero è la larghezza in dp di una riga. */
fun Context.skeletonLines(widthsDp: List<Int>, heightDp: Int = 14, gapDp: Int = 10): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    widthsDp.forEach { w ->
        addView(SkeletonView(context, radiusDp = heightDp / 2f), LinearLayout.LayoutParams(dp(w), dp(heightDp)).apply { bottomMargin = dp(gapDp) })
    }
}
