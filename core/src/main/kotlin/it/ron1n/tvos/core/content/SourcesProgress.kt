package it.ron1n.tvos.core.content

/** Le fonti trovate finora: [providers] sono tutti quelli interrogati, nel loro ordine; [pending] quelli che non hanno ancora risposto. */
data class SourcesUpdate(val providers: List<String>, val pending: Set<String>, val streams: List<AddonStream>)

/**
 * Chi è stato interrogato, chi ha già risposto e con cosa. I fornitori si sanno prima di chiedere, così l'elenco è completo da
 * subito. [groups]: i nomi per gruppo (addon, plugin, On Demand); le sorgenti restano nell'ordine dei gruppi, poi di arrivo.
 */
class SourcesProgress(groups: List<List<String>>) {
    private val providers = groups.flatten().distinct().toMutableList()
    /** Due fornitori con lo stesso nome sono una voce sola, che finisce quando hanno risposto entrambi. */
    private val waiting = groups.flatten().groupingBy { it }.eachCount().toMutableMap()
    private val found = groups.map { mutableListOf<AddonStream>() }

    @Synchronized fun now() = SourcesUpdate(providers.toList(), waiting.keys.toSet(), found.flatten())

    @Synchronized fun answer(group: Int, name: String, streams: List<AddonStream>): SourcesUpdate {
        found[group] += streams
        val left = (waiting[name] ?: 0) - 1
        if (left > 0) waiting[name] = left else waiting.remove(name)
        (streams.map { it.addon }.filter { it.isNotEmpty() } - providers.toSet()).distinct().forEach { providers += it }
        return now()
    }
}
