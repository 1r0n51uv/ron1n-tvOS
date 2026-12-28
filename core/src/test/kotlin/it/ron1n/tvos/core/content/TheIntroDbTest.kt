package it.ron1n.tvos.core.content

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class TheIntroDbTest {
    // Risposta vera per One Piece S22E1150, ridotta.
    private val answer = """{"group_duration_ms":1415000,"intro":[{"start_ms":9170,"end_ms":96454,"confidence":0.7,"submission_count":24}],
        "recap":[{"start_ms":null,"end_ms":null,"confidence":0.6,"submission_count":1}],
        "credits":[{"start_ms":0,"end_ms":189731,"confidence":0.6,"submission_count":1},{"start_ms":1290186,"end_ms":1380209,"confidence":0.8,"submission_count":22}]}"""
    private fun parse(s: String, dur: Double = 1415.0) = TheIntroDbClient.parse(Json.parseToJsonElement(s), dur)

    @Test fun `scarta le segnalazioni isolate e poco sicure`() {
        val t = parse(answer)
        assertEquals(listOf("intro", "outro"), t.segments.map { it.kind })
        assertEquals(1290.186, t.segments[1].start, 0.001)
        assertEquals(1415.0, t.length, 0.0)
    }

    @Test fun `titoli senza fine arrivano in fondo, a metà video non sono titoli`() {
        assertEquals(1400.0, parse("""{"group_duration_ms":1400000,"credits":[{"start_ms":1300000,"end_ms":null,"submission_count":3}]}""").segments.single().end, 0.0)
        assertEquals(0, parse("""{"group_duration_ms":1400000,"credits":[{"start_ms":0,"end_ms":null,"submission_count":3}]}""").segments.size)
    }

    @Test fun `errore senza tempi`() = assertEquals(0, parse("""{"error":"no_submissions"}""").segments.size)

    private val introDb = listOf(SkipSegment(20.0, 110.0, "intro"), SkipSegment(100.0, 130.0, "recap"))

    @Test fun `stessa durata, passa davanti a IntroDB`() {
        val m = TheIntroDbClient.merge(introDb, parse(answer), 1416.0)
        assertEquals(9.17, m.single { it.kind == "intro" }.start, 0.001)
        assertEquals(setOf("intro", "recap", "outro"), m.map { it.kind }.toSet())
    }

    @Test fun `durata diversa, riempie solo quello che manca e i titoli restano alla stessa distanza dalla fine`() {
        val m = TheIntroDbClient.merge(introDb, parse(answer), 1440.0)
        assertEquals(20.0, m.single { it.kind == "intro" }.start, 0.0)
        assertEquals(1315.186, m.single { it.kind == "outro" }.start, 0.001)
    }

    @Test fun `i titoli si fermano prima della scena dopo i titoli`() {
        val p = listOf(SkipSegment(1231.0, 1350.0, "outro"), SkipSegment(1350.0, 1400.0, "post-credits"))
        val o = TheIntroDbClient.merge(p, parse(answer), 1415.0).single { it.kind == "outro" }
        assertEquals(1290.186, o.start, 0.001)
        assertEquals(1350.0, o.end, 0.0)
    }

    // Risposta vera per One Piece S7E210, ridotta.
    private val one = """{"group_duration_ms":1440000,"intro":[{"start_ms":null,"end_ms":171000,"confidence":0.7,"submission_count":1}]}"""

    @Test fun `una segnalazione sola non passa davanti a IntroDB, ma riempie`() {
        assertEquals(110.0, TheIntroDbClient.merge(introDb, parse(one, 1440.0), 1440.0).single { it.kind == "intro" }.end, 0.0)
        assertEquals(171.0, TheIntroDbClient.merge(emptyList(), parse(one, 1440.0), 1440.0).single { it.kind == "intro" }.end, 0.0)
    }
}
