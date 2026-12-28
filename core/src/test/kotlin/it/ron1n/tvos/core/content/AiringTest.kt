package it.ron1n.tvos.core.content

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiringTest {
    @Test fun `ultimo e prossimo episodio di una serie`() {
        val a = TmdbClient.parseAiring(Json.parseToJsonElement("""{"last_episode_to_air":{"air_date":"2026-12-10","season_number":2,"episode_number":4,"name":"Quattro"},
            "next_episode_to_air":{"air_date":"2026-12-24","season_number":2,"episode_number":5,"name":"Cinque"},"external_ids":{"imdb_id":"tt123"}}""").jsonObject)
        assertEquals(4, a.last?.episode)
        assertEquals("2026-12-24", a.next?.date)
        assertEquals("tt123", a.imdbId)
    }

    @Test fun `serie senza date`() {
        val a = TmdbClient.parseAiring(Json.parseToJsonElement("""{"last_episode_to_air":{"season_number":1,"episode_number":1},"next_episode_to_air":null}""").jsonObject)
        assertNull(a.last); assertNull(a.next)
    }
}
