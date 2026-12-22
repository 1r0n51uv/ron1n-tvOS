package it.ron1n.tvos.sport

import it.ron1n.tvos.iptv.IptvChannel
import it.ron1n.tvos.widgets.Match
import org.junit.Assert.assertEquals
import org.junit.Test

class MatchMemoryTest {
    private val m = Match("7", "Serie A", "Atalanta", "Napoli", state = "pre", startMs = 1, code = "ita.1")
    private val picks = listOf("1", "2", "3").map { MatchChannels.Pick(IptvChannel(it, "Canale $it", url = "http://x/$it"), "", false, 0) }

    @Test fun `si ricorda per la partita e per la squadra preferita, o quella di casa`() {
        assertEquals(listOf("partita:7", "squadra:napoli|ita.1"), MatchMemory.keys(m, "Napoli"))
        assertEquals(listOf("partita:7", "squadra:atalanta|ita.1"), MatchMemory.keys(m, null))
    }

    @Test fun `il canale ricordato va in cima, se c'è ancora`() {
        fun ids(last: List<String>) = MatchMemory.lastFirst(picks, last).map { it.channel.id }
        assertEquals(listOf("3", "1", "2"), ids(listOf("3", "2")))
        assertEquals(listOf("2", "1", "3"), ids(listOf("sparito", "2")))
        assertEquals(listOf("1", "2", "3"), ids(emptyList()))
    }
}
