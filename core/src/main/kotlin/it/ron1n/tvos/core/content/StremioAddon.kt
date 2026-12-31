package it.ron1n.tvos.core.content

import it.ron1n.tvos.core.torrent.TorrentMagnet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Un catalogo di un addon; [needsExtra] se serve un parametro (es. la ricerca): non può essere una riga.
 * [showInHome] falso solo se il manifest lo dice esplicitamente (`showInHome: false`), come in Nuvio.
 */
@Serializable
data class AddonCatalog(
    val type: String, val id: String, val name: String = "", val needsExtra: Boolean = false, val showInHome: Boolean = true,
    /** Parametri obbligatori con un valore scelto da noi, come fa Nuvio: la prima opzione (es. «New» di Cinemeta → `genre=2026`). */
    val defaultExtra: String = "",
)

/** Il `manifest.json` di un addon. [baseUrl] è l'indirizzo dell'addon senza `/manifest.json`. */
@Serializable
data class AddonManifest(
    val baseUrl: String,
    val id: String,
    val name: String,
    val version: String = "",
    val types: List<String> = emptyList(),
    val resources: List<String> = emptyList(),
    val catalogs: List<AddonCatalog> = emptyList(),
    /** Quando è stato scaricato e con quale versione della lettura ([SCHEMA]): i manifest vecchi si riscaricano. */
    val fetchedAt: Long = 0,
    val schema: Int = 0,
) {
    fun provides(resource: String) = resource in resources

    /** Da riscaricare: letto più di [maxAgeMs] fa o con una versione precedente della lettura. */
    fun stale(now: Long, maxAgeMs: Long) = schema < SCHEMA || now - fetchedAt > maxAgeMs

    companion object {
        /** Sale quando cambia il modo di leggere i manifest (es. parametri dei cataloghi): quelli salvati prima si riscaricano. */
        const val SCHEMA = 2
    }
}

/** Un elemento di catalogo di un addon (id di solito IMDb, es. `tt0068646`). */
@Serializable
data class AddonItem(
    val id: String, val type: MediaType, val name: String, val poster: String, val background: String, val year: String,
    /** Il numero TMDB, se l'addon lo dice: la scheda si apre senza cercare il titolo. */
    val tmdbId: Int = 0,
) {
    /** Le immagini di TMDB nelle misure dell'app: alcuni addon mandano gli sfondi in 4K. */
    fun toTitle() = Title(
        id = tmdbId, type = type, name = name, year = year, poster = MetadataClient.sized(poster, "w342"),
        backdrop = MetadataClient.sized(background, "w1280"), imdbId = id.takeUnless { it.startsWith("tmdb:") }.orEmpty(),
    )
}

/** Un sottotitolo di un addon: indirizzo e lingua (codice a 2 o 3 lettere). */
data class AddonSubtitle(val url: String, val lang: String)

/** Una fonte restituita da `/stream/`. Può essere un indirizzo diretto o un torrent (`infoHash`). */
data class AddonStream(
    val addon: String,
    val name: String,
    val title: String,
    val url: String = "",
    val infoHash: String = "",
    val fileIdx: Int? = null,
    /** Intestazioni http che la fonte vuole per essere letta (es. Referer); i plugin le usano spesso. */
    val headers: Map<String, String> = emptyMap(),
    /** Per i sottotitoli e il ritardo audio dei plugin (futuro); per ora solo l'indirizzo. */
    val subtitleUrls: List<String> = emptyList(),
    /** La lingua di ciascun sottotitolo di [subtitleUrls], nello stesso ordine (può essere vuota). */
    val subtitleLangs: List<String> = emptyList(),
    /** `behaviorHints.audioDelayMs`: ritardo dell'audio che la fonte chiede (come in Nuvio); 0 = nessuno. */
    val audioDelayMs: Int = 0,
    /** Per quale lingua vale il ritardo (`audioDelayLanguage`); vuoto = per tutte. */
    val audioDelayLanguage: String = "",
    /** Il peso del file in byte (`behaviorHints.videoSize`, o calcolato dal provider IPTV); 0 = non detto (lo si cerca nel testo). */
    val sizeBytes: Long = 0,
    /** Torrent: i tracker che la fonte indica (`sources`), oltre a quelli pubblici dell'app: senza, chi sta solo lì non si trova. */
    val trackers: List<String> = emptyList(),
    /** Torrent: il nome del file da guardare (`behaviorHints.filename`), se nel torrent ce n'è più d'uno. */
    val filename: String = "",
)

