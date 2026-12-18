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
 * Le righe di cataloghi degli addon sulla home (come Nuvio): i cataloghi accesi in [CatalogRows], uno per riga
 * (fino a [SLOTS]), con copia su disco. Le righe si chiamano ancora «consigli» per le posizioni (REC1…) nella home.
 */
class RecommendationsRepository(
    private val context: Context,
    private val addons: AddonRepository,
    private val client: StremioAddonClient,
    private val log: RotatingLog,
    private val rows: CatalogRows,
    json: Json,
) {
    private val sig = context.getSharedPreferences("catalogi_home_cache", Context.MODE_PRIVATE)
    val slots = List(SLOTS) { i ->
        CachedData(File(context.filesDir, "content/consigli-$i.json"), RecSlot.serializer(), json)
    }

    /** Il catalogo assegnato a ogni riga (vuoto oltre i cataloghi accesi). */
    private fun assigned(): List<CatalogRef> = rows.enabled().take(SLOTS)

    suspend fun refresh(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        val chosen = assigned()
        // Per capire cosa c'è e cosa è acceso (es. se i consigli di Recommendr non compaiono).
        log.i("Cataloghi", "addon attivi: ${addons.installed().joinToString { it.name + "(" + it.catalogs.size + ")" }}; cataloghi disponibili ${rows.available().size}, accesi: ${chosen.joinToString { it.label }}")
        val manifests = addons.installed().associateBy { it.baseUrl }
        var changed = false
        for (i in 0 until SLOTS) {
            val ref = chosen.getOrNull(i)
            if (ref == null) {
                if (slots[i].state.value != null) { slots[i].clear(); sig.edit().remove("slot$i").apply(); changed = true }
                continue
            }
            val addon = manifests[ref.addonBase] ?: continue
            // Cambiato il catalogo di questa riga: si ricarica subito.
            val moved = sig.getString("slot$i", null) != ref.key
            changed = runCatching {
                slots[i].refreshIfOlder(if (force || moved) 0 else REFRESH_MS) {
                    RecSlot(rowTitle(ref, chosen), client.catalog(addon, ref.type, ref.id))
                }.also { if (it) sig.edit().putString("slot$i", ref.key).apply() }
            }.onFailure { log.w("Cataloghi", "${ref.key}: ${it.message}") }.getOrDefault(false) || changed
        }
        changed
    }

    /**
     * Il titolo di una riga. Due cataloghi con lo stesso nome si distinguono con l'addon o, se l'addon è lo stesso (es. «New» di
     * Cinemeta per film e per serie), col tipo: prima comparivano due righe «New · Cinemeta» uguali.
     */
    private fun rowTitle(ref: CatalogRef, chosen: List<CatalogRef>): String {
        val name = ref.name.ifEmpty { ref.id }
        val same = chosen.filter { it.name == ref.name && it.key != ref.key }
        if (same.isEmpty()) return name
        val kind = when (ref.type) { "movie" -> context.getString(it.ron1n.tvos.R.string.kind_movie); "series" -> context.getString(it.ron1n.tvos.R.string.kind_series); else -> ref.type }
        return if (same.any { it.addonName == ref.addonName }) "$name · $kind" else "$name · ${ref.addonName}"
    }

    /** Gli elementi di una riga come titoli; la locandina viene dall'addon, il dettaglio da TMDB. */
    fun titles(i: Int): List<Title> = slots[i].state.value?.data?.items.orEmpty().filter { it.poster.isNotEmpty() }.map {
        Title(id = 0, type = it.type, name = it.name, year = it.year, poster = it.poster, backdrop = it.background, imdbId = it.id)
    }

    fun title(i: Int): String = slots[i].state.value?.data?.title.orEmpty()

    companion object { const val SLOTS = 12; const val REFRESH_MS = 3 * 3_600_000L }
}
