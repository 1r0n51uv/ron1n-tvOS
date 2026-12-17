package it.ron1n.tvos.content

import android.content.Context
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.Title
import it.ron1n.tvos.player.PlaybackPositions
import it.ron1n.tvos.widgets.CachedData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Una scheda di «In arrivo»: la serie, l'episodio e quando esce (o è uscito). */
@Serializable
data class UpcomingItem(val title: Title, val season: Int, val episode: Int, val date: String, val aired: Boolean)

/**
 * «In arrivo» (ADR 0024): per le serie seguite (libreria e quelle che stai guardando) mostra gli episodi
 * usciti da meno di due settimane che non hai ancora visto e quelli in uscita nel prossimo mese.
 */
class UpcomingRepository(
    context: Context,
    private val tmdb: it.ron1n.tvos.core.content.TmdbClient,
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
        if (!tmdb.enabled) return@withContext false
        // Se l'elenco delle serie seguite cambia (aggiunta una serie alla libreria) si ricalcola subito.
        val now = followed().map { it.id }.sorted().joinToString(",")
        val changed = sig.getString("seguite", null) != now
        val r = items.refreshIfOlder(if (force || changed) 0 else 6 * 3_600_000L) { compute(System.currentTimeMillis()) }
        if (changed) sig.edit().putString("seguite", now).apply()
        r
    }

    private suspend fun compute(now: Long): List<UpcomingItem> {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        fun ms(d: String) = runCatching { day.parse(d)!!.time }.getOrDefault(0L)
        val out = mutableListOf<UpcomingItem>()
        followed().forEach { t ->
            val a = runCatching { tmdb.airing(t.id) }.getOrNull() ?: return@forEach
            val seen = positions.all().filter { it.tmdbId == t.id && it.isEpisode }.maxOfOrNull { it.season * 10_000 + it.episode } ?: -1
            a.last?.let { l ->
                // Nuovo = uscito da meno di 14 giorni e dopo l'ultimo episodio visto.
                if (now - ms(l.date) in 0..14 * 86_400_000L && l.season * 10_000 + l.episode > seen) out += UpcomingItem(t, l.season, l.episode, l.date, aired = true)
            }
            a.next?.let { n -> if (ms(n.date) - now in -86_400_000L..30 * 86_400_000L) out += UpcomingItem(t, n.season, n.episode, n.date, aired = false) }
        }
        // I film della libreria che devono ancora uscire (entro due mesi): stagione -1 = film.
        favorites.all().filter { it.type == MediaType.MOVIE }.take(40).forEach { m ->
            val d = runCatching { tmdb.movieReleaseDate(m.id) }.getOrDefault("")
            if (d.isNotEmpty() && ms(d) - now in -86_400_000L..60 * 86_400_000L) out += UpcomingItem(m, -1, -1, d, aired = false)
        }
        // Prima i nuovi (più recenti in cima), poi quelli in uscita (il più vicino per primo).
        return out.sortedWith(compareBy<UpcomingItem>({ !it.aired }, { if (it.aired) -ms(it.date) else ms(it.date) }))
    }
}
