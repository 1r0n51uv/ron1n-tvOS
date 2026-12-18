package it.ron1n.tvos.core.content

import java.net.URLDecoder
import java.util.Base64

/**
 * A quali servizi è collegato un addon (TMDB, Trakt, un debrid, RPDB…) e se la sua configurazione ne ha la chiave: lo si legge
 * dall'indirizzo, dove gli addon configurabili mettono le impostazioni (JSON in base64 o in chiaro, oppure `chiave=valore|…`
 * come Torrentio), e dal nome. Puro (niente rete): se l'addon risponde lo controlla chi lo usa.
 */
object AddonServices {
    /** [configured]: la chiave c'è e non è vuota; per un servizio riconosciuto solo dal nome (es. «The Movie Database Addon») vale vero. */
    data class Service(val name: String, val configured: Boolean)

    private class Kind(val name: String, val keys: List<String>, val inName: List<String> = emptyList())

    private val KINDS = listOf(
        Kind("TMDB", listOf("tmdb"), listOf("tmdb", "movie database")),
        Kind("Trakt", listOf("trakt"), listOf("trakt")),
        Kind("MDBList", listOf("mdblist"), listOf("mdblist")),
        Kind("RPDB", listOf("rpdb", "ratingposter")),
        Kind("Fanart", listOf("fanart")),
        Kind("Simkl", listOf("simkl"), listOf("simkl")),
        Kind("AniList", listOf("anilist"), listOf("anilist")),
        Kind("Letterboxd", listOf("letterboxd"), listOf("letterboxd")),
        Kind("Real-Debrid", listOf("realdebrid", "real-debrid", "real_debrid")),
        Kind("AllDebrid", listOf("alldebrid")),
        Kind("Premiumize", listOf("premiumize")),
        Kind("TorBox", listOf("torbox")),
        Kind("Debrid-Link", listOf("debridlink", "debrid-link")),
        Kind("Offcloud", listOf("offcloud")),
        Kind("EasyDebrid", listOf("easydebrid")),
        Kind("Gemini", listOf("gemini")),
        Kind("OpenAI", listOf("openai")),
    )

    fun detect(baseUrl: String, name: String): List<Service> {
        val pairs = configPairs(baseUrl)
        val lowName = name.lowercase()
        val lowUrl = baseUrl.lowercase()
        fun filled(v: String) = v.isNotBlank() && v != "null" && v != "false" && v != "undefined"
        return KINDS.mapNotNull { k ->
            // La chiave del servizio nella configurazione («tmdbApiKey», «trakt.token», «realdebrid=XXXX»): collegato se ha un valore.
            val byKey = pairs.filter { (key, _) -> k.keys.any { key.contains(it) } }
            // Il servizio scelto come valore («debridService»: «realdebrid»): collegato se c'è anche una chiave o un token.
            val byValue = pairs.any { (_, v) -> k.keys.any { v == it || v.startsWith(it) } }
            when {
                byKey.isNotEmpty() -> Service(k.name, byKey.any { filled(it.second) })
                byValue -> Service(k.name, hasAnyKey(pairs))
                pairs.isEmpty() && k.keys.any { lowUrl.contains("$it=") } -> Service(k.name, true)
                k.inName.any { lowName.contains(it) } -> Service(k.name, true)
                else -> null
            }
        }
    }

    /** Ci sono chiavi lunghe (token, apikey) nella configurazione: un servizio scelto per nome ha di che collegarsi. */
    private fun hasAnyKey(pairs: List<Pair<String, String>>) = pairs.any { (k, v) -> (k.contains("key") || k.contains("token") || k.contains("apikey")) && v.length >= 8 }

    /** Le coppie chiave → valore (minuscole) della configurazione nell'indirizzo, se c'è. */
    fun configPairs(baseUrl: String): List<Pair<String, String>> {
        val path = baseUrl.substringAfter("://").substringAfter('/', "").removeSuffix("/manifest.json")
        if (path.isEmpty()) return emptyList()
        val out = ArrayList<Pair<String, String>>()
        path.split('/').filter { it.isNotEmpty() }.forEach { seg ->
            val dec = runCatching { URLDecoder.decode(seg, "UTF-8") }.getOrDefault(seg)
            val text = when {
                dec.trimStart().startsWith("{") -> dec
                seg.length >= 16 && seg.all { it.isLetterOrDigit() || it in "+/=_-" } ->
                    runCatching { String(Base64.getUrlDecoder().decode(seg.replace('+', '-').replace('/', '_').trimEnd('='))) }.getOrNull()?.takeIf { it.trimStart().startsWith("{") }
                else -> null
            }
            if (text != null) flatten(text, out)
            else if ('=' in dec) dec.split('|', '&', ';', ',').forEach { p -> val k = p.substringBefore('=', ""); if (k.isNotEmpty()) out += k.lowercase() to p.substringAfter('=').lowercase() }
        }
        return out
    }

    /** Un JSON qualunque come coppie «percorso.della.chiave» → valore (senza una libreria: basta riconoscere chiavi e valori semplici). */
    private fun flatten(json: String, out: MutableList<Pair<String, String>>) {
        runCatching {
            val e = kotlinx.serialization.json.Json.parseToJsonElement(json)
            fun walk(prefix: String, el: kotlinx.serialization.json.JsonElement) {
                when (el) {
                    is kotlinx.serialization.json.JsonObject -> el.forEach { (k, v) -> walk(if (prefix.isEmpty()) k.lowercase() else "$prefix.${k.lowercase()}", v) }
                    is kotlinx.serialization.json.JsonArray -> el.forEach { walk(prefix, it) }
                    is kotlinx.serialization.json.JsonPrimitive -> out += prefix to el.content.lowercase()
                }
            }
            walk("", e)
        }
    }
}
