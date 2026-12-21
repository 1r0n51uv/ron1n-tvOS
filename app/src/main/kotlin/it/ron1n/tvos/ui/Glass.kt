package it.ron1n.tvos.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.Shader
import android.os.Build
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import it.ron1n.tvos.settings.SidebarStyle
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

    /** Liquid Glass: rifrazione ai bordi, luce sul bordo e tinta, ciascuno da 0 a 3 (ADR 0029). */
    var refraction = 2
        private set
    var rim = 1
        private set
    var tint = 1
        private set

    fun setGlass(refraction: Int, rim: Int, tint: Int) {
        if (this.refraction == refraction && this.rim == rim && this.tint == tint) return
        this.refraction = refraction
        this.rim = rim
        this.tint = tint
        listeners.toList().forEach { it() }
    }

    fun refractionK() = when (refraction) { 0 -> 0f; 1 -> 0.5f; 2 -> 1f; else -> 1.7f }
    fun rimK() = when (rim) { 0 -> 0.5f; 1 -> 1f; else -> 1.6f }
    fun tintK() = when (tint) { 0 -> 0.55f; 1 -> 1f; else -> 1.7f }

    /** Le impostazioni del vetro non si regolano più una per una: valgono quelle di [SurfaceKind]. */
    fun use(kind: SurfaceKind) {
        setKind(kind)
        if (kind == SurfaceKind.GLASS_DARK) setGlass(3, 1, 1) else setGlass(3, 2, 1)
    }

    /** Lo stile della barra laterale (Impostazioni → Aspetto), indipendente da quello dei pannelli. */
    var sidebar = SidebarStyle.FADE
        private set

    fun setSidebar(style: SidebarStyle?) {
        val to = style ?: SidebarStyle.FADE
        if (sidebar == to) return
        sidebar = to
        listeners.toList().forEach { it() }
    }

    fun glassSidebar() = sidebar != SidebarStyle.FADE

    fun setKind(kind: SurfaceKind) {
        if (this.kind == kind) return
        this.kind = kind
        listeners.toList().forEach { it() }
    }

    /** Base neutra per le pagine col fondo scuro (TV, app): il vetro non deve riflettere l'ultimo titolo visto. */
    fun setNeutral(color: Int = 0xFF1A1D2A.toInt()) {
        val b = Bitmap.createBitmap(192, 108, Bitmap.Config.ARGB_8888)
        b.eraseColor(color)
        setBackdrop(b)
    }

    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
}

/**
 * Pannello con angoli arrotondati. Vetro: disegna la parte di sfondo sfocato che sta dietro di
 * sé (come `Ui.glassBackdrop` del launcher), più un velo chiaro. Scuro: pannello pieno.
 */
