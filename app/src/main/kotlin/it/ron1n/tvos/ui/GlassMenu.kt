package it.ron1n.tvos.ui

import coil3.load
import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView

/** Una voce del popup: titolo, icona facoltativa, azione. */
class MenuItem(val text: String, val icon: Int = 0, val iconUrl: String = "", val action: () -> Unit)

/**
 * Il popup che si apre tenendo premuto OK su una card (al posto del dialogo modale di sistema):
 * un pannello di Liquid Glass al centro, sopra lo schermo scurito, con le voci a riga piena.
 * Indietro lo chiude.
 */
fun Activity.glassMenu(title: String, subtitle: String = "", items: List<MenuItem>): Dialog {
    val dialog = Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        setDimAmount(0f)
    }
    val root = FrameLayout(this).apply { setBackgroundColor(0x99000000.toInt()) }
    val panel = GlassFrame(this, 30f, lensDp = 12f).apply { shade = 0x66000000 }
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(20), dp(14), dp(14)) }
    col.addView(label(title, 22f, bold = true).apply { maxLines = 2; setPadding(dp(14), 0, dp(14), 0); setShadowLayer(0f, 0f, 0f, 0) })
    if (subtitle.isNotEmpty()) col.addView(label(subtitle, 14f, color = Palette.TEXT_DIM).apply { setPadding(dp(14), dp(2), dp(14), 0); maxLines = 1; setShadowLayer(0f, 0f, 0f, 0) })
    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(14), 0, 0) }
    var first: View? = null
    items.forEach { item ->
        val name = label(item.text, 18f).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END; setShadowLayer(0f, 0f, 0f, 0) }
        // Un logo (es. del canale) al posto dell'icona, se c'è: largo, senza tinta.
        val logo = item.iconUrl.isNotEmpty()
        val glyph = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; if (logo) load(item.iconUrl) else if (item.icon != 0) setImageResource(item.icon) else visibility = View.GONE }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(13), dp(14), dp(13))
            if (logo) addView(glyph, LinearLayout.LayoutParams(dp(52), dp(30)).apply { rightMargin = dp(14) })
            else if (item.icon != 0) addView(glyph, LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(14) })
            addView(name, LinearLayout.LayoutParams(0, WRAP, 1f))
            contentDescription = item.text
            isFocusable = true
        }
        fun paint(has: Boolean) {
            row.background = GradientDrawable().apply { cornerRadius = dp(16f).toFloat(); setColor(if (has) Tv.FOCUS_FILL else 0) }
            name.setTextColor(Tv.ink(has))
            if (!logo) glyph.imageTintList = android.content.res.ColorStateList.valueOf(Tv.ink(has))
        }
        paint(false)
        row.setOnFocusChangeListener { _, has -> paint(has) }
        row.setOnClickListener { dialog.dismiss(); item.action() }
        list.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(4) })
        if (first == null) first = row
    }
    // Molte voci (es. i canali di una partita): l'elenco scorre dentro il pannello, che non esce dallo schermo.
    col.addView(ScrollView(this).apply { isFocusable = false; isVerticalScrollBarEnabled = false; isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(24)); addView(list) },
        LinearLayout.LayoutParams(MATCH, if (items.size > 8) dp(8 * 56) else WRAP))
    panel.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
    root.addView(panel, FrameLayout.LayoutParams(dp(460), WRAP, Gravity.CENTER))
    dialog.setContentView(root)
    // Compare con una piccola apertura, come i popup di tvOS.
    panel.alpha = 0f; panel.scaleX = 0.92f; panel.scaleY = 0.92f
    panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start()
    dialog.setOnKeyListener { d, code, e -> if (code == KeyEvent.KEYCODE_BACK && e.action == KeyEvent.ACTION_UP) { d.dismiss(); true } else false }
    dialog.show()
    first?.requestFocus()
    return dialog
}
