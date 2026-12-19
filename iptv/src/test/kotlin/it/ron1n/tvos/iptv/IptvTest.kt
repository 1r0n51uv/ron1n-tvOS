package it.ron1n.tvos.iptv

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.Base64

class IptvTest {
    @Test fun `playlist M3U con attributi`() {
        val l = M3uParser.parse("""#EXTM3U
#EXTINF:-1 tvg-id="rai1.it" tvg-logo="http://x/l.png" group-title="Rai",Rai 1 HD
http://s/rai1.m3u8
#EXTINF:-1 group-title="Sport",Sky Sport
http://s/sky.ts
""")
        assertEquals(listOf("Rai 1 HD", "Sky Sport"), l.map { it.name })
        assertEquals("Rai", l[0].group)
        assertEquals("rai1.it", l[0].epgId)
        assertEquals("http://x/l.png", l[0].logo)
        assertEquals("http://s/sky.ts", l[1].url)
    }

    @Test fun `canali Xtream con categoria e indirizzo`() {
        val a = XtreamAccount("tv.example.com", "u", "p")
        val c = XtreamClient.parseChannels(Json.parseToJsonElement("""[{"stream_id":123,"name":"Canale 5","category_id":"7","stream_icon":"i"}]"""), a, mapOf("7" to "Italia"))
        assertEquals("http://tv.example.com/live/u/p/123.m3u8", c.single().url)
        assertEquals("Italia", c.single().group)
    }

    @Test fun `orari XMLTV con fuso e senza`() {
        assertEquals(1_000_000_000_000L, XmltvParser.parseTime("20010909014640"))
        assertEquals(1_000_000_000_000L, XmltvParser.parseTime("20010909034640 +0200"))
        assertEquals(1_000_000_000_000L, XmltvParser.parseTime("20010908204640 -0500"))
        assertEquals(null, XmltvParser.parseTime("domani"))
    }

    @Test fun `guida breve con titoli in base64`() {
        val t = Base64.getEncoder().encodeToString("Il Tg".toByteArray())
        val e = XtreamClient.parseEpg(Json.parseToJsonElement("""{"epg_listings":[{"title":"$t","start_timestamp":"1000","stop_timestamp":"2000"}]}"""))
        assertEquals("Il Tg", e.single().title)
        assertEquals(1_000_000L, e.single().startMs)
        assertEquals(true, e.single().isNow(1_500_000))
    }

    @Test fun `normalizza i titoli e cerca nell'indice per id e per nome`() {
        assertEquals("il padrino", XtreamClient.norm("Il Padrino (1972) [4K]"))
        assertEquals("amelie", XtreamClient.norm("Amélie"))
        val f = File.createTempFile("idx", ".tsv").apply {
            writeText("550\tfight club\t1999\t10\tmkv\tFight Club\n\tfight club\t2020\t11\tmp4\tFight Club 2020\n\tfight club\t\t12\tmkv\tFight Club\n")
            deleteOnExit()
        }
        assertEquals(listOf("10"), XtreamClient.scanIndex(f, 550, "Fight Club", "1999").map { it.first })
        assertEquals(listOf("12"), XtreamClient.scanIndex(f, 0, "Fight Club", "1999").map { it.first })
    }

    @Test fun `trova WALL-E anche scritto in un altro modo o con un id TMDB sbagliato`() {
        assertEquals("wall e", XtreamClient.norm("WALL·E"))
        val f = File.createTempFile("idx", ".tsv").apply {
            writeText("\twalle\t2008\t20\tmkv\tWallE\n")
            deleteOnExit()
        }
        assertEquals(listOf("20"), XtreamClient.scanIndex(f, 10681, "WALL·E", "2008").map { it.first })
        val g = File.createTempFile("idx", ".tsv").apply {
            writeText("99999\twall e\t2008\t21\tmp4\tWall-E\n99998\twall e\t1990\t22\tmp4\tWall-E\n")
            deleteOnExit()
        }
        assertEquals(listOf("21"), XtreamClient.scanIndex(g, 10681, "WALL·E", "2008").map { it.first })
    }
}
