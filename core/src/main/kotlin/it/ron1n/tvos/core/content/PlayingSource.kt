package it.ron1n.tvos.core.content

/** La fonte in riproduzione, per ritrovarla (e segnarla) nell'elenco delle fonti cercato di nuovo. */
data class PlayingSource(val addon: String = "", val url: String = "", val infoHash: String = "", val fileIdx: Int? = null, val label: String = "") {

    /**
     * La fonte di [list] che sta andando, o null. I torrent si riconoscono dall'hash (l'indirizzo è quello locale del motore), gli altri
     * dall'indirizzo; molti plugin però danno a ogni ricerca un indirizzo con un token nuovo: si guarda allora l'indirizzo senza
     * parametri e infine nome e descrizione, sempre dello stesso fornitore.
     */
    fun find(list: List<AddonStream>): AddonStream? {
        if (infoHash.isNotEmpty()) {
            val same = list.filter { StreamRank.isTorrent(it) && it.infoHash.equals(infoHash, true) }
            return same.firstOrNull { it.fileIdx == fileIdx } ?: same.singleOrNull()
        }
        val direct = list.filter { it.url.isNotEmpty() }
        direct.firstOrNull { it.url == url && it.addon == addon }?.let { return it }
        direct.firstOrNull { it.url == url }?.let { return it }
        val own = direct.filter { it.addon == addon }
        if (url.startsWith("http") && '?' in url) own.filter { bare(it.url) == bare(url) }.singleOrNull()?.let { return it }
        return if (label.isEmpty()) null else own.filter { labelOf(it) == label }.singleOrNull()
    }

    companion object {
        fun labelOf(s: AddonStream) = "${s.name}|${s.title}"
        private fun bare(u: String) = u.substringBefore('?')
    }
}
