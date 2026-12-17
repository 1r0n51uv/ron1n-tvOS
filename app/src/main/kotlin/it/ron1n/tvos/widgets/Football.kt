package it.ron1n.tvos.widgets

// Partite prese da tvOS-Launcher (1r0n51uv/tvOS-Launcher@3190b16,
// src/com/techgenius/tvoslauncher/HomeDashboard.java: LEAGUES, scoreboardUrl, parseEspnEvents).
// Solo calcio europeo, Napoli preferita (ADR 0015). Per l'MVP si legge solo la "giornata
// attuale" di ogni competizione, senza i giorni successivi uno per uno.

import android.content.Context
import it.ron1n.tvos.settings.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

@Serializable
data class Match(
    val id: String,
    val league: String,
    val home: String,
    val away: String,
    val homeLogo: String = "",
    val awayLogo: String = "",
    val homeScore: String = "",
    val awayScore: String = "",
    /** "pre", "in" (in corso) o "post". */
    val state: String,
    /** Minuto o risultato finale come lo scrive ESPN (es. "67'", "FT"). */
    val detail: String = "",
    val startMs: Long,
    /** Il codice della competizione (es. `ita.1`), per sapere se è tra quelle scelte nelle impostazioni. */
    val code: String = "",
) {
    val live: Boolean get() = state == "in"
    val finished: Boolean get() = state == "post"
}

