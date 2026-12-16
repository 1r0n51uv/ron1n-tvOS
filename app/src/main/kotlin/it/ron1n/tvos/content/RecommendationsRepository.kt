package it.ron1n.tvos.content

import android.content.Context
import it.ron1n.tvos.core.content.AddonItem
import it.ron1n.tvos.core.content.StremioAddonClient
import it.ron1n.tvos.core.content.Title
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.widgets.CachedData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Una riga della home data da un addon di consigli: titolo del catalogo e i suoi elementi. */
@Serializable
data class RecSlot(val title: String, val items: List<AddonItem>)

/**
 * Righe di consigli da addon come Recommendr (ADR 0016): un catalogo «Per te» e i primi cataloghi
 * tematici, con copia su disco. Servono gli addon con cataloghi di tipo `recommendr`.
 */
class RecommendationsRepository(
    context: Context,
    private val addons: AddonRepository,
    private val client: StremioAddonClient,
    private val log: RotatingLog,
    json: Json,
) {
    val slots = List(SLOTS) { i ->
        CachedData(File(context.filesDir, "content/consigli-$i.json"), RecSlot.serializer(), json)
    }

    suspend fun refresh(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        val addon = addons.installed().firstOrNull { m -> m.catalogs.any { it.type == "recommendr" } } ?: return@withContext false
        val cats = addon.catalogs.filter { it.type == "recommendr" }
        // Primo «Per te», poi i cataloghi tematici nell'ordine dell'addon.
        val chosen = (cats.filter { it.id == "for-you" } + cats.filter { it.id.startsWith("row-") }).take(SLOTS)
        var changed = false
        chosen.forEachIndexed { i, cat ->
            changed = runCatching {
                slots[i].refreshIfOlder(if (force) 0 else REFRESH_MS) { RecSlot(cat.name, client.catalog(addon, cat.type, cat.id)) }
            }.onFailure { log.w("Consigli", "${cat.id}: ${it.message}") }.getOrDefault(false) || changed
        }
        changed
    }

    /** Gli elementi di una riga come titoli; la locandina viene dall'addon, il dettaglio da TMDB. */
    fun titles(i: Int): List<Title> = slots[i].state.value?.data?.items.orEmpty().filter { it.poster.isNotEmpty() }.map {
        Title(id = 0, type = it.type, name = it.name, year = it.year, poster = it.poster, backdrop = it.background, imdbId = it.id)
    }

    fun title(i: Int): String = slots[i].state.value?.data?.title.orEmpty()

    companion object { const val SLOTS = 4; const val REFRESH_MS = 3 * 3_600_000L }
}
