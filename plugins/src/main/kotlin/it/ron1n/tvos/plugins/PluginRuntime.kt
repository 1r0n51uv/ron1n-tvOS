package it.ron1n.tvos.plugins

import android.util.Log
import com.dokar.quickjs.binding.define
import com.dokar.quickjs.binding.function
import com.dokar.quickjs.quickJs
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.coroutineContext
import okhttp3.Call
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.select.Elements
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.text.Charsets

private const val TAG = "PluginRuntime"
private const val PLUGIN_TIMEOUT_MS = 60_000L
/**
 * Esegue i plugin JS compatibili Nuvio su QuickJS (ADR 0017). Portato da ron1n-tv
 * (`core/plugin/PluginRuntime.kt`): stessi `fetch`, `cheerio` (Jsoup), `crypto-js` e `URL` per i
 * plugin. [tmdbApiKey] e [appVersion] sostituiscono BuildConfig; nessuna dipendenza da Hilt.
 */
class PluginRuntime(private val tmdbApiKey: String = "", private val appVersion: String = "dev") {

    private val gson: Gson = GsonBuilder().create()
    private val js = PluginJs(appVersion)
    private val results = PluginResults(gson)
    private val net = PluginFetch(appVersion, gson)

    // Pre-compiled regex for :contains() selector conversion
    private val containsRegex = Regex(""":contains\(["']([^"']+)["']\)""")

    @Volatile
    private var cachedCryptoJsSource: String? = null

    @Volatile
    private var compiledCryptoJsBytecode: ByteArray? = null

    @Volatile
    private var compiledPolyfillBytecode: ByteArray? = null

    @Volatile
    private var compiledCallBytecode: ByteArray? = null

    private fun getCompiledCryptoJsBytecode(qjs: com.dokar.quickjs.QuickJs): ByteArray? {
        compiledCryptoJsBytecode?.let { return it }
        synchronized(this) {
            compiledCryptoJsBytecode?.let { return it }
            val source = loadCryptoJsSourceOrNull() ?: return null
            try {
                val bytecode = qjs.compile(source, "crypto-js.js", false)
                compiledCryptoJsBytecode = bytecode
                return bytecode
            } catch (e: Exception) {
                Log.e(TAG, "Failed to compile crypto-js to bytecode: ${e.message}", e)
                return null
            }
        }
    }

    private fun getCompiledPolyfillBytecode(qjs: com.dokar.quickjs.QuickJs): ByteArray {
        compiledPolyfillBytecode?.let { return it }
        synchronized(this) {
            compiledPolyfillBytecode?.let { return it }
            try {
                val bytecode = qjs.compile(js.getStaticPolyfillCode(), "polyfill.js", false)
                compiledPolyfillBytecode = bytecode
                return bytecode
            } catch (e: Exception) {
                Log.e(TAG, "Failed to compile polyfill to bytecode: ${e.message}", e)
                throw e
            }
        }
    }

    private fun getCompiledCallBytecode(qjs: com.dokar.quickjs.QuickJs): ByteArray {
        compiledCallBytecode?.let { return it }
        synchronized(this) {
            compiledCallBytecode?.let { return it }
            try {
                val bytecode = qjs.compile(js.getStaticCallCode(), "call.js", false)
                compiledCallBytecode = bytecode
                return bytecode
            } catch (e: Exception) {
                Log.e(TAG, "Failed to compile call code to bytecode: ${e.message}", e)
                throw e
            }
        }
    }

    private fun loadCryptoJsSourceOrNull(): String? {
        cachedCryptoJsSource?.let { return it }
        val cl = this::class.java.classLoader ?: return null

        // WebJars layout: META-INF/resources/webjars/crypto-js/<version>/...
        val candidatePaths = listOf(
            "META-INF/resources/webjars/crypto-js/4.2.0/crypto-js.min.js",
            "META-INF/resources/webjars/crypto-js/4.2.0/crypto-js.js",
            "META-INF/resources/webjars/crypto-js/4.2.0/crypto-js/crypto-js.min.js",
            "META-INF/resources/webjars/crypto-js/4.2.0/crypto-js/crypto-js.js",
        )

        for (path in candidatePaths) {
            try {
                cl.getResourceAsStream(path)?.use { input ->
                    val text = input.readBytes().toString(Charsets.UTF_8)
                    cachedCryptoJsSource = text
                    return text
                }
            } catch (_: Exception) {
                // Try next candidate
            }
        }
        return null
    }

