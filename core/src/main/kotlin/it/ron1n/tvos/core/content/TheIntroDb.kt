package it.ron1n.tvos.core.content

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Tempi dei salti da TheIntroDB (ADR 0047): `GET /v4/media`. Alla richiesta si dà la durata del video, e la risposta dice su che
 * durata sono stati segnati i tempi: se è la stessa, sono di questa versione. Solo episodi: per i film non dice se c'è una scena
 * dopo i titoli, e saltandoli si perderebbe.
 */
class TheIntroDbClient(private val http: OkHttpClient, private val json: Json) {
    /** [durS]: la durata del video in secondi. Senza risposta, nessun tempo. */
    suspend fun segments(imdbId: String, season: Int, episode: Int, durS: Double): AniSkipClient.Times = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://api.theintrodb.org/v4/media".toHttpUrl().newBuilder().addQueryParameter("imdb_id", imdbId)
                .addQueryParameter("season", season.toString()).addQueryParameter("episode", episode.toString())
                .addQueryParameter("details", "true").apply { if (durS > 0) addQueryParameter("duration_ms", (durS * 1000).toLong().toString()) }.build()
            http.newCall(Request.Builder().url(url).header("User-Agent", "ron1n-tvOS").build()).execute().use { r ->
                if (!r.isSuccessful) NONE else parse(json.parseToJsonElement(r.body!!.string()), durS)
            }
        }.getOrDefault(NONE)
    }

    companion object {
        private val NONE = AniSkipClient.Times(emptyList(), 0.0)

        fun parse(e: JsonElement, durS: Double): AniSkipClient.Times {
            val o = e as? JsonObject ?: return NONE
            fun JsonObject.num(k: String) = (this[k] as? JsonPrimitive)?.doubleOrNull
            val length = (o.num("group_duration_ms") ?: 0.0) / 1000
            val total = if (length > 0) length else durS
            val weak = mutableSetOf<String>()
            fun best(key: String, kind: String): SkipSegment? = (o[key] as? JsonArray).orEmpty().mapNotNull { x ->
                val s = x as? JsonObject ?: return@mapNotNull null
                val votes = s.num("submission_count") ?: 0.0
                // Una sola segnalazione e poco sicura: spesso è un tratto segnato a caso (riassunti o titoli «da 0 alla fine»).
                if (votes < 2 && (s.num("confidence") ?: 0.0) < 0.7) return@mapNotNull null
                val a = (s.num("start_ms") ?: 0.0) / 1000
                // Senza fine: i titoli arrivano in fondo al video; una sigla o un riassunto così non dicono dove saltare.
                val b = s.num("end_ms")?.div(1000) ?: total.takeIf { kind == "outro" && it > 0 } ?: return@mapNotNull null
                if (a < 0 || b - a < 3 || (kind == "outro" && total > 0 && a < total / 2)) null else votes to SkipSegment(a, b, kind, length)
            }.maxByOrNull { it.first }?.also { (votes, _) -> if (votes < 2) weak += kind }?.second
            return AniSkipClient.Times(listOfNotNull(best("intro", "intro"), best("recap", "recap"), best("credits", "outro")).sortedBy { it.start }, length, weak = weak)
        }

        /** I tempi sono stati segnati su un video lungo come questo. */
        fun sameCut(t: AniSkipClient.Times, durS: Double) = t.length > 0 && durS > 0 && kotlin.math.abs(t.length - durS) <= AniSkipClient.SAME_CUT_S

        /**
         * Segnati su questa versione, i tempi di TheIntroDB vengono prima di quelli di IntroDB ([primary]), che non dice su quale video
         * sono presi; altrimenti riempiono solo quello che manca. Riempiono soltanto anche quelli con una segnalazione sola (One Piece
         * 210: sigla fino a 171 s invece di 102). I titoli si fermano prima della scena dopo i titoli, se IntroDB la conosce.
         */
        fun merge(primary: List<SkipSegment>, t: AniSkipClient.Times, durS: Double): List<SkipSegment> {
            if (!sameCut(t, durS)) return AniSkipClient.merge(primary, AniSkipClient.align(t, primary, durS))
            val sure = AniSkipClient.clearOfScene(t.segments.filter { it.kind !in t.weak }, primary)
            return AniSkipClient.merge(AniSkipClient.merge(sure, primary), t.segments)
        }
    }
}
