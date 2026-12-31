package it.ron1n.tvos.plugins

import android.util.Log
import com.google.gson.Gson
import it.ron1n.tvos.core.net.IPv4FirstDns
import okhttp3.Call
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URL
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream
import kotlin.text.Charsets

private const val TAG = "PluginRuntime"
private const val MAX_FETCH_RESPONSE_BYTES = 1024 * 1024
private const val MAX_FETCH_BODY_CHARS = 1024 * 1024

/** Le richieste di rete dei plugin (`fetch` e `URL` del loro JavaScript). */
internal class PluginFetch(private val appVersion: String, private val gson: Gson) {

    private val httpClient = OkHttpClient.Builder()
        .dns(IPv4FirstDns())
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .proxy(java.net.Proxy.NO_PROXY)
        .dispatcher(okhttp3.Dispatcher(
            java.util.concurrent.Executors.newCachedThreadPool { runnable ->
                Thread({
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                    runnable.run()
                }, "okhttp-plugin-worker").apply {
                    isDaemon = true
                }
            }
        ))
        .build()

    fun performNativeFetch(
        url: String,
        method: String,
        headersJson: String,
        bodyKind: String,
        body: String,
        followRedirects: Boolean,
        inFlightCalls: MutableSet<Call>
    ): String {
        Log.d(TAG, "Fetch: $method $url bodyKind=$bodyKind")
        return try {
            val requestBytes = when (bodyKind) {
                "base64" -> base64Decode(body)
                "text" -> body.toByteArray(Charsets.UTF_8)
                "none" -> ByteArray(0)
                else -> error("Unsupported fetch body kind: $bodyKind")
            }
            val headers = mutableMapOf<String, String>()
            try {
                val headersMap = gson.fromJson(headersJson, Map::class.java)
                headersMap?.forEach { (k, v) ->
                    if (k != null && v != null) {
                        val key = k.toString()
                        // If callers set Accept-Encoding manually, OkHttp will not transparently decompress.
                        // Strip it so OkHttp can negotiate and decode automatically.
                        if (!key.equals("Accept-Encoding", ignoreCase = true)) {
                            headers[key] = v.toString()
                        }
                    }
                }
            } catch (e: Exception) {
                // Ignore header parsing errors
            }

            // Default User-Agent
            if (!headers.containsKey("User-Agent")) {
                headers["User-Agent"] = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36" +
                    " ron1n-tvOS/${appVersion.ifBlank { "dev" }}"
            }

            val requestBuilder = Request.Builder()
                .url(url)
                .headers(Headers.headersOf(*headers.flatMap { listOf(it.key, it.value) }.toTypedArray()))

            when (method.uppercase()) {
                "POST" -> {
                    val contentType = headers["Content-Type"] ?: "application/x-www-form-urlencoded"
                    // Use ByteArray.toRequestBody to prevent OkHttp from appending '; charset=utf-8'
                    // to Content-Type, which would break HMAC signature verification on servers
                    // that include Content-Type in their canonical string (e.g. MovieBox).
                    requestBuilder.post(requestBytes.toRequestBody(contentType.toMediaType()))
                }
                "PUT" -> {
                    val contentType = headers["Content-Type"] ?: "application/json"
                    requestBuilder.put(requestBytes.toRequestBody(contentType.toMediaType()))
                }
                "PATCH" -> {
                    val contentType = headers["Content-Type"] ?: "application/json"
                    requestBuilder.patch(requestBytes.toRequestBody(contentType.toMediaType()))
                }
                "DELETE" -> if (bodyKind == "none") requestBuilder.delete()
                    else requestBuilder.delete(requestBytes.toRequestBody((headers["Content-Type"] ?: "application/json").toMediaType()))
                else -> requestBuilder.get()
            }

            val request = requestBuilder.build()
            val client = if (followRedirects) {
                httpClient
            } else {
                httpClient.newBuilder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .build()
            }
            val call = client.newCall(request)
            inFlightCalls.add(call)

            try {
                var response = call.execute()
                // Servizi come la mappatura di AnimeUnity rispondono 429 (con Retry-After) se si fanno più richieste insieme:
                // si riprova una o due volte dopo l'attesa indicata, come fa il resto del mondo, invece di arrendersi.
                var tries = 0
                while (response.code == 429 && method.uppercase() == "GET" && tries < 2) {
                    val wait = (response.header("Retry-After")?.trim()?.toLongOrNull() ?: 5L).coerceIn(1L, 10L)
                    response.close()
                    Thread.sleep(wait * 1000 + 500)
                    tries++
                    response = client.newCall(request).execute()
                }

                response.use { httpResponse ->
                    val bodyContentType = httpResponse.body?.contentType()
                    val contentEncoding = httpResponse.header("Content-Encoding")?.lowercase()?.trim()
                    val decodedRead = try {
                        val stream = httpResponse.body?.byteStream()
                        if (stream == null) {
                            BoundedReadResult(ByteArray(0), false)
                        } else {
                            val decodeStream: InputStream = when (contentEncoding) {
                                "gzip" -> GZIPInputStream(stream)
                                "deflate" -> InflaterInputStream(stream)
                                else -> stream
                            }
                            decodeStream.use {
                                readAtMostBytes(it, MAX_FETCH_RESPONSE_BYTES)
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to read/decode response body for $url: ${e.message}")
                        BoundedReadResult(ByteArray(0), false)
                    }

                    val charset = bodyContentType?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
                    val responseBody = decodeBodyToSafeString(decodedRead.bytes, charset)
                    val responseHeaders = httpResponse.headers.toPluginResponseHeaders()

                    val result = mapOf(
                        "ok" to httpResponse.isSuccessful,
                        "status" to httpResponse.code,
                        "statusText" to httpResponse.message,
                        "url" to httpResponse.request.url.toString(),
                        "body" to responseBody,
                        "bodyBase64" to base64Encode(decodedRead.bytes),
                        "headers" to responseHeaders,
                        "truncated" to decodedRead.truncated
                    )

                    Log.d(TAG, "Fetch result: ${httpResponse.code} ${httpResponse.message} url=$url bodyLen=${responseBody.length} bodyPreview=${responseBody.take(300)}")
                    gson.toJson(result)
                }
            } finally {
                inFlightCalls.remove(call)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Fetch error: ${e.message}")
            gson.toJson(mapOf(
                "ok" to false,
                "status" to 0,
                "statusText" to (e.message ?: "Fetch failed"),
                "url" to url,
                "body" to "",
                "bodyBase64" to "",
                "headers" to emptyMap<String, String>()
            ))
        }
    }

    private data class BoundedReadResult(
        val bytes: ByteArray,
        val truncated: Boolean
    )

    private fun decodeBodyToSafeString(bytes: ByteArray, charset: java.nio.charset.Charset): String {
        val decoded = try {
            String(bytes, charset)
        } catch (e: Exception) {
            String(bytes, Charsets.UTF_8)
        }
        return truncateString(decoded, MAX_FETCH_BODY_CHARS)
    }

    private fun readAtMostBytes(stream: InputStream, maxBytes: Int): BoundedReadResult {
        val out = ByteArrayOutputStream(minOf(maxBytes, 16 * 1024))
        val buffer = ByteArray(8 * 1024)
        var remaining = maxBytes
        var truncated = false

        while (remaining > 0) {
            val read = stream.read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            out.write(buffer, 0, read)
            remaining -= read
        }
        if (remaining == 0) {
            truncated = stream.read() != -1
        }
        return BoundedReadResult(out.toByteArray(), truncated)
    }

    fun parseUrl(urlString: String): String {
        return try {
            val url = URL(urlString)
            gson.toJson(mapOf(
                "protocol" to "${url.protocol}:",
                "host" to if (url.port > 0) "${url.host}:${url.port}" else url.host,
                "hostname" to url.host,
                "port" to if (url.port > 0) url.port.toString() else "",
                "pathname" to (url.path ?: "/"),
                "search" to if (url.query != null) "?${url.query}" else "",
                "hash" to if (url.ref != null) "#${url.ref}" else ""
            ))
        } catch (e: Exception) {
            gson.toJson(mapOf(
                "protocol" to "",
                "host" to "",
                "hostname" to "",
                "port" to "",
                "pathname" to "/",
                "search" to "",
                "hash" to ""
            ))
        }
    }
}

private fun normalizeBase64(input: String): String {
    var s = input.trim().replace("\n", "").replace("\r", "").replace(" ", "")
    s = s.replace('-', '+').replace('_', '/')
    val mod = s.length % 4
    if (mod != 0) {
        s += "=".repeat(4 - mod)
    }
    return s
}

internal fun base64Decode(input: String): ByteArray {
    return Base64.getDecoder().decode(normalizeBase64(input))
}

internal fun base64Encode(bytes: ByteArray): String {
    return Base64.getEncoder().encodeToString(bytes)
}
