package it.ron1n.tvos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.view.View
import android.widget.FrameLayout

/**
 * La barra di navigazione a tutta altezza sul bordo sinistro, come in Nuvio: dietro le icone c'è
 * lo sfondo sfocato e scurito che sfuma verso destra (la «sfocatura finale»), così non c'è un
 * bordo netto con i contenuti. Chiusa è stretta (icone), aperta si allarga e il velo con lei.
 */
class SidebarPanel(context: Context) : FrameLayout(context) {
    private val blur = Paint(Paint.FILTER_BITMAP_FLAG)
    private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val tint = Paint()
    private val solid = Paint().apply { color = 0xFF000000.toInt() }
    private val fadePaint = Paint()
    private val matrix = Matrix()
    private var shader: BitmapShader? = null
    private var shaderFor: android.graphics.Bitmap? = null
    private var maskW = -1
    private var tintW = -1
    private val onStyle: () -> Unit = { invalidate() }

    /** 0 = chiusa (velo leggero), 1 = aperta (velo pieno). */
    var openness = 0f
        set(v) { field = v; invalidate() }

    init { setWillNotDraw(false); clipChildren = false; clipToPadding = false }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Surfaces.listen(onStyle) }
    override fun onDetachedFromWindow() { Surfaces.unlisten(onStyle); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f) return
        val screen = rootView
        val b = Surfaces.backdrop
        // Nera, ma sfumata sul bordo destro: nessuno stacco netto con i contenuti (la «sfocatura finale» di ron1n-tv).
        val fade = minOf(dp(44f).toFloat(), w * 0.45f)
        val edge = w - fade
        canvas.drawRect(0f, 0f, edge, h, solid)
        fadePaint.shader = LinearGradient(edge, 0f, w, 0f, intArrayOf(0xFF000000.toInt(), 0xCC000000.toInt(), 0x55000000, 0x00000000), floatArrayOf(0f, 0.35f, 0.75f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(edge, 0f, w, h, fadePaint)
        if (true) return
        val layer = canvas.saveLayer(0f, 0f, w, h, null)
        if (b != null && Surfaces.kind == it.ron1n.tvos.settings.SurfaceKind.GLASS) {
            if (b !== shaderFor) { shaderFor = b; shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            matrix.reset()
            matrix.setScale(screen.width / b.width.toFloat(), screen.height / b.height.toFloat())
            shader!!.setLocalMatrix(matrix)
            blur.shader = shader
            canvas.drawRect(0f, 0f, w, h, blur)
        }
        // Velo scuro che sfuma verso destra: più forte quando la barra è aperta.
        val a = (0xB3 + (0x4D * openness)).toInt().coerceAtMost(0xE6)
        if (tintW != width) { tintW = width }
        tint.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf((a shl 24), ((a * 0.85f).toInt() shl 24), ((a * 0.35f).toInt() shl 24), 0), floatArrayOf(0f, 0.55f, 0.85f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, tint)
        // Maschera: tutto opaco a sinistra, trasparente sul bordo destro.
        if (maskW != width) {
            maskW = width
            mask.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt(), 0x66000000, 0x00000000), floatArrayOf(0f, 0.55f, 0.85f, 1f), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w, h, mask)
        canvas.restoreToCount(layer)
    }
}
