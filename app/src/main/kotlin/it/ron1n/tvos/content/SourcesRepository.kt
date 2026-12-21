package it.ron1n.tvos.content

import it.ron1n.tvos.core.content.AddonStream
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.plugins.PluginManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

/**
 * Le fonti di un titolo da tutte le parti (ADR 0018): addon Stremio e plugin insieme, nella
 * stessa lista che si riempie man mano.
 */
class SourcesRepository(private val addons: AddonRepository, private val plugins: PluginManager, private val iptv: it.ron1n.tvos.iptv.IptvRepository) {

    /** Aggiunge un indirizzo: se è un repository di plugin come tale, altrimenti come addon Stremio. */
    suspend fun add(url: String): Result<String> {
        val repo = plugins.addRepo(url)
        if (repo.isSuccess) return Result.success(repo.getOrThrow().name)
        return addons.add(url).map { it.name }
    }

    fun remove(url: String) { addons.remove(url); plugins.removeRepo(url) }

    /** Nessun addon acceso dà fonti e nessun plugin è acceso, ma c'è l'IPTV: le fonti sono solo quelle On Demand del provider. */
    fun onlyIptv(): Boolean = iptv.account() != null && addons.installed().none { it.provides("stream") } && plugins.scrapers().isEmpty()

    /** Le fonti On Demand del provider IPTV per un film o un episodio. */
    suspend fun iptvVod(tmdbId: Int, title: String, year: String, series: Boolean, season: Int?, episode: Int?, absolute: Int?): List<AddonStream> =
        if (title.isEmpty()) emptyList() else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { iptv.vod(tmdbId, title, year, series, season, episode, absolute) }

    /**
     * [videoId] è per gli addon (`tt123` o `tt123:1:2`); [tmdbId], [season] ed [episode] per i plugin.
     */
    fun streams(type: MediaType, videoId: String, tmdbId: Int, season: Int?, episode: Int?, title: String = "", year: String = "", absolute: Int? = null, only: String? = null): Flow<List<AddonStream>> = channelFlow {
        val parts = arrayOf(emptyList<AddonStream>(), emptyList<AddonStream>(), emptyList<AddonStream>())
        val lock = Any()
        fun publish(i: Int, list: List<AddonStream>) {
            val merged = synchronized(lock) { parts[i] = list; parts.flatMap { it } }
            trySend(merged)
        }
        val a = launch { if (videoId.isNotEmpty()) addons.streams(type, videoId, only).collect { publish(0, it) } }
        val p = launch {
            if (tmdbId > 0) plugins.streams(if (type == MediaType.MOVIE) "movie" else "tv", tmdbId.toString(), season, episode, only).collect { publish(1, it) }
        }
        // VOD del provider IPTV (ADR 0023): per id TMDB o titolo e anno, accanto ad addon e plugin.
        val v = launch {
            if (iptv.account() != null && title.isNotEmpty() && (only == null || only.contains("On Demand", true))) publish(2, iptv.vod(tmdbId, title, year, type == MediaType.SERIES, season, episode, absolute))
        }
        a.join(); p.join(); v.join()
    }
}
