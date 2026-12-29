package it.ron1n.tvos.content

import android.content.Context
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.Title
import it.ron1n.tvos.home.HomeSchedule
import it.ron1n.tvos.player.PlaybackPositions
import it.ron1n.tvos.widgets.CachedData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** Un episodio (o un film, stagione -1) uscito o in uscita: il giorno è [date]; [aired] se per TMDB è già uscito. [imdbId] serve a sapere se l'hai visto. */
@Serializable
data class UpcomingItem(val title: Title, val season: Int, val episode: Int, val date: String, val aired: Boolean, val imdbId: String = "")

/**
 * Gli episodi delle serie seguite (libreria e quelle che stai guardando) usciti da meno di due settimane e quelli in uscita nel
 * prossimo mese (ADR 0024). In quale riga vanno («In arrivo», «Nuovi episodi») lo decide [it.ron1n.tvos.home.HomeSchedule].
 */
class UpcomingRepository(
    context: Context,
    private val metadata: it.ron1n.tvos.core.content.MetadataClient,
    private val favorites: FavoritesRepository,
    private val positions: PlaybackPositions,
    json: Json,
) {
    private val sig = context.getSharedPreferences("in_arrivo", Context.MODE_PRIVATE)
    val items = CachedData(File(context.filesDir, "content/in-arrivo.json"), ListSerializer(UpcomingItem.serializer()), json)

    fun followed(): List<Title> {
        val fav = favorites.all().filter { it.type == MediaType.SERIES }
        val watching = positions.all().filter { it.type == "SERIES" && it.tmdbId > 0 }.distinctBy { it.tmdbId }
            .map { Title(id = it.tmdbId, type = MediaType.SERIES, name = it.show.ifEmpty { it.title }, backdrop = it.backdrop) }
        return (fav + watching).distinctBy { it.id }.take(16)
    }

    suspend fun refresh(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (!metadata.enabled) return@withContext false
        // Si ricalcola subito se cambia l'elenco delle serie seguite (aggiunta una alla libreria) o il giorno.
        val now = System.currentTimeMillis()
        val key = followed().map { it.id }.sorted().joinToString(",") + "|" + HomeSchedule.day(now)
        val changed = sig.getString("seguite", null) != key
        val r = items.refreshIfOlder(if (force || changed) 0 else 6 * 3_600_000L) { compute(now) }
        if (changed) sig.edit().putString("seguite", key).apply()
        r
    }

    /** Già visto, o iniziato (sta in «Continua a guardare»), lui o uno dopo. */
    fun isSeen(u: UpcomingItem): Boolean {
        val mine = positions.all().filter { it.tmdbId == u.title.id && it.isEpisode }
        if (mine.any { it.season * 10_000 + it.episode >= u.season * 10_000 + u.episode && (PlaybackPositions.finished(it) || PlaybackPositions.resumable(it)) }) return true
        // I «visti» segnati a mano o arrivati da Nuvio non stanno tra le posizioni: si cercano per id IMDb.
        return (mine.map { it.key.substringBefore(':') } + u.imdbId + u.title.imdbId).filter { it.isNotEmpty() }.distinct()
            .any { positions.isWatched("$it:${u.season}:${u.episode}") }
    }

    private suspend fun compute(now: Long): List<UpcomingItem> {
        val today = HomeSchedule.day(now); val oldest = HomeSchedule.day(now, -HomeSchedule.NEW_DAYS)
        val out = mutableListOf<UpcomingItem>()
        val shows = followed()
        val airings = shows.map { t -> t to runCatching { metadata.airing(t.id) }.getOrNull() }
        // Senza rete resta l'elenco di prima, e si riprova al prossimo giro.
        if (shows.isNotEmpty() && airings.all { it.second == null }) throw IOException("TMDB non raggiungibile")
        airings.forEach { (t, a) ->
            a?.last?.let { l -> if (l.date in oldest..today) out += UpcomingItem(t, l.season, l.episode, l.date, aired = true, imdbId = a.imdbId) }
            a?.next?.let { n -> if (n.date in oldest..HomeSchedule.day(now, 30)) out += UpcomingItem(t, n.season, n.episode, n.date, aired = false, imdbId = a.imdbId) }
        }
        // I film della libreria che devono ancora uscire (entro due mesi): stagione -1 = film.
        favorites.all().filter { it.type == MediaType.MOVIE }.take(40).forEach { m ->
            val d = runCatching { metadata.movieReleaseDate(m.id) }.getOrDefault("")
            if (d in today..HomeSchedule.day(now, 60)) out += UpcomingItem(m, -1, -1, d, aired = false)
        }
        return out
    }
}