    private fun bytesToHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(((b.toInt() shr 4) and 0xF).toString(16))
            sb.append((b.toInt() and 0xF).toString(16))
        }
        return sb.toString()
    }

    /**
     * Execute a plugin and return streams.
     *
     * Note: this function intentionally does **not** wrap with
     * `withContext(Dispatchers.IO)`. The caller (`PluginManager`) supplies a
     * dedicated low-priority dispatcher (`pluginDispatcher`) so plugin CPU
     * work can't preempt ExoPlayer / UI threads. Forcing `Dispatchers.IO`
     * here would undo that isolation.
     */
    suspend fun executePlugin(
        code: String,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
        scraperId: String,
        scraperSettings: Map<String, Any> = emptyMap()
    ): List<LocalScraperResult> = withTimeout(PLUGIN_TIMEOUT_MS) {
        executePluginInternal(code, tmdbId, mediaType, season, episode, scraperId, scraperSettings)
    }

    private suspend fun executePluginInternal(
        code: String,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
        scraperId: String,
        scraperSettings: Map<String, Any>
    ): List<LocalScraperResult> {
        val documentCache = ConcurrentHashMap<String, Document>()
        val loadedDocIds = java.util.Collections.synchronizedList(mutableListOf<String>())
        val elementCache = ConcurrentHashMap<String, Element>()
        val inFlightCalls = ConcurrentHashMap.newKeySet<Call>()

        val job = coroutineContext[kotlinx.coroutines.Job]
        val cancellationRegistration = job?.invokeOnCompletion { cause ->
            if (cause is kotlinx.coroutines.CancellationException) {
                Log.d(TAG, "Scraper $scraperId coroutine cancelled! Cancelling ${inFlightCalls.size} in-flight HTTP calls.")
                inFlightCalls.forEach { call -> call.cancel() }
            }
        }

        var resultJson = "[]"
        var qjsInstance: Any? = null

        // Inherit the caller's dispatcher (the low-priority
        // pluginDispatcher set up by PluginManager) instead of hard-coding
        // Dispatchers.IO, so QuickJS interpretation runs at MIN_PRIORITY too.
        // ContinuationInterceptor is the context key kotlinx-coroutines uses
        // to store the active CoroutineDispatcher.
        val parentDispatcher: CoroutineDispatcher =
            (coroutineContext[ContinuationInterceptor] as? CoroutineDispatcher) ?: Dispatchers.IO

        try {
            quickJs(parentDispatcher) {
                qjsInstance = this
                // Define console object - must return null to avoid quickjs conversion issues
                define("console") {
                        function("log") { args ->
                            Log.d("Plugin:$scraperId", args.joinToString(" ") { it?.toString() ?: "null" })
                            null
                        }
                        function("error") { args ->
                            Log.e("Plugin:$scraperId", args.joinToString(" ") { it?.toString() ?: "null" })
                            null
                        }
                        function("warn") { args ->
                            Log.w("Plugin:$scraperId", args.joinToString(" ") { it?.toString() ?: "null" })
                            null
                        }
                        function("info") { args ->
                            Log.i("Plugin:$scraperId", args.joinToString(" ") { it?.toString() ?: "null" })
                            null
                        }
                        function("debug") { args ->
                            Log.d("Plugin:$scraperId", args.joinToString(" ") { it?.toString() ?: "null" })
                            null
                        }
                    }

                    function("__native_fetch") { args ->
                        val url = args.getOrNull(0)?.toString() ?: ""
                        val method = args.getOrNull(1)?.toString() ?: "GET"
                        val headersJson = args.getOrNull(2)?.toString() ?: "{}"
                        val bodyKind = args.getOrNull(3)?.toString() ?: "none"
                        val body = args.getOrNull(4)?.toString() ?: ""
                        val followRedirects = args.getOrNull(5)?.toString()?.let {
                            !it.equals("false", ignoreCase = true)
                        } ?: true
                        try {
                            net.performNativeFetch(url, method, headersJson, bodyKind, body, followRedirects, inFlightCalls)
                        } catch (t: Throwable) {
                            Log.e(TAG, "Async fetch bridge error for $method $url: ${t.message}")
                            gson.toJson(
                                mapOf(
                                    "ok" to false,
                                    "status" to 0,
                                    "statusText" to (t.message ?: "Fetch failed"),
                                    "url" to url,
                                    "body" to "",
                                    "bodyBase64" to "",
                                    "headers" to emptyMap<String, String>()
                                )
                            )
                        }
                    }

                    // Define URL parser
                    function("__parse_url") { args ->
                        val urlString = args.getOrNull(0)?.toString() ?: ""
                        net.parseUrl(urlString)
                    }

                    // Define cheerio load function
                    function("__cheerio_load") { args ->
                        val html = args.getOrNull(0)?.toString() ?: ""
                        val docId = UUID.randomUUID().toString()
                        val doc = Jsoup.parse(html)
                        documentCache[docId] = doc
                        loadedDocIds.add(docId)
                        
                        // Limit size to 8 active documents to reduce memory footprint while safely supporting parallel scraper requests
                        if (loadedDocIds.size > 8) {
                            val evictedId = try { loadedDocIds.removeAt(0) } catch (_: Exception) { null }
                            if (evictedId != null) {
                                documentCache.remove(evictedId)
                                // Evict associated elements
                                elementCache.keys.filter { it.startsWith("$evictedId:") }.forEach { key ->
                                    elementCache.remove(key)
                                }
                            }
                        }
                        docId
                    }

                    // Define cheerio select function
                    function("__cheerio_select") { args ->
                        val docId = args.getOrNull(0)?.toString() ?: ""
                        var selector = args.getOrNull(1)?.toString() ?: ""
                        val doc = documentCache[docId] ?: return@function "[]"
                        try {
                            // Convert cheerio :contains("text") to jsoup :contains(text)
                            selector = selector.replace(containsRegex, ":contains($1)")
                            val elements = if (selector.isEmpty()) {
                                Elements()
                            } else {
                                doc.select(selector)
                            }
                            val ids = elements.mapIndexed { index, el ->
                                val elId = "$docId:$index:${el.hashCode()}"
                                elementCache[elId] = el
                                elId
                            }
                            // Use simple JSON array construction to avoid Gson issues
                            "[" + ids.joinToString(",") { "\"${it.replace("\"", "\\\"")}\"" } + "]"
                        } catch (e: Exception) {
                            "[]"
                        }
                    }

                // Define cheerio find function
                function("__cheerio_find") { args ->
                    val docId = args.getOrNull(0)?.toString() ?: ""
                    val elementId = args.getOrNull(1)?.toString() ?: ""
                    var selector = args.getOrNull(2)?.toString() ?: ""
                    val element = elementCache[elementId] ?: return@function "[]"
                    try {
                        // Convert cheerio :contains("text") to jsoup :contains(text)
                        selector = selector.replace(containsRegex, ":contains($1)")
                        val elements = element.select(selector)
                        val ids = elements.mapIndexed { index, el ->
                            val elId = "$docId:find:$index:${el.hashCode()}"
                            elementCache[elId] = el
                            elId
                        }
                        // Use simple JSON array construction to avoid Gson issues
                        "[" + ids.joinToString(",") { "\"${it.replace("\"", "\\\"")}\"" } + "]"
                    } catch (e: Exception) {
                        "[]"
                    }
                }

                // Define cheerio text function
                function("__cheerio_text") { args ->
                    val elementIds = args.getOrNull(1)?.toString() ?: ""
                    val ids = elementIds.split(",").filter { it.isNotEmpty() }
                    val texts = ids.mapNotNull { id ->
                        elementCache[id]?.text()
                    }
                    texts.joinToString(" ")
                }

                // Define cheerio html function
                function("__cheerio_html") { args ->
                    val docId = args.getOrNull(0)?.toString() ?: ""
                    val elementId = args.getOrNull(1)?.toString() ?: ""
                    if (elementId.isEmpty()) {
                        documentCache[docId]?.html() ?: ""
                    } else {
                        elementCache[elementId]?.html() ?: ""
                    }
                }

                // Define cheerio inner html function
                function("__cheerio_inner_html") { args ->
                    val elementId = args.getOrNull(1)?.toString() ?: ""
                    elementCache[elementId]?.html() ?: ""
                }

                // Define cheerio attr function
                function("__cheerio_attr") { args ->
                    val elementId = args.getOrNull(1)?.toString() ?: ""
                    val attrName = args.getOrNull(2)?.toString() ?: ""
                    val value = elementCache[elementId]?.attr(attrName)
                    if (value.isNullOrEmpty()) "__UNDEFINED__" else value
                }

                // Define cheerio next function
                function("__cheerio_next") { args ->
                    val docId = args.getOrNull(0)?.toString() ?: ""
                    val elementId = args.getOrNull(1)?.toString() ?: ""
                    val el = elementCache[elementId] ?: return@function "__NONE__"
                    val next = el.nextElementSibling() ?: return@function "__NONE__"
                    val nextId = "$docId:next:${next.hashCode()}"
                    elementCache[nextId] = next
                    nextId
                }

                // Define cheerio prev function
                function("__cheerio_prev") { args ->
                    val docId = args.getOrNull(0)?.toString() ?: ""
                    val elementId = args.getOrNull(1)?.toString() ?: ""
                    val el = elementCache[elementId] ?: return@function "__NONE__"
                    val prev = el.previousElementSibling() ?: return@function "__NONE__"
                    val prevId = "$docId:prev:${prev.hashCode()}"
                    elementCache[prevId] = prev
                    prevId
                }

                // Note: crypto-js is now loaded as a real library (WebJars) before plugin execution.

                // Function to capture results - must return null to avoid quickjs conversion issues
                function("__capture_result") { args ->
                    resultJson = args.getOrNull(0)?.toString() ?: "[]"
                    null
                }

                // Inject JavaScript polyfills
                val settingsJson = gson.toJson(scraperSettings)
                function("__get_scraper_id") { scraperId }
                function("__get_scraper_settings") { settingsJson }
                function("__get_tmdb_api_key") { tmdbApiKey }

                val polyfillBytecode = getCompiledPolyfillBytecode(this)
                evaluate<Any?>(polyfillBytecode)

                // Eagerly load crypto-js bytecode into this instance
                getCompiledCryptoJsBytecode(this)?.let { cryptoJsBytecode ->
                    evaluate<Any?>(cryptoJsBytecode)
                }

                // Execute plugin code with module wrapper - wrapped in IIFE to avoid
                // redeclaration conflicts with polyfill vars (e.g. cheerio, URL, fetch).
                val wrappedCode = """
                    var module = { exports: {} };
                    var exports = module.exports;
                    (function() {
                        $code
                    })();
                """.trimIndent()
                evaluate<Any?>(wrappedCode)

                // Call getStreams and capture result
                function("__get_call_args") {
                    gson.toJson(
                        mapOf(
                            "tmdbId" to tmdbId,
                            "mediaType" to mediaType,
                            "season" to season,
                            "episode" to episode
                        )
                    )
                }

                val callBytecode = getCompiledCallBytecode(this)
                evaluate<Any?>(callBytecode)
            }

            return results.parseJsonResults(resultJson)

        } catch (e: Exception) {
            Log.e(TAG, "Plugin execution failed: ${e.message}", e)
            throw e
        } finally {
            cancellationRegistration?.dispose()
            // Clean up caches
            documentCache.clear()
            elementCache.clear()
            // Cancel any network calls still in progress when plugin execution exits.
            inFlightCalls.forEach { call -> call.cancel() }
            inFlightCalls.clear()
            // qjsInstance is cleared automatically when block finishes
        }
    }

}
