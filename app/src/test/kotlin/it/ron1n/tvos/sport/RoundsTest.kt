package it.ron1n.tvos.sport

import it.ron1n.tvos.widgets.Match
import org.junit.Assert.assertEquals
import org.junit.Test

class RoundsTest {
    private val day = 86_400_000L
    private fun m(id: String, h: String, a: String, d: Double, state: String = "pre") = Match(id, "Serie A", h, a, state = state, startMs = (d * day).toLong())

    @Test fun `giornate dal fine settimana al turno infrasettimanale`() {
        val list = listOf(
            m("1", "Napoli", "Roma", 0.0, "post"), m("2", "Inter", "Milan", 0.5, "post"), m("3", "Lazio", "Torino", 1.2, "post"),
            // Martedì: il Napoli rigioca → giornata nuova anche se è passato un giorno solo.
            m("4", "Napoli", "Inter", 3.0), m("5", "Roma", "Lazio", 3.1),
            // Dopo una settimana di pausa.
            m("6", "Genoa", "Como", 12.0),
        )
        val r = Rounds.split(list)
        assertEquals(listOf(listOf("1", "2", "3"), listOf("4", "5"), listOf("6")), r.map { g -> g.map { it.id } })
        assertEquals(1, Rounds.current(r, now = 2 * day))
    }

    @Test fun `una partita rinviata di una giornata passata non la rende quella attuale`() {
        val r = Rounds.split(listOf(m("1", "A", "B", 0.0, "post"), m("2", "C", "D", 0.2), m("3", "A", "C", 7.0), m("4", "B", "D", 7.1)))
        assertEquals(1, Rounds.current(r, now = 6 * day))
    }

    @Test fun `la giornata in corso ha la precedenza`() {
        val r = Rounds.split(listOf(m("1", "A", "B", 0.0, "in"), m("2", "C", "D", 0.1), m("3", "A", "C", 5.0)))
        assertEquals(0, Rounds.current(r, now = 0))
    }
}
