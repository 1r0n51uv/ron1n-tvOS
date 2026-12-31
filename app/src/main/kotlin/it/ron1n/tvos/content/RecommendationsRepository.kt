package it.ron1n.tvos.content

import android.content.Context
import it.ron1n.tvos.core.content.AddonItem
import it.ron1n.tvos.core.content.StremioAddonClient
import it.ron1n.tvos.core.content.Title
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.widgets.CachedData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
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
            // Usciti dalla Home: non si provano le righe che restano.
            ensureActive()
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
            }.onFailure { log.w("Cataloghi", "${ref.label}: ${it.message}") }.getOrDefault(false) || changed
        }
        changed
    }

    /** Il titolo di una riga come in ron1n-tv («Popolari - Film»); se due addon hanno lo stesso, si aggiunge l'addon. */
    private fun rowTitle(ref: CatalogRef, chosen: List<CatalogRef>): String =
        if (chosen.any { it.key != ref.key && it.title == ref.title }) "${ref.title} · ${ref.addonName}" else ref.title

    /** Gli elementi di una riga come titoli; la locandina viene dall'addon, il dettaglio da TMDB. */
    fun titles(i: Int): List<Title> {
        val saved = slots[i].state.value ?: return emptyList()
        // La Home le chiede tutte a ogni rientro: finché la copia è quella, l'elenco già pronto (e la riga vede subito che è lo stesso).
        ready[i]?.let { (from, list) -> if (from === saved) return list }
        return saved.data.items.filter { it.poster.isNotEmpty() }.map { it.toTitle() }.also { ready[i] = saved to it }
    }
    private val ready = arrayOfNulls<Pair<Any, List<Title>>>(SLOTS)

    /** La copia salvata di un catalogo che è anche una riga della Home; `null` se non c'è. */
    fun saved(key: String): List<Title>? =
        (0 until SLOTS).firstOrNull { sig.getString("slot$it", null) == key }?.let(::titles)?.takeIf { it.isNotEmpty() }

    /** I titoli di tutte le righe in un colpo (i cataloghi assegnati si calcolano una volta sola, non riga per riga). */
    fun allTitles(): List<String> {
        val chosen = assigned()
        val byTitle = chosen.groupingBy { it.title }.eachCount()
        return List(SLOTS) { i ->
            chosen.getOrNull(i)?.let { r -> if ((byTitle[r.title] ?: 0) > 1) "${r.title} · ${r.addonName}" else r.title } ?: slots[i].state.value?.data?.title.orEmpty()
        }
    }

    /** Il titolo si calcola ora dal catalogo assegnato (quello salvato con la riga poteva essere di una versione precedente). */
    fun title(i: Int): String {
        val chosen = assigned()
        return chosen.getOrNull(i)?.let { rowTitle(it, chosen) } ?: slots[i].state.value?.data?.title.orEmpty()
    }

    companion object { const val SLOTS = 60; const val REFRESH_MS = 3 * 3_600_000L }
}