open class GlassFrame(context: Context, private val radiusDp: Float = 22f, private val lensDp: Float = 7f) : FrameLayout(context) {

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
        if (kind != SurfaceKind.DARK) {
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

    // Liquid Glass preso da tvOS-Launcher (MainActivity.LiquidGlass): corpo = sfondo sfocato,
    // bordo-lente con lo sfondo ingrandito, tinta che segue la luminosità, riflesso in alto e
    // bordo che prende la luce in diagonale. Qui un solo livello, senza cache a bitmap.
    private val body = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val lens = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { style = Paint.Style.STROKE; alpha = 150 }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tmp = RectF()
    private val matrix = Matrix()
    private var shaderFor: Bitmap? = null
    private var bodyShader: BitmapShader? = null
    private var lensShader: BitmapShader? = null
    private var shapeKey = ""
    private var lumFor: Bitmap? = null
    private var lumX = Int.MIN_VALUE
    private var lumY = Int.MIN_VALUE
    private var tintArgb = 0x1F000000
    /** Stile proprio di questo pannello; `null` = quello scelto per tutti i pannelli. */
    var ownKind: SurfaceKind? = null
        set(v) { if (field != v) { field = v; shapeKey = ""; invalidate() } }
    private val kind get() = ownKind ?: Surfaces.kind
    /** Quanto è opaca la copia sfocata dello sfondo: sotto 1 si vede attraverso, nitido, quello che c'è dietro (vetro limpido invece che smerigliato). */
    var frost = 1f
        set(v) { if (field != v) { field = v; invalidate() } }
    /** Velatura scura in più per i pannelli grandi con testo (fonti, scelte del player). */
    var shade = 0
    /** Senza vetro né bordo: il pannello fa solo da contenitore (il carosello della home, sotto cui gira il trailer). */
    var flat = false
        set(v) { field = v; invalidate() }

    override fun onDraw(canvas: Canvas) {
        if (flat) return
        val r = dp(radiusDp).toFloat()
        val w = width.toFloat()
        val h = height.toFloat()
        // Un pannello che contiene il focus (fonti, capsula del player) resta vetro: si schiarisce solo un comando focalizzato.
        val focused = isFocused || (isFocusable && hasFocus())
        // Con uno stile proprio resta vetro anche prima che ci sia uno sfondo.
        val backdrop = Surfaces.backdrop ?: if (ownKind != null) NEUTRAL else null
        if (kind == SurfaceKind.DARK || backdrop == null) {
            drawDark(canvas, r, focused)
            return
        }
        getLocationInWindow(loc)
        lastX = loc[0]
        lastY = loc[1]
        val screen = rootView
        if (backdrop !== shaderFor) {
            shaderFor = backdrop
            bodyShader = BitmapShader(backdrop, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            lensShader = BitmapShader(backdrop, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            body.shader = bodyShader
            lens.shader = lensShader
            lumFor = null
        }
        val rk = Surfaces.refractionK()
        place(bodyShader!!, backdrop, screen, 1f)
        val lensW = minOf(dp(lensDp) * rk, minOf(w, h) / 3f)
        if (lensW > 0f) place(lensShader!!, backdrop, screen, 1f + 0.04f * rk)
        rect.set(0f, 0f, w, h)
        body.alpha = (255 * frost).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(rect, r, r, body)
        if (lensW > 0f && !focused) {
            lens.strokeWidth = lensW
            tmp.set(lensW / 2, lensW / 2, w - lensW / 2, h - lensW / 2)
            canvas.drawRoundRect(tmp, maxOf(0f, r - lensW / 2), maxOf(0f, r - lensW / 2), lens)
        }
        // Tinta: segue la luminosità dello sfondo (più scura sul chiaro, un velo chiaro sullo scuro).
        if (lumFor !== backdrop || Math.abs(loc[0] - lumX) > 32 || Math.abs(loc[1] - lumY) > 32) {
            lumFor = backdrop
            lumX = loc[0]
            lumY = loc[1]
            tintArgb = tintFor(luminanceBehind(backdrop, screen))
        }
        var tint = if (focused) 0x52FFFFFF else tintArgb
        if (Surfaces.tint != 1 && !focused) {
            tint = (minOf(255, Math.round((tint ushr 24) * Surfaces.tintK())) shl 24) or (tint and 0xFFFFFF)
        }
        fill.color = tint
        canvas.drawRoundRect(rect, r, r, fill)
        if (shade != 0 && !focused) { fill.color = shade; canvas.drawRoundRect(rect, r, r, fill) }
        // Liquid glass scuro: lo stesso vetro con un velo nero sopra (il bordo di luce resta).
        if (kind == SurfaceKind.GLASS_DARK && !focused) { fill.color = 0x8C000000.toInt(); canvas.drawRoundRect(rect, r, r, fill) }
        val key = "$w×$h·${rimK()}"
        if (key != shapeKey) {
            shapeKey = key
            glow.shader = LinearGradient(0f, 0f, 0f, h * 0.5f, 0x1FFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            rim.strokeWidth = dp(1.1f).toFloat()
            rim.shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(rimA(0xD9), rimA(0x40), rimA(0x14), rimA(0x26), rimA(0x8C)),
                floatArrayOf(0f, 0.22f, 0.5f, 0.78f, 1f), Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(rect, r, r, glow)
        val inset = rim.strokeWidth / 2
        tmp.set(inset, inset, w - inset, h - inset)
        canvas.drawRoundRect(tmp, r - inset, r - inset, rim)
    }

    private fun drawDark(canvas: Canvas, r: Float, focused: Boolean) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        path.reset()
        path.addRoundRect(rect, r, r, Path.Direction.CW)
        fill.color = if (focused) 0xF2262B36.toInt() else 0xD9151820.toInt()
        canvas.drawPath(path, fill)
        stroke.color = if (focused) 0xE6FFFFFF.toInt() else 0x1FFFFFFF
        stroke.strokeWidth = dp(if (focused) 2.5f else 1f).toFloat()
        val half = stroke.strokeWidth / 2
        rect.inset(half, half)
        canvas.drawRoundRect(rect, r - half, r - half, stroke)
    }

    /** Mette lo sfondo a tutto schermo dietro questo pannello, eventualmente ingrandito dal centro. */
    private fun place(sh: BitmapShader, b: Bitmap, screen: View, zoom: Float) {
        matrix.reset()
        matrix.setScale(screen.width / b.width.toFloat(), screen.height / b.height.toFloat())
        matrix.postTranslate(-loc[0].toFloat(), -loc[1].toFloat())
        if (zoom != 1f) matrix.postScale(zoom, zoom, width / 2f, height / 2f)
        sh.setLocalMatrix(matrix)
    }

    /** Con uno stile proprio la luce sul bordo è quella che [Surfaces.use] dà a quello stile. */
    private fun rimK() = when (ownKind) { null -> Surfaces.rimK(); SurfaceKind.GLASS_DARK -> 1f; else -> 1.6f }

    private fun rimA(a: Int) = (minOf(255, Math.round(a * rimK())) shl 24) or 0xFFFFFF

    private fun luminanceBehind(b: Bitmap, screen: View): Float {
        val sx = b.width / screen.width.toFloat()
        val sy = b.height / screen.height.toFloat()
        val x0 = ((loc[0]) * sx).toInt().coerceIn(0, b.width - 1)
        val y0 = ((loc[1]) * sy).toInt().coerceIn(0, b.height - 1)
        val x1 = ((loc[0] + width) * sx).toInt().coerceIn(0, b.width - 1)
        val y1 = ((loc[1] + height) * sy).toInt().coerceIn(0, b.height - 1)
        if (x1 < x0 || y1 < y0) return 0.3f
        var sum = 0f
        for (j in 0 until 4) {
            val py = y0 + (y1 - y0) * j / 3
            for (i in 0 until 4) {
                val px = b.getPixel(x0 + (x1 - x0) * i / 3, py)
                sum += (0.2126f * Color.red(px) + 0.7152f * Color.green(px) + 0.0722f * Color.blue(px)) / 255f
            }
        }
        return sum / 16f
    }

    private fun tintFor(lum: Float): Int {
        if (lum >= 0.45f) {
            val a = Math.round(0x1F + (minOf(lum, 0.85f) - 0.45f) / 0.4f * (0x5C - 0x1F))
            return a shl 24
        }
        val a = Math.round((0.45f - maxOf(lum, 0.05f)) / 0.4f * 0x24)
        return (a shl 24) or 0xFFFFFF
    }

    private companion object {
        val NEUTRAL: Bitmap by lazy { Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF1A1D2A.toInt()) } }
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
    fun glass(src: Bitmap, saturation: Float = 1.6f, gain: Float = 1.05f, lift: Float = 14f): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val cm = ColorMatrix().apply {
            setSaturation(saturation)
            postConcat(ColorMatrix(floatArrayOf(
                gain, 0f, 0f, 0f, lift,
                0f, gain, 0f, 0f, lift,
                0f, 0f, gain, 0f, lift,
                0f, 0f, 0f, 1f, 0f,
            )))
        }
        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) }
        Canvas(out).drawBitmap(src, null, Rect(0, 0, W, H), p)
        blurInPlace(out, 3, 3)
        return out
    }

    /** Sfocatura morbida «a vetro smerigliato» come le anteprime non viste di Nuvio: riduce di [factor], sfoca (raggio [radius] sull'originale) e torna piccola; ingrandita a schermo resta liscia. */
    fun soft(src: Bitmap, radius: Int = 25, factor: Int = 4): Bitmap {
        val w = (src.width / factor).coerceAtLeast(1); val h = (src.height / factor).coerceAtLeast(1)
        val out = Bitmap.createScaledBitmap(src, w, h, true).copy(Bitmap.Config.ARGB_8888, true)
        blurInPlace(out, ((radius + factor / 2) / factor).coerceAtLeast(1), 3)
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
