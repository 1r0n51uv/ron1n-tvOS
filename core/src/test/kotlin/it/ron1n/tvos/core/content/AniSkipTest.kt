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

    @Test fun `tempi riportati a una versione più corta (One Piece 228)`() {
        val t = AniSkipClient.Times(listOf(SkipSegment(26.5, 116.5, "intro"), SkipSegment(125.0, 204.0, "recap"), SkipSegment(1300.0, 1390.0, "outro")), 1440.0)
        // Con la sigla di IntroDB su questo video: l'inizio si sposta della differenza tra le due sigle.
        val a = AniSkipClient.align(t, listOf(SkipSegment(1.0, 104.0, "intro")), 1415.0)
        assertEquals(104.0, a.first { it.kind == "recap" }.start, 0.01)  // non prima della fine della sigla
        assertEquals(178.5, a.first { it.kind == "recap" }.end, 0.01)
        assertEquals(1275.0, a.first { it.kind == "outro" }.start, 0.01)
        // Senza IntroDB l'inizio non si sposta (One Piece 229: i secondi in meno erano altrove); la sigla finale sì, dalla fine.
        val b = AniSkipClient.align(t, emptyList(), 1415.0)
        assertEquals(26.5, b.first { it.kind == "intro" }.start, 0.01)
        assertEquals(125.0, b.first { it.kind == "recap" }.start, 0.01)
        assertEquals(1275.0, b.first { it.kind == "outro" }.start, 0.01)
    }

    @Test fun `stessa durata o durata sconosciuta non spostano nulla`() {
        val t = AniSkipClient.Times(listOf(SkipSegment(125.0, 204.0, "recap")), 1440.0)
        assertEquals(125.0, AniSkipClient.align(t, emptyList(), 1440.6).single().start, 0.0)
        assertEquals(125.0, AniSkipClient.align(t.copy(length = 0.0), emptyList(), 1415.0).single().start, 0.0)
        assertEquals(125.0, AniSkipClient.align(t, emptyList(), 2900.0).single().start, 0.0)
    }

    @Test fun `ogni tratto si sposta secondo la durata del suo video (One Piece 200)`() {
        val e = Json.parseToJsonElement("""{"found":true,"results":[
            {"interval":{"startTime":1,"endTime":110},"skipType":"op","episodeLength":1419},
            {"interval":{"startTime":110,"endTime":137},"skipType":"recap","episodeLength":1419},
            {"interval":{"startTime":1328,"endTime":1418},"skipType":"ed","episodeLength":1440}]}""")
        val t = AniSkipClient.Times(AniSkipClient.parse(e), AniSkipClient.length(e))
        // Il finale è segnato su 1440 s: lì resta dov'è (prima finiva 21 s dopo, con la durata degli altri tratti).
        assertEquals(1328.0, AniSkipClient.align(t, emptyList(), 1440.0).single { it.kind == "outro" }.start, 0.01)
        assertEquals(1307.0, AniSkipClient.align(t, emptyList(), 1419.0).single { it.kind == "outro" }.start, 0.01)
    }

    @Test fun `la sigla di un altro video non sposta il riassunto`() {
        val t = AniSkipClient.Times(listOf(SkipSegment(26.0, 116.0, "intro", 1440.0), SkipSegment(125.0, 204.0, "recap", 1464.0)), 1440.0)
        val a = AniSkipClient.align(t, listOf(SkipSegment(1.0, 91.0, "intro")), 1415.0)
        assertEquals(1.0, a.single { it.kind == "intro" }.start, 0.01)
        assertEquals(125.0, a.single { it.kind == "recap" }.start, 0.01)
    }

    @Test fun `i titoli aggiunti non coprono la scena dopo i titoli`() {
        val m = AniSkipClient.merge(listOf(SkipSegment(1350.0, 1400.0, "post-credits")), listOf(SkipSegment(1300.0, 1390.0, "outro")))
        assertEquals(1350.0, m.single { it.kind == "outro" }.end, 0.0)
    }

    @Test fun `durata mediana delle segnalazioni`() = assertEquals(1440.1, AniSkipClient.length(Json.parseToJsonElement(
        """{"found":true,"results":[{"episodeLength":1440.1},{"episodeLength":1420},{"episodeLength":1441}]}""")), 0.0)
}
