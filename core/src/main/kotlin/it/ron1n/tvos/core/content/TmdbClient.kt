package it.ron1n.tvos.core.content

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Metadati da TMDB in italiano (ADR 0016): titoli, trame, immagini, cast, stagioni ed episodi.
 * La chiave arriva da `local.properties` (mai in git); senza chiave il client non fa richieste.
 */
class TmdbClient(
    private val http: OkHttpClient,
    private val json: Json,
    private val apiKey: String,
    private val baseUrl: String = "https://api.themoviedb.org/3",
    private val language: String = "it-IT",
) {
    val enabled: Boolean get() = apiKey.isNotBlank()

    /**
     * Tiene pronta la connessione (DNS, TLS) mentre la home è aperta: sulla Fire TV la prima richiesta
     * dopo una pausa può metterci diversi secondi, e senza questo si pagherebbe aprendo un titolo.
     */
    suspend fun warmUp() { getJson("/configuration") }

    suspend fun trending(type: MediaType): List<Title> =
        parseList(getJson("/trending/${type.tmdb}/week"), type)

    suspend fun popular(type: MediaType, page: Int = 1): List<Title> =
        parseList(getJson("/${type.tmdb}/popular", "page" to page.toString()), type)

    /**
     * Un elenco per le pagine Film e Serie: `trending`, `popular`, `top_rated`, `now_playing` / `upcoming`
     * (film), `on_the_air` (serie), oppure `discover` con un genere ([genre] = id TMDB).
     */
    suspend fun browse(type: MediaType, section: String, page: Int = 1, genre: Int = 0): List<Title> = when (section) {
        "trending" -> parseList(getJson("/trending/${type.tmdb}/week", "page" to page.toString()), type)
        "discover" -> parseList(getJson("/discover/${type.tmdb}", "with_genres" to genre.toString(), "sort_by" to "popularity.desc", "include_adult" to "false", "page" to page.toString()), type)
        else -> parseList(getJson("/${type.tmdb}/$section", "page" to page.toString()), type)
    }

    suspend fun search(query: String, type: MediaType): List<Title> =
        parseList(getJson("/search/${type.tmdb}", "query" to query, "include_adult" to "false"), type)

    /** Se TMDB non ha la trama in italiano, si prende quella in inglese: meglio di una pagina vuota. */
    /** Abbina un id IMDb (`tt123`) al titolo TMDB, per aprire il dettaglio di quello che dà un addon. */
    suspend fun findByImdb(imdbId: String, type: MediaType): Title? {
        val j = getJson("/find/$imdbId", "external_source" to "imdb_id")
        val key = if (type == MediaType.MOVIE) "movie_results" else "tv_results"
        return parseList(JsonObject(mapOf("results" to (j[key] ?: JsonArray(emptyList())))), type).firstOrNull()
            ?: (j[key] as? JsonArray)?.firstOrNull()?.jsonObject?.let { toTitle(it, type) }
    }

    suspend fun detail(type: MediaType, id: Int): TitleDetail {
        val d = parseDetail(getJson("/${type.tmdb}/$id", "append_to_response" to "credits,external_ids,images,videos,release_dates,content_ratings,recommendations,similar", "include_image_language" to "it,en,null", "include_video_language" to "it,en"), type)
        if (d.title.overview.isNotEmpty()) return d
        val en = runCatching { getJson("/${type.tmdb}/$id", "language" to "en-US")["overview"]?.jsonPrimitive?.contentOrNull.orEmpty() }.getOrDefault("")
        return d.copy(title = d.title.copy(overview = en))
    }

    /** Ultimo e prossimo episodio di una serie (`last_episode_to_air`, `next_episode_to_air`). */
    suspend fun airing(tvId: Int): Airing = parseAiring(getJson("/tv/$tvId", "append_to_response" to "external_ids"))

    /** La data di uscita di un film (`yyyy-MM-dd`), vuota se non c'è. */
    suspend fun movieReleaseDate(id: Int): String = getJson("/movie/$id")["release_date"]?.jsonPrimitive?.contentOrNull.orEmpty()

    /** I film in uscita nella [region] (come «Prossimamente» di TMDB), con la data; [pages] pagine da 20. */
    suspend fun upcomingMovies(region: String = "IT", pages: Int = 2): List<Pair<Title, String>> =
        (1..pages).flatMap { p ->
            runCatching { getJson("/movie/upcoming", "region" to region, "page" to p.toString()).arr("results").map { it.jsonObject } }.getOrDefault(emptyList())
        }.mapNotNull { o -> toTitle(o, MediaType.MOVIE)?.takeIf { it.poster.isNotEmpty() }?.let { it to o.str("release_date") } }.filter { it.second.isNotEmpty() }.distinctBy { it.first.id }

    suspend fun episodes(tvId: Int, season: Int): List<Episode> =
        parseEpisodes(getJson("/tv/$tvId/season/$season"))

    private suspend fun getJson(path: String, vararg params: Pair<String, String>): JsonObject = withContext(Dispatchers.IO) {
        if (!enabled) throw IOException("chiave TMDB mancante")
        val url = (baseUrl + path).toHttpUrl().newBuilder().addQueryParameter("api_key", apiKey)
            .setQueryParameter("language", language).apply { params.forEach { (k, v) -> setQueryParameter(k, v) } }.build()
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            // Mai la chiave nei messaggi d'errore.
            if (!r.isSuccessful) throw IOException("TMDB $path: HTTP ${r.code}")
            json.parseToJsonElement(r.body!!.string()).jsonObject
        }
    }

    companion object {
        private const val IMAGES = "https://image.tmdb.org/t/p"
        fun poster(path: String?) = if (path.isNullOrEmpty()) "" else "$IMAGES/w342$path"
        fun backdrop(path: String?) = if (path.isNullOrEmpty()) "" else "$IMAGES/w1280$path"
        fun still(path: String?) = if (path.isNullOrEmpty()) "" else "$IMAGES/w300$path"
        fun photo(path: String?) = if (path.isNullOrEmpty()) "" else "$IMAGES/w185$path"
        fun logo(path: String?) = if (path.isNullOrEmpty()) "" else "$IMAGES/w500$path"

        /** La classificazione per età: prima quella italiana, poi quella USA. */
        fun pickCertification(o: JsonObject, type: MediaType): String {
            val byCountry = if (type == MediaType.MOVIE) ((o["release_dates"] as? JsonObject)?.arr("results") ?: JsonArray(emptyList())).map { it.jsonObject }
                .associate { r -> r.str("iso_3166_1") to r.arr("release_dates").map { it.jsonObject.str("certification") }.firstOrNull { it.isNotEmpty() }.orEmpty() }
            else ((o["content_ratings"] as? JsonObject)?.arr("results") ?: JsonArray(emptyList())).map { it.jsonObject }
                .associate { it.str("iso_3166_1") to it.str("rating") }
            return byCountry["IT"].orEmpty().ifEmpty { byCountry["US"].orEmpty() }
        }

        /** Il trailer su YouTube: prima un «Trailer» ufficiale in italiano, poi in inglese, poi un teaser. */
        fun pickTrailer(o: JsonObject): String {
            val vids = ((o["videos"] as? JsonObject)?.arr("results") ?: JsonArray(emptyList())).map { it.jsonObject }.filter { it.str("site") == "YouTube" }
            val score = { v: JsonObject ->
                (if (v.str("type") == "Trailer") 0 else 10) + (if (v.str("iso_639_1") == "it") 0 else 2) + (if (v["official"]?.jsonPrimitive?.contentOrNull == "true") 0 else 1)
            }
            return vids.filter { it.str("type") in setOf("Trailer", "Teaser") }.minByOrNull(score)?.str("key").orEmpty()
        }

        /**
         * Il logo del titolo: prima quello italiano, poi inglese, poi senza lingua. Solo immagini (PNG): gli SVG non si disegnano,
         * e per WALL·E il primo logo inglese di TMDB è un SVG (il logo non compariva, su Nuvio sì).
         */
        fun pickLogo(o: JsonObject): String {
            val logos = ((o["images"] as? JsonObject)?.arr("logos") ?: JsonArray(emptyList())).map { it.jsonObject }
                .filter { !it.str("file_path").endsWith(".svg", true) }
            val rank = { l: JsonObject -> when (l["iso_639_1"]?.jsonPrimitive?.contentOrNull) { "it" -> 0; "en" -> 1; null -> 2; else -> 3 } }
            return logo(logos.filter { rank(it) < 3 }.minByOrNull(rank)?.str("file_path"))
        }

        private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.contentOrNull.orEmpty()
        private fun JsonObject.int(k: String) = this[k]?.jsonPrimitive?.intOrNull ?: 0
        private fun JsonObject.arr(k: String): JsonArray = (this[k] as? JsonArray) ?: JsonArray(emptyList())

        /** Titoli senza locandina non entrano nelle righe: sulla TV sarebbero riquadri vuoti. */
        fun parseList(j: JsonObject, type: MediaType): List<Title> =
            j.arr("results").map { it.jsonObject }.mapNotNull { toTitle(it, type) }.filter { it.poster.isNotEmpty() }

        fun toTitle(o: JsonObject, type: MediaType): Title? {
            val id = o.int("id").takeIf { it > 0 } ?: return null
            val name = o.str(if (type == MediaType.MOVIE) "title" else "name").ifEmpty { return null }
            val date = o.str(if (type == MediaType.MOVIE) "release_date" else "first_air_date")
            return Title(
                id = id, type = type, name = name, year = date.take(4), overview = o.str("overview"),
                poster = poster(o.str("poster_path")), backdrop = backdrop(o.str("backdrop_path")),
                rating = o["vote_average"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            )
        }

        /** I «contenuti simili» del dettaglio: i consigli di TMDB, altrimenti i simili per generi e parole chiave; senza il titolo stesso, al più 20. */
        fun parseSimilar(o: JsonObject, type: MediaType): List<Title> {
            val self = o.int("id")
            fun list(k: String) = (o[k] as? JsonObject)?.let { parseList(it, type) }.orEmpty().filter { it.id != self }
            return list("recommendations").ifEmpty { list("similar") }.distinctBy { it.id }.take(20)
        }

        fun parseDetail(o: JsonObject, type: MediaType): TitleDetail {
            val title = toTitle(o, type) ?: throw IOException("titolo non valido")
            val imdb = o.str("imdb_id").ifEmpty { (o["external_ids"] as? JsonObject)?.str("imdb_id").orEmpty() }
            val runtime = if (type == MediaType.MOVIE) o.int("runtime")
            else o.arr("episode_run_time").firstOrNull()?.jsonPrimitive?.intOrNull ?: 0
            val cast = ((o["credits"] as? JsonObject)?.arr("cast") ?: JsonArray(emptyList())).map { it.jsonObject }.take(12)
                .map { CastMember(it.str("name"), it.str("character"), photo(it.str("profile_path"))) }
            val seasons = o.arr("seasons").map { it.jsonObject }.filter { it.int("season_number") > 0 }
                .map { Season(it.int("season_number"), it.str("name"), it.int("episode_count"), poster(it.str("poster_path"))) }
            return TitleDetail(
                title = title, imdbId = imdb, tagline = o.str("tagline"),
                genres = o.arr("genres").map { it.jsonObject.str("name") }.filter { it.isNotEmpty() },
                // Senza un logo su TMDB, quello di Cinemeta (metahub) per l'id IMDb, come fa Nuvio.
                runtimeMin = runtime, cast = cast, seasons = seasons, logo = pickLogo(o).ifEmpty { if (imdb.isNotEmpty()) "https://images.metahub.space/logo/medium/$imdb/img" else "" },
                releaseDate = o.str(if (type == MediaType.MOVIE) "release_date" else "first_air_date"),
                countries = o.arr("production_countries").map { it.jsonObject.str("iso_3166_1") }.filter { it.isNotEmpty() }
                    .ifEmpty { o.arr("origin_country").mapNotNull { it.jsonPrimitive.contentOrNull } },
                directors = if (type == MediaType.MOVIE) ((o["credits"] as? JsonObject)?.arr("crew") ?: JsonArray(emptyList())).map { it.jsonObject }
                    .filter { it.str("job") == "Director" }.map { it.str("name") }.distinct().take(2)
                else o.arr("created_by").map { it.jsonObject.str("name") }.filter { it.isNotEmpty() }.take(2),
                certification = pickCertification(o, type),
                trailer = pickTrailer(o),
                status = if (type == MediaType.SERIES) o.str("status") else "",
                similar = parseSimilar(o, type),
            )
        }

        fun parseAiring(o: JsonObject): Airing {
            fun ep(k: String): AiringEpisode? = (o[k] as? JsonObject)?.let {
                val d = it.str("air_date").ifEmpty { return null }
                AiringEpisode(it.int("season_number"), it.int("episode_number"), it.str("name"), d)
            }
            return Airing(ep("last_episode_to_air"), ep("next_episode_to_air"), (o["external_ids"] as? JsonObject)?.str("imdb_id").orEmpty())
        }

        fun parseEpisodes(o: JsonObject): List<Episode> = o.arr("episodes").map { it.jsonObject }.map {
            Episode(it.int("season_number"), it.int("episode_number"), it.str("name"), it.str("overview"), still(it.str("still_path")), it.int("runtime"),
                rating = it["vote_average"]?.jsonPrimitive?.doubleOrNull ?: 0.0, airDate = it.str("air_date"), stillLarge = backdrop(it.str("still_path")))
        }
    }
}
