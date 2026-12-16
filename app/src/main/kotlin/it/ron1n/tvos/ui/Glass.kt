package it.ron1n.tvos.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import it.ron1n.tvos.settings.SurfaceKind

/**
 * Lo stile delle superfici (ADR 0014): un solo punto da cui widget, tile e banner leggono come
 * disegnarsi. Con il vetro c'è una copia piccola e sfocata dello sfondo, calcolata una volta
 * a ogni cambio di sfondo: mai sfocatura in tempo reale.
 */
object Surfaces {
    var kind: SurfaceKind = SurfaceKind.GLASS
        private set
    var backdrop: Bitmap? = null
        private set
    private val listeners = mutableSetOf<() -> Unit>()

    /** La copia sfocata dello sfondo, già pronta ([Blur.glass]); `null` = sfondo predefinito. */
    fun setBackdrop(blurred: Bitmap?) {
        backdrop = blurred
        listeners.toList().forEach { it() }
    }

    fun setKind(kind: SurfaceKind) {
        if (this.kind == kind) return
        this.kind = kind
        listeners.toList().forEach { it() }
    }

    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
}

/**
 * Pannello con angoli arrotondati. Vetro: disegna la parte di sfondo sfocato che sta dietro di
 * sé (come `Ui.glassBackdrop` del launcher), più un velo chiaro. Scuro: pannello pieno.
 */
open class GlassFrame(context: Context, private val radiusDp: Float = 22f) : FrameLayout(context) {

    private val path = Path()
    private val rect = RectF()
    private val src = Rect()
    private val dst = Rect()
    private val loc = IntArray(2)
    private var lastX = Int.MIN_VALUE
    private var lastY = Int.MIN_VALUE
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val onStyle: () -> Unit = { invalidate() }

    // Quando la lista scorre il pannello si sposta senza ridisegnarsi: si ridisegna se la
    // posizione sullo schermo è cambiata, perché lo sfondo dietro è diverso.
    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        if (Surfaces.kind == SurfaceKind.GLASS) {
            getLocationInWindow(loc)
            if (loc[0] != lastX || loc[1] != lastY) invalidate()
        }
        true
    }

    init {
        setWillNotDraw(false)
        clipToOutline = false
        // Ombra del focus: quando la view si alza (translationZ) il sistema la disegna dal contorno.
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, view.dp(radiusDp).toFloat())
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Surfaces.listen(onStyle)
        viewTreeObserver.addOnPreDrawListener(preDraw)
    }

    override fun onDetachedFromWindow() {
        Surfaces.unlisten(onStyle)
        viewTreeObserver.removeOnPreDrawListener(preDraw)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val r = dp(radiusDp).toFloat()
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        path.reset()
        path.addRoundRect(rect, r, r, Path.Direction.CW)
        val focused = isFocused || hasFocus()
        val backdrop = Surfaces.backdrop
        if (Surfaces.kind == SurfaceKind.GLASS && backdrop != null) {
            getLocationInWindow(loc)
            lastX = loc[0]
            lastY = loc[1]
            val screen = rootView
            canvas.save()
            canvas.clipPath(path)
            src.set(0, 0, backdrop.width, backdrop.height)
            dst.set(-loc[0], -loc[1], -loc[0] + screen.width, -loc[1] + screen.height)
            canvas.drawBitmap(backdrop, src, dst, bitmapPaint)
            fill.color = if (focused) 0x40FFFFFF else 0x1FFFFFFF
            canvas.drawRect(rect, fill)
            canvas.restore()
            stroke.color = if (focused) 0xE6FFFFFF.toInt() else 0x40FFFFFF
        } else {
            fill.color = if (focused) 0xF2262B36.toInt() else 0xD9151820.toInt()
            canvas.drawPath(path, fill)
            stroke.color = if (focused) 0xE6FFFFFF.toInt() else 0x1FFFFFFF
        }
        stroke.strokeWidth = dp(if (focused) 2.5f else 1f).toFloat()
        val half = stroke.strokeWidth / 2
        rect.inset(half, half)
        canvas.drawRoundRect(rect, r - half, r - half, stroke)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        invalidate()
    }
}

// Sfocatura presa da tvOS-Launcher (1r0n51uv/tvOS-Launcher@3190b16,
// src/com/techgenius/tvoslauncher/Ui.java: glassBackdrop, blurInPlace, boxBlur).
object Blur {
    private const val W = 192
    private const val H = 108

    /** Copia 192×108 dello sfondo, più satura e un po' più chiara, sfocata con tre box blur. */
    fun glass(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val cm = ColorMatrix().apply {
            setSaturation(1.5f)
            postConcat(ColorMatrix(floatArrayOf(
                0.9f, 0f, 0f, 0f, 6f,
                0f, 0.9f, 0f, 0f, 6f,
                0f, 0f, 0.9f, 0f, 6f,
                0f, 0f, 0f, 1f, 0f,
            )))
        }
        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) }
        Canvas(out).drawBitmap(src, null, Rect(0, 0, W, H), p)
        blurInPlace(out, 4, 3)
        return out
    }

    private fun blurInPlace(b: Bitmap, radius: Int, passes: Int) {
        val w = b.width
        val h = b.height
        val px = IntArray(w * h)
        val tmp = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        repeat(passes) {
            boxBlur(px, tmp, w, h, radius, true)
            boxBlur(tmp, px, w, h, radius, false)
        }
        b.setPixels(px, 0, w, 0, 0, w, h)
    }

    private fun boxBlur(input: IntArray, out: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val len = if (horizontal) w else h
        val lines = if (horizontal) h else w
        fun at(l: Int, k: Int) = if (horizontal) l * w + k else k * w + l
        for (l in 0 until lines) {
            var ra = 0
            var ga = 0
            var ba = 0
            val n = 2 * r + 1
            for (i in -r..r) {
                val c = input[at(l, i.coerceIn(0, len - 1))]
                ra += (c shr 16) and 0xFF; ga += (c shr 8) and 0xFF; ba += c and 0xFF
            }
            for (i in 0 until len) {
                out[at(l, i)] = (0xFF shl 24) or ((ra / n) shl 16) or ((ga / n) shl 8) or (ba / n)
                val co = input[at(l, (i - r).coerceIn(0, len - 1))]
                val ci = input[at(l, (i + r + 1).coerceIn(0, len - 1))]
                ra += ((ci shr 16) and 0xFF) - ((co shr 16) and 0xFF)
                ga += ((ci shr 8) and 0xFF) - ((co shr 8) and 0xFF)
                ba += (ci and 0xFF) - (co and 0xFF)
            }
        }
    }
}
