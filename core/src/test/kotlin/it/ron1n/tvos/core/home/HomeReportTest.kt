package it.ron1n.tvos.core.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeReportTest {
    private val film = NowPlaying("Film", "2024", "https://image.tmdb.org/a.jpg", positionMs = 60_000, durationMs = 6_000_000)

    @Test fun `si manda quando cambia qualcosa, non a ogni secondo`() {
        assertTrue(HomeReport.worthSending(null, film, 0))
        assertFalse(HomeReport.worthSending(film, film.copy(positionMs = 65_000), 5_000))
        assertTrue(HomeReport.worthSending(film, film.copy(positionMs = 65_000, playing = false), 5_000))
        assertTrue(HomeReport.worthSending(film, null, 5_000))
        assertFalse(HomeReport.worthSending(null, null, 100_000))
    }

    @Test fun `un salto si manda subito, in pausa il tempo non scorre`() {
        assertTrue(HomeReport.worthSending(film, film.copy(positionMs = 75_000), 5_000))
        val paused = film.copy(playing = false)
        assertFalse(HomeReport.worthSending(paused, paused, 20_000))
        assertTrue(HomeReport.worthSending(paused, paused.copy(positionMs = 50_000), 1_000))
    }

    @Test fun `ogni tanto si ripete, e in diretta la posizione non conta`() {
        assertTrue(HomeReport.worthSending(film, film.copy(positionMs = 90_000), 30_000))
        val live = NowPlaying("Canale", live = true)
        assertFalse(HomeReport.worthSending(live, live.copy(positionMs = 99_000), 5_000))
    }

    @Test fun `il corpo ha i campi del sensore, in secondi`() {
        assertEquals("""{"stato":"ferma"}""", HomeReport.json(null))
        assertEquals(
            """{"stato":"riproduzione","titolo":"Film","sotto":"2024","immagine":"https://image.tmdb.org/a.jpg","posizione":60,"durata":6000,"diretta":false}""",
            HomeReport.json(film),
        )
        assertTrue(HomeReport.json(film.copy(image = "http://10.0.0.1/a.jpg")).contains(""""immagine":"""""))
    }

    @Test fun `accetta solo l'indirizzo di un webhook`() {
        assertEquals("http://192.0.2.1:8123/api/webhook/abc", HomeReport.address("  http://192.0.2.1:8123/api/webhook/abc "))
        listOf("", "abc", "http://192.0.2.1:8123", "http://192.0.2.1:8123/api/webhook/", "ftp://a/api/webhook/x").forEach { assertNull(it, HomeReport.address(it)) }
    }

    @Test fun `da fuori passa solo un id IMDb`() {
        assertEquals("tt0903747", HomeReport.titleId("tt0903747"))
        listOf(null, "", "tt", "tt12:1:2", "tt0903747; reboot", "nm0903747").forEach { assertNull(it, HomeReport.titleId(it)) }
    }
}
