package it.ron1n.tvos.sport

import it.ron1n.tvos.iptv.EpgEntry
import it.ron1n.tvos.iptv.IptvChannel
import it.ron1n.tvos.widgets.Match
import java.text.Normalizer

/**
 * I canali IPTV su cui vedere una partita (ADR 0039), da due fonti:
 * - **la guida TV**: i programmi in onda al calcio d'inizio con una delle squadre nel titolo (anche le partite in chiaro, es.
 *   «Calcio: Atalanta-Napoli» su Rai 1), riportati ai canali della lista con lo stesso id della guida;
 * - **i canali dedicati alle squadre** della lista IPTV, a più qualità («Napoli HD», «Napoli SD»); quelli di una competizione
 *   («Champions Napoli HD») solo per le partite di quella competizione, e prima degli altri.
 * Prima i programmi con entrambe le squadre nel titolo, poi le altre corrispondenze; a parità, la qualità più alta.
 */
object MatchChannels {
    /** Un canale proposto: [why] è il titolo del programma della guida o «canale della squadra». */
    data class Pick(val channel: IptvChannel, val why: String, val fromGuide: Boolean, val score: Int)

    /** Le parole delle competizioni nei nomi dei canali, per codice ESPN. */
    private val COMP = mapOf(
        "uefa.champions" to setOf("champions", "ucl"),
        "uefa.europa" to setOf("europa", "uel"),
        "uefa.europa.conf" to setOf("conference", "uecl"),
        "ita.coppa_italia" to setOf("coppa"),
    )
    private val ALL_COMP = COMP.values.flatten().toSet()

    /** Parole che non identificano una squadra («AS Roma» → «roma», «SSC Napoli» → «napoli»). */
    private val STOP = setOf("as", "ac", "fc", "ssc", "ss", "us", "uc", "calcio", "cf", "afc", "sc", "bc", "sv", "vfb", "fk", "club", "de", "del", "di", "the", "1907", "1913", "1909")

    /** Nomi ESPN che con la regola generale verrebbero sbagliati. */
    private val SPECIAL = mapOf("inter milan" to "inter", "internazionale" to "inter", "ac milan" to "milan", "hellas verona" to "verona",
        "paris saint-germain" to "psg", "manchester united" to "man utd", "manchester city" to "man city", "bayern munich" to "bayern", "atletico madrid" to "atletico")

    private val ACCENTS = Regex("\\p{Mn}+")
    private val NOT_WORD = Regex("[^a-z0-9]+")

    fun normalize(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(ACCENTS, "")

    private fun tokens(s: String) = normalize(s).split(NOT_WORD).filter { it.isNotEmpty() }

    /** La parola con cui una squadra compare nei nomi dei canali e nei titoli della guida. */
    fun teamKey(name: String): String {
        val n = normalize(name).trim()
        SPECIAL[n]?.let { return it }
        return tokens(n).firstOrNull { it !in STOP && it.length >= 3 } ?: n
    }

    private fun has(nameTokens: List<String>, key: String): Boolean {
        val k = key.split(' ')
        if (k.size == 1) return k[0] in nameTokens
        return nameTokens.windowed(k.size).any { it == k }
    }

    /** Più alta la qualità scritta nel nome, più in alto il canale. */
    fun quality(name: String): Int {
        val t = tokens(name)
        return when {
            "4k" in t || "uhd" in t -> 40
            "fhd" in t || "1080" in t || "1080p" in t || "superhd" in t -> 30
            "hd" in t || "720" in t || "720p" in t -> 20
            "sd" in t -> 5
            else -> 10
        }
    }

    /** I nomi dei canali già spezzati in parole: con migliaia di canali rifarlo a ogni partita rallentava l'apertura dei canali. */
    private var cacheFor: List<IptvChannel>? = null
    private var cacheTokens: List<List<String>> = emptyList()

    private fun channelTokens(channels: List<IptvChannel>): List<List<String>> = synchronized(this) {
        if (cacheFor !== channels) { cacheTokens = channels.map { tokens(it.name) }; cacheFor = channels }
        cacheTokens
    }

    /**
     * [guide]: i programmi della guida trovati con [it.ron1n.tvos.iptv.EpgStore.search] attorno al calcio d'inizio; [first]: la
     * squadra i cui canali vengono per primi (la preferita), altrimenti quella di casa. L'ordine: la guida (prima con entrambe le
     * squadre nel titolo), poi i canali di una squadra, poi quelli dell'altra; dentro ognuno la competizione giusta e la qualità più alta.
     * Puro (niente rete né database): si prova con i test.
     */
    fun find(m: Match, channels: List<IptvChannel>, guide: List<Pair<String, EpgEntry>>, first: String? = null): List<Pick> {
        val home = teamKey(m.home); val away = teamKey(m.away)
        val awayFirst = first != null && m.away.contains(first, true) && !m.home.contains(first, true)
        val keys = (if (awayFirst) listOf(away, home) else listOf(home, away)).filter { it.length >= 3 }.distinct()
        if (keys.isEmpty()) return emptyList()
        val own = COMP[m.code].orEmpty()
        val out = HashMap<String, Pick>()
        fun offer(p: Pick) { val old = out[p.channel.id]; if (old == null || p.score > old.score) out[p.channel.id] = p }
        // 1) La guida: il programma al calcio d'inizio con le squadre nel titolo (anche le partite in chiaro).
        if (guide.isNotEmpty()) {
            val byEpg = channels.groupBy { it.epgId.ifEmpty { it.id } }
            guide.forEach { (ch, e) ->
                val t = tokens(e.title)
                val hits = keys.count { has(t, it) }
                if (hits == 0) return@forEach
                byEpg[ch].orEmpty().forEach { c -> offer(Pick(c, e.title, true, 3000 + (if (hits == keys.size) 500 else 0) + quality(c.name))) }
            }
        }
        // 2) I canali delle squadre, una squadra dopo l'altra; esclusi quelli di un'altra competizione.
        val toks = channelTokens(channels)
        channels.forEachIndexed { i, c ->
            val t = toks[i]
            val team = keys.indexOfFirst { has(t, it) }
            if (team < 0) return@forEachIndexed
            val comps = t.filter { it in ALL_COMP }
            if (comps.isNotEmpty() && comps.none { it in own }) return@forEachIndexed
            offer(Pick(c, "", false, 2000 - team * 1000 + (if (comps.isNotEmpty()) 100 else 0) + quality(c.name)))
        }
        return out.values.sortedWith(compareByDescending<Pick> { it.score }.thenBy { it.channel.name }).take(40)
    }
}
