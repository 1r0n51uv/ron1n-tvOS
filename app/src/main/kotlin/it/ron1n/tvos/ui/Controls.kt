package it.ron1n.tvos.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import it.ron1n.tvos.settings.FocusStyle
import kotlinx.coroutines.launch
import coil3.load
import coil3.request.allowHardware
import coil3.request.crossfade

/**
 * I comandi in stile Apple (ADR 0032). Il vetro sta solo sui comandi che galleggiano sopra i
 * contenuti: pulsanti a pillola, pulsanti rotondi, pannelli. Col focus il comando diventa bianco
 * pieno con testo e icona scuri, si ingrandisce e si alza.
 */
object Tv {
    const val DARK = 0xFF101218.toInt()
    const val FOCUS_FILL = 0xFFF5F5F7.toInt()

    /** Colori del testo nei comandi: chiaro di solito, scuro col focus. */
    fun ink(focused: Boolean) = if (focused) DARK else Palette.TEXT
}

/** Un [GlassFrame] che col focus diventa un riquadro bianco pieno, come i pulsanti di tvOS. */
open class GlassButton(context: Context, radiusDp: Float) : GlassFrame(context, radiusDp, lensDp = 6f) {
    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Tv.FOCUS_FILL }
    private val box = RectF()
    private val r = radiusDp
    /** 0..1: una barra sul bordo in basso che si riempie (pulsanti «Salta» del player, come in Nuvio); 0 = niente. */
    var progress = 0f
        set(v) { field = v; invalidate() }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private var fill: ValueAnimator? = null
    /** Riempimento pieno invece della barra sul bordo: lo sfondo si colora di bianco da sinistra e il testo, sopra la parte coperta, diventa scuro. */
    var fullFill = false
    /** Col focus il pulsante diventa bianco (predefinito); spento resta vetro e si ingrandisce soltanto (pulsanti «Salta»). */
    var whiteOnFocus = true
    /** Finito il riempimento, se il pulsante ha il focus resta tutto bianco; torna liquid appena il focus si sposta. */
    var holdFilledOnFocus = false

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (!gainFocus && holdFilledOnFocus && fill == null && progress >= 1f) { progress = 0f }
    }
    /**
     * OK tenuto premuto si riconosce anche dalle ripetizioni del tasto: l'attesa di Android si annulla se intanto il pulsante perde
     * lo stato «premuto», e al rilascio partiva il clic (o niente) invece del menu.
     */
    private var longDone = false

    override fun performLongClick(): Boolean { longDone = true; return super.performLongClick() }

    private fun isOk(code: Int) = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (isOk(keyCode) && isLongClickable) {
            if (event.repeatCount == 0) longDone = false
            else if (!longDone && event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout() + LONG_GRACE_MS) { performLongClick(); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (isOk(keyCode) && longDone) { longDone = false; isPressed = false; return true }
        return super.onKeyUp(keyCode, event)
    }

    private companion object {
        /** Quanto si lascia in più all'attesa di Android prima di aprire il menu dalle ripetizioni. */
        const val LONG_GRACE_MS = 60
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }

    /** Tutte le scritte del pulsante (la pillola ne ha una, «Prossimo episodio» con anteprima due): sopra il riempimento diventano scure. */
    private fun texts(v: View, out: MutableList<android.widget.TextView> = mutableListOf()): List<android.widget.TextView> {
        if (v is android.widget.TextView) out += v
        else if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out
    }

    /** Base liquid glass col testo chiaro; la parte «coperta» dal riempimento è bianca col testo nero. */
    private fun drawFullFill(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val x = w * progress.coerceIn(0f, 1f)
        val rr = minOf(dp(r).toFloat(), h / 2f)
        val tvs = texts(this)
        val orig = tvs.map { it.currentTextColor }
        canvas.save()
        canvas.clipPath(android.graphics.Path().apply { addRoundRect(0f, 0f, w, h, rr, rr, android.graphics.Path.Direction.CW) })
        // Parte non ancora coperta: liquid glass (disegnato in onDraw), testo chiaro.
        canvas.save(); canvas.clipRect(x, 0f, w, h)
        tvs.forEach { it.setTextColor(Palette.TEXT) }; super.dispatchDraw(canvas)
        canvas.restore()
        // Parte coperta: bianco (disegnato in onDraw), testo nero.
        canvas.save(); canvas.clipRect(0f, 0f, x, h)
        tvs.forEach { it.setTextColor(Tv.DARK) }; super.dispatchDraw(canvas)
        canvas.restore()
        tvs.forEachIndexed { i, t -> t.setTextColor(orig[i]) }
        canvas.restore()
    }

    /** Riempie la barra del bordo in [ms] in modo continuo (60 fps), poi chiama [onDone]. */
    fun fillProgress(ms: Long, onDone: () -> Unit = {}) {
        fill?.cancel()
        fill = ValueAnimator.ofFloat(0.02f, 1f).apply {
            duration = ms
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { progress = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(a: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(a: android.animation.Animator) {
                    if (cancelled) return
                    fill = null
                    // Col focus resta bianco (riempito) finché il focus non si sposta; altrimenti torna liquid.
                    if (holdFilledOnFocus && isFocused) progress = 1f else onDone()
                }
            })
            start()
        }
    }

    fun stopFill() { fill?.cancel(); fill = null; progress = 0f }

    override fun dispatchDraw(canvas: Canvas) {
        if (fullFill && progress > 0f) { drawFullFill(canvas); return }
        super.dispatchDraw(canvas)
        if (progress > 0f && !fullFill) {
            val h = dp(4).toFloat()
            val rr = minOf(dp(r).toFloat(), height / 2f)
            canvas.save()
            // Ritaglia alla forma della pillola, poi riempie la fascia in basso da sinistra.
            val clip = android.graphics.Path().apply { addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), rr, rr, android.graphics.Path.Direction.CW) }
            canvas.clipPath(clip)
            canvas.drawRect(0f, height - h, width * progress.coerceIn(0f, 1f), height.toFloat(), bar)
            canvas.restore()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (fullFill && progress > 0f) {
            // Parte da liquid glass (dinamico, segue il video); man mano che avanza si riempie di bianco.
            val w = width.toFloat(); val h = height.toFloat()
            val x = w * progress.coerceIn(0f, 1f)
            val rr = minOf(dp(r).toFloat(), h / 2f)
            canvas.save()
            canvas.clipPath(android.graphics.Path().apply { addRoundRect(0f, 0f, w, h, rr, rr, android.graphics.Path.Direction.CW) })
            super.onDraw(canvas)
            canvas.drawRect(0f, 0f, x, h, fillPaint)
            canvas.restore()
            return
        }
        if (isFocused && whiteOnFocus) {
            box.set(0f, 0f, width.toFloat(), height.toFloat())
            val rr = minOf(dp(r).toFloat(), height / 2f)
            canvas.drawRoundRect(box, rr, rr, white)
        } else super.onDraw(canvas)
    }
}

