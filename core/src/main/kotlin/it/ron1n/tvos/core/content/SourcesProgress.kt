package it.ron1n.tvos.core.content

/**
 * Le fonti trovate finora: [providers] sono tutti quelli interrogati, nel loro ordine; [pending] quelli che non hanno ancora risposto;
 * [ready] quelli che hanno già delle sorgenti, in ordine di arrivo.
 */
data class SourcesUpdate(val providers: List<String>, val pending: Set<String>, val streams: List<AddonStream>, val ready: List<String> = emptyList()) {
    /**
     * L'ordine a schermo: chi ha sorgenti, uno dopo l'altro come arrivano; poi chi sta ancora cercando; in fondo chi non ha trovato niente.
     * [favorite], il predefinito, è il primo del suo gruppo.
     */
    fun ordered(favorite: String? = null): List<String> {
        val searching = providers.filter { it !in ready && it in pending }
        val empty = providers.filter { it !in ready && it !in pending }
        return listOf(ready, searching, empty).flatMap { g -> g.sortedBy { it != favorite } }
    }
}

/**
 * Chi è stato interrogato, chi ha già risposto e con cosa. I fornitori si sanno prima di chiedere, così l'elenco è completo da
 * subito. [groups]: i nomi per gruppo (addon, plugin, On Demand); le sorgenti restano nell'ordine dei gruppi, poi di arrivo.
 */
class SourcesProgress(groups: List<List<String>>) {
    private val providers = groups.flatten().distinct().toMutableList()
    /** Due fornitori con lo stesso nome sono una voce sola, che finisce quando hanno risposto entrambi. */
    private val waiting = groups.flatten().groupingBy { it }.eachCount().toMutableMap()
    private val found = groups.map { mutableListOf<AddonStream>() }
    private val ready = LinkedHashSet<String>()

    @Synchronized fun now() = SourcesUpdate(providers.toList(), waiting.keys.toSet(), found.flatten(), ready.toList())

    @Synchronized fun answer(group: Int, name: String, streams: List<AddonStream>): SourcesUpdate {
        found[group] += streams
        val left = (waiting[name] ?: 0) - 1
        if (left > 0) waiting[name] = left else waiting.remove(name)
        val names = streams.map { it.addon }.filter { it.isNotEmpty() }.distinct()
        providers += names - providers.toSet()
        ready += names
        return now()
    }
}
