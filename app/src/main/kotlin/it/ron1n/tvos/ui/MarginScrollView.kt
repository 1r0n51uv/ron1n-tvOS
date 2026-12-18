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
