package it.ron1n.tvos.ui

import android.app.Activity
import android.app.Dialog
import android.content.DialogInterface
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
import it.ron1n.tvos.R

/**
 * Al posto di `AlertDialog`: stessa interfaccia (titolo, messaggio, elenchi, scelte singole e multiple, vista
 * propria, pulsanti), ma in Liquid Glass come il popup del tenere premuto, con caselle di spunta nostre.
 */
object GlassDialog {
    class Builder(private val activity: Activity) {
        private var title: CharSequence = ""
        private var message: CharSequence = ""
        private var items: Array<out CharSequence> = emptyArray()
        private var itemsListener: DialogInterface.OnClickListener? = null
        private var singleChecked = -1
        private var singleListener: DialogInterface.OnClickListener? = null
        private var multiChecked: BooleanArray? = null
        private var multiListener: DialogInterface.OnMultiChoiceClickListener? = null
        private var view: View? = null
        private var pos: Pair<CharSequence, DialogInterface.OnClickListener?>? = null
        private var neg: Pair<CharSequence, DialogInterface.OnClickListener?>? = null
        private var neu: Pair<CharSequence, DialogInterface.OnClickListener?>? = null
        private var dismissListener: DialogInterface.OnDismissListener? = null

        fun setTitle(t: CharSequence?) = apply { title = t ?: "" }
        fun setTitle(res: Int) = apply { title = activity.getString(res) }
        fun setMessage(t: CharSequence?) = apply { message = t ?: "" }
        fun setMessage(res: Int) = apply { message = activity.getString(res) }
        fun setItems(a: Array<out CharSequence>, l: DialogInterface.OnClickListener?) = apply { items = a; itemsListener = l }
        fun setSingleChoiceItems(a: Array<out CharSequence>, checked: Int, l: DialogInterface.OnClickListener?) = apply { items = a; singleChecked = checked; singleListener = l }
        fun setMultiChoiceItems(a: Array<out CharSequence>, checked: BooleanArray?, l: DialogInterface.OnMultiChoiceClickListener?) = apply { items = a; multiChecked = checked ?: BooleanArray(a.size); multiListener = l }
        fun setView(v: View?) = apply { view = v }
        fun setPositiveButton(t: CharSequence, l: DialogInterface.OnClickListener?) = apply { pos = t to l }
        fun setPositiveButton(res: Int, l: DialogInterface.OnClickListener?) = apply { pos = activity.getString(res) to l }
        fun setNegativeButton(t: CharSequence, l: DialogInterface.OnClickListener?) = apply { neg = t to l }
        fun setNegativeButton(res: Int, l: DialogInterface.OnClickListener?) = apply { neg = activity.getString(res) to l }
        fun setNeutralButton(t: CharSequence, l: DialogInterface.OnClickListener?) = apply { neu = t to l }
        fun setNeutralButton(res: Int, l: DialogInterface.OnClickListener?) = apply { neu = activity.getString(res) to l }
        fun setOnDismissListener(l: DialogInterface.OnDismissListener?) = apply { dismissListener = l }

        fun show(): Dialog = create().also {
            // Con un campo di testo la tastiera si apre da sola e il pannello si sposta.
            if (view != null) it.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
            it.show()
        }

