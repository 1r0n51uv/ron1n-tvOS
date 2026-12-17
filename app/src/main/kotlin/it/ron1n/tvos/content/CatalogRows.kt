package it.ron1n.tvos.content

import android.content.Context

/** Un catalogo di un addon che può essere una riga della home. [key] lo identifica in modo stabile (addon + tipo + id). */
data class CatalogRef(val addonBase: String, val addonName: String, val type: String, val id: String, val name: String) {
    val key get() = "$addonBase|$type|$id"
    /** Come si legge nell'elenco: «Nome · Addon · tipo». */
    val label get() = listOf(name.ifEmpty { id }, addonName, type).filter { it.isNotEmpty() }.joinToString("  ·  ")
}

/**
 * Le righe della home date dai cataloghi degli addon installati (come Nuvio): ogni catalogo di ogni addon
 * attivo è una riga, che si accende, si spegne e si riordina dalle Impostazioni. Finché non si sceglie nulla
 * sono accese le prime [DEFAULT_ON] (Nuvio non sincronizza quali cataloghi sono visibili sulla home).
 * Restano fuori i cataloghi che chiedono un parametro (la ricerca).
 */
class CatalogRows(context: Context, private val addons: AddonRepository) {
    private val prefs = context.getSharedPreferences("catalogi_home", Context.MODE_PRIVATE)

    /** I cataloghi dei consigli (Recommendr: «Per te» e le righe tematiche) vengono prima degli altri: sono quelli che la home mostrava già. */
    fun available(): List<CatalogRef> = addons.installed().flatMap { m ->
        m.catalogs.filter { !it.needsExtra && it.id.isNotEmpty() }.map { CatalogRef(m.baseUrl, m.name, it.type, it.id, it.name) }
    }.distinctBy { it.key }.let { all ->
        val recs = all.filter { it.type == "recommendr" }
        recs.sortedBy { if (it.id == "for-you") 0 else 1 } + all.filter { it.type != "recommendr" }
    }

    /** Tutti i cataloghi disponibili nell'ordine scelto (i nuovi in fondo, nell'ordine degli addon). */
    fun ordered(): List<CatalogRef> {
        val all = available()
        val saved = prefs.getString("ordine", "").orEmpty().split('\n').filter { it.isNotEmpty() }
        val byKey = all.associateBy { it.key }
        val first = saved.mapNotNull { byKey[it] }
        return first + all.filter { it.key !in saved }
    }

    private fun onSet(): Set<String>? = prefs.getString("accesi", null)?.split('\n')?.filter { it.isNotEmpty() }?.toSet()

    fun isOn(ref: CatalogRef): Boolean = onSet()?.let { ref.key in it } ?: (available().indexOfFirst { it.key == ref.key }.let { it in 0 until DEFAULT_ON })

    /** I cataloghi che diventano righe, nell'ordine scelto. */
    fun enabled(): List<CatalogRef> = ordered().filter { isOn(it) }

    fun setOn(ref: CatalogRef, on: Boolean) {
        val now = (onSet() ?: ordered().filter { isOn(it) }.map { it.key }.toSet())
        prefs.edit().putString("accesi", (if (on) now + ref.key else now - ref.key).joinToString("\n")).apply()
    }

    fun move(ref: CatalogRef, delta: Int) {
        val list = ordered().map { it.key }.toMutableList()
        val i = list.indexOf(ref.key).takeIf { it >= 0 } ?: return
        val j = (i + delta).coerceIn(0, list.lastIndex)
        if (i == j) return
        list.add(j, list.removeAt(i))
        // Prima di salvare l'ordine si fissa anche cosa è acceso, così le predefinite non cambiano spostando le righe.
        if (onSet() == null) prefs.edit().putString("accesi", enabled().joinToString("\n") { it.key }).apply()
        prefs.edit().putString("ordine", list.joinToString("\n")).apply()
    }

    companion object { const val DEFAULT_ON = 6 }
}
