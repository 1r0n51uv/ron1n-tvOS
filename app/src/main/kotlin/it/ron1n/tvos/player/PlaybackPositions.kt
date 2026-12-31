package it.ron1n.tvos.player

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Dove sei arrivato in un titolo e come riprenderlo: serve a «Continua a guardare» (ADR 0024). */
@Serializable
data class WatchEntry(
    /** `tt123` per un film, `tt123:1:2` per un episodio. */
    val key: String,
    val title: String,
    val type: String = "MOVIE",
    val tmdbId: Int = 0,
    val show: String = "",
    val season: Int = -1,
    val episode: Int = -1,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val savedAt: Long = 0,
    val backdrop: String = "",
    /** L'ultima fonte: «Riprendi» parte subito da qui; se non va più si ripiega sulla lista delle fonti. */
    val url: String = "",
    val headers: Map<String, String> = emptyMap(),
    val addon: String = "",
    val quality: String = "",
    /** Per ritrovare la stessa fonte cercandola di nuovo (indirizzo scaduto, torrent): vedi [it.ron1n.tvos.core.content.PlayingSource]. */
    val infoHash: String = "",
    val fileIdx: Int? = null,
    val label: String = "",
) {
    val fraction: Float get() = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f
    val isEpisode get() = season >= 0 && episode >= 0
    val minutesLeft get() = ((durationMs - positionMs) / 60_000).toInt().coerceAtLeast(1)

    /** Per passarla da una schermata all'altra. */
    fun toText(): String = JSON.encodeToString(serializer(), this)

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true }
        fun fromText(text: String?): WatchEntry? = if (text.isNullOrEmpty()) null else runCatching { JSON.decodeFromString(serializer(), text) }.getOrNull()
    }
}

/**
 * Le posizioni, in un solo JSON nelle preferenze. Regole di ADR 0024: entra in «Continua a guardare»
 * dopo 2 minuti, esce oltre il 90%; per le serie finite si propone l'episodio dopo.
 */
class PlaybackPositions(context: Context, private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true }) {
    private val prefs = context.getSharedPreferences("continua", Context.MODE_PRIVATE)
    private val serializer = ListSerializer(WatchEntry.serializer())

    /** L'ultima lista letta col testo da cui viene: finché il testo salvato è lo stesso non si decodifica di nuovo (prima a ogni get). */
    @Volatile private var cached: Pair<String, List<WatchEntry>>? = null

    private fun read(): List<WatchEntry> {
        val raw = prefs.getString("lista", "[]").orEmpty()
        cached?.let { (r, l) -> if (r === raw || r == raw) return l }
        val l = runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
        cached = raw to l
        return l
    }
    private fun write(l: List<WatchEntry>) {
        val sorted = l.sortedByDescending { it.savedAt }.take(MAX)
        val raw = json.encodeToString(serializer, sorted)
        cached = raw to sorted
        prefs.edit().putString("lista", raw).apply()
    }

    fun save(e: WatchEntry) {
        if (e.key.isEmpty() || e.durationMs <= 0) return
        write(read().filterNot { it.key == e.key } + e.copy(savedAt = System.currentTimeMillis()))
        // Finito: anche tra i «visti», che non hanno limite. Prima restava solo nella lista di 60 voci e, uscito da lì, l'episodio tornava «da vedere».
        if (finished(e)) markSeen(listOf(e.key))
    }

    /** Come [save] ma tenendo il momento dato (le voci che arrivano da Nuvio hanno il loro). */
    fun saveRaw(e: WatchEntry) {
        if (e.key.isEmpty()) return
        write(read().filterNot { it.key == e.key } + e)
        if (e.durationMs > 0 && finished(e)) markSeen(listOf(e.key))
    }

    fun get(key: String): WatchEntry? = read().firstOrNull { it.key == key }

    /** Da dove si è guardato [e] l'ultima volta (vedi [lastSource]). */
    fun lastSource(e: WatchEntry): WatchEntry? = lastSource(e, all())

    /** Gli episodi visti a mano: un insieme a parte senza limite (la lista sopra tiene solo le ultime 60 voci, e One Piece ne ha centinaia). */
    private val seen = context.getSharedPreferences("visti", Context.MODE_PRIVATE)
    private fun seenSet(): Set<String> = seen.getStringSet("chiavi", emptySet()).orEmpty()