/**
 * Protocollo addon Stremio (ADR 0016): `manifest.json`, `catalog`, `meta`, `stream`.
 * Funziona con qualunque addon, senza l'app Stremio.
 */
class StremioAddonClient(private val http: OkHttpClient, private val json: Json) {

    suspend fun manifest(url: String): AddonManifest {
        val base = normalize(url)
        return parseManifest(get("$base/manifest.json"), base)
    }

    /** Gli elementi di un catalogo; [extra] si aggiunge ai parametri obbligatori scelti da noi (es. `skip=100`). */
    suspend fun catalog(addon: AddonManifest, type: String, id: String, extra: String = ""): List<AddonItem> {
        val def = addon.catalogs.firstOrNull { it.type == type && it.id == id }?.defaultExtra.orEmpty()
        val all = listOf(def, extra).filter { it.isNotEmpty() }.joinToString("&")
        return parseCatalog(get("${addon.baseUrl}/catalog/$type/$id${if (all.isEmpty()) "" else "/$all"}.json"))
    }

    /** Le fonti di un titolo; [videoId] è `tt123` per un film e `tt123:1:2` per un episodio. */
    suspend fun streams(addon: AddonManifest, type: MediaType, videoId: String): List<AddonStream> =
        parseStreams(get("${addon.baseUrl}/stream/${type.stremio}/$videoId.json"), addon.name)

    /** Sottotitoli di un titolo da un addon con la risorsa `subtitles` (es. OpenSubtitles v3). */
    suspend fun subtitles(addon: AddonManifest, type: MediaType, videoId: String): List<AddonSubtitle> =
        parseSubtitles(get("${addon.baseUrl}/subtitles/${type.stremio}/$videoId.json"))

