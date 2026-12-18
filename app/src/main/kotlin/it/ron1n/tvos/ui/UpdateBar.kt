package it.ron1n.tvos.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import it.ron1n.tvos.R
import it.ron1n.tvos.update.UpdateCoordinator
import it.ron1n.tvos.update.UpdateUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * La barra degli aggiornamenti, come in Nuvio: scende dall'alto con «Installa» e «Più tardi»;
 * dopo «Installa» mostra il caricamento del download. Prende il focus quando compare e lo
 * restituisce quando sparisce.
 */
class UpdateBar(context: Context, private val coordinator: UpdateCoordinator) : FrameLayout(context) {
    /** Un rettangolo senza bordi né angoli tondi; durante il download si riempie di bianco da sinistra (testo scuro sopra la parte piena). */
    private val panel = FillRect(context)
    private val title = context.label("", 20f, bold = true).apply { setSingleLine(); setShadowLayer(0f, 0f, 0f, 0) }
    private val notes = context.label("", 14f, color = Palette.TEXT_DIM).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END; setShadowLayer(0f, 0f, 0f, 0) }
    private val buttons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private var returnTo: View? = null
    private var shown = false

    init {
        visibility = GONE
        clipChildren = false
        // La barra va da bordo a bordo (il riempimento del download copre tutta la fascia); il contenuto resta nell'area sicura.
        val dm = context.resources.displayMetrics
        val safeX = dm.widthPixels * 130 / 1920
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(safeX, dm.heightPixels * 24 / 1080 + dp(10), safeX, dp(14)) }
        val text = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        text.addView(title)
        text.addView(notes, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
        row.addView(text, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(buttons, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(24) })
        panel.addView(row, LayoutParams(MATCH, WRAP))
        addView(panel, LayoutParams(MATCH, WRAP))
    }

    fun bind(scope: CoroutineScope) {
        scope.launch { coordinator.ui.collect { render(it) } }
    }

    private fun pill(text: Int, onClick: () -> Unit) = context.glassPill(context.getString(text), heightDp = 42, onClick = onClick).also {
        (it.layoutParams as LinearLayout.LayoutParams).leftMargin = dp(10)
        // ← dal primo pulsante e → dall'ultimo restano nella barra: prima ← da «Installa» finiva su una card della home.
        it.setOnKeyListener { v, code, e ->
            e.action == android.view.KeyEvent.ACTION_DOWN && (
                (code == android.view.KeyEvent.KEYCODE_DPAD_LEFT && buttons.indexOfChild(v) == 0) ||
                    (code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT && buttons.indexOfChild(v) == buttons.childCount - 1))
        }
    }

    private fun render(u: UpdateUi) {
        buttons.removeAllViews()
        when (u) {
            UpdateUi.None -> return hide()
            is UpdateUi.Available -> {
                title.text = context.getString(R.string.update_bar_title, u.release.version)
                notes.text = u.release.notes.lineSequence().map { it.trim().trimStart('#', '-', '*', ' ') }.firstOrNull { it.isNotEmpty() }.orEmpty()
                notes.visibility = if (notes.text.isEmpty()) GONE else VISIBLE
                panel.progress = 0f
                val install = pill(R.string.update_install) { coordinator.install() }
                buttons.addView(install)
                buttons.addView(pill(R.string.update_later) { coordinator.later() })
                show(install)
            }
            is UpdateUi.Downloading -> {
                val pct = (u.fraction * 100).toInt().coerceIn(0, 100)
                title.text = context.getString(R.string.update_downloading, pct)
                notes.visibility = GONE
                panel.progress = u.fraction.coerceIn(0.001f, 1f)
                show(null)
            }
            is UpdateUi.Installing -> {
                title.text = context.getString(R.string.update_installing)
                notes.visibility = GONE
                panel.progress = 0f
                show(null)
            }
            is UpdateUi.Failed -> {
                title.text = context.getString(R.string.update_failed)
                notes.visibility = GONE
                panel.progress = 0f
                val retry = pill(R.string.update_retry) { coordinator.install() }
                buttons.addView(retry)
                buttons.addView(pill(R.string.update_later) { coordinator.later() })
                show(retry)
            }
        }
    }

    private fun show(focus: View?) {
        if (!shown) {
            shown = true
            returnTo = (context as? android.app.Activity)?.currentFocus
            visibility = VISIBLE
            alpha = 0f
            translationY = -dp(40).toFloat()
            animate().alpha(1f).translationY(0f).setDuration(260).start()
        }
        focus?.post { focus.requestFocus() }
    }

    private fun hide() {
        if (!shown) return
        shown = false
        val back = returnTo?.takeIf { it.isAttachedToWindow && it.isShown }
        returnTo = null
        back?.requestFocus()
        animate().alpha(0f).translationY(-dp(40).toFloat()).setDuration(200).withEndAction { if (!shown) visibility = GONE }.start()
    }
}

/**
 * Rettangolo pieno, senza bordi: [progress] (0..1) lo riempie da sinistra, da bordo a bordo, di un blu pieno su cui il testo bianco
 * si legge sempre. Prima il riempimento era bianco e il testo cambiava colore a ogni disegno: la barra si ridisegnava di continuo
 * e il testo lampeggiava.
 */
private class FillRect(context: Context) : FrameLayout(context) {
    private val base = android.graphics.Paint().apply { color = 0x33FFFFFF }
    private val fill = android.graphics.Paint().apply { color = 0xFF0A84FF.toInt() }
    var progress = 0f
        set(v) { if (field != v) { field = v; invalidate() } }

    init { setWillNotDraw(false) }

    override fun onDraw(canvas: android.graphics.Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), base)
        if (progress > 0f) canvas.drawRect(0f, 0f, width * progress.coerceIn(0f, 1f), height.toFloat(), fill)
    }
}
