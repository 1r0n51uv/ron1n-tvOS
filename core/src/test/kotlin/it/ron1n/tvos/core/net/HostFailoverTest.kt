package it.ron1n.tvos.core.net

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException

class HostFailoverTest {
    private val asked = mutableListOf<String>()

    /** Un client in cui i server sono finti: [answer] dà il codice di risposta di ogni host, null = non raggiungibile. */
    private fun client(f: HostFailover, answer: (String) -> Int?) = OkHttpClient.Builder().addInterceptor(f).addInterceptor { c ->
        val u = c.request().url
        asked += u.host
        val code = answer(u.host) ?: throw ConnectException("giù")
        Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(code).message("").body(u.toString().toResponseBody()).build()
    }.build()

    private fun failover() = HostFailover().apply { update("u", "p w", listOf("http://uno.tv:8080", "http://due.tv", "https://tre.tv")) }
    private fun OkHttpClient.ask(url: String) = newCall(Request.Builder().url(url).build()).execute().use { it.code to it.body!!.string() }

    @Test fun `se il principale non risponde passa alla riserva e poi parte da lei`() {
        val c = client(failover()) { if (it == "uno.tv") null else 200 }
        val url = "http://uno.tv:8080/player_api.php?username=u&password=p%20w&action=get_live_streams"
        assertEquals("http://due.tv/player_api.php?username=u&password=p%20w&action=get_live_streams", c.ask(url).second)
        c.ask(url)
        assertEquals(listOf("uno.tv", "due.tv", "due.tv"), asked)
    }

    @Test fun `un errore 5xx passa al successivo, un 403 no`() {
        assertEquals(200, client(failover()) { if (it == "uno.tv") 502 else 200 }.ask("http://uno.tv:8080/live/u/p%20w/7.m3u8").first)
        asked.clear()
        assertEquals(403, client(failover()) { 403 }.ask("http://uno.tv:8080/live/u/p%20w/7.m3u8").first)
        assertEquals(listOf("uno.tv"), asked)
    }

    @Test fun `gli indirizzi che non sono dell'account non si toccano`() {
        val f = failover()
        assertTrue(f.attempts("http://uno.tv:8080/live/altro/p%20w/7.m3u8".toHttpUrl()).isEmpty())
        assertTrue(f.attempts("http://uno.tv/live/u/p%20w/7.m3u8".toHttpUrl()).isEmpty())
        assertTrue(f.attempts("http://uno.tv:8080/loghi/rai1.png".toHttpUrl()).isEmpty())
        assertTrue(f.attempts("https://api.themoviedb.org/3/movie/1".toHttpUrl()).isEmpty())
    }

    @Test fun `senza riserve non fa niente`() {
        val f = HostFailover().apply { update("u", "p", listOf("http://uno.tv")) }
        assertTrue(f.attempts("http://uno.tv/live/u/p/7.m3u8".toHttpUrl()).isEmpty())
    }

    @Test(expected = IOException::class) fun `se non risponde nessuno l'errore arriva a chi ha chiesto`() {
        client(failover()) { null }.ask("http://uno.tv:8080/movie/u/p%20w/7.mkv")
    }
}
