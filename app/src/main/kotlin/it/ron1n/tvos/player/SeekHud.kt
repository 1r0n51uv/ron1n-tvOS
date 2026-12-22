package it.ron1n.tvos.player

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import it.ron1n.tvos.R
import it.ron1n.tvos.ui.GlassFrame
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label

/**
 * Premendo ← o → a comandi chiusi compare a sinistra o a destra l'icona di quanto si va
 * indietro o avanti («10 s», che sale se si preme più volte di fila), poi sfuma.
 */
class SeekHud(private val c: Context) : FrameLayout(c) {
    private val left = pill(R.drawable.ic_fast_rewind)
    private val right = pill(R.drawable.ic_fast_forward)
    private var total = 0L
    private var lastAt = 0L
    /** La barra è a schermo (fino alla fine della dissolvenza); [onBar] avvisa quando compare e quando è sparita. */
    var barShown = false
        private set
    var onBar: (() -> Unit)? = null
    private val hide = Runnable {
        listOf(left, right).forEach { it.animate().alpha(0f).setDuration(300).start() }
        // Un altro salto durante la dissolvenza la annulla, e con lei questa fine.
        barBox.animate().alpha(0f).setDuration(300).withEndAction { setBar(false) }.start()
    }
    private fun setBar(on: Boolean) { if (barShown != on) { barShown = on; onBar?.invoke() } }

    /** La barra che compare a comandi chiusi: sopra di lei va l'anteprima. */
    val bar = SeekBarView(c).apply { isFocusable = false }
    private val barBox = FrameLayout(c).apply { alpha = 0f; clipChildren = false }

    private val barBottom = (c.resources.displayMetrics.heightPixels * 72 / 1080f).toInt() + c.dp(70)
    /** Quanto dista dal fondo dello schermo il bordo alto della barra. */
    val barTop = barBottom + c.dp(24)

    init {
        val dm = c.resources.displayMetrics
        // Spostandosi a comandi chiusi compare anche la barra di avanzamento (capsula liquid, buffer e progresso, senza pallino).
        val glass = GlassFrame(c, 12f, lensDp = 4f).apply { clipChildren = false }
        glass.addView(bar, LayoutParams(MATCH, MATCH))
        barBox.addView(glass, LayoutParams(MATCH, MATCH))
        addView(barBox, LayoutParams(MATCH, c.dp(24), Gravity.BOTTOM).apply { setMargins((dm.widthPixels * 130 / 1920f).toInt(), 0, (dm.widthPixels * 130 / 1920f).toInt(), barBottom) })
        val side = (dm.widthPixels * 0.30f).toInt()
        addView(left, LayoutParams(WRAP, WRAP, Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = side })
        addView(right, LayoutParams(WRAP, WRAP, Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = side })
        left.alpha = 0f; right.alpha = 0f
        isClickable = false; isFocusable = false
    }

    /** Icona e secondi senza vetro (solo ombra per leggerli su qualsiasi immagine). */
    private fun pill(icon: Int): FrameLayout {
        val box = FrameLayout(c)
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(c.dp(26), c.dp(18), c.dp(26), c.dp(14))
            addView(ImageView(c).apply { setImageResource(icon); elevation = 0f }, LinearLayout.LayoutParams(c.dp(48), c.dp(48)))
            addView(c.label("10 s", 20f, bold = true).apply { tag = "t"; setShadowLayer(c.dp(6f).toFloat(), 0f, 0f, 0xCC000000.toInt()) }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = c.dp(4) })
        }
        box.addView(col)
        return box
    }

    /** Un salto di [ms] (negativo = indietro). Più salti ravvicinati si sommano. */
    fun flash(ms: Long, pos: Long = 0, dur: Long = 0, buf: Long = 0) {
        val now = System.currentTimeMillis()
        total = if (now - lastAt < 900 && (total > 0) == (ms > 0)) total + ms else ms
        lastAt = now
        val on = if (ms > 0) right else left
        val off = if (ms > 0) left else right
        off.alpha = 0f
        (on.getChildAt(0).findViewWithTag<android.widget.TextView>("t")).text = "${Math.abs(total) / 1000} s"
        on.animate().cancel(); on.alpha = 1f
        if (dur > 0) {
            bar.set(pos, dur, buf)
            barBox.animate().cancel(); barBox.alpha = 1f
            setBar(true)
        }
        removeCallbacks(hide); postDelayed(hide, 800)
    }

    /** Tiene la barra a schermo ancora per [ms]: quanto l'anteprima che le sta sopra. Falso se la barra è già sparita. */
    fun hold(ms: Long): Boolean {
        if (!barShown) return false
        barBox.animate().cancel(); barBox.alpha = 1f
        removeCallbacks(hide); postDelayed(hide, ms)
        return true
    }
}