/** Pulsante a pillola in vetro, con icona facoltativa. */
fun Context.glassPill(text: String, icon: Int = 0, heightDp: Int = 48, liftDp: Float = 16f, onClick: () -> Unit): GlassButton {
    val b = GlassButton(this, heightDp / 2f)
    val name = label(text, 17f, bold = true).apply { setSingleLine(); setShadowLayer(0f, 0f, 0f, 0) }
    val glyph = ImageView(this).apply { if (icon != 0) setImageResource(icon) else visibility = View.GONE }
    b.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(if (icon != 0) 22 else 28), 0, dp(28), 0)
        addView(glyph, LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(10) })
        addView(name)
    }, FrameLayout.LayoutParams(WRAP, MATCH, Gravity.CENTER))
    b.contentDescription = text
    b.focusScale(1.08f, liftDp)
    val prev = b.onFocusChangeListener
    b.setOnFocusChangeListener { v, has ->
        prev?.onFocusChange(v, has)
        val white = has && (v as? GlassButton)?.whiteOnFocus != false
        name.setTextColor(Tv.ink(white))
        glyph.imageTintList = ColorStateList.valueOf(Tv.ink(white))
        v.invalidate()
    }
    b.setOnClickListener { onClick() }
    b.layoutParams = LinearLayout.LayoutParams(WRAP, dp(heightDp))
    return b
}

/** Il testo di una pillola fatta da [glassPill], per cambiarlo dopo (es. «Aggiungi»/«Rimuovi»). */
fun GlassButton.setPillText(text: String) {
    ((getChildAt(0) as? LinearLayout)?.getChildAt(1) as? TextView)?.text = text
    contentDescription = text
}

/** Cambia (o toglie, con 0) l'icona di una pillola fatta da [glassPill]: es. la spunta sulla scelta attiva. */
fun GlassButton.setPillIcon(icon: Int) {
    val row = getChildAt(0) as? LinearLayout ?: return
    (row.getChildAt(0) as? ImageView)?.apply { if (icon != 0) { setImageResource(icon); visibility = View.VISIBLE } else visibility = View.GONE }
    row.setPadding(dp(if (icon != 0) 22 else 28), 0, dp(28), 0)
}

