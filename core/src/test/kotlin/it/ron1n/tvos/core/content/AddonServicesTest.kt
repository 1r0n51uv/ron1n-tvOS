package it.ron1n.tvos.core.content

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Base64

class AddonServicesTest {
    private fun b64(s: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray())

    @Test fun `configurazione JSON in base64 con TMDB pieno e Trakt vuoto`() {
        val url = "https://addon.example/" + b64("""{"tmdbApiKey":"abc123def456","traktToken":"","rpdbkey":"t0-xyz"}""")
        val s = AddonServices.detect(url, "Il mio addon").associate { it.name to it.configured }
        assertEquals(mapOf("TMDB" to true, "Trakt" to false, "RPDB" to true), s)
    }

    @Test fun `stile Torrentio con il debrid nel percorso`() {
        val s = AddonServices.detect("https://torrentio.strem.fun/sort=qualitysize|realdebrid=ABCDEFGH12345", "Torrentio")
        assertEquals(listOf(AddonServices.Service("Real-Debrid", true)), s)
    }

    @Test fun `servizio scelto come valore e riconosciuto dal nome`() {
        val url = "https://x.example/" + java.net.URLEncoder.encode("""{"debridService":"torbox","debridApiKey":"0123456789"}""", "UTF-8")
        assertEquals(listOf(AddonServices.Service("TorBox", true)), AddonServices.detect(url, "Comet"))
        assertEquals(listOf(AddonServices.Service("TMDB", true)), AddonServices.detect("https://tmdb.elfhosted.com", "The Movie Database Addon"))
        assertEquals(emptyList<AddonServices.Service>(), AddonServices.detect("https://v3-cinemeta.strem.io", "Cinemeta"))
    }
}
