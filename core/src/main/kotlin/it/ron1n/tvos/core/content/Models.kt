package it.ron1n.tvos.core.content

import kotlinx.serialization.Serializable

/** Film o serie. Gli addon Stremio dicono `movie` e `series` (ADR 0016). */
@Serializable
enum class MediaType(val stremio: String, val tmdb: String) {
    MOVIE("movie", "movie"),
    SERIES("series", "tv");

    companion object {
        fun fromStremio(s: String) = entries.firstOrNull { it.stremio == s }
    }
}

/** Un titolo nelle righe e nel banner. [id] è l'identificativo TMDB; [imdbId] c'è solo nei dettagli. */
@Serializable
data class Title(
    val id: Int,
    val type: MediaType,
    val name: String,
    val year: String = "",
    val overview: String = "",
    val poster: String = "",
    val backdrop: String = "",
    val rating: Double = 0.0,
    /** Solo per i titoli che arrivano da un addon (id IMDb): senza [id] il dettaglio li abbina a TMDB. */
    val imdbId: String = "",
)

@Serializable
data class CastMember(val name: String, val role: String = "", val photo: String = "")

@Serializable
data class Episode(
    val season: Int,
    val number: Int,
    val name: String,
    val overview: String = "",
    val still: String = "",
    val runtimeMin: Int = 0,
    /** Voto TMDB dell'episodio (0 = nessuno). */
    val rating: Double = 0.0,
    /** Data di messa in onda, `yyyy-MM-dd`. */
    val airDate: String = "",
    /** L'immagine dell'episodio grande, per lo sfondo del dettaglio. */
    val stillLarge: String = "",
)

/** Un episodio in arrivo o appena uscito di una serie seguita («In arrivo»). [date] è `AAAA-MM-GG`. */
@Serializable
data class AiringEpisode(val season: Int, val episode: Int, val name: String, val date: String)

/** Lo stato di uscita di una serie: ultimo episodio andato in onda e prossimo. */
@Serializable
data class Airing(val last: AiringEpisode? = null, val next: AiringEpisode? = null, val imdbId: String = "")

@Serializable
data class Season(val number: Int, val name: String, val episodeCount: Int = 0, val poster: String = "")

/** Tutto quello che la pagina dettaglio mostra. Gli episodi di una stagione si chiedono a parte. */
@Serializable
data class TitleDetail(
    val title: Title,
    val imdbId: String = "",
    val tagline: String = "",
    val genres: List<String> = emptyList(),
    val runtimeMin: Int = 0,
    val cast: List<CastMember> = emptyList(),
    val seasons: List<Season> = emptyList(),
    /** Il logo del titolo (PNG trasparente), se TMDB ce l'ha. */
    val logo: String = "",
    /** Data di uscita (film) o della prima puntata (serie), `yyyy-MM-dd`. */
    val releaseDate: String = "",
    /** Paesi di produzione (codici ISO, es. "US"). */
    val countries: List<String> = emptyList(),
    /** Regia (film) o ideatori (serie). */
    val directors: List<String> = emptyList(),
    /** Classificazione per età in Italia (es. "VM14", "T"), se c'è; altrimenti quella USA. */
    val certification: String = "",
    /** Chiave YouTube del trailer (prima in italiano, poi in inglese). */
    val trailer: String = "",
    /** Stato di una serie su TMDB: "Returning Series", "Ended", "Canceled"… (vuoto per i film). */
    val status: String = "",
    /** Titoli simili: i consigli di TMDB («recommendations»), o i «similar» se non ce ne sono (come ron1n-tv). */
    val similar: List<Title> = emptyList(),
    /** Il voto IMDb, se la scheda arriva da ron1n Metadata (TMDB non ce l'ha). */
    val imdbRating: String = "",
)