/** Pulsante rotondo in vetro con sola icona (player, dettaglio). */
fun Context.glassRound(icon: Int, description: String, sizeDp: Int = 52, onClick: () -> Unit): GlassButton {
    val b = GlassButton(this, sizeDp / 2f)
    val glyph = ImageView(this).apply { setImageResource(icon) }
    b.addView(glyph, FrameLayout.LayoutParams(dp(sizeDp * 0.48f), dp(sizeDp * 0.48f), Gravity.CENTER))
    b.contentDescription = description
    b.focusScale(1.12f)
    val prev = b.onFocusChangeListener
    b.setOnFocusChangeListener { v, has ->
        prev?.onFocusChange(v, has)
        glyph.imageTintList = ColorStateList.valueOf(Tv.ink(has))
        v.invalidate()
    }
    b.setOnClickListener { onClick() }
    b.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    return b
}

/** Cambia l'icona di un pulsante fatto da [glassRound]. */
fun GlassButton.setRoundIcon(icon: Int) { (getChildAt(0) as? ImageView)?.setImageResource(icon) }

/** Ritaglia la view con angoli arrotondati (o a cerchio con [oval]). */
fun View.rounded(radiusDp: Float, oval: Boolean = false) {
    clipToOutline = true
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(v: View, o: Outline) =
            if (oval) o.setOval(0, 0, v.width, v.height) else o.setRoundRect(0, 0, v.width, v.height, v.dp(radiusDp).toFloat())
    }
}

/**
 * Il focus delle locandine (ADR 0032), senza cornici di vetro:
 * - [FocusStyle.APPLE]: si ingrandisce e si alza con l'ombra, come le locandine di Apple TV;
 * - [FocusStyle.WIDE]: si allarga in orizzontale fino a [wideWidthPx] (come Nuvio) e [onWide]
 *   cambia l'immagine con lo sfondo. Un filo bianco segna il focus in entrambi i casi.
 */
fun View.posterFocus(style: () -> FocusStyle, normalWidthPx: Int, wideWidthPx: Int, delayMs: () -> Int = { 0 }, onWide: (Boolean) -> Unit = {}) {
    isFocusable = true
    isFocusableInTouchMode = false
    var anim: ValueAnimator? = null
    var opened = false
    val ring = GradientDrawable().apply { cornerRadius = dp(14f).toFloat(); setStroke(dp(3), 0xFFFFFFFF.toInt()); setColor(0) }
    val previous = onFocusChangeListener
    // Come in Nuvio: la card si apre in orizzontale solo se il focus resta lì per un attimo (Impostazioni → Aspetto);
    // scorrendo veloce le locandine restano strette e la riga non si ridisegna a ogni passo.
    fun widen(v: View, to: Int) {
        val lp = v.layoutParams ?: return
        val from = lp.width.takeIf { it > 0 } ?: normalWidthPx
        anim?.cancel()
        anim = ValueAnimator.ofInt(from, to).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener { a -> lp.width = a.animatedValue as Int; v.layoutParams = lp }
            if (to == normalWidthPx) addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { if (!v.hasFocus()) onWide(false) }
            })
            // Allargata, la card resta tutta sullo schermo: la riga scorre quanto serve (prima l'ultima visibile usciva dal bordo destro).
            else addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { if (v.hasFocus()) v.requestRectangleOnScreen(android.graphics.Rect(0, 0, v.width, v.height), false) }
            })
            start()
        }
    }
    val open = Runnable { if (hasFocus()) { opened = true; onWide(true); widen(this, wideWidthPx) } }
    setOnFocusChangeListener { v, has ->
        previous?.onFocusChange(v, has)
        v.foreground = if (has) ring else null
        if (style() == FocusStyle.APPLE) {
            v.animate().scaleX(if (has) 1.1f else 1f).scaleY(if (has) 1.1f else 1f)
                .translationZ(if (has) v.dp(18f).toFloat() else 0f).setDuration(160).start()
            return@setOnFocusChangeListener
        }
        v.scaleX = 1f; v.scaleY = 1f
        v.animate().translationZ(if (has) v.dp(12f).toFloat() else 0f).setDuration(160).start()
        v.removeCallbacks(open)
        if (has) {
            val d = delayMs()
            if (d <= 0) open.run() else v.postDelayed(open, d.toLong())
        } else if (opened || (v.layoutParams?.width ?: normalWidthPx) != normalWidthPx) {
            opened = false
            widen(v, normalWidthPx)
        }
    }
}

/** Larghezza di partenza di una locandina riciclata: senza focus torna sempre stretta. */
fun View.resetPosterWidth(normalWidthPx: Int) {
    val lp = layoutParams ?: return
    if (!hasFocus() && lp.width != normalWidthPx) { lp.width = normalWidthPx; layoutParams = lp }
    if (!hasFocus()) { foreground = null; scaleX = 1f; scaleY = 1f; translationZ = 0f }
}

