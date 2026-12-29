package it.ron1n.tvos.content

import android.content.Context
import it.ron1n.tvos.R
import it.ron1n.tvos.core.content.AddonStream
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.PlayingSource
import it.ron1n.tvos.core.content.SourcesUpdate
import it.ron1n.tvos.core.content.StreamRank
import it.ron1n.tvos.core.content.StreamSize
import it.ron1n.tvos.player.WatchEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/** Il titolo (film o episodio) di cui si cercano le fonti. */
data class SourcesQuery(val type: MediaType, val videoId: String, val tmdbId: Int, val season: Int?, val episode: Int?, val show: String, val year: String)

/** Ricerca e ordine delle fonti, uguali nella selezione a tutto schermo ([SourcesActivity]) e nel pannello del player. */
class SourcesSearch(private val addons: AddonRepository, private val sources: SourcesRepository, private val content: ContentRepository) {

    /** L'elenco che si riempie man mano, già ordinato (ADR 0022). [only]: solo quel fornitore. */
    fun streams(q: SourcesQuery, only: String? = null): Flow<List<AddonStream>> = updates(q, only).map { it.streams }

    /** I fornitori che verranno interrogati, da mostrare subito in caricamento. */
    fun providers(q: SourcesQuery): List<String> = sources.providers(q.type, q.videoId, q.tmdbId, q.show)

    /** Come [streams], e in più chi deve ancora rispondere. */
    fun updates(q: SourcesQuery, only: String? = null): Flow<SourcesUpdate> = flow {
        addons.refresh()
        val detail = content.cachedDetail(q.type, q.tmdbId)
        // Numero assoluto dell'episodio (serie lunghe: i provider On Demand lo usano al posto di stagione + episodio).
        val absolute = if (q.season != null && q.episode != null) detail?.seasons?.filter { it.number in 1 until q.season }?.sumOf { it.episodeCount }?.plus(q.episode) else null
        emitAll(sources.updates(q.type, q.videoId, q.tmdbId, q.season, q.episode, q.show, q.year.ifEmpty { detail?.title?.year.orEmpty() }, absolute, only).map { it.copy(streams = StreamRank.sorted(it.streams)) })
    }

    companion object {
        /** La sorgente predefinita ([def]) prima di tutte; l'ordine delle altre resta. */
        fun defaultFirst(list: List<AddonStream>, def: String?): List<AddonStream> =
            if (def == null) list else list.filter { it.addon == def } + list.filter { it.addon != def }

        /** La fonte di [provider] che parte da sola: la migliore con un indirizzo diretto, altrimenti il suo torrent migliore. */
        fun autoPick(sorted: List<AddonStream>, provider: String): AddonStream? {
            val own = sorted.filter { it.addon == provider && StreamRank.playable(it) }
            return own.firstOrNull { !StreamRank.isTorrent(it) } ?: own.firstOrNull()
        }

        /**
         * L'ultima fonte usata ([last]) tra quelle appena cercate dal suo fornitore: proprio quella se c'è ancora (anche con un indirizzo
         * nuovo), altrimenti (un altro episodio, o tolta) la migliore dello stesso genere, torrent o diretta, con la stessa qualità se c'è.
         */
        fun lastPick(sorted: List<AddonStream>, last: WatchEntry): AddonStream? {
            val own = sorted.filter { it.addon == last.addon && StreamRank.playable(it) }
            PlayingSource(last.addon, last.url, last.infoHash, last.fileIdx, last.label).find(own)?.let { return it }
            val torrent = last.infoHash.isNotEmpty()
            val same = own.filter { StreamRank.isTorrent(it) == torrent }
            return same.firstOrNull { StreamRank.quality(it).name == last.quality } ?: same.firstOrNull() ?: autoPick(own, last.addon)
        }

        /** «4K · ITA · Torrent». */
        fun badges(c: Context, s: AddonStream): String = listOfNotNull(StreamRank.quality(s).label.ifEmpty { null },
            if (StreamRank.italian(s)) "ITA" else null, if (!StreamRank.playable(s)) c.getString(R.string.sources_torrent) else null).joinToString("  ·  ")

        fun size(s: AddonStream): String = StreamSize.label(s)

        /** Le righe della descrizione, senza vuote né ripetute (alcuni addon ripetono la stessa informazione). */
        fun details(s: AddonStream): String = s.title.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")

        fun keyOf(s: AddonStream) = "${s.addon}|${s.name}|${s.title}|${s.url}|${s.infoHash}|${s.fileIdx}"
    }
}
