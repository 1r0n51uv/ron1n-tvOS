package it.ron1n.tvos.ui

import android.view.FocusFinder
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * Il focus dentro una riga. La ricerca di Android guarda tutto lo schermo: al bordo di una riga sceglie anche una card di
 * un'altra, più a sinistra o più a destra. Qui ← e → restano nella riga, e una riga si può riportare all'inizio.
 */
object RowFocus {
    /** Tag di una view che usa da sé ← e → (i pallini del carosello): al bordo il tasto le arriva lo stesso. */
    const val OWN_ARROWS = "ownArrows"

    private fun isRow(v: Any?) = v is HorizontalScrollView ||
        (v is RecyclerView && (v.layoutManager as? LinearLayoutManager)?.orientation == RecyclerView.HORIZONTAL)

    /** La riga che scorre in orizzontale in cui sta [v]; null per pulsanti e griglie. */
    fun rowOf(v: View): ViewGroup? = generateSequence(v.parent) { it.parent }.firstOrNull(::isRow) as? ViewGroup

    /** La prima riga che scorre in orizzontale dentro [v]. */
    fun rowIn(v: View): ViewGroup? = when {
        isRow(v) -> v as ViewGroup
        v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { rowIn(v.getChildAt(it)) }
        else -> null
    }

    /** L'elemento accanto a [from] nella stessa riga ([dir]: `FOCUS_LEFT` o `FOCUS_RIGHT`); null al bordo. */
    fun beside(from: View, dir: Int): View? {
        val row = rowOf(from)
        // Lo ScrollView ha già tutte le card; la RecyclerView cerca da sé, perché può dover preparare la prossima.
        if (row is HorizontalScrollView) return FocusFinder.getInstance().findNextFocus(row, from, dir)
        val next = from.focusSearch(dir)?.takeIf { it !== from } ?: return null
        if (row != null) return next.takeIf { rowOf(it) === row }
        val a = IntArray(2).also { from.getLocationOnScreen(it) }
        val b = IntArray(2).also { next.getLocationOnScreen(it) }
        val sideways = if (dir == View.FOCUS_LEFT) b[0] < a[0] else b[0] > a[0]
        val level = b[1] + next.height / 2 in a[1]..a[1] + from.height || a[1] + from.height / 2 in b[1]..b[1] + next.height
        return next.takeIf { sideways && level }
    }

    /** Vero se → da [from] uscirebbe dalla riga. Non per chi usa → da sé: campi di testo, elenchi che tengono il focus, [OWN_ARROWS]. */
    fun atRightEdge(from: View): Boolean =
        from !is EditText && from !is RecyclerView && from.tag != OWN_ARROWS && beside(from, View.FOCUS_RIGHT) == null

    /** Riporta [row] all'inizio. Non le righe con una scelta in evidenza (stagione, episodio in corso): lì si torna su quella. */
    fun toStart(row: ViewGroup) {
        if (row.findViewWithTag<View>("seasonSel") != null || row.findViewWithTag<View>("episodeSel") != null) return
        when (row) {
            // Con lo scorrimento animato si ferma anche quello verso la card appena lasciata.
            is HorizontalScrollView -> row.smoothScrollTo(0, 0)
            is RecyclerView -> { row.stopScroll(); (row.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(0, 0) }
        }
    }

    /** Il primo elemento di [row], riportata all'inizio; null se la riga è vuota. */
    fun first(row: ViewGroup): View? {
        val inside = if (row is RecyclerView) {
            val lm = row.layoutManager as LinearLayoutManager
            if (lm.findViewByPosition(0) == null || row.canScrollHorizontally(-1)) {
                toStart(row)
                // Subito, senza aspettare il prossimo fotogramma: la prima card deve esserci per prendere il focus.
                row.measure(View.MeasureSpec.makeMeasureSpec(row.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(row.height, View.MeasureSpec.EXACTLY))
                row.layout(row.left, row.top, row.right, row.bottom)
            }
            lm.findViewByPosition(0)
        } else { toStart(row); row.getChildAt(0) }
        return inside?.let { v -> ArrayList<View>().also { v.addFocusables(it, View.FOCUS_RIGHT) }.firstOrNull() }
    }
}
