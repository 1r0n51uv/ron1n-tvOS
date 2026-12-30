package it.ron1n.tvos.content

import android.content.Context

/** Un catalogo di un addon che può essere una riga della home. [key] lo identifica in modo stabile (addon + tipo + id). */
data class CatalogRef(val addonBase: String, val addonName: String, val type: String, val id: String, val name: String) {
    val key get() = "$addonBase|$type|$id"
    /** Il titolo della riga, come in ron1n-tv: «Popolari - Film». */
    val title get() = it.ron1n.tvos.core.content.CatalogNames.title(name, id, type)
    /** Come si legge nell'elenco delle impostazioni: «Popolari - Film · Cinemeta». */
    val label get() = listOf(title, addonName).filter { it.isNotEmpty() }.joinToString("  ·  ")
}

/**
 * Le righe della home date dai cataloghi di ron1n Metadata (ADR 0053) o, senza, di tutti gli addon installati, come in Nuvio: ogni catalogo di ogni addon attivo è una riga
 * (tranne quelli che chiedono un parametro, come la ricerca, o che il manifest esclude con `showInHome: false`). Sono tutte
 * accese finché non se ne spegne qualcuna dalle Impostazioni; si riordinano da lì. Prima se ne accendevano solo le prime 6
 * e i cataloghi di un addon aggiunto dopo (es. Recommendr) restavano spenti.
 */
class CatalogRows(context: Context, private val addons: AddonRepository) {
    private val prefs = context.getSharedPreferences("catalogi_home", Context.MODE_PRIVATE)

    /** I cataloghi dei consigli (Recommendr: «Per te» e le righe tematiche) vengono prima degli altri: sono quelli che la home mostrava già. */
    fun available(): List<CatalogRef> = addons.rowAddons().flatMap { m ->
        m.catalogs.filter { !it.needsExtra && it.showInHome && it.id.isNotEmpty() }.map { CatalogRef(m.baseUrl, m.name, it.type, it.id, it.name) }
    }.distinctBy { it.key }.let { all ->
        val recs = all.filter { it.type == "recommendr" }
        recs.sortedBy { if (it.id == "for-you") 0 else 1 } + all.filter { it.type != "recommendr" }
    }

    /** Tutti i cataloghi disponibili nell'ordine scelto (i nuovi in fondo, nell'ordine degli addon). */
    fun ordered(): List<CatalogRef> {
        val all = available()
        val saved = prefs.getString("ordine", "").orEmpty().split('\n').filter { it.isNotEmpty() }
        val byKey = all.associateBy { it.key }
        val first = saved.distinct().mapNotNull { byKey[it] }
        val savedSet = saved.toHashSet()
        return first + all.filter { it.key !in savedSet }
    }

    /** I cataloghi spenti a mano (si ricorda quello che si toglie, non quello che si mette: i cataloghi nuovi compaiono da soli). */
    private fun offSet(): Set<String> = prefs.getString("spenti", "").orEmpty().split('\n').filter { it.isNotEmpty() }.toSet()

    fun isOn(ref: CatalogRef): Boolean = ref.key !in offSet()

    /** I cataloghi che diventano righe, nell'ordine scelto. */
    fun enabled(): List<CatalogRef> { val off = offSet(); return ordered().filter { it.key !in off } }

    fun setOn(ref: CatalogRef, on: Boolean) {
        val off = offSet()
        prefs.edit().putString("spenti", (if (on) off - ref.key else off + ref.key).joinToString("\n")).apply()
    }

    /** Accende o spegne in un colpo tutti i cataloghi dati (es. quelli di un addon). */
    fun setOnAll(refs: List<CatalogRef>, on: Boolean) {
        val keys = refs.map { it.key }.toSet()
        val off = offSet()
        prefs.edit().putString("spenti", (if (on) off - keys else off + keys).joinToString("\n")).apply()
    }

    fun move(ref: CatalogRef, delta: Int) {
        val list = ordered().map { it.key }.toMutableList()
        val i = list.indexOf(ref.key).takeIf { it >= 0 } ?: return
        val j = (i + delta).coerceIn(0, list.lastIndex)
        if (i == j) return
        list.add(j, list.removeAt(i))
        prefs.edit().putString("ordine", list.joinToString("\n")).apply()
    }

}
