package it.ron1n.tvos.clips

import it.ron1n.tvos.widgets.Match
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap

/** Gli highlights per la pagina Sport e per le partite finite (ADR 0045), da qualunque [ClipSource]; tenuti in memoria un quarto d'ora. */
class ClipsRepository(private val source: ClipSource) {
    val sourceName get() = source.name

    private val cache = ConcurrentHashMap<String, Pair<Long, List<Clip>>>()

    private suspend fun cached(key: String, load: suspend () -> List<Clip>): List<Clip> {
        cache[key]?.takeIf { System.currentTimeMillis() - it.first < TTL_MS }?.let { return it.second }
        val list = load()
        // Vuoto può essere un errore di rete: si riprova la volta dopo.
        if (list.isNotEmpty()) cache[key] = System.currentTimeMillis() to list
        return list
    }

    private suspend fun latest(code: String): List<Clip> = cached("ultimi:$code") {
        try { source.latest(code) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
    }

    /** Gli ultimi video delle competizioni [codes]: prima quelli delle squadre [teams], poi i più recenti. */
    suspend fun latest(codes: List<String>, teams: List<String>, limit: Int): List<Clip> = coroutineScope {
        codes.map { async { latest(it) } }.awaitAll().flatten().distinctBy { it.id }.filter(ClipMatch::wanted)
            .sortedWith(compareByDescending<Clip> { c -> teams.any { ClipMatch.namesTeam(c.title, it) } }.thenByDescending { it.publishedMs }).take(limit)
    }

    /** Gli highlights di una partita finita: dal canale ufficiale e, se lì non ci sono, dalla ricerca. */
    suspend fun forMatch(m: Match): List<Clip> = ClipMatch.forMatch(m, latest(m.code)).ifEmpty { ClipMatch.forMatch(m, search(query(m))) }.take(MATCH_CLIPS)

    /** Lancia un'eccezione se la fonte non risponde: la pagina di ricerca lo dice. */
    suspend fun search(q: String): List<Clip> = cached("cerca:${q.trim().lowercase()}") { source.search(q.trim()) }

    suspend fun open(id: String): ClipStream? = source.open(id)

    companion object {
        private const val TTL_MS = 15 * 60_000L
        private const val MATCH_CLIPS = 5

        fun query(m: Match) = "${m.home} ${m.away} highlights"
    }
}
