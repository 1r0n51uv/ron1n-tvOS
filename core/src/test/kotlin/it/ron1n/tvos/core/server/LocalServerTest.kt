package it.ron1n.tvos.core.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class LocalServerTest {
    @Test fun `risponde alla pagina e riceve un form`() {
        var got: String? = null
        LocalServer { r ->
            if (r.method == "POST" && r.path == "/addon") { got = r.form["url"]; HttpResponse(body = "ok") }
            else HttpResponse(body = "<p>pagina ${r.query["x"]}</p>")
        }.use { s ->
            val port = s.start()
            assertEquals("<p>pagina 1</p>", URL("http://127.0.0.1:$port/?x=1").readText())
            val c = URL("http://127.0.0.1:$port/addon").openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true
            c.outputStream.use { it.write("url=https%3A%2F%2Fx.io%2Fmanifest.json&altro=1".toByteArray()) }
            assertEquals("ok", c.inputStream.readBytes().decodeToString())
            assertEquals("https://x.io/manifest.json", got)
        }
    }

    @Test fun `rifiuta corpi troppo grandi`() {
        val big = "POST / HTTP/1.1\r\nContent-Length: ${LocalServer.MAX_BODY + 1}\r\n\r\n"
        assertEquals(null, LocalServer.parse(big.byteInputStream()))
    }

    @Test fun `decodifica i parametri`() {
        assertEquals(mapOf("a" to "b c", "d" to "é"), LocalServer.decode("a=b+c&d=%C3%A9"))
        assertTrue(LocalServer.decode("").isEmpty())
    }
}
