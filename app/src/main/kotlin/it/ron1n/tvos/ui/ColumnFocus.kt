package it.ron1n.tvos.ui

import android.app.Activity
import android.graphics.Rect
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup

/**
 * Su e giù tra righe diverse. Arrivando in una riga che scorre in orizzontale il focus va sempre alla prima card e la riga
 * lasciata torna all'inizio; fanno eccezione la stagione scelta e l'episodio in corso del dettaglio. Tra pulsanti e griglie vale
 * [keepColumn]: si resta nella colonna del focus (per il bordo sinistro), altrimenti si va al primo da sinistra.
 */
class ColumnFocus(private val keepColumn: Boolean = false) {
    private var x = Int.MIN_VALUE
    /** Il bordo sinistro della colonna ricordata (con [keepColumn]). */
    private var colLeft = Int.MIN_VALUE
    private var last: View? = null

    /** Vero se il tasto è stato gestito qui. Da chiamare prima del `dispatchKeyEvent` normale. */
    fun handle(activity: Activity, event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val dir = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { x = Int.MIN_VALUE; return false }
            else -> return false
        }
        val from = activity.currentFocus ?: return false
        // La trama scorrevole gestisce da sé ↑/↓ finché ha altro da mostrare.
        if (from.tag == "scrollText" && from.canScrollVertically(if (dir == View.FOCUS_DOWN) 1 else -1)) return false
        if (from !== last || x == Int.MIN_VALUE) { x = centerX(from); colLeft = IntArray(2).also { from.getLocationOnScreen(it) }[0] }
        val next = from.focusSearch(dir) ?: return false
        if (next === from) return false
        val target = best(activity, next, from, dir) ?: return false
        if (target === from) return false
        val row = RowFocus.rowOf(from)
        target.requestFocus()
        // La riga lasciata torna all'inizio; entrando in una riga o uscendone la colonna di prima non conta più.
        val to = RowFocus.rowOf(target)
        if (row != null && row !== to) RowFocus.toStart(row)
        if (row != null || to != null) { reset(); return true }
        last = activity.currentFocus ?: target
        return true
    }

    fun reset() { x = Int.MIN_VALUE; last = null }

    private fun centerX(v: View): Int = Rect().also { v.getGlobalVisibleRect(it) }.centerX()
    private fun centerY(v: View): Int = Rect().also { v.getGlobalVisibleRect(it) }.centerY()

    /** Tra i comandi della stessa fascia di [next], quello con il centro più vicino alla colonna ricordata. */
    private fun best(activity: Activity, next: View, from: View, dir: Int): View? {
        val band = Rect()
        // La riga dove si arriva può essere ancora sotto il bordo dello schermo, tutta o in parte: la fascia si prende dalla posizione e dalla misura
        // intera, non dal rettangolo visibile (tagliato, spostava il centro e l'episodio in corso restava fuori: si finiva sul primo).
        run { val l = IntArray(2); next.getLocationOnScreen(l); band.set(l[0], l[1], l[0] + next.width, l[1] + next.height) }
        if (band.height() <= 0) return next.takeIf { it.isFocusable }
        val all = ArrayList<View>()
        activity.window.decorView.addFocusables(all, dir, View.FOCUSABLES_ALL)
        val r = Rect()
        val tol = maxOf(band.height() / 2, 24)
        val cy = band.centerY()
        val fromY = centerY(from)
        // La stagione scelta e l'episodio in corso/da guardare hanno la precedenza anche se la riga scorre e sono fuori schermo (si scorre fino a loro).
        fun yMid(v: View): Int { val l = IntArray(2); v.getLocationOnScreen(l); return l[1] + v.height / 2 }
        all.filter { v -> (v.tag == "seasonSel" || v.tag == "episodeSel") && v !== from && v.isShown && kotlin.math.abs(yMid(v) - cy) <= tol &&
            (if (dir == View.FOCUS_DOWN) yMid(v) > fromY else yMid(v) < fromY) }
            .let { tagged -> (tagged.firstOrNull { it.tag == "seasonSel" } ?: tagged.firstOrNull { it.tag == "episodeSel" })?.let { return it } }
        // Una riga che scorre in orizzontale riparte sempre dall'inizio, sulla prima card.
        (RowFocus.rowOf(next) ?: if (next.isFocusable) null else RowFocus.rowIn(next))?.let { row -> RowFocus.first(row)?.let { return it } }
        val pool = all.filter { v ->
            v !== from && v.isShown && v.getGlobalVisibleRect(r) &&
                (if (next is ViewGroup && !next.isFocusable) yMid(v) in band.top..band.bottom else kotlin.math.abs(yMid(v) - cy) <= tol) &&
                (if (dir == View.FOCUS_DOWN) yMid(v) > fromY else yMid(v) < fromY)
        }
        if (pool.isEmpty()) return next.takeIf { it.isFocusable }
        // Scorrendo tra le righe si arriva sempre al primo elemento da sinistra; solo la stagione scelta resta quella (tag «seasonSel»).
        if (keepColumn) { val fromLeft = colLeft; return pool.minByOrNull { v -> kotlin.math.abs(IntArray(2).also { v.getLocationOnScreen(it) }[0] - fromLeft) } }
        return pool.firstOrNull { it.tag == "seasonSel" } ?: pool.firstOrNull { it.tag == "episodeSel" } ?: pool.minByOrNull { v -> v.getGlobalVisibleRect(r); r.left }
    }
}
