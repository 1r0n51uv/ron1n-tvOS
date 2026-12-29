package it.ron1n.tvos.content

import android.content.Context
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.MetadataClient
import it.ron1n.tvos.core.content.Title
import it.ron1n.tvos.widgets.CachedData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Un'uscita del calendario: un episodio ([season] ≥ 0) o un film; [mine] se viene dai tuoi titoli (libreria o in corso). */
@Serializable
data class CalendarItem(val title: Title, val date: String, val season: Int = -1, val episode: Int = -1, val episodeName: String = "", val mine: Boolean = true)

/**
 * Il calendario delle uscite: tutti gli episodi dei prossimi due mesi delle serie che segui (libreria e «Continua a guardare»),
 * i film della libreria che devono ancora uscire e i film in arrivo al cinema in Italia. Copia su disco, si rinfresca ogni 6 ore.
 */
class CalendarRepository(context: Context, private val metadata: MetadataClient, private val upcoming: UpcomingRepository, private val favorites: FavoritesRepository, private val log: it.ron1n.tvos.core.log.RotatingLog, json: Json) {
    val items = CachedData(File(context.filesDir, "content/calendario.json"), ListSerializer(CalendarItem.serializer()), json)
    private val sig = context.getSharedPreferences("calendario", Context.MODE_PRIVATE)

    suspend fun refresh(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (!metadata.enabled) return@withContext false
        val now = upcoming.followed().map { it.id }.sorted().joinToString(",") + "|" + favorites.all().count { it.type == MediaType.MOVIE }
        val changed = sig.getString("seguiti", null) != now
        val r = items.refreshIfOlder(if (force || changed) 0 else 6 * 3_600_000L) { compute() }
        if (changed) sig.edit().putString("seguiti", now).apply()
        r
    }

    private fun day(offset: Int): String = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, offset) }.let { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(it.time) }

    private suspend fun compute(): List<CalendarItem> {
        val from = day(-7); val to = day(75); val filmTo = day(180)
        val out = mutableListOf<CalendarItem>()
        val followed = upcoming.followed()
        followed.forEach { t ->
            val a = runCatching { metadata.airing(t.id) }.onFailure { log.w("Calendario", "${t.name}: ${it.message}") }.getOrNull() ?: return@forEach
            log.i("Calendario", "${t.name}: ultimo ${a.last?.date} S${a.last?.season}E${a.last?.episode}, prossimo ${a.next?.date}")
            listOfNotNull(a.last?.season, a.next?.season).distinct().forEach { sn ->
                runCatching { metadata.episodes(t.id, sn) }.getOrDefault(emptyList()).filter { it.airDate.isNotEmpty() && it.airDate in from..to }
                    .forEach { e -> out += CalendarItem(t, e.airDate, e.season, e.number, e.name) }
            }
        }
        val mineMovies = favorites.all().filter { it.type == MediaType.MOVIE }.take(40)
        mineMovies.forEach { m ->
            val d = runCatching { metadata.movieReleaseDate(m.id) }.getOrDefault("")
            if (d.isNotEmpty() && d in from..filmTo) out += CalendarItem(m, d)
        }
        val mineIds = mineMovies.map { it.id }.toSet()
        runCatching { metadata.upcomingMovies() }.getOrDefault(emptyList()).filter { it.second in from..filmTo && it.first.id !in mineIds }
            .forEach { (t, d) -> out += CalendarItem(t, d, mine = false) }
        log.i("Calendario", "${followed.size} serie seguite → ${out.count { it.season >= 0 }} episodi, ${out.count { it.season < 0 }} film nel calendario")
        return out.sortedWith(compareBy<CalendarItem>({ it.date }, { !it.mine }, { it.title.name }))
    }
}
