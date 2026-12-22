package it.ron1n.tvos.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.ui.rounded

/** L'anteprima sopra la barra di avanzamento mentre ci si sposta (ADR 0044): l'immagine di quel punto e il suo tempo. */
class SeekPreview(private val c: Context) : FrameLayout(c) {
    private val w = c.dp(208); private val h = c.dp(117)
    private val image = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xE61A1C22.toInt()) }
    private val time = c.label("", 14f, bold = true).apply {
        setPadding(c.dp(8), c.dp(2), c.dp(8), c.dp(2)); setShadowLayer(0f, 0f, 0f, 0)
        background = GradientDrawable().apply { cornerRadius = c.dp(8f).toFloat(); setColor(0xB3000000.toInt()) }
    }
    private val card = FrameLayout(c).apply {
        rounded(12f)
        addView(image, LayoutParams(w, h))
        addView(View(c).apply { background = GradientDrawable().apply { cornerRadius = c.dp(12f).toFloat(); setStroke(c.dp(2), 0xE6FFFFFF.toInt()) } }, LayoutParams(w, h))
        addView(time, LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = c.dp(6) })
    }
    private val hide = Runnable { card.animate().alpha(0f).setDuration(200).start() }

    init {
        isClickable = false; isFocusable = false
        card.alpha = 0f
        addView(card, LayoutParams(w, h))
    }

    /**
     * Sopra [bar], alla frazione [at] della barra, senza uscire dai suoi bordi.
     * Con [b] null l'immagine deve ancora arrivare: si vede il riquadro scuro col tempo. Resta per [ms].
     */
    fun show(b: Bitmap?, text: String, bar: View, at: Float, ms: Long = SHOW_MS) {
        val mine = IntArray(2).also(::getLocationInWindow); val its = IntArray(2).also(bar::getLocationInWindow)
        val left = (its[0] - mine[0]).toFloat()
        image.setImageBitmap(b); time.text = text
        card.translationX = (left + bar.width * at.coerceIn(0f, 1f) - w / 2f).coerceIn(left, (left + bar.width - w).coerceAtLeast(left))
        card.translationY = (its[1] - mine[1] - h - c.dp(14)).toFloat().coerceAtLeast(0f)
        card.animate().cancel(); card.alpha = 1f
        removeCallbacks(hide); postDelayed(hide, ms)
    }

    companion object {
        const val SHOW_MS = 1_200L
        /** Quanto si aspetta un'immagine che non c'è ancora. */
        const val WAIT_MS = 3_000L
    }
}
