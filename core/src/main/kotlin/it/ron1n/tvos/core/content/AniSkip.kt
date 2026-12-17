package it.ron1n.tvos.core.content

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Salto di sigle e riassunti per gli anime da AniSkip (ADR 0020). AniSkip parla in id MyAnimeList:
 * l'id si ricava dall'IMDb con ARM (arm.haglund.dev) e, per le serie con una sola voce MyAnimeList,
 * l'episodio «assoluto» si calcola dalle stagioni TMDB (One Piece S22E5 → episodio 1090).
 * Portato da ron1n-tv (`RonAnimeIds`).
 */
class AniSkipClient(private val http: OkHttpClient, private val json: Json, private val tmdbApiKey: String) {
    private val armCache = HashMap<String, List<JsonObject>>()
    private val seasonsCache = HashMap<Int, List<Pair<Int, Int>>>()

    suspend fun segments(imdbId: String, season: Int, episode: Int): List<SkipSegment> = withContext(Dispatchers.IO) {
        runCatching {
            val (mal, ep) = malEpisode(imdbId, season, episode) ?: return@runCatching emptyList()
            val url = "https://api.aniskip.com/v2/skip-times/$mal/$ep?types[]=op&types[]=ed&types[]=recap&types[]=mixed-op&types[]=mixed-ed&episodeLength=0"
            parse(json.parseToJsonElement(get(url) ?: return@runCatching emptyList()))
        }.getOrDefault(emptyList())
    }

    private fun malEpisode(imdbId: String, season: Int, episode: Int): Pair<String, Int>? {
        val entries = armCache.getOrPut(imdbId) {
            val a = json.parseToJsonElement(get("https://arm.haglund.dev/api/v2/imdb?id=$imdbId") ?: "[]") as? JsonArray ?: JsonArray(emptyList())
            a.map { it.jsonObject }.filter { (it["myanimelist"]?.jsonPrimitive?.contentOrNull) != null }
        }
        if (entries.isEmpty()) return null
        // Una voce MyAnimeList per stagione: l'episodio resta com'è.
        entries.firstOrNull { it["themoviedb-season"]?.jsonPrimitive?.intOrNull == season }?.let { return it["myanimelist"]!!.jsonPrimitive.content to episode }
        if (entries.size != 1) return null
        val e = entries[0]
        val mal = e["myanimelist"]!!.jsonPrimitive.content
        val tmdb = e["themoviedb"]?.jsonPrimitive?.intOrNull ?: -1
        if (season <= 1 || tmdb <= 0 || tmdbApiKey.isBlank()) return mal to episode
        val list = seasonsCache.getOrPut(tmdb) {
            val o = json.parseToJsonElement(get("https://api.themoviedb.org/3/tv/$tmdb?api_key=$tmdbApiKey") ?: "{}") as? JsonObject
            (o?.get("seasons") as? JsonArray).orEmpty().map { it.jsonObject }.map { (it["season_number"]?.jsonPrimitive?.intOrNull ?: 0) to (it["episode_count"]?.jsonPrimitive?.intOrNull ?: 0) }
        }
        if (list.isEmpty()) return null
        return mal to absoluteEpisode(season, episode, list)
    }

    private fun get(url: String): String? = http.newCall(Request.Builder().url(url).header("User-Agent", "ron1n-tvOS").build()).execute().use { r -> if (r.isSuccessful) r.body!!.string() else null }

    companion object {
        private fun JsonArray?.orEmpty() = this ?: JsonArray(emptyList())

        /** Episodio assoluto: quelli delle stagioni prima più [episode]; se TMDB numera già in assoluto, com'è. */
        fun absoluteEpisode(season: Int, episode: Int, seasons: List<Pair<Int, Int>>): Int {
            val before = seasons.filter { it.first in 1 until season }.sumOf { it.second }
            return if (episode > before) episode else before + episode
        }

        fun parse(e: JsonElement): List<SkipSegment> {
            val o = e as? JsonObject ?: return emptyList()
            if (o["found"]?.jsonPrimitive?.contentOrNull != "true") return emptyList()
            return (o["results"] as? JsonArray).orEmpty().map { it.jsonObject }.mapNotNull { r ->
                val iv = r["interval"] as? JsonObject ?: return@mapNotNull null
                val a = iv["startTime"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val b = iv["endTime"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                if (!(b > a && a >= 0)) return@mapNotNull null
                val kind = when (r["skipType"]?.jsonPrimitive?.contentOrNull) { "op", "mixed-op" -> "intro"; "ed", "mixed-ed" -> "outro"; "recap" -> "recap"; else -> return@mapNotNull null }
                SkipSegment(a, b, kind)
            }.sortedBy { it.start }
        }

        /** IntroDB ha la precedenza; AniSkip riempie i tratti che mancano (un tipo per volta). */
        fun merge(primary: List<SkipSegment>, secondary: List<SkipSegment>): List<SkipSegment> =
            primary + secondary.filter { s -> primary.none { it.kind == s.kind } }
    }
}
