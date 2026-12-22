package it.ron1n.tvos.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Link M3U di un server Xtream → server, utente e password (valori finti). */
class XtreamLinkTest {
    @Test fun `dal link get php si prendono server, utente e password e si scarta il resto`() {
        val a = XtreamAccount.fromLink("http://abc123.esempio.com/get.php?username=utente_1AB&password=segreta9&type=m3u_plus&output=ts")!!
        assertEquals("http://abc123.esempio.com", a.host)
        assertEquals("utente_1AB", a.user)
        assertEquals("segreta9", a.password)
    }

    @Test fun `porta, https, parametri in altro ordine e caratteri codificati`() {
        val a = XtreamAccount.fromLink("  https://tv.esempio.net:8080/get.php?type=m3u&password=p%40ss%2B1&username=Mario%20R  ")!!
        assertEquals("https://tv.esempio.net:8080", a.host)
        assertEquals("Mario R", a.user)
        assertEquals("p@ss+1", a.password)
    }

    @Test fun `anche il link di player_api e quello con l'amp di HTML`() {
        assertEquals("http://x.esempio.org:2095", XtreamAccount.fromLink("http://x.esempio.org:2095/player_api.php?username=u&password=p")!!.host)
        val a = XtreamAccount.fromLink("http://x.esempio.org/get.php?username=u&amp;password=p&amp;type=m3u_plus")!!
        assertEquals("u", a.user)
        assertEquals("p", a.password)
    }

    @Test fun `una playlist M3U normale resta M3U`() {
        assertNull(XtreamAccount.fromLink("http://esempio.com/lista.m3u"))
        assertNull(XtreamAccount.fromLink("http://esempio.com/get.php?username=u"))
        assertNull(XtreamAccount.fromLink("non è un indirizzo"))
    }

    @Test fun `l'origine di un indirizzo`() {
        assertEquals("http://esempio.com", XtreamAccount.origin("esempio.com/get.php?x=1"))
        assertEquals("http://esempio.com:8000", XtreamAccount.origin("http://esempio.com:8000/"))
    }

    @Test fun `i server di riserva scritti a mano`() {
        assertEquals(listOf("http://due.com", "https://tre.com:8080"),
            XtreamAccount.backups(" http://due.com/get.php?x=1, https://tre.com:8080 ; due.com\nhttp://uno.com/", "http://uno.com"))
        assertEquals(emptyList<String>(), XtreamAccount.backups("", "http://uno.com"))
    }
}