/** Un'etichetta piccola su fondo semitrasparente (es. «Nuovo», qualità delle fonti). */
fun Context.chip(text: String, color: Int = Palette.TEXT, fill: Int = 0x33FFFFFF): TextView = label(text, 12f, bold = true, color = color).apply {
    setShadowLayer(0f, 0f, 0f, 0)
    setPadding(dp(8), dp(3), dp(8), dp(3))
    background = GradientDrawable().apply { cornerRadius = dp(6f).toFloat(); setColor(fill) }
}

/** Toglie tutte le view figlie in modo sicuro per il focus (prima lo sposta al genitore). */
fun ViewGroup.clearKeepingFocus() {
    if (hasFocus()) (parent as? View)?.requestFocus()
    removeAllViews()
}

/**
 * Carica [url] in questa immagine di sfondo e ne fa la base del vetro (Surfaces.backdrop): così i
 * pannelli Liquid Glass della schermata prendono i colori dello sfondo che hanno dietro.
 */
fun ImageView.loadBackdrop(url: String, scope: kotlinx.coroutines.CoroutineScope, gain: Float = 0.6f, onBlur: (android.graphics.Bitmap) -> Unit = { Surfaces.setBackdrop(it) }) {
    if (url.isEmpty()) return
    load(url) {
        crossfade(300)
        allowHardware(false)
        listener(onSuccess = { _, r ->
            val bmp = (r.image as? coil3.BitmapImage)?.bitmap ?: return@listener
            scope.launch {
                val blurred = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Blur.glass(bmp, saturation = 0.9f, gain = gain, lift = 4f) }
                onBlur(blurred)
            }
        })
    }
}

/**
 * La riga dei dati sotto un titolo, come in Nuvio (ADR 0032): «Film · Dramma · 2 h 19 min ·
 * 15 ottobre 1999» seguita dai badge IMDb e TMDB col voto. Si riempie con [set].
 */
class MetaRow(c: Context, private val sizeSp: Float = 16f) : LinearLayout(c) {
    init { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    fun set(parts: List<String>, imdb: String = "", tmdb: Double = 0.0, certification: String = "", status: String = "") {
        removeAllViews()
        val text = parts.filter { it.isNotEmpty() }.joinToString("  ·  ")
        if (text.isNotEmpty()) addView(context.label(text, sizeSp, color = Palette.TEXT_DIM).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END },
            LayoutParams(WRAP, WRAP, 1f).apply { weight = 0f })
        if (status.isNotEmpty()) badge(status.uppercase(), 0x00000000, Palette.TEXT, stroke = true)
        if (certification.isNotEmpty()) badge(certification, 0x00000000, Palette.TEXT, stroke = true)
        if (imdb.isNotEmpty()) { badge("IMDb", 0xFFF5C518.toInt(), 0xFF000000.toInt()); value(imdb) }
        if (tmdb > 0) { badge("TMDB", 0xFF01B4E4.toInt(), 0xFF0D253F.toInt()); value("%.1f".format(tmdb)) }
        visibility = if (childCount == 0) GONE else VISIBLE
    }

    private fun badge(text: String, fill: Int, ink: Int, stroke: Boolean = false) {
        addView(context.label(text, sizeSp - 4f, bold = true, color = ink).apply {
            setShadowLayer(0f, 0f, 0f, 0)
            setPadding(dp(6), dp(1), dp(6), dp(1))
            background = GradientDrawable().apply { cornerRadius = dp(4f).toFloat(); setColor(fill); if (stroke) setStroke(dp(1), 0xB3FFFFFF.toInt()) }
        }, LayoutParams(WRAP, WRAP).apply { leftMargin = dp(if (childCount == 0) 0 else 14) })
    }

    private fun value(text: String) {
        addView(context.label(text, sizeSp, bold = true), LayoutParams(WRAP, WRAP).apply { leftMargin = dp(6) })
    }
}

/** «15 ottobre 1999» da «1999-10-15»; vuoto se la data non si legge. */
fun prettyDate(iso: String): String = runCatching {
    java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale.ITALIAN).format(java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(iso)!!)
}.getOrDefault("")

/** «2 h 19 min» o «45 min». */
fun prettyRuntime(min: Int): String = if (min <= 0) "" else if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"

/** I nomi dei paesi in italiano (US → Stati Uniti). */
fun countryNames(codes: List<String>): String = codes.take(2).joinToString(", ") { java.util.Locale("", it).getDisplayCountry(java.util.Locale.ITALIAN) }
