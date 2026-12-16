package it.ron1n.tvos.home

import it.ron1n.tvos.settings.RowPrefs
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeLayoutsTest {
    private val layout = HomeLayouts.CINEMA

    @Test fun `senza preferenze vale l'ordine del layout`() {
        assertEquals(layout.rows, HomeLayouts.visibleRows(layout, null))
    }

    @Test fun `le righe nascoste spariscono e le nuove vanno in fondo`() {
        val prefs = RowPrefs(order = listOf("WIDGETS", "APPS", "SCONOSCIUTA"), hidden = setOf("SOURCES"))
        assertEquals(listOf(RowType.WIDGETS, RowType.APPS, RowType.BANNER), HomeLayouts.visibleRows(layout, prefs))
    }

    @Test fun `spostare scambia con la riga visibile vicina e salta le nascoste`() {
        val hidden = HomeLayouts.hide(layout, null, RowType.APPS)
        val moved = HomeLayouts.move(layout, hidden, RowType.WIDGETS, -1)
        assertEquals(listOf(RowType.WIDGETS, RowType.BANNER, RowType.SOURCES), HomeLayouts.visibleRows(layout, moved))
        assertEquals(setOf("APPS"), moved.hidden)
    }

    @Test fun `ai bordi non si sposta`() {
        val moved = HomeLayouts.move(layout, null, RowType.BANNER, -1)
        assertEquals(layout.rows, HomeLayouts.visibleRows(layout, moved))
    }

    @Test fun `layout sconosciuto torna a quello di default`() {
        assertEquals(HomeLayouts.DEFAULT, HomeLayouts.byId("nessuno"))
    }
}
