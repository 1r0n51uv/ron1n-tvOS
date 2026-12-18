package it.ron1n.tvos.ui

import android.content.Context
import android.graphics.Rect
import android.widget.ScrollView

/**
 * Uno ScrollView che, quando un elemento prende il focus, lo porta in vista con [marginDp] di aria sopra e sotto.
 * Lo ScrollView normale si ferma appena l'elemento entra: le card col focus (ingrandite) e le scritte sotto (nomi del cast,
 * date) finivano contro il bordo dello schermo, tagliate.
 */
class MarginScrollView(context: Context, private val marginDp: Int = 48) : ScrollView(context) {
    // Lo ScrollView di suo prende il focus: ← dal primo pulsante ci finiva sopra (focus invisibile) e serviva un secondo ← per la barra.
    init { isFocusable = false }

    override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int {
        val m = context.dp(marginDp)
        return super.computeScrollDeltaToGetChildRectOnScreen(Rect(rect.left, rect.top - m, rect.right, rect.bottom + m))
    }
}

/**
 * Riga orizzontale che parte dopo un margine ([insetPx], la colonna di icone): la card col focus resta sempre a destra del
 * margine. Senza, tornando sulla prima card dopo aver scorso la riga, restava sotto la barra laterale (era «visibile» sullo schermo).
 */
class InsetHorizontalScrollView(context: Context, private val insetPx: Int) : android.widget.HorizontalScrollView(context) {
    init { isFocusable = false; isHorizontalScrollBarEnabled = false; clipChildren = false; clipToPadding = false }

    override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int =
        super.computeScrollDeltaToGetChildRectOnScreen(Rect(rect.left - insetPx, rect.top, rect.right + insetPx, rect.bottom))
}
