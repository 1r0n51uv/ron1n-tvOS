package it.ron1n.tvos.widgets

// Fonti e codici presi da tvOS-Launcher (1r0n51uv/tvOS-Launcher@3190b16,
// src/com/techgenius/tvoslauncher/Weather.java: fetchOpenMeteo, locate, search, describe).
// Per l'MVP solo Open-Meteo (gratis, senza chiave); MET Norway e wttr.in restano nel launcher.

import android.content.Context
import it.ron1n.tvos.R
import it.ron1n.tvos.settings.AppSettings
import it.ron1n.tvos.settings.Place
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

@Serializable
data class WeatherDay(val date: String, val code: Int, val max: Int, val min: Int)

@Serializable
data class WeatherData(
    val place: String,
    val temp: Int,
    val feels: Int,
    val code: Int,
    val day: Boolean,
    val max: Int,
    val min: Int,
    val days: List<WeatherDay> = emptyList(),
)

/** Meteo del widget (ADR 0015): copia su disco, aggiornata ogni 30 minuti. */
class WeatherRepository(
    context: Context,
    private val http: OkHttpClient,
    private val json: Json,
    private val settings: AppSettings,
) {
    val cache = CachedData(File(context.filesDir, "widgets/meteo.json"), WeatherData.serializer(), json)

    suspend fun refresh(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        cache.refreshIfOlder(if (force) 0 else REFRESH_MS) {
            val place = settings.current.weatherPlace ?: locate()
            parseOpenMeteo(json.parseToJsonElement(get(forecastUrl(place.lat, place.lon))).jsonObject, place.name)
        }
    }

    /** Ricerca città per le impostazioni (geocoding di Open-Meteo). */
    suspend fun search(query: String): List<Place> = withContext(Dispatchers.IO) {
        val url = "https://geocoding-api.open-meteo.com/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("count", "8").addQueryParameter("language", "it").addQueryParameter("name", query)
            .build().toString()
        val results = json.parseToJsonElement(get(url)).jsonObject["results"]?.jsonArray ?: return@withContext emptyList()
        results.map { it.jsonObject }.map { r ->
            val name = r.str("name")
            val region = listOfNotNull(r.str("admin1").ifEmpty { null }, r.str("country").ifEmpty { null }).joinToString(", ")
            Place(if (region.isEmpty()) name else "$name, $region", r["latitude"]!!.jsonPrimitive.double, r["longitude"]!!.jsonPrimitive.double)
        }
    }

    /** Posizione approssimata dall'indirizzo internet; il primo servizio che risponde. */
    private fun locate(): Place {
        var last: Exception? = null
        for (url in listOf("https://ipwho.is/", "https://ipapi.co/json/", "https://get.geojs.io/v1/ip/geo.json")) {
            try {
                val j = json.parseToJsonElement(get(url)).jsonObject
                val lat = j["latitude"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: continue
                val lon = j["longitude"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: continue
                return Place(j.str("city"), lat, lon)
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IOException("posizione non trovata")
    }

    private fun get(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code} da $url")
            return r.body!!.string()
        }
    }

    companion object {
        const val REFRESH_MS = 30 * 60_000L
        private const val UA = "ron1n-tvOS (Android TV)"

        fun forecastUrl(lat: Double, lon: Double) =
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,apparent_temperature,weather_code,is_day" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=4"

        fun parseOpenMeteo(j: JsonObject, place: String): WeatherData {
            val cur = j["current"]!!.jsonObject
            val daily = j["daily"]!!.jsonObject
            val dates = daily["time"]!!.jsonArray
            val codes = daily["weather_code"]!!.jsonArray
            val maxs = daily["temperature_2m_max"]!!.jsonArray
            val mins = daily["temperature_2m_min"]!!.jsonArray
            val days = dates.indices.map { i ->
                WeatherDay(
                    dates[i].jsonPrimitive.content,
                    codes[i].jsonPrimitive.intOrNull ?: 3,
                    maxs[i].jsonPrimitive.doubleOrNull?.roundToInt() ?: 0,
                    mins[i].jsonPrimitive.doubleOrNull?.roundToInt() ?: 0,
                )
            }
            return WeatherData(
                place = place,
                temp = cur["temperature_2m"]!!.jsonPrimitive.double.roundToInt(),
                feels = cur["apparent_temperature"]?.jsonPrimitive?.doubleOrNull?.roundToInt() ?: 0,
                code = cur["weather_code"]!!.jsonPrimitive.int,
                day = (cur["is_day"]?.jsonPrimitive?.intOrNull ?: 1) == 1,
                max = days.firstOrNull()?.max ?: 0,
                min = days.firstOrNull()?.min ?: 0,
                days = days,
            )
        }

        /** Codice meteo WMO → testo breve. */
        fun describe(code: Int, day: Boolean): Int = when (code) {
            0 -> if (day) R.string.weather_sunny else R.string.weather_clear
            1 -> if (day) R.string.weather_mostly_sunny else R.string.weather_mostly_clear
            2 -> R.string.weather_partly_cloudy
            3 -> R.string.weather_cloudy
            45, 48 -> R.string.weather_fog
            51, 53, 55, 56, 57 -> R.string.weather_drizzle
            61, 63, 80, 81 -> R.string.weather_rain
            65, 82 -> R.string.weather_heavy_rain
            66, 67 -> R.string.weather_sleet
            71, 73, 75, 77, 85, 86 -> R.string.weather_snow
            95, 96, 99 -> R.string.weather_storm
            else -> R.string.weather_cloudy
        }
    }
}

private fun JsonObject.str(key: String): String = this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
