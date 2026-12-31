package it.ron1n.tvos.iptv

import it.ron1n.tvos.core.content.AddonStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.text.Normalizer
import java.util.Base64

/**
 * Account Xtream (ADR 0023): canali live, guida breve e VOD. Il VOD ha decine di migliaia di voci:
 * non si tiene in memoria, ma in un piccolo indice su disco (una riga per titolo) che si scorre
 * quando si cerca un titolo TMDB.
 */
class XtreamClient(private val http: OkHttpClient, private val json: Json, private val dir: File) {

    private fun api(a: XtreamAccount, action: String = "", extra: String = "") =
        "${a.base}/player_api.php?username=${enc(a.user)}&password=${enc(a.password)}" + (if (action.isEmpty()) "" else "&action=$action") + extra

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).header("User-Agent", "ron1n-tvOS").build()).execute().use { r ->
            // Mai l'indirizzo con le credenziali nei messaggi.
            if (!r.isSuccessful) throw IOException("Xtream: HTTP ${r.code}")
            r.body!!.string()
        }
    }

    /** Controlla le credenziali: `auth = 1` e abbonamento attivo. */
    suspend fun login(a: XtreamAccount): Boolean {
        val info = (json.parseToJsonElement(get(api(a))) as? JsonObject)?.get("user_info") as? JsonObject ?: return false
        return info["auth"]?.jsonPrimitive?.contentOrNull == "1" && info["status"]?.jsonPrimitive?.contentOrNull.equals("Active", ignoreCase = true)
    }

    /** Quanti flussi insieme permette l'abbonamento (`max_connections`); 0 se il provider non lo dice. */
    suspend fun maxConnections(a: XtreamAccount): Int =
        ((json.parseToJsonElement(get(api(a))) as? JsonObject)?.get("user_info") as? JsonObject)?.str("max_connections")?.toIntOrNull() ?: 0

    suspend fun categories(a: XtreamAccount): Map<String, String> =
        (json.parseToJsonElement(get(api(a, "get_live_categories"))) as? JsonArray).orEmpty().map { it.jsonObject }
            .associate { it.str("category_id") to it.str("category_name") }

    suspend fun channels(a: XtreamAccount): List<IptvChannel> {
        val cats = runCatching { categories(a) }.getOrDefault(emptyMap())
        return parseChannels(json.parseToJsonElement(get(api(a, "get_live_streams"))), a, cats)
    }

    /** L'indirizzo della guida XMLTV del provider. */
    fun xmltvUrl(a: XtreamAccount) = "${a.base}/xmltv.php?username=${enc(a.user)}&password=${enc(a.password)}"

    /** Programma in onda e il successivo (`get_short_epg`). */
    suspend fun shortEpg(a: XtreamAccount, streamId: String, limit: Int = 3): List<EpgEntry> =
        parseEpg(json.parseToJsonElement(get(api(a, "get_short_epg", "&stream_id=$streamId&limit=$limit"))))

    // ------------------------------------------------------------------ VOD

    /**
     * Fonti VOD per un titolo TMDB: prima per id TMDB (se il provider lo dà), poi per titolo e anno.
     * Per le serie [season] ed [episode] scelgono l'episodio.
     */
    suspend fun vodStreams(a: XtreamAccount, tmdbId: Int, title: String, year: String, series: Boolean, season: Int?, episode: Int?, absolute: Int? = null): List<AddonStream> {
        val index = ensureIndex(a, series)
        // Un file con decine di migliaia di righe: mai sul thread dell'interfaccia.
        val ids = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { scanIndex(index, tmdbId, title, year) }
        return ids.take(3).flatMap { (id, ext, name) ->
            if (!series) {
                val info = runCatching { (json.parseToJsonElement(get(api(a, "get_vod_info", "&vod_id=$id"))) as? JsonObject)?.get("info") as? JsonObject }.getOrNull()
                listOf(AddonStream("On Demand", "On Demand", describe(name, ext, info), url = "${a.base}/movie/${a.user}/${a.password}/$id.$ext", sizeBytes = sizeOf(info)))
            }
            else episodeStreams(a, id, season, episode, absolute)
        }
    }

    private suspend fun episodeStreams(a: XtreamAccount, seriesId: String, season: Int?, episode: Int?, absolute: Int? = null): List<AddonStream> {
        val info = json.parseToJsonElement(get(api(a, "get_series_info", "&series_id=$seriesId"))) as? JsonObject ?: return emptyList()
        val eps = (info["episodes"] as? JsonObject).orEmpty()
        var list = (eps[season.toString()] as? JsonArray).orEmpty().map { it.jsonObject }.filter { it.str("episode_num") == episode.toString() }
        // I provider numerano spesso le serie lunghe (One Piece) in modo diverso da TMDB: si ripiega sul numero assoluto dell'episodio.
        if (list.isEmpty() && absolute != null) {
            val flat = eps.entries.sortedBy { it.key.toIntOrNull() ?: 0 }.flatMap { (_, v) -> (v as? JsonArray).orEmpty().map { it.jsonObject }.sortedBy { e -> e.str("episode_num").toIntOrNull() ?: 0 } }
            list = flat.filter { it.str("episode_num") == absolute.toString() }.ifEmpty { listOfNotNull(flat.getOrNull(absolute - 1)) }
        }
        return list.map {
            val ext = it.str("container_extension").ifEmpty { "mkv" }
            AddonStream("On Demand", "On Demand", describe(it.str("title"), ext, it["info"] as? JsonObject), url = "${a.base}/series/${a.user}/${a.password}/${it.str("id")}.$ext", sizeBytes = sizeOf(it["info"] as? JsonObject))
        }
    }

    /**
     * Le righe di dettaglio come Nuvio, con tutto quello che il provider dice: nome; risoluzione, codec, 10 bit, HDR, fps e contenitore;
     * audio (codec, canali, lingua); bitrate e durata.
     */
    private fun describe(name: String, ext: String, info: JsonObject?): String {
        val video = info?.get("video") as? JsonObject
        val audio = info?.get("audio") as? JsonObject
        val w = video?.str("width").orEmpty(); val h = video?.str("height").orEmpty()
        val fromName = Regex("(2160p|4k|1080p|720p|480p)", RegexOption.IGNORE_CASE).find(name)?.value?.let { if (it.equals("4k", true) || it == "2160p") "4K" else it.lowercase() }.orEmpty()
        val res = when { h.toIntOrNull() ?: 0 >= 2000 || (w.toIntOrNull() ?: 0) >= 3000 -> "4K"; (h.toIntOrNull() ?: 0) >= 1000 -> "1080p"; (h.toIntOrNull() ?: 0) >= 700 -> "720p"; else -> fromName }
        val size = if (w.isNotEmpty() && h.isNotEmpty()) "${w}×$h" else ""
        val bits = video?.str("pix_fmt").orEmpty().let { if ("10" in it) "10 bit" else "" }.ifEmpty { if (video?.str("profile").orEmpty().contains("10")) "10 bit" else "" }
        val hdr = when (video?.str("color_transfer").orEmpty()) { "smpte2084" -> "HDR10"; "arib-std-b67" -> "HLG"; else -> "" }
        val fps = video?.str("r_frame_rate").orEmpty().let { r -> val p = r.split('/'); val f = if (p.size == 2) (p[0].toDoubleOrNull() ?: 0.0) / (p[1].toDoubleOrNull() ?: 1.0) else r.toDoubleOrNull() ?: 0.0; if (f > 1) "${"%.0f".format(f)} fps" else "" }
        val line2 = listOf(listOf(res, size).filter { it.isNotEmpty() }.joinToString(" "), video?.str("codec_name")?.uppercase().orEmpty(), bits, hdr, fps, ext.uppercase()).filter { it.isNotEmpty() }.joinToString(" · ")
        val ch = audio?.str("channels")?.toIntOrNull()
        val layout = audio?.str("channel_layout").orEmpty().substringBefore('(').ifEmpty { ch?.let { if (it > 2) "${it}ch" else if (it == 2) "stereo" else "mono" }.orEmpty() }
        val lang = (audio?.get("tags") as? JsonObject)?.str("language").orEmpty().uppercase()
        val line3 = listOf(audio?.str("codec_name")?.uppercase().orEmpty(), layout, lang).filter { it.isNotEmpty() }.joinToString(" · ")
        val kbps = info?.str("bitrate")?.toLongOrNull() ?: 0
        val line4 = listOf(if (kbps > 0) "%.1f Mbps".format(kbps / 1000.0) else "", info?.str("duration").orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ")
        return listOf(name, line2, line3, line4).filter { it.isNotEmpty() }.joinToString("\n")
    }

    /** Il peso stimato dal bitrate (kbps) e dalla durata in secondi che il provider dà; 0 se mancano. */
    private fun sizeOf(info: JsonObject?): Long {
        val kbps = info?.str("bitrate")?.toLongOrNull() ?: return 0
        val secs = info.str("duration_secs").toLongOrNull() ?: return 0
        return kbps * 1000 / 8 * secs
    }

    private fun indexFile(series: Boolean) = File(dir, if (series) "xtream-serie.tsv" else "xtream-film.tsv")

    /** Scarica in anticipo gli elenchi On Demand (film e serie, copia di 24 ore): con un provider lento la prima ricerca non aspetta minuti. */
    suspend fun warmIndex(a: XtreamAccount) { ensureIndex(a, false); ensureIndex(a, true) }

    /** Un solo scaricamento per elenco: la preparazione in sottofondo e una ricerca non scrivono insieme lo stesso file. */
    private val indexLock = kotlinx.coroutines.sync.Mutex()

    /** Scarica l'elenco VOD (o serie) e lo riduce a una riga per titolo; si rifà dopo un giorno. */
    private suspend fun ensureIndex(a: XtreamAccount, series: Boolean): File = withContext(Dispatchers.IO) { indexLock.withLock { ensureIndexLocked(a, series) } }

    private fun ensureIndexLocked(a: XtreamAccount, series: Boolean): File {
        val f = indexFile(series)
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < 24 * 3_600_000L) return f
        dir.mkdirs()
        val action = if (series) "get_series" else "get_vod_streams"
        val tmp = File(f.path + ".tmp")
        http.newCall(Request.Builder().url(api(a, action)).header("User-Agent", "ron1n-tvOS").build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Xtream: HTTP ${r.code}")
            // Lettura a flusso: l'elenco può pesare decine di MB e non va mai tutto in memoria.
            android.util.JsonReader(r.body!!.charStream().buffered()).use { reader ->
                tmp.bufferedWriter().use { w ->
                    reader.beginArray()
                    while (reader.hasNext()) {
                        val m = readObject(reader)
                        val id = if (series) m["series_id"] else m["stream_id"]
                        if (id != null) w.write(listOf(m["tmdb"].orEmpty(), norm(m["name"].orEmpty()), year(m["name"].orEmpty(), m["year"].orEmpty(), m["releaseDate"].orEmpty()), id, m["container_extension"].orEmpty().ifEmpty { "mkv" }, m["name"].orEmpty()).joinToString("\t") + "\n")
                    }
                    reader.endArray()
                }
            }
        }
        tmp.renameTo(f)
        return f
    }

    private fun readObject(r: android.util.JsonReader): Map<String, String> {
        val m = HashMap<String, String>()
        r.beginObject()
        while (r.hasNext()) {
            val k = r.nextName()
            if (k in KEEP && r.peek() != android.util.JsonToken.NULL && r.peek() != android.util.JsonToken.BEGIN_ARRAY && r.peek() != android.util.JsonToken.BEGIN_OBJECT) m[k] = r.nextString() else r.skipValue()
        }
        r.endObject()
        return m
    }

    companion object {
        private val KEEP = setOf("stream_id", "series_id", "name", "tmdb", "year", "releaseDate", "container_extension")
        private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.contentOrNull.orEmpty()
        private fun JsonArray?.orEmpty() = this ?: JsonArray(emptyList())
        private fun JsonObject?.orEmpty() = this ?: JsonObject(emptyMap())

        // Preparate una volta: [norm] passa su tutto l'elenco dei film del provider.
        private val ACCENTS = Regex("\\p{M}+")
        private val BRACKETS = Regex("""[\[(].*?[\])]""")
        private val YEAR = Regex("""\b(19|20)\d{2}\b""")
        private val NOT_WORD = Regex("[^a-z0-9]+")

        /** Titolo senza accenti, tag di qualità e anno tra parentesi, in minuscolo: serve a confrontare i nomi. */
        fun norm(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replace(ACCENTS, "")
            .lowercase().replace(BRACKETS, " ").replace(YEAR, " ").replace(NOT_WORD, " ").trim()

        fun year(name: String, y: String, release: String): String =
            y.take(4).takeIf { it.length == 4 } ?: release.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) } ?: YEAR.find(name)?.value.orEmpty()

        /**
         * Le righe dell'indice che corrispondono: per id TMDB, altrimenti per titolo e (se c'è) anno. I nomi si confrontano anche senza
         * spazi («WALL·E», «Wall-E» e «WallE» sono lo stesso film); una riga con un id TMDB diverso vale solo se anche l'anno coincide
         * (i provider sbagliano spesso l'id), e solo se non c'è niente di meglio.
         */
        fun scanIndex(file: File, tmdbId: Int, title: String, year: String): List<Triple<String, String, String>> {
            val target = norm(title)
            val compact = target.replace(" ", "")
            val byId = mutableListOf<Triple<String, String, String>>()
            val byName = mutableListOf<Triple<String, String, String>>()
            val otherId = mutableListOf<Triple<String, String, String>>()
            if (compact.isEmpty()) return emptyList()
            fun sameName(n: String) = n == target || n.replace(" ", "") == compact
            file.forEachLine { line ->
                val p = line.split('\t')
                if (p.size < 6) return@forEachLine
                if (tmdbId > 0 && p[0] == tmdbId.toString()) byId += Triple(p[3], p[4], p[5])
                else if (sameName(p[1])) {
                    val noId = p[0].isEmpty() || p[0] == tmdbId.toString()
                    if (noId && (year.isEmpty() || p[2].isEmpty() || p[2] == year)) byName += Triple(p[3], p[4], p[5])
                    else if (!noId && year.isNotEmpty() && p[2] == year && otherId.size < 3) otherId += Triple(p[3], p[4], p[5])
                }
            }
            // Ultimo ripiego: il nome del provider comincia col titolo (es. «One Piece (Sub ITA)»).
            if (byId.isEmpty() && byName.isEmpty() && otherId.isEmpty() && compact.length >= 4) file.forEachLine { line ->
                val p = line.split('\t')
                if (p.size >= 6 && (p[1].startsWith(target) || p[1].replace(" ", "").startsWith(compact)) && (p[0].isEmpty() || p[0] == tmdbId.toString()) && byName.size < 3) byName += Triple(p[3], p[4], p[5])
            }
            return byId.ifEmpty { byName }.ifEmpty { otherId }
        }

        fun parseChannels(e: JsonElement, a: XtreamAccount, cats: Map<String, String>): List<IptvChannel> =
            (e as? JsonArray).orEmpty().map { it.jsonObject }.mapNotNull {
                val id = it.str("stream_id").ifEmpty { return@mapNotNull null }
                IptvChannel(
                    id = id, name = it.str("name"), group = cats[it.str("category_id")].orEmpty(), logo = it.str("stream_icon"),
                    // epgId = il canale della guida XMLTV (epg_channel_id); se manca resta l'id del flusso.
                    url = "${a.base}/live/${a.user}/${a.password}/$id.m3u8", epgId = it.str("epg_channel_id").ifEmpty { id },
                )
            }

        /** `get_short_epg`: titoli in base64, orari come epoca in secondi (`start_timestamp`, `stop_timestamp`). */
        fun parseEpg(e: JsonElement): List<EpgEntry> =
            ((e as? JsonObject)?.get("epg_listings") as? JsonArray).orEmpty().map { it.jsonObject }.mapNotNull {
                val s = it.str("start_timestamp").toLongOrNull() ?: return@mapNotNull null
                val t = it.str("stop_timestamp").toLongOrNull() ?: return@mapNotNull null
                val title = runCatching { String(Base64.getDecoder().decode(it.str("title")), Charsets.UTF_8) }.getOrDefault(it.str("title"))
                val desc = runCatching { String(Base64.getDecoder().decode(it.str("description")), Charsets.UTF_8) }.getOrDefault("")
                EpgEntry(title, s * 1000, t * 1000, desc = desc.trim())
            }
    }
}
