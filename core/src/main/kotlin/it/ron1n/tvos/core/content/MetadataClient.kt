package it.ron1n.tvos.core.content

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Tutto quello che l'app mostra di film e serie (ADR 0050): prima l'addon ron1n Metadata, l'unico fornitore quando c'è, poi
 * [tmdb] se l'addon non è installato, non risponde o non conosce il titolo.
 *
 * [base] è l'indirizzo dell'addon, `null` se non è installato o è spento. [onImdbRating] riceve il voto IMDb che sta nelle schede.
 */
class MetadataClient(
    http: OkHttpClient,
    private val json: Json,
    private val tmdb: TmdbClient,
    private val base: () -> String?,
    private val onImdbRating: (String, String) -> Unit = { _, _ -> },
    private val log: (String) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    // Con l'addon irraggiungibile si passa presto a TMDB: la scheda non deve restare vuota.
    private val http = http.newBuilder().callTimeout(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS).build()

    @Volatile private var pausedUntil = 0L

    val enabled: Boolean get() = tmdb.enabled || base() != null

    /** ron1n Metadata è installato e acceso: righe, caroselli e salvaschermo vengono solo da lì. */
    val hasAddon: Boolean get() = base() != null

    /** Prepara la connessione a TMDB, solo se è lui la fonte. */
    suspend fun warmUp() { if (tmdb.enabled && !hasAddon) tmdb.warmUp() }

    /** I titoli in tendenza di ron1n Metadata, o i popolari se quella riga non c'è; `null` se l'addon non li dà. */
    suspend fun trending(type: MediaType): List<Title>? = row(type, "tendenza") ?: row(type, "popolari")

    /** Una riga di ron1n Metadata, con trama, voto e sfondo già pronti; `null` se l'addon non la dà. */
    suspend fun row(type: MediaType, id: String): List<Title>? = fromAddon("riga $id") { titles("/catalog/${type.stremio}/$id.json", type) }

    /** Le tendenze di TMDB: solo senza ron1n Metadata, o finché non ha mai risposto. */
    suspend fun tmdbTrending(type: MediaType): List<Title> = tmdb.trending(type)

    suspend fun search(query: String, type: MediaType): List<Title> =
        from("ricerca", { titles("/catalog/${type.stremio}/cerca/search=${encode(query)}.json", type, emptyOk = true) }) { tmdb.search(query, type) }

    /** Abbina un id IMDb al titolo, col suo numero TMDB. */
    suspend fun findByImdb(imdbId: String, type: MediaType): Title? =
        from(imdbId, { title(meta(type, imdbId, "titolo"), type) }) { tmdb.findByImdb(imdbId, type) }

    suspend fun detail(type: MediaType, id: Int): TitleDetail =
        from("scheda $id", { detail(meta(type, "tmdb:$id", "scheda"), type)?.also { if (it.imdbRating.isNotEmpty()) onImdbRating(it.imdbId, it.imdbRating) } }) { tmdb.detail(type, id) }

    suspend fun episodes(tvId: Int, season: Int): List<Episode> =
        from("episodi $tvId S$season", { parseEpisodes(meta(MediaType.SERIES, "tmdb:$tvId", "stagione-$season")).ifEmpty { null } }) { tmdb.episodes(tvId, season) }

    suspend fun airing(tvId: Int): Airing =
        from("uscite $tvId", { parseAiring(meta(MediaType.SERIES, "tmdb:$tvId", "scheda")) }) { tmdb.airing(tvId) }

    suspend fun movieReleaseDate(id: Int): String =
        from("data $id", { meta(MediaType.MOVIE, "tmdb:$id", "scheda").date("released") }) { tmdb.movieReleaseDate(id) }

    suspend fun upcomingMovies(): List<Pair<Title, String>> =
        from("film in uscita", {
            metas("/catalog/movie/uscite.json").mapNotNull { o -> title(o, MediaType.MOVIE)?.let { it to o.date("released") } }.filter { it.second.isNotEmpty() }.ifEmpty { null }
        }) { tmdb.upcomingMovies() }

    /** Prova l'addon; se non ha la risposta ([addon] dà `null`) o fallisce, [fallback]. */
    private suspend fun <T> from(what: String, addon: suspend () -> T?, fallback: suspend () -> T): T = fromAddon(what, addon) ?: fallback()

    /** La risposta dell'addon, o `null` se non c'è, non la sa o non risponde. */
    private suspend fun <T> fromAddon(what: String, addon: suspend () -> T?): T? {
        if (base() != null && now() >= pausedUntil) {
            try {
                return addon()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Un 404 è una risposta: il titolo non c'è, ma l'addon funziona. Altrimenti per un po' si va diretti a TMDB.
                if ((e as? AddonHttpException)?.code != 404) pausedUntil = now() + PAUSE_MS
                log("$what: ${e.message}, uso la riserva")
            }
        }
        return null
    }

    private class AddonHttpException(val code: Int) : IOException("addon HTTP $code")

    private suspend fun get(path: String): JsonObject = withContext(Dispatchers.IO) {
        // Mai l'indirizzo nei messaggi: contiene il segreto dell'addon.
        val url = (base() ?: throw IOException("addon non installato")) + path
        http.newCall(Request.Builder().url(url).header("User-Agent", "ron1n-tvOS").build()).execute().use { r ->
            if (!r.isSuccessful) throw AddonHttpException(r.code)
            json.parseToJsonElement(r.body!!.string()).jsonObject
        }
    }

    private suspend fun meta(type: MediaType, id: String, only: String): JsonObject = get("/meta/${type.stremio}/$id/solo=$only.json").obj("meta")
    private suspend fun metas(path: String): List<JsonObject> = get(path).objs("metas")

    private suspend fun titles(path: String, type: MediaType, emptyOk: Boolean = false): List<Title>? =
        metas(path).mapNotNull { title(it, type) }.filter { it.poster.isNotEmpty() }.takeIf { emptyOk || it.isNotEmpty() }

    companion object {
        const val ADDON_ID = "space.ron1n.metadata"
        /**
         * Gli addon che danno le righe di Home, Film e Serie: solo ron1n Metadata, che unisce già i cataloghi degli altri.
         * Tutti, se non c'è o se non ha righe (es. account Nuvio non ancora collegato alla sua paginetta).
         */
        fun rowAddons(installed: List<AddonManifest>): List<AddonManifest> =
            installed.filter { it.id == ADDON_ID && it.catalogs.any { c -> !c.needsExtra } }.take(1).ifEmpty { installed }

        const val CALL_TIMEOUT_MS = 6_000L
        const val PAUSE_MS = 60_000L

        private fun encode(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        private fun text(e: JsonElement?) = (e as? JsonPrimitive)?.contentOrNull.orEmpty()
        private fun JsonObject.str(k: String) = text(this[k])
        private fun JsonObject.int(k: String) = str(k).toDoubleOrNull()?.toInt() ?: 0
        private fun JsonObject.obj(k: String) = this[k] as? JsonObject ?: JsonObject(emptyMap())
        private fun JsonObject.objs(k: String) = (this[k] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        private fun JsonObject.texts(k: String) = (this[k] as? JsonArray)?.map(::text)?.filter { it.isNotEmpty() }.orEmpty()
        private fun JsonObject.date(k: String) = str(k).take(10)
        private fun JsonObject.minutes(k: String) = str(k).takeWhile { it.isDigit() }.toIntOrNull() ?: 0

        /** La stessa immagine di TMDB in un'altra misura; quelle di altri siti restano come sono. */
        fun sized(url: String, size: String): String {
            // Niente regex: si chiama per ogni locandina di ogni riga, e all'avvio della Home fermava la TV per secondi.
            if (!url.startsWith(TMDB_IMAGES)) return url
            val slash = url.indexOf('/', TMDB_IMAGES.length)
            return if (slash <= TMDB_IMAGES.length) url else TMDB_IMAGES + size + url.substring(slash)
        }
        private const val TMDB_IMAGES = "https://image.tmdb.org/t/p/"

        /** Il numero TMDB: quello dichiarato, o dall'id `tmdb:123`. 0 se non c'è. */
        fun tmdbId(o: JsonObject): Int =
            o.obj("app_extras").int("tmdbId").takeIf { it > 0 } ?: tmdbId(o.str("id"))

        fun tmdbId(id: String): Int = if (id.startsWith("tmdb:")) id.substringAfterLast(':').toIntOrNull() ?: 0 else 0

        fun title(o: JsonObject, type: MediaType): Title? {
            val id = tmdbId(o).takeIf { it > 0 } ?: return null
            return Title(
                id = id, type = type, name = o.str("name").ifEmpty { return null }, year = o.str("releaseInfo").take(4), overview = o.str("description"),
                poster = sized(o.str("poster"), "w342"), backdrop = sized(o.str("background"), "w1280"),
                rating = o.obj("app_extras").obj("ratings").obj("tmdb").str("rating").toDoubleOrNull() ?: 0.0,
                imdbId = o.str("id").takeIf { it.startsWith("tt") }.orEmpty(),
            )
        }

        fun detail(o: JsonObject, type: MediaType): TitleDetail? {
            val title = title(o, type) ?: return null
            val x = o.obj("app_extras")
            return TitleDetail(
                title = title, imdbId = title.imdbId, tagline = o.str("tagline"), genres = o.texts("genres"), runtimeMin = o.minutes("runtime"),
                cast = x.objs("cast").take(12).map { CastMember(it.str("name"), it.str("character"), sized(it.str("photo"), "w185")) },
                seasons = x.objs("seasons").map { Season(it.int("number"), it.str("name"), it.int("episodes"), sized(it.str("poster"), "w342")) },
                logo = o.str("logo"), releaseDate = o.date("released"), countries = o.str("country").split(',').map { it.trim() }.filter { it.isNotEmpty() },
                directors = o.texts("director").take(2), certification = o.str("ageRating"), trailer = o.objs("trailers").firstOrNull()?.str("source").orEmpty(),
                status = if (type == MediaType.SERIES) o.str("status") else "",
                similar = x.objs("similar").mapNotNull { title(it, type) }.filter { it.poster.isNotEmpty() },
                imdbRating = o.str("imdbRating"),
            )
        }

        fun parseEpisodes(o: JsonObject): List<Episode> = o.objs("videos").map {
            Episode(
                it.int("season"), it.int("episode"), it.str("title"), it.str("overview"), sized(it.str("thumbnail"), "w300"), it.minutes("runtime"),
                rating = it.str("rating").toDoubleOrNull() ?: 0.0, airDate = it.date("released"), stillLarge = sized(it.str("thumbnail"), "w1280"),
            )
        }

        fun parseAiring(o: JsonObject): Airing {
            fun ep(k: String) = o.obj("app_extras").obj(k).let { e ->
                e.str("date").takeIf { it.isNotEmpty() }?.let { AiringEpisode(e.int("season"), e.int("episode"), e.str("name"), it) }
            }
            return Airing(ep("lastEpisode"), ep("nextEpisode"), o.str("id").takeIf { it.startsWith("tt") }.orEmpty())
        }
    }
}