/** Calcio del widget (ADR 0015): ogni 5 minuti se c'è una partita in corso, altrimenti ogni ora. */
class FootballRepository(
    context: Context,
    private val http: OkHttpClient,
    private val json: Json,
    private val settings: AppSettings,
) {
    val cache = CachedData(File(context.filesDir, "widgets/calcio2.json"), JsonArrayOfMatches, json)

    /** Ogni quanto rinfrescare: più spesso se c'è o sta per iniziare una partita. */
    fun refreshEveryMs(now: Long = System.currentTimeMillis()): Long {
        val matches = cache.state.value?.data.orEmpty()
        val soon = matches.any { it.live || (!it.finished && it.startMs in (now - 3 * HOUR)..(now + 15 * 60_000L)) }
        return if (soon) LIVE_MS else IDLE_MS
    }

    suspend fun refresh(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        cache.refreshIfOlder(if (force) 0 else refreshEveryMs()) {
            // Con una squadra preferita si leggono tutte le competizioni seguite (la sua prossima partita può essere in una non scelta); il widget poi mostra le altre solo dei campionati scelti.
            val all = coroutineScope {
                (if (settings.current.footballTeams.isNotEmpty()) LEAGUES else activeLeagues()).map { code ->
                    async { runCatching { parseScoreboard(json.parseToJsonElement(get(scoreboardUrl(code))), code) }.getOrNull() }
                }.awaitAll()
            }
            if (all.all { it == null }) throw IOException("nessuna competizione raggiungibile")
            all.filterNotNull().flatten().distinctBy { it.id }
        }
    }

    /** I campionati accesi nelle impostazioni (vuoto = tutti). */
    fun activeLeagues(): List<String> = settings.current.leagues.let { on -> if (on.isEmpty()) LEAGUES else LEAGUES.filter { it in on } }

    /** Le squadre dei campionati accesi (da ESPN), per sceglierle come preferite. */
    suspend fun teams(): List<String> = withContext(Dispatchers.IO) {
        coroutineScope {
            activeLeagues().map { code ->
                async {
                    runCatching {
                        (json.parseToJsonElement(get("https://site.api.espn.com/apis/site/v2/sports/soccer/$code/teams?limit=100")).jsonObject["sports"] as? JsonArray)
                            ?.firstOrNull()?.jsonObject?.get("leagues").let { it as? JsonArray }?.firstOrNull()?.jsonObject?.get("teams").let { it as? JsonArray }
                            ?.mapNotNull { (it.jsonObject["team"] as? JsonObject)?.let { t -> t.str("shortDisplayName").ifEmpty { t.str("displayName") } }?.ifEmpty { null } }.orEmpty()
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten().distinct().sorted()
        }
    }

    /** Le partite da mostrare: in corso, poi quelle delle squadre preferite, poi le prossime. */
    fun pick(matches: List<Match>, limit: Int, now: Long = System.currentTimeMillis()): List<Match> =
        pickWidget(matches, settings.current.footballTeams, limit, now, activeLeagues().toSet())

    private fun get(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", "ron1n-tvOS (Android TV)").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            return r.body!!.string()
        }
    }

    companion object {
        private const val HOUR = 3_600_000L
        const val LIVE_MS = 5 * 60_000L
        const val IDLE_MS = HOUR

        /** Competizioni europee seguite, Serie A per prima. */
        val LEAGUE_NAMES = mapOf("ita.1" to "Serie A", "ita.coppa_italia" to "Coppa Italia", "uefa.champions" to "Champions League", "uefa.europa" to "Europa League", "uefa.europa.conf" to "Conference League", "eng.1" to "Premier League", "esp.1" to "LaLiga", "ger.1" to "Bundesliga", "fra.1" to "Ligue 1")
        val LEAGUES = listOf(
            "ita.1", "ita.coppa_italia", "uefa.champions", "uefa.europa", "uefa.europa.conf",
            "eng.1", "esp.1", "ger.1", "fra.1",
        )

        /** Le partite dei prossimi [days] giorni (non solo la «giornata attuale»), così la prossima della preferita c'è sempre. */
        fun scoreboardUrl(code: String, days: Int = 21): String {
            val f = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val now = System.currentTimeMillis()
            return "https://site.api.espn.com/apis/site/v2/sports/soccer/$code/scoreboard?limit=300&dates=${f.format(now - 86_400_000L)}-${f.format(now + days * 86_400_000L)}"
        }

        fun parseScoreboard(root: JsonElement, code: String): List<Match> {
            val obj = root.jsonObject
            val leagueTitle = (obj["leagues"] as? JsonArray)?.firstOrNull()?.jsonObject
                ?.let { it.str("abbreviation").ifEmpty { it.str("name") } }.orEmpty().ifEmpty { code }
            val events = obj["events"] as? JsonArray ?: return emptyList()
            return events.mapNotNull { e -> runCatching { parseEvent(e.jsonObject, leagueTitle)?.copy(code = code) }.getOrNull() }
        }

        private fun parseEvent(ev: JsonObject, leagueTitle: String): Match? {
            val comp = (ev["competitions"] as? JsonArray)?.firstOrNull()?.jsonObject ?: return null
            val competitors = comp["competitors"] as? JsonArray ?: return null
            if (competitors.size < 2) return null
            var home = Triple("", "", "")
            var away = Triple("", "", "")
            competitors.forEachIndexed { j, c ->
                val t = c.jsonObject
                val team = t["team"] as? JsonObject
                val name = team?.let { it.str("shortDisplayName").ifEmpty { it.str("displayName") } }.orEmpty().ifEmpty { "?" }
                val logo = team?.str("logo").orEmpty()
                // Il risultato è una stringa nei tabelloni, {value, displayValue} nei calendari.
                val score = when (val s = t["score"]) {
                    is JsonObject -> s.str("displayValue")
                    is JsonPrimitive -> s.contentOrNull.orEmpty()
                    else -> ""
                }
                val side = t.str("homeAway").ifEmpty { if (j == 0) "home" else "away" }
                if (side == "home") home = Triple(name, logo, score) else away = Triple(name, logo, score)
            }
            val type = ((comp["status"] ?: ev["status"]) as? JsonObject)?.get("type") as? JsonObject
            val start = parseIsoMinutes(ev.str("date"))
            return Match(
                id = ev.str("id"),
                league = (ev["league"] as? JsonObject)?.str("abbreviation")?.ifEmpty { null } ?: leagueTitle,
                home = home.first, homeLogo = home.second, homeScore = home.third,
                away = away.first, awayLogo = away.second, awayScore = away.third,
                state = type?.str("state")?.ifEmpty { null } ?: "pre",
                detail = type?.let { it.str("shortDetail").ifEmpty { it.str("detail") } }.orEmpty(),
                startMs = start,
            )
        }

        /** "2026-12-16T19:45Z" (ESPN, a volte con i secondi) → millisecondi; 0 se illeggibile. */
        fun parseIsoMinutes(s: String): Long = runCatching {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                .parse(s.take(16))!!.time
        }.getOrDefault(0L)

        fun isFavorite(m: Match, teams: List<String>): Boolean =
            teams.any { t -> m.home.contains(t, ignoreCase = true) || m.away.contains(t, ignoreCase = true) }

        /**
         * Per il widget rettangolare: prima la partita in corso o la prossima della squadra preferita, poi le altre
         * partite della stessa competizione (la prima salvata), poi le prossime delle altre.
         */
        fun pickWidget(matches: List<Match>, teams: List<String>, limit: Int, now: Long, active: Set<String> = emptySet()): List<Match> {
            val upcoming = matches.filter { !it.finished && it.startMs >= now - 3 * HOUR }.sortedBy { it.startMs }
            // La prima riga è sempre la partita (in corso o la prossima) della squadra preferita, in qualunque competizione.
            val first = upcoming.firstOrNull { it.live && isFavorite(it, teams) } ?: upcoming.firstOrNull { isFavorite(it, teams) }
            val league = first?.league
            // Le altre righe: solo i campionati scelti nelle impostazioni.
            val shown = upcoming.filter { it.id != first?.id && (active.isEmpty() || it.code in active) }
            val sameLeague = shown.filter { it.league == league }
            val rest = shown.filter { it.league != league }
            return (listOfNotNull(first) + sameLeague + rest).take(limit)
        }

        fun pick(matches: List<Match>, teams: List<String>, limit: Int, now: Long): List<Match> {
            // Finite da più di 12 ore non interessano più.
            val recent = matches.filter { !it.finished || now - it.startMs < 12 * HOUR }
            val live = recent.filter { it.live }.sortedByDescending { isFavorite(it, teams) }
            val fav = recent.filter { !it.live && isFavorite(it, teams) }
                .sortedWith(compareBy<Match> { it.finished }.thenBy { it.startMs })
            val next = recent.filter { !it.live && !it.finished && !isFavorite(it, teams) && it.startMs >= now - HOUR }
                .sortedBy { it.startMs }
            return (live + fav + next).distinctBy { it.id }.take(limit)
        }
    }
}

private val JsonArrayOfMatches = kotlinx.serialization.builtins.ListSerializer(Match.serializer())

private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
