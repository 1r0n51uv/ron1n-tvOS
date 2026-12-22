package it.ron1n.tvos.core.net

// Adattato da NuvioPlusIPTV (homelessbrian/NuvioPlusIPTV@2c61e92, GPL-3.0,
// app/src/main/java/com/nuvio/tv/livetv/data/XtreamHostRouting.kt): un solo account e niente preferenze salvate.

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.EOFException
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * I server di riserva dell'account Xtream (ADR 0043): se quello in uso non risponde (o dà un errore 5xx) la stessa richiesta va al
 * successivo, e chi ha risposto resta il primo da provare finché l'app è aperta. Tocca solo gli indirizzi con le credenziali
 * dell'account (API, guida, canali, film e serie); senza riserve, o per tutto il resto, le richieste passano com'erano.
 */
class HostFailover : Interceptor {
    private class Login(val user: String, val password: String, val hosts: List<HttpUrl>) { @Volatile var preferred = 0 }

    @Volatile private var login: Login? = null

    /** [hosts]: il server principale e poi le riserve. Con meno di due non si fa niente. */
    @Synchronized
    fun update(user: String, password: String, hosts: List<String>) {
        val urls = hosts.mapNotNull { it.toHttpUrlOrNull() }.distinct()
        val old = login
        if (old != null && old.user == user && old.password == password && old.hosts == urls) return
        login = if (urls.size < 2) null else Login(user, password, urls)
    }

    fun clear() { login = null }

    /** Gli indirizzi da provare per [url], in ordine; vuoto se non è una richiesta dell'account. */
    fun attempts(url: HttpUrl): List<HttpUrl> = login?.let { l -> attempts(l, url).map { it.second } }.orEmpty()

    private fun attempts(l: Login, url: HttpUrl): List<Pair<Int, HttpUrl>> {
        val from = l.hosts.firstOrNull { it.scheme == url.scheme && it.host == url.host && it.port == url.port && url.encodedPath.startsWith(it.encodedPath.trimEnd('/') + "/") } ?: return emptyList()
        val rest = url.encodedPath.removePrefix(from.encodedPath.trimEnd('/'))
        if (!isAccount(l, url, rest)) return emptyList()
        return (listOf(l.preferred) + l.hosts.indices.filter { it != l.preferred }).map { i ->
            val h = l.hosts[i]
            i to url.newBuilder().scheme(h.scheme).host(h.host).port(h.port).encodedPath(h.encodedPath.trimEnd('/') + rest).build()
        }
    }

    /** Le credenziali sono nei parametri (`player_api.php`, `xmltv.php`, `get.php`) o nel percorso (`/live/utente/password/…`). */
    private fun isAccount(l: Login, url: HttpUrl, rest: String): Boolean {
        val parts = rest.trim('/').split('/')
        if (parts.size == 1) return parts[0] in API && url.queryParameter("username") == l.user && url.queryParameter("password") == l.password
        val at = if (parts[0] in MEDIA) 1 else 0
        if (parts.size < at + 3) return false
        fun same(raw: String, want: String) = raw == want || runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrNull() == want
        return same(parts[at], l.user) && same(parts[at + 1], l.password)
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val l = login
        val tries = if (l != null && (req.method == "GET" || req.method == "HEAD")) attempts(l, req.url) else emptyList()
        if (l == null || tries.isEmpty()) return chain.proceed(req)
        // Con delle riserve si aspetta meno la connessione; i tempi di lettura dei flussi restano quelli di sempre.
        val quick = chain.withConnectTimeout(minOf(CONNECT_MS, chain.connectTimeoutMillis()), TimeUnit.MILLISECONDS)
        tries.forEachIndexed { n, (i, url) ->
            val last = n == tries.lastIndex
            val r = try {
                quick.proceed(req.newBuilder().url(url).build())
            } catch (e: IOException) {
                if (last || chain.call().isCanceled() || !unreachable(e)) throw e
                return@forEachIndexed
            }
            if (!last && r.code in 500..599) { r.close(); return@forEachIndexed }
            if (r.isSuccessful) l.preferred = i
            return r
        }
        throw IOException("nessun server ha risposto")
    }

    private companion object {
        const val CONNECT_MS = 5_000
        val API = setOf("player_api.php", "get.php", "xmltv.php")
        val MEDIA = setOf("live", "movie", "series", "timeshift")

        fun unreachable(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(10)
            .any { it is SocketTimeoutException || it is SocketException || it is UnknownHostException || it is EOFException }
    }
}
