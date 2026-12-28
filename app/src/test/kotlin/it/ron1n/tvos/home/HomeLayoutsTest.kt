package it.ron1n.tvos.home

import it.ron1n.tvos.settings.RowPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutsTest {
    /** Un layout piccolo per provare ordine, nascoste e spostamenti (le funzioni valgono per ogni layout). */
    private val layout = HomeLayout("prova", listOf(RowType.BANNER, RowType.CONTINUE, RowType.APPS, RowType.SOURCES))

    @Test fun `senza preferenze vale l'ordine del layout`() {
        assertEquals(layout.rows, HomeLayouts.visibleRows(layout, null))
    }

    @Test fun `le righe nascoste spariscono e le nuove vanno in fondo`() {
        val prefs = RowPrefs(order = listOf("APPS", "CONTINUE", "SCONOSCIUTA", "WIDGETS"), hidden = setOf("SOURCES"))
        assertEquals(listOf(RowType.APPS, RowType.CONTINUE, RowType.BANNER), HomeLayouts.visibleRows(layout, prefs))
    }

    @Test fun `spostare scambia con la riga visibile vicina e salta le nascoste`() {
        val hidden = HomeLayouts.hide(layout, null, RowType.CONTINUE)
        val moved = HomeLayouts.move(layout, hidden, RowType.APPS, -1)
        assertEquals(listOf(RowType.APPS, RowType.BANNER, RowType.SOURCES), HomeLayouts.visibleRows(layout, moved))
        assertEquals(setOf("CONTINUE"), moved.hidden)
    }

    @Test fun `ai bordi non si sposta`() {
        val moved = HomeLayouts.move(layout, null, RowType.BANNER, -1)
        assertEquals(layout.rows, HomeLayouts.visibleRows(layout, moved))
    }

    @Test fun `la home parte da Continua a guardare, senza carosello, e ha il blocco dei cataloghi`() {
        assertEquals(RowType.CONTINUE, HomeLayouts.DEFAULT.rows.first())
        assertTrue(RowType.BANNER !in HomeLayouts.DEFAULT.rows)
        assertTrue(HomeLayouts.DEFAULT.rows.containsAll(HomeLayouts.RECS))
    }

    @Test fun `«Nuovi episodi» prende il posto salvato di «In onda ora»`() {
        val rows = HomeLayouts.visibleRows(HomeLayouts.DEFAULT, RowPrefs(order = listOf("ON_AIR", "CONTINUE", "UPCOMING")))
        assertEquals(listOf(RowType.NEW_EPISODES, RowType.CONTINUE, RowType.UPCOMING), rows.take(3))
        assertEquals(1, rows.count { it == RowType.NEW_EPISODES })
    }
}
