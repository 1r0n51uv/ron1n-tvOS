package it.ron1n.tvos.iptv

import kotlinx.serialization.Serializable

/** Un canale live. [url] è l'indirizzo da riprodurre; [epgId] serve a trovare la guida (Xtream: l'id del flusso). */
@Serializable
data class IptvChannel(
    val id: String,
    val name: String,
    val group: String = "",
    val logo: String = "",
    val url: String,
    val epgId: String = "",
)

/**
 * Un programma della guida (ms dall'epoca). Oltre al titolo, quello che la guida XMLTV dice (vuoto se non c'è): sottotitolo,
 * trama, immagine, categoria, anno, paese, divieto e cast («Regia: …» / «Cast: …»), per il dettaglio della guida.
 */
data class EpgEntry(
    val title: String, val startMs: Long, val endMs: Long,
    val subTitle: String = "", val desc: String = "", val icon: String = "", val category: String = "",
    val year: String = "", val country: String = "", val rating: String = "", val directors: String = "", val actors: String = "",
) {
    fun isNow(now: Long) = now in startMs until endMs
}

/** Credenziali Xtream. La password resta solo sulla TV: non entra mai nel file di sync (ADR 0023). */
data class XtreamAccount(val host: String, val user: String, val password: String) {
    val base: String get() = host.trim().trimEnd('/').let { if (it.startsWith("http")) it else "http://$it" }
}

object M3uParser {
    private val attr = Regex("""([\w-]+)="([^"]*)"""")

    /** Legge una playlist `#EXTM3U`: ogni `#EXTINF` con i suoi attributi e la riga dell'indirizzo che segue. */
    fun parse(text: String): List<IptvChannel> {
        val out = mutableListOf<IptvChannel>()
        var info: String? = null
        var i = 0
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF") -> info = line
                line.isEmpty() || line.startsWith("#") -> Unit
                info != null -> {
                    val attrs = attr.findAll(info).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    val name = info.substringAfterLast(',').trim().ifEmpty { attrs["tvg-name"].orEmpty() }
                    out += IptvChannel(
                        id = attrs["tvg-id"].orEmpty().ifEmpty { "m3u:${i++}" }.let { if (out.any { c -> c.id == it }) "$it#${i++}" else it },
                        name = name.ifEmpty { line.substringAfterLast('/') }, group = attrs["group-title"].orEmpty(),
                        logo = attrs["tvg-logo"].orEmpty(), url = line, epgId = attrs["tvg-id"].orEmpty(),
                    )
                    info = null
                }
            }
        }
        return out
    }
}
