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
    private val title = context.label("", 18f, bold = true).apply { setSingleLine(); setShadowLayer(0f, 0f, 0f, 0); includeFontPadding = false }
    private val notes = context.label("", 14f, color = Palette.TEXT_DIM).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END; setShadowLayer(0f, 0f, 0f, 0); includeFontPadding = false }
    // Non ritaglia: il pulsante col focus si ingrandisce (focusScale) e prima i bordi venivano tagliati dalla fila.
    private val buttons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
    private var returnTo: View? = null
    private var shown = false

    init {
        visibility = GONE
        clipChildren = false
        // La barra va da bordo a bordo (il riempimento del download copre tutta la fascia); il contenuto resta nell'area sicura.
        val dm = context.resources.displayMetrics
        val safeX = dm.widthPixels * 130 / 1920
        // Sopra e sotto lo stesso spazio, così scritte e pulsanti stanno al centro della fascia. 40 px su 1080 (prima 54 + 4 dp):
        // la barra è più bassa, e il contenuto resta comunque sotto il bordo che le TV con overscan tagliano.
        val padTop = dm.heightPixels * 40 / 1080
        val padBottom = padTop
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(safeX, padTop, safeX, padBottom)
        }
        val text = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
        text.addView(title)
        text.addView(notes, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(2) })
        row.addView(text, LinearLayout.LayoutParams(0, WRAP, 1f).apply { gravity = Gravity.CENTER_VERTICAL })
        row.addView(buttons, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(24) })
        panel.clipChildren = false
        panel.addView(row, LayoutParams(MATCH, WRAP))
        addView(panel, LayoutParams(MATCH, WRAP))
    }

    fun bind(scope: CoroutineScope) {
        scope.launch { coordinator.ui.collect { render(it) } }
    }

    private fun pill(text: Int, onClick: () -> Unit) = context.glassPill(context.getString(text), heightDp = 38, onClick = onClick).also {
        // Alta almeno 38 dp ma cresce col testo: con il testo di sistema grande la scritta non viene tagliata.
        it.layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(10) }
        it.minimumHeight = dp(38)
        (it.getChildAt(0) as? LinearLayout)?.let { r -> r.setPadding(r.paddingLeft, dp(6), r.paddingRight, dp(6)) }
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
                // Sempre un'uscita: se l'installazione non parte la barra si può chiudere.
                val close = pill(R.string.update_close) { coordinator.later() }
                buttons.addView(close)
                show(close)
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
 * La fascia della barra in Liquid Glass (lo stesso vetro dei pannelli), senza angoli tondi; durante il download [progress] (0..1)
 * la riempie da sinistra con un vetro più chiaro e un filo di luce sul fronte (prima un blu pieno). Il testo resta bianco sopra:
 * nessun cambio di colore a ogni disegno, quindi niente lampeggio.
 */
private class FillRect(context: Context) : FrameLayout(context) {
    private val fillView = object : View(context) {
        private val paint = android.graphics.Paint()
        private val edge = android.graphics.Paint().apply { color = 0xCCFFFFFF.toInt() }
        override fun onDraw(canvas: android.graphics.Canvas) {
            if (progress <= 0f) return
            val w = width * progress.coerceIn(0f, 1f); val h = height.toFloat()
            paint.shader = android.graphics.LinearGradient(0f, 0f, 0f, h, 0x66FFFFFF, 0x26FFFFFF, android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, paint)
            if (progress < 1f) canvas.drawRect(maxOf(0f, w - dp(2)), 0f, w, h, edge)
        }
    }
    var progress = 0f
        set(v) { if (field != v) { field = v; fillView.invalidate() } }

    private val glass = GlassFrame(context, 0f)

    init {
        addView(glass, LayoutParams(MATCH, MATCH))
        addView(fillView, LayoutParams(MATCH, MATCH))
    }

    /** Alta quanto il contenuto (titolo e pulsanti): vetro e riempimento si adattano, non il contrario (prima coprivano lo schermo). */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        var h = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (v === glass || v === fillView) continue
            v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            h = maxOf(h, v.measuredHeight)
        }
        val exact = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        glass.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), exact)
        fillView.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), exact)
        setMeasuredDimension(w, h)
    }
}
