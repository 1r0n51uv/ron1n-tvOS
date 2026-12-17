package it.ron1n.tvos.core.content

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class CinemetaTest {
    private fun obj(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun `legge il voto IMDb e ignora i valori vuoti`() {
        assertEquals("8.8", Cinemeta.parseRating(obj("""{"meta":{"imdbRating":"8.8"}}""")))
        assertEquals("", Cinemeta.parseRating(obj("""{"meta":{"imdbRating":""}}""")))
        assertEquals("", Cinemeta.parseRating(obj("""{"meta":{}}""")))
        assertEquals("", Cinemeta.parseRating(obj("""{}""")))
    }
}
