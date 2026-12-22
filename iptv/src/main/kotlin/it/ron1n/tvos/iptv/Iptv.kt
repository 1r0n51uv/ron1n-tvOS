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

    companion object {
        /**
         * Le credenziali Xtream da un link M3U di un server Xtream, tipo
         * `http://host.com:8080/get.php?username=U&password=P&type=m3u_plus&output=ts`: il server è schema + host (+ porta),
         * utente e password vengono dai parametri, il resto si scarta. Null se il link non ha utente e password.
         */
        fun fromLink(link: String): XtreamAccount? {
            // «&amp;» se il link è stato copiato da una pagina HTML o da un messaggio.
            val clean = link.trim().replace("&amp;", "&")
            val uri = runCatching { java.net.URI(clean) }.getOrNull() ?: return null
            val server = origin(clean) ?: return null
            val params = uri.rawQuery.orEmpty().split('&').mapNotNull { p ->
                val k = p.substringBefore('=', "").ifEmpty { return@mapNotNull null }
                runCatching { java.net.URLDecoder.decode(k, "UTF-8").lowercase() to java.net.URLDecoder.decode(p.substringAfter('='), "UTF-8") }.getOrNull()
            }.toMap()
            val user = params["username"]?.trim().orEmpty()
            val pass = params["password"].orEmpty()
            if (user.isEmpty() || pass.isEmpty()) return null
            return XtreamAccount(server, user, pass)
        }

        /** I server di riserva scritti a mano (separati da virgole, spazi o a capo): schema, host e porta, senza doppioni né il principale; al più 5. */
        fun backups(text: String, primary: String): List<String> =
            text.split(Regex("[,;\\s]+")).filter { it.isNotEmpty() }.mapNotNull(::origin).distinct().filter { it != origin(primary) }.take(5)

        /** Schema + host (+ porta) di un indirizzo, senza percorso né parametri: `http://host.com:8080/get.php?…` → `http://host.com:8080`. */
        fun origin(link: String): String? {
            val t = link.trim().let { if (it.contains("://")) it else "http://$it" }
            val uri = runCatching { java.net.URI(t) }.getOrNull() ?: return null
            val host = uri.host?.takeIf { it.isNotEmpty() } ?: return null
            val scheme = uri.scheme?.lowercase()?.takeIf { it == "http" || it == "https" } ?: return null
            return "$scheme://$host" + if (uri.port > 0) ":${uri.port}" else ""
        }
    }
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
