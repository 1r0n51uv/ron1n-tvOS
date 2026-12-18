package it.ron1n.tvos.sport

import it.ron1n.tvos.iptv.EpgEntry
import it.ron1n.tvos.iptv.IptvChannel
import it.ron1n.tvos.widgets.Match
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchChannelsTest {
    private fun ch(id: String, name: String, epg: String = "") = IptvChannel(id, name, url = "http://x/$id", epgId = epg)
    private val list = listOf(
        ch("1", "Napoli SD"), ch("2", "Napoli HD"), ch("3", "Champions Napoli HD"), ch("4", "Napoli FHD"),
        ch("5", "Rai 1 HD", epg = "rai1.it"), ch("6", "Sky Sport Calcio", epg = "skycalcio.it"), ch("7", "Rai Roma"), ch("8", "Atalanta HD"),
    )
    private val serieA = Match("1", "Serie A", "Atalanta", "Napoli", state = "pre", startMs = 1_000_000, code = "ita.1")
    private val champions = serieA.copy(code = "uefa.champions", league = "UCL")

    @Test fun `campionato - prima una squadra poi l'altra, per qualità, senza i canali di Champions`() {
        assertEquals(listOf("Atalanta HD", "Napoli FHD", "Napoli HD", "Napoli SD"), MatchChannels.find(serieA, list, emptyList()).map { it.channel.name })
        // La preferita per prima anche se gioca fuori casa.
        assertEquals(listOf("Napoli FHD", "Napoli HD", "Napoli SD", "Atalanta HD"), MatchChannels.find(serieA, list, emptyList(), first = "Napoli").map { it.channel.name })
    }

    @Test fun `Champions - prima il canale della competizione`() {
        val names = MatchChannels.find(champions, list, emptyList(), first = "Napoli").map { it.channel.name }
        assertEquals("Champions Napoli HD", names.first())
    }

    @Test fun `la guida con entrambe le squadre viene prima, anche le partite in chiaro`() {
        val guide = listOf("rai1.it" to EpgEntry("Calcio: Atalanta - Napoli", 0, 2_000_000), "skycalcio.it" to EpgEntry("Diretta Gol: Napoli", 0, 2_000_000))
        val picks = MatchChannels.find(serieA, list, guide)
        assertEquals("Rai 1 HD", picks[0].channel.name)
        assertTrue(picks[0].fromGuide)
        assertEquals("Sky Sport Calcio", picks[1].channel.name)
    }

    @Test fun `i nomi ESPN diventano la parola dei canali`() {
        assertEquals("roma", MatchChannels.teamKey("AS Roma"))
        assertEquals("inter", MatchChannels.teamKey("Inter Milan"))
        assertEquals("napoli", MatchChannels.teamKey("SSC Napoli"))
        assertEquals("verona", MatchChannels.teamKey("Hellas Verona"))
    }
}
