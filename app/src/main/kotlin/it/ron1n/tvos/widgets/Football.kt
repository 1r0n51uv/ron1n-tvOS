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
    /** Colori delle squadre (esadecimale senza «#», da ESPN) e stadio: per le card della pagina Sport. */
    val homeColor: String = "",
    val awayColor: String = "",
    val venue: String = "",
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
                    async {
                        // Mese precedente, corrente e successivo (ESPN non accetta più gli intervalli di giorni): la pagina Sport mostra anche le giornate passate.
                        val now = System.currentTimeMillis()
                        val got = scoreboardUrls(code, now).map { u -> runCatching { parseScoreboard(json.parseToJsonElement(get(u)), code) }.getOrNull() }
                        // Il tabellone del giorno (senza date) ha lo stato in corso e il punteggio aggiornati: le sue partite vincono su quelle del mese.
                        val today = runCatching { parseScoreboard(json.parseToJsonElement(get(todayUrl(code))), code) }.getOrNull()
                        if (got.all { it == null } && today == null) null
                        else mergeToday(got.filterNotNull().flatten(), today.orEmpty()).filter { it.startMs in (now - 35 * 86_400_000L)..(now + 35 * 86_400_000L) }
                    }
                }.awaitAll()
            }
            if (all.all { it == null }) throw IOException("nessuna competizione raggiungibile")
            android.util.Log.i("ron1n", "I/Calcio: " + all.mapIndexed { i, l -> "${(if (settings.current.footballTeams.isNotEmpty()) LEAGUES else activeLeagues()).getOrNull(i)}=${l?.size ?: "errore"}" }.joinToString(", "))
            val now = System.currentTimeMillis()
            // Partite iniziate da meno di 3 ore ma ancora «da giocare»: lo stato vero si legge dal riepilogo dell'evento.
            all.filterNotNull().flatten().distinctBy { it.id }.map { m ->
                if (!staleLive(m, now)) m
                else runCatching { applyLiveStatus(m, json.parseToJsonElement(get(summaryUrl(m)))) }.getOrDefault(m)
            }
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

    /** Una riga di classifica. */
    @Serializable
    data class Standing(val rank: Int, val team: String, val logo: String, val played: Int, val wins: Int, val draws: Int, val losses: Int, val diff: String, val points: Int)

    private val standingsCache = HashMap<String, Pair<Long, List<Standing>>>()

    /** La classifica di una competizione (ESPN), tenuta in memoria per 30 minuti; vuota per le coppe a eliminazione. */
    suspend fun standings(code: String): List<Standing> = withContext(Dispatchers.IO) {
        standingsCache[code]?.takeIf { System.currentTimeMillis() - it.first < 30 * 60_000L }?.let { return@withContext it.second }
        val list = runCatching { parseStandings(json.parseToJsonElement(get("https://site.api.espn.com/apis/v2/sports/soccer/$code/standings"))) }.getOrDefault(emptyList())
        standingsCache[code] = System.currentTimeMillis() to list
        list
    }

    /** Il riepilogo di una partita per l'hero: forma (ultime 5), classifica delle due squadre e notizie (ESPN «summary»). */
    data class Summary(val homeForm: List<String>, val awayForm: List<String>, val homeRank: Standing?, val awayRank: Standing?, val news: List<String>)

    private val summaryCache = HashMap<String, Pair<Long, Summary>>()

    suspend fun summary(m: Match): Summary? = withContext(Dispatchers.IO) {
        if (m.code.isEmpty() || m.id.isEmpty()) return@withContext null
        summaryCache[m.id]?.takeIf { System.currentTimeMillis() - it.first < 15 * 60_000L }?.let { return@withContext it.second }
        val s = runCatching { parseSummary(json.parseToJsonElement(get(summaryUrl(m))), m) }.getOrNull()
        if (s != null) summaryCache[m.id] = System.currentTimeMillis() to s
        s
    }

    private fun get(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", "ron1n-tvOS (Android TV)").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            return r.body!!.string()
        }
    }

    companion object {
        /** Forma (V/N/P, la più recente per prima), posizione e punti delle due squadre e i titoli delle notizie. */
        fun parseSummary(e: kotlinx.serialization.json.JsonElement, m: Match): Summary {
            val o = e as? kotlinx.serialization.json.JsonObject ?: return Summary(emptyList(), emptyList(), null, null, emptyList())
            fun kotlinx.serialization.json.JsonElement?.obj() = this as? kotlinx.serialization.json.JsonObject
            fun kotlinx.serialization.json.JsonElement?.arr() = (this as? kotlinx.serialization.json.JsonArray).orEmpty()
            fun kotlinx.serialization.json.JsonElement?.str() = (this as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
            fun form(team: String) = o["lastFiveGames"].arr().map { it.obj() }.firstOrNull { it?.get("team").obj()?.get("displayName").str().let { n -> n.contains(team, true) || team.contains(n, true) } == true }
                ?.get("events").arr().map { when (it.obj()?.get("gameResult").str()) { "W" -> "V"; "D" -> "N"; "L" -> "P"; else -> "" } }.filter { it.isNotEmpty() }.take(5).orEmpty()
            val entries = o["standings"].obj()?.get("groups").arr().flatMap { g -> g.obj()?.get("standings").obj()?.get("entries").arr() }
            fun rank(team: String): Standing? = entries.map { it.obj() }.firstOrNull { it?.get("team").str().let { n -> n.contains(team, true) || team.contains(n, true) } }?.let { en ->
                val st = en["stats"].arr().mapNotNull { it.obj() }.associate { it["name"].str() to it["displayValue"].str() }
                Standing(st["rank"]?.toIntOrNull() ?: 0, en["team"].str(), "", st["gamesPlayed"]?.toIntOrNull() ?: 0, st["wins"]?.toIntOrNull() ?: 0, st["ties"]?.toIntOrNull() ?: 0,
                    st["losses"]?.toIntOrNull() ?: 0, st["pointDifferential"].orEmpty(), st["points"]?.toIntOrNull() ?: 0)
            }
            val news = o["news"].obj()?.get("articles").arr().mapNotNull { it.obj()?.get("headline").str().takeIf { h -> h.isNotEmpty() } }.take(3)
            return Summary(form(m.home), form(m.away), rank(m.home), rank(m.away), news)
        }

        private const val HOUR = 3_600_000L
        const val LIVE_MS = 5 * 60_000L
        const val IDLE_MS = HOUR

        /** Competizioni europee seguite, Serie A per prima. */
        val LEAGUE_NAMES = mapOf("ita.1" to "Serie A", "ita.coppa_italia" to "Coppa Italia", "uefa.champions" to "Champions League", "uefa.europa" to "Europa League", "uefa.europa.conf" to "Conference League", "eng.1" to "Premier League", "esp.1" to "LaLiga", "ger.1" to "Bundesliga", "fra.1" to "Ligue 1")
        val LEAGUES = listOf(
            "ita.1", "ita.coppa_italia", "uefa.champions", "uefa.europa", "uefa.europa.conf",
            "eng.1", "esp.1", "ger.1", "fra.1",
        )

        /**
         * Le partite del mese precedente, corrente e successivo (non solo la «giornata attuale»), così la prossima della preferita c'è sempre.
         * ESPN dal dicembre 2026 risponde 400 agli intervalli di giorni (`20261217-20270108`) ma accetta il mese (`202612`).
         */
        fun scoreboardUrls(code: String, now: Long = System.currentTimeMillis()): List<String> {
            val f = SimpleDateFormat("yyyyMM", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            fun month(delta: Int) = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = now; set(java.util.Calendar.DAY_OF_MONTH, 1); add(java.util.Calendar.MONTH, delta) }.timeInMillis
            return listOf(month(-1), now, month(1)).map { "https://site.api.espn.com/apis/site/v2/sports/soccer/$code/scoreboard?limit=300&dates=${f.format(it)}" }
        }

        /** Il tabellone di oggi: senza `dates` ESPN dà la giornata in corso, con lo stato live e il punteggio. */
        fun todayUrl(code: String) = "https://site.api.espn.com/apis/site/v2/sports/soccer/$code/scoreboard?limit=300"

        fun summaryUrl(m: Match) = "https://site.api.espn.com/apis/site/v2/sports/soccer/${m.code}/summary?event=${m.id}"

        /** Le partite del mese con quelle del giorno al posto delle stesse (per id). */
        fun mergeToday(month: List<Match>, today: List<Match>): List<Match> {
            val byId = today.associateBy { it.id }
            return month.map { byId[it.id] ?: it } + today.filter { t -> month.none { it.id == t.id } }
        }

        /** Iniziata da meno di 3 ore ma ancora «pre»: il tabellone non si è aggiornato. */
        fun staleLive(m: Match, now: Long): Boolean =
            m.state == "pre" && m.code.isNotEmpty() && m.id.isNotEmpty() && m.startMs in (now - 3 * HOUR)..now

        /** Stato e punteggio dal riepilogo dell'evento (`header.competitions[0]`); la partita com'era se il riepilogo non li ha. */
        fun applyLiveStatus(m: Match, summary: JsonElement): Match {
            val comp = ((summary as? JsonObject)?.get("header") as? JsonObject)?.get("competitions").let { it as? JsonArray }?.firstOrNull() as? JsonObject ?: return m
            val type = (comp["status"] as? JsonObject)?.get("type") as? JsonObject ?: return m
            val state = type.str("state").ifEmpty { return m }
            var hs = m.homeScore; var aws = m.awayScore
            (comp["competitors"] as? JsonArray).orEmpty().forEach { c ->
                val o = c as? JsonObject ?: return@forEach
                val score = when (val sc = o["score"]) { is JsonObject -> sc.str("displayValue"); is JsonPrimitive -> sc.contentOrNull.orEmpty(); else -> "" }
                if (score.isEmpty()) return@forEach
                if (o.str("homeAway") == "home") hs = score else if (o.str("homeAway") == "away") aws = score
            }
            return m.copy(state = state, homeScore = hs, awayScore = aws, detail = type.str("shortDetail").ifEmpty { type.str("detail") }.ifEmpty { m.detail })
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
            var homeColor = ""; var awayColor = ""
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
                val color = team?.str("color").orEmpty()
                if (side == "home") { home = Triple(name, logo, score); homeColor = color } else { away = Triple(name, logo, score); awayColor = color }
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
                homeColor = homeColor, awayColor = awayColor,
                venue = (comp["venue"] as? JsonObject)?.str("fullName").orEmpty(),
            )
        }

        fun parseStandings(root: JsonElement): List<Standing> {
            val group = (root.jsonObject["children"] as? JsonArray)?.firstOrNull()?.jsonObject ?: root.jsonObject
            val entries = ((group["standings"] as? JsonObject)?.get("entries") as? JsonArray) ?: return emptyList()
            return entries.mapNotNull { e ->
                val o = e.jsonObject
                val team = o["team"] as? JsonObject ?: return@mapNotNull null
                val stats = (o["stats"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.associate { it.str("name") to it.str("displayValue") }
                fun n(k: String) = stats[k]?.toIntOrNull() ?: 0
                Standing(n("rank"), team.str("shortDisplayName").ifEmpty { team.str("displayName") },
                    ((team["logos"] as? JsonArray)?.firstOrNull() as? JsonObject)?.str("href").orEmpty(),
                    n("gamesPlayed"), n("wins"), n("ties"), n("losses"), stats["pointDifferential"].orEmpty(), n("points"))
            }.sortedBy { if (it.rank > 0) it.rank else Int.MAX_VALUE }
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
