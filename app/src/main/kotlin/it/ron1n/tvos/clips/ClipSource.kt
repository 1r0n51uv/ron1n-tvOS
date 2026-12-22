package it.ron1n.tvos.clips

import androidx.media3.datasource.DataSource

/** Un video breve (highlights, interviste) di una [ClipSource]. */
data class Clip(
    val id: String,
    val title: String,
    /** Il canale che lo ha pubblicato e il suo id nella fonte. */
    val channel: String,
    val channelId: String,
    val thumb: String,
    /** Quando è uscito, al più tardi; 0 se non si sa. La data vera può essere prima, fino a [slackMs]. */
    val publishedMs: Long,
    val slackMs: Long = 0,
    val seconds: Int? = null,
    /** Pubblicato dal canale ufficiale di una competizione. */
    val official: Boolean = false,
)

/** Gli indirizzi da riprodurre di un [Clip] (audio a parte, se la fonte li divide) e come leggerli. */
class ClipStream(val videoUrl: String, val audioUrl: String?, val data: DataSource.Factory)

/**
 * Da dove arrivano i video della pagina Sport (ADR 0045). Il resto dell'app conosce solo questa interfaccia: per cambiare fonte se ne
 * scrive un'altra e la si mette al posto di [YouTubeClips] in `AppModule`.
 */
interface ClipSource {
    /** Il nome mostrato all'utente. */
    val name: String

    /** Gli ultimi video ufficiali di una competizione (codice ESPN); vuoto se la fonte non ne ha. */
    suspend fun latest(code: String): List<Clip>

    suspend fun search(query: String): List<Clip>

    /** Gli indirizzi di un video, chiesti solo quando lo si apre (scadono); null se non si può riprodurre. */
    suspend fun open(id: String): ClipStream?
}
