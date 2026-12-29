package it.ron1n.tvos.content

import android.content.Context
import it.ron1n.tvos.core.content.Episode
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.MetadataClient
import it.ron1n.tvos.core.content.Title
import it.ron1n.tvos.core.content.TitleDetail
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.widgets.CachedData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * I contenuti della home (ADR 0016): film e serie in tendenza da ron1n Metadata (o TMDB, ADR 0050), con copia su disco come i
 * widget (ADR 0015): la home mostra subito l'ultima copia e la rete rinfresca dopo.
 */
class ContentRepository(private val context: Context, val metadata: MetadataClient, private val json: Json, private val log: RotatingLog) {
    private fun cache(name: String) = CachedData(File(context.filesDir, "content/$name.json"), ListSerializer(Title.serializer()), json)

    val movies = cache("film-tendenza")
    val series = cache("serie-tendenza")

    /** Rinfresca le righe se hanno più di [REFRESH_MS]. Senza una fonte non fa nulla. */
    suspend fun refresh(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (!metadata.enabled) return@withContext false
        val age = if (force) 0 else REFRESH_MS
        val a = movies.refreshIfOlder(age) { metadata.trending(MediaType.MOVIE) }
        val b = series.refreshIfOlder(age) { metadata.trending(MediaType.SERIES) }
        a || b
    }

    suspend fun warmUp() { if (metadata.enabled) runCatching { metadata.warmUp() } }

    /** I titoli del banner: i più in vista tra film e serie, in alternanza, solo con sfondo. */
    fun banner(): List<Title> {
        val m = movies.state.value?.data.orEmpty().filter { it.backdrop.isNotEmpty() }
        val s = series.state.value?.data.orEmpty().filter { it.backdrop.isNotEmpty() }
        return m.zip(s).flatMap { listOf(it.first, it.second) }.take(BANNER_SIZE)
    }

    /** Gli ultimi dettagli letti: lo sfondo della home li chiede a ogni spostamento del focus. */
    private val details = object : LinkedHashMap<String, TitleDetail>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TitleDetail>?) = size > 80
    }

    fun cachedDetail(type: MediaType, id: Int): TitleDetail? = synchronized(details) { details["$type:$id"] }

    suspend fun detail(type: MediaType, id: Int): TitleDetail {
        cachedDetail(type, id)?.let { return it }
        return timed("dettaglio $type $id") { metadata.detail(type, id) }.also { synchronized(details) { details["$type:$id"] = it } }
    }
    private val episodeCache = HashMap<String, List<Episode>>()

    suspend fun episodes(tvId: Int, season: Int): List<Episode> =
        synchronized(episodeCache) { episodeCache["$tvId:$season"] } ?: timed("episodi $tvId S$season") { metadata.episodes(tvId, season) }.also { list -> synchronized(episodeCache) { episodeCache["$tvId:$season"] = list } }

    /**
     * L'episodio dopo [episode] guardando gli episodi veri della stagione: i numeri non sono sempre 1…N (One Piece su TMDB ha la stagione 7
     * numerata 196–228), quindi contare gli episodi dava la stagione dopo troppo presto. Salta quelli non ancora usciti; a fine stagione
     * parte dal primo episodio della successiva. Se gli episodi non si leggono, ripiega sul conteggio.
     */
    suspend fun nextEpisode(tvId: Int, season: Int, episode: Int, seasons: List<it.ron1n.tvos.core.content.Season>): Pair<Int, Int>? {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        fun aired(e: Episode) = e.airDate.isEmpty() || e.airDate <= today
        val here = runCatching { episodes(tvId, season) }.getOrNull().orEmpty()
        if (here.isEmpty()) return it.ron1n.tvos.core.content.NextEpisode.after(season, episode, seasons)
        here.filter { it.number > episode }.minByOrNull { it.number }?.let { return if (aired(it)) season to it.number else null }
        for (s in seasons.filter { it.number > season && it.episodeCount > 0 }.sortedBy { it.number }) {
            val first = runCatching { episodes(tvId, s.number) }.getOrNull().orEmpty().minByOrNull { it.number } ?: continue
            return if (aired(first)) s.number to first.number else null
        }
        return null
    }

    /** Tempi di rete nel log: sulla TV le richieste a TMDB possono essere lente (DNS, IPv6). */
    private suspend fun <T> timed(what: String, block: suspend () -> T): T {
        val t0 = System.currentTimeMillis()
        return try { block().also { log.i("Contenuti", "$what: ${System.currentTimeMillis() - t0} ms") } }
        catch (e: Exception) { log.w("Contenuti", "$what: errore dopo ${System.currentTimeMillis() - t0} ms: ${e.message}"); throw e }
    }

    companion object {
        const val REFRESH_MS = 6 * 3_600_000L
        const val BANNER_SIZE = 6
    }
}
