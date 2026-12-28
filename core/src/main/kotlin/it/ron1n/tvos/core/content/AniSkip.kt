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

    /**
     * I tratti di una fonte e la durata dell'episodio su cui sono stati segnati ([length], 0 se non si sa).
     * [anime]: il titolo è un anime (trovato su MyAnimeList), anche se AniSkip non ha tempi per l'episodio.
     * [weak]: i tipi con una segnalazione sola, che riempiono quello che manca ma non passano davanti a un'altra fonte.
     */
    data class Times(val segments: List<SkipSegment>, val length: Double, val anime: Boolean = false, val weak: Set<String> = emptySet())

    suspend fun segments(imdbId: String, season: Int, episode: Int): Times = withContext(Dispatchers.IO) {
        runCatching {
            val (mal, ep) = malEpisode(imdbId, season, episode) ?: return@runCatching Times(emptyList(), 0.0)
            val url = "https://api.aniskip.com/v2/skip-times/$mal/$ep?types[]=op&types[]=ed&types[]=recap&types[]=mixed-op&types[]=mixed-ed&episodeLength=0"
            val e = json.parseToJsonElement(get(url) ?: return@runCatching Times(emptyList(), 0.0, anime = true))
            Times(parse(e), length(e), anime = true)
        }.getOrDefault(Times(emptyList(), 0.0))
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
                SkipSegment(a, b, kind, r["episodeLength"]?.jsonPrimitive?.doubleOrNull ?: 0.0)
            }.sortedBy { it.start }
        }

        /** La durata del video su cui sono stati segnati i tempi (la mediana, se le segnalazioni sono più d'una); 0 se manca. */
        fun length(e: JsonElement): Double {
            val l = ((e as? JsonObject)?.get("results") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.get("episodeLength")?.jsonPrimitive?.doubleOrNull }.filter { it > 0 }.sorted()
            return if (l.isEmpty()) 0.0 else l[l.size / 2]
        }

        /**
         * I tempi di AniSkip riportati al video che si sta guardando ([durS] secondi), che spesso è un'altra versione. Sigla e riassunto
         * si spostano solo con un riferimento sicuro: la sigla di IntroDB ([primary], segnata su questa versione) contro quella di
         * AniSkip (One Piece 228: 1 s contro 26,5 s, riassunto 25 s prima). La differenza di durata da sola non basta: i secondi in
         * meno possono stare alla fine (One Piece 229, 23 s in meno ma la sigla che inizia allo stesso punto: spostata, finiva 23 s
         * prima). Il riassunto spostato non comincia prima della fine della sigla di IntroDB. La sigla finale resta alla stessa distanza
         * dalla fine. Differenze sotto il secondo e mezzo o oltre i tre minuti non spostano nulla. Ogni tratto può venire da un video di
         * durata diversa (One Piece 200: sigla da 1419 s, finale da 1440 s): conta la sua, e la sigla fa da riferimento solo ai
         * tratti dello stesso video.
         */
        fun align(t: Times, primary: List<SkipSegment>, durS: Double): List<SkipSegment> {
            fun lengthOf(s: SkipSegment) = if (s.length > 0) s.length else t.length
            val a = primary.firstOrNull { it.kind == "intro" }; val b = t.segments.firstOrNull { it.kind == "intro" }
            val head = if (a != null && b != null && kotlin.math.abs(a.start - b.start) <= 180) a.start - b.start else 0.0
            // Spostato, un tratto non è più quello segnato: resta sicuro solo se la durata è la stessa (finale mosso di 2 s).
            fun move(s: SkipSegment, d: Double, length: Double = 0.0): SkipSegment? {
                if (kotlin.math.abs(d) < 1.5) return s
                var x = (s.start + d).coerceAtLeast(0.0); val y = minOf(s.end + d, durS)
                if (s.kind == "recap" && a != null && x < a.end && x > a.end - 15) x = a.end
                return if (y - x >= 3) SkipSegment(x, y, s.kind, length) else null
            }
            return t.segments.mapNotNull { s ->
                val length = lengthOf(s)
                val byLength = durS - length
                when {
                    length <= 0 || durS <= 0 || kotlin.math.abs(byLength) > 180 -> s
                    s.isCredits -> move(s, byLength, if (kotlin.math.abs(byLength) <= SAME_CUT_S) durS else 0.0)
                    b != null && kotlin.math.abs(lengthOf(b) - length) <= SAME_CUT_S -> move(s, head)
                    else -> s
                }
            }
        }

        /** [primary] ha la precedenza; [secondary] riempie i tratti che mancano (un tipo per volta), senza coprire la scena dopo i titoli. */
        fun merge(primary: List<SkipSegment>, secondary: List<SkipSegment>): List<SkipSegment> =
            primary + clearOfScene(secondary.filter { s -> primary.none { it.kind == s.kind } }, primary)

        /** I titoli di [segments] si fermano dove inizia la scena dopo i titoli conosciuta da [known]: saltandoli si perderebbe. */
        fun clearOfScene(segments: List<SkipSegment>, known: List<SkipSegment>): List<SkipSegment> {
            val scene = known.firstOrNull { it.kind == "post-credits" } ?: return segments
            return segments.mapNotNull { s -> if (!s.isCredits || s.end <= scene.start) s else s.copy(end = scene.start).takeIf { it.end - it.start >= 3 } }
        }

        /** Fino a questa differenza (secondi) due durate sono dello stesso video. */
        const val SAME_CUT_S = 3.0
    }
}
