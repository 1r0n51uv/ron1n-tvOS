package it.ron1n.tvos.clips

// Canali ufficiali e lettura del feed adattati da NuvioPlusIPTV (homelessbrian/NuvioPlusIPTV@2c61e92, GPL-3.0,
// app/src/main/java/com/nuvio/tv/livetv/sports/SportsHighlights.kt). La ricerca è di ron1n.

import android.util.Log
import androidx.media3.common.util.UnstableApi
import it.ron1n.tvos.trailer.InAppYouTubeExtractor
import it.ron1n.tvos.trailer.YoutubeChunkedDataSourceFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * I video da YouTube, senza account né chiave: gli ultimi dei canali ufficiali dal loro feed pubblico, la ricerca dalla stessa
 * richiesta che fa il sito. Gli indirizzi da riprodurre li estrae [InAppYouTubeExtractor], come per i trailer.
 */
@UnstableApi
class YouTubeClips(private val http: OkHttpClient, private val json: Json) : ClipSource {
    override val name = "YouTube"

    override suspend fun latest(code: String): List<Clip> = withContext(Dispatchers.IO) {
        val (id, channel) = channelOf(code) ?: return@withContext emptyList()
        val feed = runCatching { parseFeed(call(Request.Builder().url("https://www.youtube.com/feeds/videos.xml?channel_id=$id")), id, channel) }
            .onFailure { Log.w("ron1n", "W/Highlights: feed di $channel: ${it.message}") }.getOrDefault(emptyList())
        // Il feed a volte non risponde: gli stessi video si trovano cercando il canale.
        feed.ifEmpty { search("$channel highlights").filter { it.channelId == id } }
    }

