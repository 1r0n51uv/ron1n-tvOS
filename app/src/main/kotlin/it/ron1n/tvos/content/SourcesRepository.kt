package it.ron1n.tvos.content

import it.ron1n.tvos.core.content.AddonStream
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.SourcesProgress
import it.ron1n.tvos.core.content.SourcesUpdate
import it.ron1n.tvos.plugins.PluginManager
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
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

    private fun mediaType(type: MediaType) = if (type == MediaType.MOVIE) "movie" else "tv"

    /** Chi verrà interrogato, per gruppo: addon, plugin, On Demand del provider IPTV. Si sa subito, prima di chiedere. */
    private fun groups(type: MediaType, videoId: String, tmdbId: Int, title: String, only: String?): List<List<String>> = listOf(
        if (videoId.isNotEmpty()) addons.streamProviders(type, only) else emptyList(),
        if (tmdbId > 0) plugins.streamProviders(mediaType(type), only) else emptyList(),
        if (iptv.account() != null && title.isNotEmpty() && (only == null || only.contains(ON_DEMAND, true))) listOf(ON_DEMAND) else emptyList(),
    )

    /** I fornitori di fonti per questo titolo, nell'ordine in cui si mostrano. */
    fun providers(type: MediaType, videoId: String, tmdbId: Int, title: String): List<String> = groups(type, videoId, tmdbId, title, null).flatten().distinct()

    /** Le fonti che arrivano man mano, senza dire chi manca (vedi [updates]). */
    fun streams(type: MediaType, videoId: String, tmdbId: Int, season: Int?, episode: Int?, title: String = "", year: String = "", absolute: Int? = null, only: String? = null): Flow<List<AddonStream>> =
        updates(type, videoId, tmdbId, season, episode, title, year, absolute, only).map { it.streams }

    /**
     * Le fonti trovate e chi deve ancora rispondere, a ogni risposta. [videoId] è per gli addon (`tt123` o `tt123:1:2`);
     * [tmdbId], [season] ed [episode] per i plugin.
     */
    fun updates(type: MediaType, videoId: String, tmdbId: Int, season: Int?, episode: Int?, title: String = "", year: String = "", absolute: Int? = null, only: String? = null): Flow<SourcesUpdate> = channelFlow {
        val asked = groups(type, videoId, tmdbId, title, only)
        val progress = SourcesProgress(asked)
        val lock = Any()
        // L'elenco e l'invio insieme: due risposte nello stesso istante non arrivano scambiate.
        fun answer(group: Int, name: String, found: List<AddonStream>) { synchronized(lock) { trySend(progress.answer(group, name, found)) } }
        trySend(progress.now())
        if (asked[0].isNotEmpty()) launch { addons.streams(type, videoId, only) { n, found -> answer(0, n, found) }.collect() }
        if (asked[1].isNotEmpty()) launch { plugins.streams(mediaType(type), tmdbId.toString(), season, episode, only) { n, found -> answer(1, n, found) }.collect() }
        // VOD del provider IPTV (ADR 0023): per id TMDB o titolo e anno, accanto ad addon e plugin.
        if (asked[2].isNotEmpty()) launch { answer(2, ON_DEMAND, iptv.vod(tmdbId, title, year, type == MediaType.SERIES, season, episode, absolute)) }
    }.buffer(Channel.UNLIMITED)

    private companion object {
        /** Il fornitore scritto nelle fonti del provider IPTV (vedi XtreamClient). */
        const val ON_DEMAND = "On Demand"
    }
}
