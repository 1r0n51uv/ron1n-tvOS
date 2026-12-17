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
    private val panel = GlassFrame(context, 26f)
    private val title = context.label("", 20f, bold = true).apply { setSingleLine(); setShadowLayer(0f, 0f, 0f, 0) }
    private val notes = context.label("", 14f, color = Palette.TEXT_DIM).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END; setShadowLayer(0f, 0f, 0f, 0) }
    private val progress = View(context)
    private val track = FrameLayout(context)
    private val buttons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private var returnTo: View? = null
    private var shown = false

    init {
        visibility = GONE
        clipChildren = false
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(30), dp(14), dp(22), dp(14)) }
        val text = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        text.addView(title)
        text.addView(notes, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
        track.background = GradientDrawable().apply { cornerRadius = dp(4f).toFloat(); setColor(0x33FFFFFF) }
        progress.background = GradientDrawable().apply { cornerRadius = dp(4f).toFloat(); setColor(0xFFF5F5F7.toInt()) }
        track.addView(progress, LayoutParams(0, MATCH))
        text.addView(track, LinearLayout.LayoutParams(MATCH, dp(6)).apply { topMargin = dp(10) })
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
    }

    private fun render(u: UpdateUi) {
        buttons.removeAllViews()
        when (u) {
            UpdateUi.None -> return hide()
            is UpdateUi.Available -> {
                title.text = context.getString(R.string.update_bar_title, u.release.version)
                notes.text = u.release.notes.lineSequence().map { it.trim().trimStart('#', '-', '*', ' ') }.firstOrNull { it.isNotEmpty() }.orEmpty()
                notes.visibility = if (notes.text.isEmpty()) GONE else VISIBLE
                track.visibility = GONE
                val install = pill(R.string.update_install) { coordinator.install() }
                buttons.addView(install)
                buttons.addView(pill(R.string.update_later) { coordinator.later() })
                show(install)
            }
            is UpdateUi.Downloading -> {
                val pct = (u.fraction * 100).toInt().coerceIn(0, 100)
                title.text = context.getString(R.string.update_downloading, pct)
                notes.visibility = GONE
                track.visibility = VISIBLE
                track.post { progress.layoutParams = (progress.layoutParams as LayoutParams).also { it.width = (track.width * u.fraction).toInt() }; progress.requestLayout() }
                show(null)
            }
            is UpdateUi.Installing -> {
                title.text = context.getString(R.string.update_installing)
                notes.visibility = GONE
                track.visibility = GONE
                show(null)
            }
            is UpdateUi.Failed -> {
                title.text = context.getString(R.string.update_failed)
                notes.visibility = GONE
                track.visibility = GONE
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
