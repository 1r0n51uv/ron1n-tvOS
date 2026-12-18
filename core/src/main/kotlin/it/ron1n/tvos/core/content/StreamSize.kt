package it.ron1n.tvos.core.content

import java.util.Locale

/** Il peso di una fonte, come lo mostra Nuvio sotto la qualità: dal dato dell'addon o, se manca, dal testo («💾 12.4 GB», «4,5GB»). */
object StreamSize {
    private val RE = Regex("""(\d+(?:[.,]\d+)?)\s*(TB|GB|GiB|MB|MiB)\b""", RegexOption.IGNORE_CASE)

    fun bytes(s: AddonStream): Long {
        if (s.sizeBytes > 0) return s.sizeBytes
        val m = RE.findAll(s.title + "\n" + s.name).firstOrNull() ?: return 0
        val n = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return 0
        val k = when (m.groupValues[2].uppercase()) { "TB" -> 1e12; "GB", "GIB" -> 1e9; else -> 1e6 }
        return (n * k).toLong()
    }

    /** «12,4 GB» o «850 MB»; vuoto se non si sa. */
    fun label(s: AddonStream): String {
        val b = bytes(s)
        if (b <= 0) return ""
        return if (b >= 1e9) String.format(Locale.ITALY, "%.1f GB", b / 1e9) else String.format(Locale.ITALY, "%d MB", (b / 1e6).toLong())
    }
}
