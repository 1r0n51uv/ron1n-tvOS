package it.ron1n.tvos.home

import android.content.Context
import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * Lista verticale che, come la home di tvOS, porta la riga col focus a una posizione fissa
 * dall'alto ([topFor]) invece di scorrere il minimo indispensabile.
 */
class AlignedLayoutManager(c: Context, private val topFor: (position: Int) -> Int) : LinearLayoutManager(c) {

    override fun requestChildRectangleOnScreen(
        parent: RecyclerView, child: View, rect: Rect, immediate: Boolean, focusedChildVisible: Boolean,
    ): Boolean {
        val pos = getPosition(child)
        // La prima riga torna proprio in cima, anche se la lista ha già scorso di qualche pixel.
        val dy = if (pos == 0) -parent.computeVerticalScrollOffset()
        else getDecoratedTop(child) - parent.paddingTop - topFor(pos)
        if (dy == 0) return false
        if (immediate) parent.scrollBy(0, dy) else parent.smoothScrollBy(0, dy)
        return true
    }

    override fun requestChildRectangleOnScreen(parent: RecyclerView, child: View, rect: Rect, immediate: Boolean) =
        requestChildRectangleOnScreen(parent, child, rect, immediate, false)
}
