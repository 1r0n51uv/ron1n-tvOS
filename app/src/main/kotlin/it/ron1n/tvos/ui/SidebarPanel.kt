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
import it.ron1n.tvos.settings.SidebarStyle
import it.ron1n.tvos.settings.SurfaceKind

/**
 * La barra di navigazione a tutta altezza sul bordo sinistro, come in Nuvio: dietro le icone c'è
 * lo sfondo sfocato e scurito che sfuma verso destra (la «sfocatura finale»), così non c'è un
 * bordo netto con i contenuti. Chiusa è stretta (icone), aperta si allarga e il velo con lei.
 * Con «Liquid Glass» ([Surfaces.glassSidebar]) al posto della fascia nera c'è una capsula di vetro staccata dal bordo,
 * chiara o scura secondo la scelta (non dipende dallo stile dei pannelli), che si allarga con la barra.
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
    /** La capsula di vetro (solo con la barra in Liquid Glass): dietro le voci, staccata dai bordi. */
    private val glass = GlassFrame(context, 28f, lensDp = 10f)
    private val onStyle: () -> Unit = {
        glass.visibility = if (Surfaces.glassSidebar()) View.VISIBLE else View.GONE
        glass.ownKind = if (Surfaces.sidebar == SidebarStyle.GLASS_DARK) SurfaceKind.GLASS_DARK else SurfaceKind.GLASS
        invalidate()
    }

    /** Chiusa il vetro è limpido (dietro le icone si vede lo sfondo nitido); aperta si smeriglia, perché i nomi si leggano sopra i contenuti. */
    private fun frost() = FROST_CLOSED + (FROST_OPEN - FROST_CLOSED) * openness

    /** 0 = chiusa (velo leggero), 1 = aperta (velo pieno). Aperta, a destra delle voci c'è una lunga sfumatura (padding destro). */
    var openness = 0f
        set(v) {
            field = v
            glass.frost = frost()
            val pad = (dp(FADE_OPEN) * v).toInt()
            if (paddingRight != pad) setPadding(paddingLeft, paddingTop, pad, paddingBottom)
            invalidate()
        }

    companion object {
        /** Larghezza della colonna chiusa e delle voci a barra aperta, in dp. */
        const val CLOSED = 84
        const val OPEN = 300
        /** Quanto si allunga la sfumatura oltre le voci a barra aperta, in dp (come ron1n-tv: nessun bordo netto). */
        const val FADE_OPEN = 260

        /** La larghezza del pannello (voci + sfumatura) per un'apertura da 0 a 1. */
        fun widthFor(c: Context, t: Float): Int = c.dp(CLOSED) + ((c.dp(OPEN) + c.dp(FADE_OPEN) - c.dp(CLOSED)) * t).toInt()
        fun opennessFor(c: Context, width: Int): Float = ((width - c.dp(CLOSED)).toFloat() / (c.dp(OPEN) + c.dp(FADE_OPEN) - c.dp(CLOSED))).coerceIn(0f, 1f)

        /**
         * Lo sfondo di una voce. Chiusa: un cerchio attorno all'icona (pieno col focus). Aperta: una fascia attaccata al bordo
         * sinistro che sfuma verso destra, senza estremità arrotondata (come ron1n-tv).
         */
        fun itemBackground(c: Context, open: Boolean, focused: Boolean, selected: Boolean): android.graphics.drawable.Drawable? =
            if (open && Surfaces.glassSidebar()) {
                // Nel vetro: pillole arrotondate dentro la capsula, bianche col focus (come i comandi in vetro).
                if (!focused && !selected) null
                else android.graphics.drawable.InsetDrawable(android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = c.dp(22).toFloat(); setColor(if (focused) Tv.FOCUS_FILL else 0x2EFFFFFF)
                }, c.dp(INSET + 12), 0, c.dp(INSET + 12), 0)
            } else if (!open) android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = c.dp(22).toFloat()
                setColor(if (focused) Tv.FOCUS_FILL else if (selected) 0x2EFFFFFF else 0)
            } else when {
                focused -> android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x59FFFFFF, 0x38FFFFFF, 0x14FFFFFF, 0x00FFFFFF))
                selected -> android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x24FFFFFF, 0x10FFFFFF, 0x00FFFFFF))
                else -> null
            }

        /** Il colore di icona e testo: scuro solo sul cerchio chiaro della barra chiusa. */
        fun itemInk(open: Boolean, focused: Boolean): Int = if (focused && (!open || Surfaces.glassSidebar())) Tv.DARK else Palette.TEXT

        /** Distanza della capsula di vetro dai bordi, in dp. */
        const val INSET = 10
        private const val FROST_CLOSED = 0.3f
        private const val FROST_OPEN = 0.85f
    }

    init {
        setWillNotDraw(false); clipChildren = false; clipToPadding = false
        glass.isFocusable = false
        glass.frost = frost()
        addView(glass, 0, LayoutParams(0, 0))
        onStyle()
    }

    /** La capsula segue la parte con le voci (senza la sfumatura a destra), staccata dai bordi. */
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val inset = dp(INSET)
        val w = (width - paddingRight - 2 * inset).coerceAtLeast(0)
        val h = (height - 2 * dp(16)).coerceAtLeast(0)
        if (glass.width != w || glass.height != h) glass.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        glass.layout(inset, dp(16), inset + w, dp(16) + h)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Surfaces.listen(onStyle); onStyle() }
    override fun onDetachedFromWindow() { Surfaces.unlisten(onStyle); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f) return
        // In vetro la capsula si disegna da sé (figlia [glass]): niente fascia nera.
        if (Surfaces.glassSidebar()) return
        val screen = rootView
        val b = Surfaces.backdrop
        // Nera, ma sfumata sul bordo destro: nessuno stacco netto con i contenuti (la «sfocatura finale» di ron1n-tv).
        // Chiusa una sfumatura corta; aperta lunga, oltre le voci, fino a metà schermo circa.
        val fade = minOf(dp(44f) + (dp(FADE_OPEN + 140f) - dp(44f)) * openness, w * 0.75f)
        val edge = w - fade
        canvas.drawRect(0f, 0f, edge, h, solid)
        fadePaint.shader = LinearGradient(edge, 0f, w, 0f, intArrayOf(0xFF000000.toInt(), 0xE6000000.toInt(), 0xB3000000.toInt(), 0x73000000, 0x33000000, 0x00000000), floatArrayOf(0f, 0.18f, 0.38f, 0.6f, 0.82f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(edge, 0f, w, h, fadePaint)
        if (true) return
        val layer = canvas.saveLayer(0f, 0f, w, h, null)
        if (b != null && Surfaces.kind != SurfaceKind.DARK) {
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