    override suspend fun search(query: String): List<Clip> = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB"); put("clientVersion", WEB_VERSION)
                    put("hl", if (Locale.getDefault().language == "it") "it" else "en"); put("gl", Locale.getDefault().country.ifEmpty { "IT" })
                }
            }
            put("query", query)
            put("params", ONLY_VIDEOS)
        }.toString()
        parseSearch(json.parseToJsonElement(call(Request.Builder().url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
            .header("Origin", "https://www.youtube.com").post(body.toRequestBody("application/json".toMediaType())))), System.currentTimeMillis())
    }

    override suspend fun open(id: String): ClipStream? =
        InAppYouTubeExtractor.shared.extractPlaybackSource("https://www.youtube.com/watch?v=$id", maxVideoHeight = 1080)
            ?.let { ClipStream(it.videoUrl, it.audioUrl, YoutubeChunkedDataSourceFactory()) }

    private fun call(req: Request.Builder): String = http.newCall(req.header("User-Agent", USER_AGENT).build()).execute().use { r ->
        if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
        r.body!!.string()
    }

    companion object {
        private const val WEB_VERSION = "2.20251201.00.00"
        /** Il filtro «Video» della ricerca (niente canali, playlist e Shorts). */
        private const val ONLY_VIDEOS = "EgIQAQ=="
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"

        private val SERIE_A = "UCBJeMCIeLQos7wacox4hmLQ" to "Serie A"
        private val UEFA = "UCyGa1YEx9ST66rYrJTGIKOw" to "UEFA"
        private val CHANNELS = mapOf(
            "ita.1" to SERIE_A, "ita.coppa_italia" to SERIE_A,
            "uefa.champions" to UEFA, "uefa.europa" to UEFA, "uefa.europa.conf" to UEFA,
            "eng.1" to ("UCG5qGWdu8nIRZqJ_GgDwQ-w" to "Premier League"),
            "esp.1" to ("UCTv-XvfzLX3i4IGWAm4sbmA" to "LaLiga"),
            "ger.1" to ("UC6UL29enLNe4mqwTfAyeNuw" to "Bundesliga"),
        )
        private val OFFICIAL = CHANNELS.values.map { it.first }.toSet()

        fun channelOf(code: String): Pair<String, String>? = CHANNELS[code]

        private val ENTRY = Regex("<entry>([\\s\\S]*?)</entry>")
        private val SHORT = Regex("<link[^>]+href=\"https?://(?:www\\.|m\\.)?youtube\\.com/shorts/")
        private val THUMB = Regex("<media:thumbnail[^>]*url=\"([^\"]+)\"")

        /** I video del feed di un canale, senza gli Shorts. */
        fun parseFeed(xml: String, channelId: String, channel: String): List<Clip> = ENTRY.findAll(xml).mapNotNull { e ->
            val b = e.groupValues[1]
            fun tag(n: String) = Regex("<$n>([^<]*)</$n>").find(b)?.groupValues?.get(1)?.trim()
            val id = tag("yt:videoId") ?: return@mapNotNull null
            val title = unescape(tag("title") ?: return@mapNotNull null)
            if (SHORT.containsMatchIn(b) || title.contains("#shorts", true)) return@mapNotNull null
            val at = tag("published")?.let { runCatching { SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).parse(it)?.time }.getOrNull() } ?: 0L
            Clip(id, title, channel, channelId, THUMB.find(b)?.groupValues?.get(1) ?: thumb(id), at, official = true)
        }.toList()

        private fun thumb(id: String) = "https://i.ytimg.com/vi/$id/hqdefault.jpg"

        private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")

        /** I video di una risposta della ricerca, nell'ordine di YouTube; quelli senza durata (dirette in corso) si saltano. */
        fun parseSearch(root: JsonElement, now: Long): List<Clip> {
            val out = LinkedHashMap<String, Clip>()
            fun JsonObject.text(k: String): String = (this[k] as? JsonObject)?.let { o ->
                (o["simpleText"] as? JsonPrimitive)?.content ?: (o["runs"] as? JsonArray)?.joinToString("") { ((it as? JsonObject)?.get("text") as? JsonPrimitive)?.content.orEmpty() }
            }.orEmpty()
            fun walk(e: JsonElement) {
                when (e) {
                    is JsonArray -> e.forEach(::walk)
                    is JsonObject -> {
                        val v = e["videoRenderer"] as? JsonObject
                        if (v == null) { e.values.forEach(::walk); return }
                        val id = (v["videoId"] as? JsonPrimitive)?.content ?: return
                        val length = seconds(v.text("lengthText")) ?: return
                        val owner = ((v["ownerText"] as? JsonObject)?.get("runs") as? JsonArray)?.firstOrNull() as? JsonObject
                        val channelId = (((owner?.get("navigationEndpoint") as? JsonObject)?.get("browseEndpoint") as? JsonObject)?.get("browseId") as? JsonPrimitive)?.content.orEmpty()
                        val (at, slack) = age(v.text("publishedTimeText"))?.let { (n, unit) -> now - n * unit to unit } ?: (0L to 0L)
                        out.getOrPut(id) { Clip(id, v.text("title"), v.text("ownerText"), channelId, thumb(id), at, slack, length, channelId in OFFICIAL) }
                    }
                    else -> Unit
                }
            }
            walk(root)
            return out.values.toList()
        }

        /** «10:32» o «1:02:03» in secondi. */
        fun seconds(s: String): Int? = s.trim().split(':').map { it.toIntOrNull() ?: return null }.takeIf { it.size in 2..3 }?.fold(0) { a, n -> a * 60 + n }

        private const val HOUR = 3_600_000L
        private val AGE = Regex("(\\d+)\\s+([a-z]+)")
        private val UNITS = listOf(listOf("sec") to 1_000L, listOf("min") to 60_000L, listOf("hour", "or") to HOUR, listOf("day", "giorn") to 24 * HOUR,
            listOf("week", "settiman") to 7 * 24 * HOUR, listOf("month", "mes") to 31 * 24 * HOUR, listOf("year", "ann") to 366 * 24 * HOUR)

        /** «3 giorni fa», «Streamed 2 weeks ago»: quanti e la durata dell'unità (la data vera sta entro un'unità). */
        fun age(s: String): Pair<Long, Long>? = AGE.find(s.lowercase())?.let { m ->
            val unit = UNITS.firstOrNull { (names, _) -> names.any { m.groupValues[2].startsWith(it) } }?.second ?: return null
            m.groupValues[1].toLong() to unit
        }
    }
}