    private suspend fun get(url: String): JsonObject = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).header("User-Agent", "ron1n-tvOS").build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("addon: HTTP ${r.code}")
            json.parseToJsonElement(r.body!!.string()).jsonObject
        }
    }

    private fun parseManifest(o: JsonObject, base: String) = Companion.parseManifest(o, base)
    private fun parseCatalog(o: JsonObject) = Companion.parseCatalog(o)
    private fun parseStreams(o: JsonObject, addon: String) = Companion.parseStreams(o, addon)

    companion object {
        /** Accetta `stremio://…`, `https://…/manifest.json` e l'indirizzo base. */
        fun normalize(url: String): String =
            url.trim().replaceFirst("stremio://", "https://").removeSuffix("/manifest.json").trimEnd('/')

        private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.contentOrNull.orEmpty()
        private fun JsonObject.arr(k: String): JsonArray = (this[k] as? JsonArray) ?: JsonArray(emptyList())
        private fun JsonArray?.orEmptyArr(): JsonArray = this ?: JsonArray(emptyList())

        /** `resources` può essere una lista di nomi o di oggetti `{name, types}`. */
        private fun resourceName(e: JsonElement) = if (e is JsonPrimitive) e.content else e.jsonObject.str("name")

        fun parseManifest(o: JsonObject, base: String): AddonManifest = AddonManifest(
            baseUrl = base,
            id = o.str("id").ifEmpty { throw IOException("manifest senza id") },
            name = o.str("name").ifEmpty { o.str("id") },
            version = o.str("version"),
            types = o.arr("types").map { it.jsonPrimitive.content },
            resources = o.arr("resources").map(::resourceName),
            catalogs = o.arr("catalogs").map { it.jsonObject }.map { cj ->
                // Parametri obbligatori: con opzioni (o un valore predefinito) si usa la prima, come Nuvio; senza (ricerca, id da passare)
                // il catalogo non può essere una riga.
                val extras = (cj["extra"] as? JsonArray).orEmptyArr().mapNotNull { it as? JsonObject }
                val requiredNames = (cj["extraRequired"] as? JsonArray).orEmptyArr().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
                val required = extras.filter { it.str("name") in requiredNames || (it["isRequired"] as? JsonPrimitive)?.contentOrNull == "true" }.map { it.str("name") to it } +
                    (requiredNames - extras.map { it.str("name") }.toSet()).map { it to JsonObject(emptyMap()) }
                val values = required.map { (n, e) -> n to (e.str("default").ifEmpty { (e["options"] as? JsonArray)?.firstOrNull()?.let { o -> (o as? JsonPrimitive)?.contentOrNull }.orEmpty() }) }
                val needs = values.any { (n, v) -> v.isEmpty() || n.equals("search", true) }
                val def = if (needs) "" else values.joinToString("&") { (n, v) -> n + "=" + java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20") }
                AddonCatalog(cj.str("type"), cj.str("id"), cj.str("name"), needs, (cj["showInHome"] as? JsonPrimitive)?.contentOrNull != "false", def)
            },
        )

        fun parseCatalog(o: JsonObject): List<AddonItem> = o.arr("metas").map { it.jsonObject }.mapNotNull {
            val type = MediaType.fromStremio(it.str("type")) ?: return@mapNotNull null
            val id = it.str("id").ifEmpty { return@mapNotNull null }
            AddonItem(id, type, it.str("name"), it.str("poster"), it.str("background"), it.str("releaseInfo").take(4), MetadataClient.tmdbId(it))
        }

        fun parseSubtitles(o: JsonObject): List<AddonSubtitle> = o.arr("subtitles").map { it.jsonObject }.mapNotNull {
            val url = it.str("url").ifEmpty { return@mapNotNull null }
            AddonSubtitle(url, it.str("lang").ifEmpty { "und" })
        }

        fun parseStreams(o: JsonObject, addon: String): List<AddonStream> = o.arr("streams").map { it.jsonObject }.mapNotNull {
            // Un magnet è un torrent, non un indirizzo da aprire.
            val magnet = TorrentMagnet.parse(it.str("url"))
            val url = if (magnet != null) "" else it.str("url")
            val hash = it.str("infoHash").ifEmpty { magnet?.infoHash.orEmpty() }
            if (url.isEmpty() && hash.isEmpty()) return@mapNotNull null
            AddonStream(
                addon = addon, name = it.str("name").ifEmpty { addon }, title = it.str("title").ifEmpty { it.str("description") },
                url = url, infoHash = hash, fileIdx = it["fileIdx"]?.jsonPrimitive?.contentOrNull?.toIntOrNull(),
                audioDelayMs = (it["behaviorHints"] as? JsonObject)?.get("audioDelayMs")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.toInt() ?: 0,
                audioDelayLanguage = (it["behaviorHints"] as? JsonObject)?.get("audioDelayLanguage")?.jsonPrimitive?.contentOrNull.orEmpty(),
                sizeBytes = (it["behaviorHints"] as? JsonObject)?.get("videoSize")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.toLong() ?: 0,
                trackers = magnet?.trackers.orEmpty() + (it["sources"] as? JsonArray).orEmpty().mapNotNull { s -> (s as? JsonPrimitive)?.contentOrNull?.takeIf { t -> t.startsWith("tracker:") }?.removePrefix("tracker:") },
                filename = (it["behaviorHints"] as? JsonObject)?.get("filename")?.let { f -> (f as? JsonPrimitive)?.contentOrNull }.orEmpty(),
            )
        }
    }
}
