package it.ron1n.tvos.core.content

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class AniSkipTest {
    @Test fun `risposta di AniSkip con sigla, finale e riassunto`() {
        val l = AniSkipClient.parse(Json.parseToJsonElement("""{"found":true,"results":[
            {"interval":{"startTime":1280.5,"endTime":1370},"skipType":"ed"},
            {"interval":{"startTime":10,"endTime":100},"skipType":"mixed-op"},
            {"interval":{"startTime":0,"endTime":9},"skipType":"recap"},
            {"interval":{"startTime":5,"endTime":2},"skipType":"op"}]}"""))
        assertEquals(listOf("recap", "intro", "outro"), l.map { it.kind })
    }

    @Test fun `non trovato dà lista vuota`() = assertEquals(0, AniSkipClient.parse(Json.parseToJsonElement("""{"found":false}""")).size)

    @Test fun `episodio assoluto, anche con TMDB che numera già in assoluto`() {
        val seasons = listOf(1 to 61, 2 to 77, 3 to 74)
        assertEquals(61 + 77 + 5, AniSkipClient.absoluteEpisode(3, 5, seasons))
        assertEquals(150, AniSkipClient.absoluteEpisode(3, 150, seasons))
    }

    @Test fun `IntroDB ha la precedenza e AniSkip riempie i tipi mancanti`() {
        val m = AniSkipClient.merge(listOf(SkipSegment(0.0, 90.0, "intro")), listOf(SkipSegment(5.0, 80.0, "intro"), SkipSegment(1300.0, 1390.0, "outro")))
        assertEquals(listOf("intro", "outro"), m.map { it.kind })
        assertEquals(90.0, m[0].end, 0.0)
    }
}
