package it.ron1n.tvos.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** Un interruttore a pillola con la manopola che scorre (al posto di «Acceso / Spento»). Non prende il focus: lo prende la riga. */
class SwitchView(context: Context) : View(context) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); setShadowLayer(4f, 0f, 2f, 0x66000000) }
    private val rect = RectF()
    private var pos = 0f
    private var silent = false
    private var anim: ValueAnimator? = null
    var checked = false
        set(v) { if (field == v) return; field = v; if (!silent) animate(v) }
    /** Colori quando la riga ha il focus (fondo chiaro): il binario si scurisce. */
    var onLight = false
        set(v) { field = v; invalidate() }

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }

    /** Imposta senza animare (alla creazione della riga). */
    fun set(v: Boolean) { anim?.cancel(); silent = true; checked = v; silent = false; pos = if (v) 1f else 0f; invalidate() }

    private fun animate(v: Boolean) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(pos, if (v) 1f else 0f).apply { duration = 160; addUpdateListener { pos = it.animatedValue as Float; invalidate() }; start() }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val off = if (onLight) 0x33101218 else 0x40FFFFFF
        val on = 0xFF34C759.toInt()
        track.color = blend(off, on, pos)
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, h / 2, h / 2, track)
        val r = h / 2 - dp(3f)
        val cx = h / 2 + (w - h) * pos
        canvas.drawCircle(cx, h / 2, r, knob)
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(x: Int, s: Int) = (x shr s) and 0xFF
        fun m(s: Int) = (ch(a, s) + (ch(b, s) - ch(a, s)) * t).toInt()
        return (m(24) shl 24) or (m(16) shl 16) or (m(8) shl 8) or m(0)
    }
}
