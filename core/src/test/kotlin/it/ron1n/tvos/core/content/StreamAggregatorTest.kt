package it.ron1n.tvos.core.content

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamAggregatorTest {
    private fun addon(id: String, vararg res: String) = AddonManifest("https://$id", id, id, types = listOf("movie", "series"), resources = res.toList())
    private fun stream(addon: String, title: String, url: String = "https://v/$title") = AddonStream(addon, addon, title, url = url)

    @Test fun `la lista si riempie man mano e un addon rotto non blocca gli altri`() = runBlocking {
        val agg = StreamAggregator({ a, _, _ ->
            when (a.id) {
                "ok" -> listOf(stream("ok", "A"))
                "rotto" -> error("giù")
                else -> listOf(stream("altro", "B"))
            }
        })
        val last = agg.collect(listOf(addon("ok", "stream"), addon("rotto", "stream"), addon("altro", "stream")), MediaType.MOVIE, "tt1").toList().last()
        assertEquals(setOf("A", "B"), last.map { it.title }.toSet())
    }

    @Test fun `un addon lento scade senza bloccare`() = runBlocking {
        val agg = StreamAggregator({ a, _, _ -> if (a.id == "lento") { delay(5_000); listOf(stream("lento", "X")) } else listOf(stream("veloce", "Y")) }, timeoutMs = 100)
        val last = agg.collect(listOf(addon("lento", "stream"), addon("veloce", "stream")), MediaType.MOVIE, "tt1").toList().last()
        assertEquals(listOf("Y"), last.map { it.title })
    }

    @Test fun `gli addon senza risorsa stream non vengono interpellati`() = runBlocking {
        var calls = 0
        val agg = StreamAggregator({ _, _, _ -> calls++; emptyList() })
        agg.collect(listOf(addon("solo-cataloghi", "catalog")), MediaType.MOVIE, "tt1").toList()
        assertEquals(0, calls)
    }

    @Test fun `ordine per riproducibilità, italiano e qualità`() {
        val list = listOf(
            AddonStream("a", "a", "Film 720p", url = "u1"),
            AddonStream("a", "a", "Film 4K", infoHash = "h"),
            AddonStream("a", "a", "Film 1080p ITA", url = "u2"),
            AddonStream("a", "a", "Film 4K", url = "u3"),
        )
        val sorted = StreamRank.sorted(list)
        // Italiano per primo; a pari qualità (4K) il link diretto precede il torrent.
        assertEquals(listOf("Film 1080p ITA", "Film 4K", "Film 4K", "Film 720p"), sorted.map { it.title })
        assertTrue(sorted[2].infoHash.isNotEmpty())
    }
}