        fun create(): Dialog {
            val a = activity
            val dialog = Dialog(a, android.R.style.Theme_Translucent_NoTitleBar)
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
            dialog.window?.apply { setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT)); setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT); setDimAmount(0f) }
            val root = FrameLayout(a).apply { setBackgroundColor(0x99000000.toInt()) }
            val panel = GlassFrame(a, 30f, lensDp = 12f).apply { shade = 0x66000000 }
            // Non ritaglia al padding: il pulsante col focus si ingrandisce (focusScale 1.08) e prima il bordo destro di quello
            // principale veniva tagliato (configurazione guidata, dialoghi di conferma).
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.dp(16), a.dp(22), a.dp(16), a.dp(14)); clipToPadding = false; clipChildren = false }
            if (title.isNotEmpty()) col.addView(a.label(title, 22f, bold = true).apply { maxLines = 2; setPadding(a.dp(14), 0, a.dp(14), 0); setShadowLayer(0f, 0f, 0f, 0) })
            if (message.isNotEmpty()) col.addView(a.label(message, 16f, color = Palette.TEXT_DIM).apply { setPadding(a.dp(14), a.dp(8), a.dp(14), 0); setShadowLayer(0f, 0f, 0f, 0) })
            val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(0, a.dp(12), 0, a.dp(4)) }
            var first: View? = null
            var focusAt = -1
            items.forEachIndexed { i, text ->
                val checkable = multiChecked != null
                val single = singleListener != null || singleChecked >= 0
                val on = if (checkable) multiChecked!![i] else single && i == singleChecked
                val row = optionRow(a, text.toString(), checkable, on)
                row.setOnClickListener {
                    when {
                        checkable -> { val v = !(multiChecked!![i]); multiChecked!![i] = v; setChecked(row, v); multiListener?.onClick(dialog, i, v) }
                        single -> { singleListener?.onClick(dialog, i); dialog.dismiss() }
                        else -> { dialog.dismiss(); itemsListener?.onClick(dialog, i) }
                    }
                }
                list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = a.dp(4) })
                if (first == null) first = row
                if (on && focusAt < 0) focusAt = i
            }
            view?.let { v -> (v.parent as? android.view.ViewGroup)?.removeView(v); list.addView(v, LinearLayout.LayoutParams(-1, -2)) }
            if (list.childCount > 0) col.addView(ScrollView(a).apply { isFocusable = false; isVerticalScrollBarEnabled = false; addView(list) }, LinearLayout.LayoutParams(-1, -2))
            val buttons = listOfNotNull(neu, neg, pos)
            var lastButton: View? = null
            if (buttons.isNotEmpty()) {
                val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(0, a.dp(10), a.dp(4), a.dp(2)); clipChildren = false; clipToPadding = false }
                buttons.forEach { (text, l) ->
                    val b = a.glassPill(text.toString(), heightDp = 44) { dialog.dismiss(); l?.onClick(dialog, 0) }
                    row.addView(b, LinearLayout.LayoutParams(-2, a.dp(44)).apply { leftMargin = a.dp(10) })
                    lastButton = b
                }
                col.addView(row)
            }
            panel.addView(col, FrameLayout.LayoutParams(-1, -2))
            root.addView(panel, FrameLayout.LayoutParams(a.dp(520), -2, Gravity.CENTER))
            dialog.setContentView(root)
            panel.alpha = 0f; panel.scaleX = 0.92f; panel.scaleY = 0.92f
            panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start()
            dialog.setOnKeyListener { d, code, e -> if (code == KeyEvent.KEYCODE_BACK && e.action == KeyEvent.ACTION_UP) { d.dismiss(); true } else false }
            dialog.setOnDismissListener(dismissListener)
            dialog.setOnShowListener {
                // Un dialogo con solo testo e pulsanti: il focus va all'ultimo pulsante (quello principale). Prima cercava un tag «btn»
                // che nessun pulsante ha e l'app si chiudeva (riaccendendo «Forza tasto Home» col servizio spento).
                val target: View? = (if (focusAt >= 0) list.getChildAt(focusAt) else first) ?: view ?: lastButton
                target?.requestFocus()
            }
            return dialog
        }

        private fun setChecked(row: View, on: Boolean) { (row.tag as? ImageView)?.let { it.visibility = if (on) View.VISIBLE else View.INVISIBLE } ; row.findViewWithTag<View>("box")?.let { box -> (box as android.widget.FrameLayout).getChildAt(0).visibility = if (on) View.VISIBLE else View.INVISIBLE; box.background = boxBg(box.context, on) } }

        private fun boxBg(c: android.content.Context, on: Boolean) = GradientDrawable().apply { cornerRadius = c.dp(7f).toFloat(); setColor(if (on) 0xFFF5F5F7.toInt() else 0x22FFFFFF); setStroke(c.dp(2), 0x88FFFFFF.toInt()) }

        /** Una riga: testo e, a destra, la casella nostra (scelte multiple) o il segno di scelta (scelta singola). */
        private fun optionRow(a: Activity, text: String, checkbox: Boolean, on: Boolean): View {
            val name = a.label(text, 18f).apply { maxLines = 3; setShadowLayer(0f, 0f, 0f, 0) }
            val row = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(14), a.dp(13), a.dp(14), a.dp(13))
                isFocusable = true
                contentDescription = text
            }
            if (checkbox) {
                val tick = ImageView(a).apply { setImageResource(R.drawable.ic_check); imageTintList = android.content.res.ColorStateList.valueOf(Tv.DARK); visibility = if (on) View.VISIBLE else View.INVISIBLE }
                val box = FrameLayout(a).apply { tag = "box"; background = boxBg(a, on); addView(tick, FrameLayout.LayoutParams(a.dp(18), a.dp(18), Gravity.CENTER)) }
                row.addView(box, LinearLayout.LayoutParams(a.dp(26), a.dp(26)).apply { rightMargin = a.dp(14) })
                row.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
            } else {
                row.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
                val mark = ImageView(a).apply { setImageResource(R.drawable.ic_check); visibility = if (on) View.VISIBLE else View.INVISIBLE }
                row.tag = mark
                row.addView(mark, LinearLayout.LayoutParams(a.dp(22), a.dp(22)))
            }
            fun paint(has: Boolean) {
                row.background = GradientDrawable().apply { cornerRadius = a.dp(16f).toFloat(); setColor(if (has) Tv.FOCUS_FILL else 0) }
                name.setTextColor(Tv.ink(has))
                (row.tag as? ImageView)?.imageTintList = android.content.res.ColorStateList.valueOf(Tv.ink(has))
            }
            paint(false)
            row.setOnFocusChangeListener { _, has -> paint(has) }
            return row
        }
    }
}
