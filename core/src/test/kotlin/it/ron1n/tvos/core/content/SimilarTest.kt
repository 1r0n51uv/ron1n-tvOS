package it.ron1n.tvos.core.content

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** La riga «Contenuti simili» del dettaglio: consigli di TMDB, altrimenti i simili. */
class SimilarTest {
    private fun obj(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun `prima i consigli, senza il titolo stesso e senza locandina`() {
        val o = obj("""{"id":10,"recommendations":{"results":[
            {"id":10,"title":"Se stesso","poster_path":"/s.jpg"},
            {"id":11,"title":"Uno","poster_path":"/1.jpg"},
            {"id":12,"title":"Senza locandina"},
            {"id":13,"title":"Due","poster_path":"/2.jpg"}]},
          "similar":{"results":[{"id":20,"title":"Simile","poster_path":"/x.jpg"}]}}""")
        assertEquals(listOf(11, 13), TmdbClient.parseSimilar(o, MediaType.MOVIE).map { it.id })
    }

    @Test fun `senza consigli si usano i simili, al più 20`() {
        val many = (1..30).joinToString(",") { """{"id":${100 + it},"name":"S$it","poster_path":"/p$it.jpg"}""" }
        val o = obj("""{"id":1,"recommendations":{"results":[]},"similar":{"results":[$many]}}""")
        val got = TmdbClient.parseSimilar(o, MediaType.SERIES)
        assertEquals(20, got.size)
        assertEquals("S1", got.first().name)
        assertEquals(emptyList<Title>(), TmdbClient.parseSimilar(obj("""{"id":1}"""), MediaType.MOVIE))
    }
}
