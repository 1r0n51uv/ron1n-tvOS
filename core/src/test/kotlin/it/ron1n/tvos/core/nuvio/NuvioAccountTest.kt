package it.ron1n.tvos.core.nuvio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NuvioAccountTest {
    @Test fun `legge il codice di collegamento`() {
        val l = NuvioAccount.parseLogin("""[{"device_code":"dev123","user_code":"AQ7-W56","verification_uri":"https://x/link","verification_uri_complete":"https://x/link?c=AQ7-W56","expires_at":"2026-12-17T10:00:00Z","poll_interval_seconds":4}]""")!!
        assertEquals("dev123", l.deviceCode); assertEquals("AQ7-W56", l.userCode); assertEquals(4, l.pollSeconds)
        assertEquals("https://x/link?c=AQ7-W56", l.verifyUrl)
        assertNull(NuvioAccount.parseLogin("[]"))
    }

    @Test fun `la versione vecchia del login usa code e web_url`() {
        val l = NuvioAccount.parseLogin("""[{"code":"ABC","web_url":"https://x/tv-login?c=ABC","expires_at":"z"}]""")!!
        assertEquals("ABC", l.deviceCode); assertEquals("ABC", l.userCode); assertEquals(3, l.pollSeconds)
    }

    @Test fun `stato del codice in minuscolo`() {
        assertEquals("approved", NuvioAccount.parsePollStatus("""[{"status":"APPROVED"}]"""))
        assertEquals("", NuvioAccount.parsePollStatus("[]"))
    }

    @Test fun `sessione con scadenza`() {
        val s = NuvioAccount.parseSession("""{"access_token":"a","refresh_token":"r","expires_in":100}""", now = 1_000)
        assertEquals("a", s.accessToken); assertEquals("r", s.refreshToken); assertEquals(101_000, s.expiresAtMs)
    }

    @Test(expected = java.io.IOException::class) fun `sessione incompleta e un errore`() { NuvioAccount.parseSession("""{"access_token":"a"}""") }

    @Test fun `proprietario dei dati e una stringa JSON`() {
        assertEquals("1b2c-uuid", NuvioAccount.parseOwner("\"1b2c-uuid\""))
    }

    @Test fun `addon e plugin con abilitato di default`() {
        val a = NuvioAccount.parseAddons("""[{"url":"https://a/manifest.json","name":"A","enabled":false},{"url":"https://b/manifest.json"},{"name":"senza url"}]""")
        assertEquals(2, a.size); assertFalse(a[0].enabled); assertTrue(a[1].enabled)
        assertEquals(listOf("https://p/m.json"), NuvioAccount.parsePlugins("""[{"url":"https://p/m.json","repo_type":"x"}]""").map { it.url })
    }

    @Test fun `libreria`() {
        val l = NuvioAccount.parseLibrary("""[{"content_id":"tt0137523","content_type":"movie","name":"Fight Club","poster":"p","imdb_rating":8.8,"added_at":5,"release_info":"1999"},{"name":"senza id"}]""")
        assertEquals(1, l.size); assertEquals("tt0137523", l[0].id); assertEquals(8.8, l[0].imdbRating, 0.001); assertEquals(5L, l[0].addedAt)
    }
}
