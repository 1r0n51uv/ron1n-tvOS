package it.ron1n.tvos.core.server

import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors

/** Risposta del server locale. */
data class HttpResponse(val status: Int = 200, val body: String = "", val contentType: String = "text/html; charset=utf-8")

/** Richiesta già letta: [form] contiene i campi di un `application/x-www-form-urlencoded`. */
data class HttpRequest(val method: String, val path: String, val query: Map<String, String>, val form: Map<String, String>, val body: String)

/**
 * Un piccolo server http per la rete di casa (ADR 0016): il telefono apre la pagina dal QR e manda
 * indirizzi di addon, playlist o il file di sync. Niente dipendenze, un thread per richiesta,
 * corpi fino a [MAX_BODY] byte, vive solo finché la schermata con il QR è aperta.
 */
class LocalServer(private val handler: (HttpRequest) -> HttpResponse) : AutoCloseable {
    private var socket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    val port: Int get() = socket?.localPort ?: -1

    /** Avvia su una porta libera (o [port]); torna la porta in uso. */
    fun start(port: Int = 0): Int {
        val s = ServerSocket(port, 8, InetAddress.getByName("0.0.0.0"))
        socket = s
        pool.execute {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (e: Exception) { break }
                pool.execute { serve(c) }
            }
        }
        return s.localPort
    }

    override fun close() {
        runCatching { socket?.close() }
        pool.shutdownNow()
    }

    private fun serve(c: Socket) = c.use {
        c.soTimeout = 10_000
        val input = c.getInputStream().buffered()
        val out = c.getOutputStream()
        val response = try { parse(input)?.let(handler) ?: HttpResponse(400, "richiesta non valida", "text/plain") }
        catch (e: Throwable) { HttpResponse(500, "errore", "text/plain") }
        val bytes = response.body.toByteArray(Charsets.UTF_8)
        out.write("HTTP/1.1 ${response.status} ${if (response.status == 200) "OK" else "Error"}\r\nContent-Type: ${response.contentType}\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n".toByteArray())
        out.write(bytes)
        out.flush()
    }

    companion object {
        const val MAX_BODY = 1_000_000

        fun parse(input: java.io.InputStream): HttpRequest? {
            fun line(): String? {
                val b = ByteArrayOutputStream()
                while (true) {
                    val x = input.read()
                    if (x < 0) return if (b.size() == 0) null else String(b.toByteArray(), Charsets.ISO_8859_1)
                    if (x == '\n'.code) return String(b.toByteArray(), Charsets.ISO_8859_1).trimEnd('\r')
                    b.write(x)
                    if (b.size() > 8192) return null
                }
            }
            val first = line() ?: return null
            val parts = first.split(" ")
            if (parts.size < 2) return null
            var length = 0
            while (true) {
                val h = line() ?: return null
                if (h.isEmpty()) break
                if (h.startsWith("content-length:", ignoreCase = true)) length = h.substringAfter(":").trim().toIntOrNull() ?: 0
            }
            if (length > MAX_BODY) return null
            val body = if (length > 0) String(ByteArray(length).also { buf ->
                var read = 0
                while (read < length) { val n = input.read(buf, read, length - read); if (n < 0) break; read += n }
            }, Charsets.UTF_8) else ""
            val (path, q) = parts[1].let { it.substringBefore('?') to it.substringAfter('?', "") }
            return HttpRequest(parts[0].uppercase(), path, decode(q), decode(body), body)
        }

        fun decode(s: String): Map<String, String> = if (s.isBlank()) emptyMap() else s.split('&').mapNotNull {
            val k = it.substringBefore('=', "")
            if (k.isEmpty()) null else URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
        }.toMap()
    }
}
