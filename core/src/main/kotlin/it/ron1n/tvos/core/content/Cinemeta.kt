package it.ron1n.tvos.core.content

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Il voto IMDb (ADR 0032), come lo mostra Nuvio: lo prende da Cinemeta, l'addon di metadati di
 * Stremio, che non chiede chiavi. Tiene in memoria i voti già letti.
 */
class Cinemeta(private val http: OkHttpClient, private val json: Json, private val base: String = "https://v3-cinemeta.strem.io") {
    private val cache = HashMap<String, String>()

    fun cached(imdb: String): String? = synchronized(cache) { cache[imdb] }

    /** Un voto già letto altrove (le schede di ron1n Metadata ce l'hanno): non serve chiederlo. */
    fun remember(imdb: String, rating: String) = synchronized(cache) { cache[imdb] = rating }

    /** Il voto IMDb («8.8») o stringa vuota se non c'è. */
    suspend fun imdbRating(type: MediaType, imdb: String): String {
        if (imdb.isEmpty()) return ""
        cached(imdb)?.let { return it }
        val r = withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(Request.Builder().url("$base/meta/${type.stremio}/$imdb.json").build()).execute().use { res ->
                    if (!res.isSuccessful) "" else parseRating(json.parseToJsonElement(res.body!!.string()).jsonObject)
                }
            }.getOrDefault("")
        }
        synchronized(cache) { cache[imdb] = r }
        return r
    }

    companion object {
        fun parseRating(o: JsonObject): String =
            (o["meta"] as? JsonObject)?.get("imdbRating")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it != "0" && it != "N/A" }.orEmpty()
    }
}