    fun isWatched(key: String) = key in seenSet() || get(key)?.let { it.durationMs > 0 && it.fraction >= 0.9f } == true

    /** Segna visti molti episodi in una volta, senza toccare «Continua a guardare». */
    fun markSeen(keys: Collection<String>) { seen.edit().putStringSet("chiavi", seenSet() + keys).apply() }

    /** Segna visto (come l'occhio di Nuvio): una voce finita, senza fonte. */
    fun markWatched(key: String, title: String, type: String, tmdbId: Int, show: String = "", season: Int = -1, episode: Int = -1, backdrop: String = "") {
        save(WatchEntry(key = key, title = title, type = type, tmdbId = tmdbId, show = show, season = season, episode = episode, positionMs = 1, durationMs = 1, backdrop = backdrop))
    }
    /** «Rimuovi da Continua a guardare»: la serie (o il film) sparisce dalla riga finché non la si guarda di nuovo; i «visti» restano. */
    private val hidden = context.getSharedPreferences("continua_nascosti", Context.MODE_PRIVATE)
    private fun showId(e: WatchEntry) = if (e.isEpisode) e.key.substringBefore(':') else e.key
    fun dismiss(e: WatchEntry) { hidden.edit().putLong(showId(e), System.currentTimeMillis()).apply() }
    fun isDismissed(e: WatchEntry) = hidden.getLong(showId(e), 0L) >= e.savedAt && hidden.contains(showId(e))
    fun all(): List<WatchEntry> = read().sortedByDescending { it.savedAt }
    /** «Rimuovi da Continua a guardare»: la voce esce dalla lista ma, se era finita, resta tra i «visti» (prima [forget] la toglieva anche da lì). */
    fun removeFromContinue(key: String) {
        get(key)?.takeIf { finished(it) && it.durationMs > 0 }?.let { markSeen(listOf(key)) }
        write(read().filterNot { it.key == key })
    }

    fun forget(key: String) { write(read().filterNot { it.key == key }); if (key in seenSet()) seen.edit().putStringSet("chiavi", seenSet() - key).apply() }
    fun export(): String = json.encodeToString(serializer, read())
    fun import(text: String) { runCatching { write(json.decodeFromString(serializer, text) + read()) } }

    companion object {
        const val MAX = 60
        /** Come Nuvio: in sospeso appena c'è un progresso (nessuna soglia minima) e non è finito (90%). */
        fun resumable(e: WatchEntry) = e.positionMs > 1 && e.durationMs > 1 && e.fraction < 0.9f
        fun finished(e: WatchEntry) = e.fraction >= 0.9f

        /**
         * Da dove riprendere il titolo [imdbId] in [all] (dalla più nuova), anche se in «Continua a guardare» non c'è. Conta solo l'ultima
         * visione: se è finita è null, e non si torna a un episodio lasciato a metà prima.
         */
        fun resumeFor(imdbId: String, all: List<WatchEntry>): WatchEntry? = all.firstOrNull { it.key.substringBefore(':') == imdbId }?.takeIf(::resumable)

        /**
         * La voce con l'ultima fonte usata per [e]: lei stessa, o la più recente dello stesso titolo in [all] (dalla più nuova) quando non
         * ha una fonte: un episodio mai aperto qui, segnato visto a mano o arrivato da Nuvio. Null se il titolo non è mai partito da questa TV.
         */
        fun lastSource(e: WatchEntry, all: List<WatchEntry>): WatchEntry? {
            if (e.addon.isNotEmpty()) return e
            val id = e.key.substringBefore(':')
            return all.firstOrNull { it.addon.isNotEmpty() && it.type == e.type && (if (e.tmdbId > 0 && it.tmdbId > 0) it.tmdbId == e.tmdbId else it.key.substringBefore(':') == id) }
        }

        /**
         * Il punto da salvare: nel finale ([inEnd]: dai titoli di coda, o negli ultimi minuti se non si conoscono) la visione conta come
         * finita e si salva la fine. Prima valeva solo il 90%: con titoli di coda lunghi (o la sigla finale e l'anteprima degli anime) chi
         * passava al prossimo episodio o usciva ai titoli lasciava l'episodio «da vedere», qui e su Nuvio.
         */
        fun savedPosition(posMs: Long, durMs: Long, inEnd: Boolean): Long = if (inEnd && durMs > 0) durMs else posMs
    }
}
