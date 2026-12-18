package it.ron1n.tvos.core.content

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Un tratto da saltare (secondi). [kind]: `intro`, `recap`, `outro`, `movie-credits`, `post-credits`. */
data class SkipSegment(val start: Double, val end: Double, val kind: String) {
    val isCredits get() = kind == "outro" || kind == "movie-credits"
}

/**
 * Salto di intro e titoli di coda (ADR 0020) da IntroDB: `GET {base}/segments?imdb_id=&season=&episode=`.
 * Senza indirizzo configurato (`INTRODB_API_URL`) non fa richieste.
 */
class IntroDbClient(private val http: OkHttpClient, private val json: Json, private val baseUrl: String) {
    val enabled get() = baseUrl.isNotBlank()

    suspend fun segments(imdbId: String, season: Int?, episode: Int?, movie: Boolean): List<SkipSegment> = withContext(Dispatchers.IO) {
        if (!enabled) return@withContext emptyList()
        runCatching {
            val url = "${baseUrl.trimEnd('/')}/segments".toHttpUrl().newBuilder().addQueryParameter("imdb_id", imdbId).apply {
                season?.let { addQueryParameter("season", it.toString()) }
                episode?.let { addQueryParameter("episode", it.toString()) }
                if (movie) addQueryParameter("is_movie", "true")
            }.build()
            http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) emptyList() else parse(json.parseToJsonElement(r.body!!.string()), movie)
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        fun parse(e: JsonElement, movie: Boolean): List<SkipSegment> {
            val o = e as? JsonObject ?: return emptyList()
            fun seg(key: String, kind: String): SkipSegment? {
                val s = o[key] as? JsonObject ?: return null
                val a = s["start_sec"]?.jsonPrimitive?.doubleOrNull ?: s["start_ms"]?.jsonPrimitive?.longOrNull?.let { it / 1000.0 } ?: return null
                val b = s["end_sec"]?.jsonPrimitive?.doubleOrNull ?: s["end_ms"]?.jsonPrimitive?.longOrNull?.let { it / 1000.0 } ?: return null
                return if (a.isFinite() && b.isFinite() && a >= 0 && b > a) SkipSegment(a, b, kind) else null
            }
            val credits = seg("outro", if (movie) "movie-credits" else "outro")
            val scene = seg("post_credits", "post-credits")
            // Saltare i titoli non deve saltare anche la scena dopo i titoli.
            val safe = if (credits != null && scene != null && scene.start < credits.end && scene.end > credits.start)
                credits.copy(end = scene.start).takeIf { it.end > it.start } else credits
            return if (movie) listOfNotNull(safe, scene) else listOfNotNull(seg("intro", "intro"), seg("recap", "recap"), safe, scene)
        }
    }
}

/** Quale episodio viene dopo (ADR 0020): lo stesso episodio+1, o il primo della stagione dopo. */
object NextEpisode {
    fun after(season: Int, episode: Int, seasons: List<Season>): Pair<Int, Int>? {
        val cur = seasons.firstOrNull { it.number == season }
        if (cur != null && episode < cur.episodeCount) return season to episode + 1
        val next = seasons.filter { it.number > season && it.episodeCount > 0 }.minByOrNull { it.number } ?: return null
        return next.number to 1
    }

    /**
     * Il finale dell'episodio, quando compare «Prossimo episodio» (come in ron1n-tv): dall'inizio dei titoli di coda, se si
     * conoscono e cadono nella seconda metà del file (i tempi di un'altra versione possono stare oltre la fine, e un capitolo
     * «finale» all'inizio non è la fine); altrimenti negli ultimi 90 s o nell'ultimo 6% della durata, il maggiore. Per gli episodi
     * di un anime da 18–32 minuti ([anime]) negli ultimi 2 minuti e 10: sigla finale (1:30) e anteprima del prossimo (30 s) durano di
     * più, e coi 90 s il pulsante arrivava a sigla già iniziata (One Piece 228).
     */
    fun inEndWindow(segments: List<SkipSegment>, posMs: Long, durMs: Long, anime: Boolean = false): Boolean {
        if (durMs <= 0) return false
        val credits = segments.filter { it.isCredits && it.start * 1000 < durMs && it.start * 1000 >= durMs / 2.0 }.minByOrNull { it.start }
        if (credits != null) return posMs / 1000.0 >= credits.start - 0.5 || durMs - posMs < 25_000
        if (anime && durMs in 18 * 60_000L..32 * 60_000L) return durMs - posMs < 130_000L
        return durMs - posMs < maxOf(90_000L, (durMs * 0.06).toLong())
    }

    /** Tra le fonti del prossimo episodio sceglie quella dello stesso addon e qualità; altrimenti la migliore. */
    fun pick(streams: List<AddonStream>, sameAddon: String, quality: StreamRank.Quality): AddonStream? {
        val playable = streams.filter { StreamRank.playable(it) }
        return playable.firstOrNull { it.addon == sameAddon && StreamRank.quality(it) == quality }
            ?: playable.firstOrNull { it.addon == sameAddon }
            ?: StreamRank.sorted(playable).firstOrNull()
    }
}
