package it.ron1n.tvos.core.content

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeToSequence
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Dall'id IMDb di un anime alle sue voci MyAnimeList (ADR 0052), dall'elenco di Fribb/anime-lists. Si scarica intero (1,3 MB
 * compressi) solo quando serve, se ne tiene in [file] la parte utile e si rinnova ogni [MAX_AGE_MS]. Se il rinnovo non riesce
 * resta quello di prima.
 */
class AnimeIds(private val http: OkHttpClient, private val json: Json, private val file: File, private val log: (String) -> Unit = {}, private val now: () -> Long = System::currentTimeMillis) {
    /** Una voce MyAnimeList: la [season] di TMDB in cui sta (null: tutta la serie, numerata di seguito) e dopo quanti episodi inizia. */
    data class Entry(val mal: Int, val season: Int?, val offset: Int, val tv: Boolean, val tmdbId: Int)

    private val lock = Mutex()
    private var byImdb: Map<String, List<Entry>> = emptyMap()
    private var loadedAt = 0L

    /** Le voci di [imdbId]; vuoto se non è un anime. Fa rete e disco: non dal thread principale. */
    suspend fun of(imdbId: String): List<Entry> = lock.withLock {
        if (byImdb.isEmpty() && file.exists()) runCatching { byImdb = read(file); loadedAt = file.lastModified() }.onFailure { log("elenco degli anime illeggibile: ${it.message}") }
        if (byImdb.isEmpty() || now() - loadedAt > MAX_AGE_MS) {
            try {
                byImdb = download(); loadedAt = now()
                runCatching { save(byImdb) }.onFailure { log("elenco degli anime non salvato: ${it.message}") }
            } catch (e: Exception) {
                if (byImdb.isEmpty()) throw e
                log("elenco degli anime non rinnovato: ${e.message}")
            }
        }
        byImdb[imdbId].orEmpty()
    }

    private fun download(): Map<String, List<Entry>> = http.newCall(Request.Builder().url(URL).header("User-Agent", "ron1n-tvOS").build()).execute().use { r ->
        if (!r.isSuccessful) throw IOException("elenco degli anime: HTTP ${r.code}")
        // Un elenco vuoto non è una risposta: è così che erano spariti i riassunti.
        parse(json, r.body!!.byteStream()).ifEmpty { throw IOException("elenco degli anime vuoto") }
    }

    private fun save(map: Map<String, List<Entry>>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.bufferedWriter().use { w ->
            map.forEach { (imdb, l) -> l.forEach { w.write("$imdb\t${it.mal}\t${it.season ?: ""}\t${it.offset}\t${it.tv}\t${it.tmdbId}\n") } }
        }
        if (!tmp.renameTo(file)) throw IOException("file non sostituito")
        file.setLastModified(loadedAt)
    }

    companion object {
        const val URL = "https://raw.githubusercontent.com/Fribb/anime-lists/master/anime-list-full.json"
        const val MAX_AGE_MS = 7 * 86_400_000L

        private fun read(f: File) = f.useLines { lines ->
            lines.map { it.split('\t') }.filter { it.size == 6 }.groupBy({ it[0] }) { Entry(it[1].toInt(), it[2].toIntOrNull(), it[3].toInt(), it[4].toBoolean(), it[5].toInt()) }
        }

        private fun JsonObject.obj(k: String) = this[k] as? JsonObject
        private fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull

        /** Una voce alla volta: intero, l'elenco occuperebbe troppa memoria su un TV box. */
        @OptIn(ExperimentalSerializationApi::class)
        fun parse(json: Json, input: InputStream): Map<String, List<Entry>> {
            val out = HashMap<String, MutableList<Entry>>()
            json.decodeToSequence(input, JsonElement.serializer(), DecodeSequenceMode.ARRAY_WRAPPED).forEach { e ->
                val o = e as? JsonObject ?: return@forEach
                val mal = o.int("mal_id") ?: return@forEach
                // Un tempo l'id era un testo, ora è un elenco.
                val imdb = when (val i = o["imdb_id"]) { is JsonArray -> i.toList(); null -> emptyList(); else -> listOf(i) }
                val season = o.obj("season")
                // Senza la stagione di TMDB vale quella di TheTVDB solo per riconoscere gli speciali.
                val entry = Entry(mal, season?.int("tmdb") ?: season?.int("tvdb")?.takeIf { it == 0 }, o.obj("episode_offset")?.let { it.int("tmdb") ?: it.int("tvdb") } ?: 0,
                    (o["type"] as? JsonPrimitive)?.contentOrNull == "TV", o.obj("themoviedb_id")?.int("tv") ?: 0)
                imdb.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.forEach { out.getOrPut(it) { mutableListOf() } += entry }
            }
            return out
        }

        /**
         * La voce di un episodio e il suo numero lì dentro, se la stagione ha una voce sua: di più voci nella stessa stagione vale
         * l'ultima già iniziata (Attack on Titan 3, seconda parte). Null se la serie ha una voce sola: vedi [whole].
         */
        fun inSeason(entries: List<Entry>, season: Int, episode: Int): Pair<Entry, Int>? = entries.filter { it.season == season && episode > it.offset }
            .maxWithOrNull(compareBy({ it.offset }, { it.tv }))?.let { it to episode - it.offset }

        /** La voce che copre tutta la serie, senza contare gli speciali con lo stesso id IMDb (Naruto). */
        fun whole(entries: List<Entry>): Entry? {
            val l = entries.filter { it.season != 0 }
            return l.singleOrNull() ?: l.filter { it.season == null && it.offset == 0 }.let { n -> n.singleOrNull() ?: n.singleOrNull { it.tv } }
        }
    }
}
