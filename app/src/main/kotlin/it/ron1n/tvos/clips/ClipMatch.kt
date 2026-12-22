package it.ron1n.tvos.clips

import it.ron1n.tvos.sport.MatchChannels
import it.ron1n.tvos.widgets.Match

/** Quali video parlano di una partita (titolo, data, risultato). Puro, si prova con i test. */
object ClipMatch {
    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR

    /** Come le squadre compaiono nei titoli, quando non basta il nome di ESPN. */
    private val ALIASES = mapOf(
        "internazionale" to listOf("inter"), "inter milan" to listOf("inter"), "ac milan" to listOf("milan"), "hellas verona" to listOf("verona"), "as roma" to listOf("roma"),
        "paris saint-germain" to listOf("psg", "paris"), "psg" to listOf("paris"), "manchester united" to listOf("man utd", "man united"), "man united" to listOf("manchester united", "man utd"),
        "man utd" to listOf("manchester united", "man united"), "manchester city" to listOf("man city"), "man city" to listOf("manchester city"),
        "tottenham hotspur" to listOf("tottenham", "spurs"), "spurs" to listOf("tottenham"), "wolverhampton wanderers" to listOf("wolves"),
        "bayern munich" to listOf("bayern"), "borussia dortmund" to listOf("dortmund"), "borussia monchengladbach" to listOf("gladbach", "monchengladbach"),
        "atletico madrid" to listOf("atletico", "atleti"), "athletic club" to listOf("athletic"), "real betis" to listOf("betis"),
    )

    /** Prime parole comuni a più squadre: da sole non bastano. */
    private val SHARED = setOf("real", "manchester", "man", "borussia", "west", "atletico", "athletic", "sporting", "racing", "paris", "red", "crystal", "nottingham", "aston", "union", "stade", "olympique", "dinamo", "dynamo")

    private val SPLIT = Regex("[^a-z0-9]+")
    private fun words(s: String) = MatchChannels.normalize(s).split(SPLIT).filter { it.isNotEmpty() }

    private val WANTED = Regex("highlight|sintesi|recap|resumen|resume|zusammenfassung|all goals|tutti i gol")
    private val UNWANTED = Regex("gameplay|efootball|simulat|predict|pronostic|preview|anteprima|press conference|conferenza|reaction|reazion|primavera|femminil|women|under ?\\d\\d|\\bu\\d\\d\\b|\\bpes\\b|\\bfifa ?\\d\\d\\b|\\b(?:ea )?fc ?2\\d\\b")
    private val SCORE = Regex("(?<![\\d\\-–])(\\d)\\s*[-–]\\s*(\\d)(?![\\d\\-–])")

    fun names(team: String): List<List<String>> {
        val full = MatchChannels.normalize(team).trim()
        val key = MatchChannels.teamKey(team)
        return (listOf(full) + ALIASES[full].orEmpty() + listOf(key).filter { it !in SHARED }).map(::words).filter { it.isNotEmpty() }.distinct()
    }

    private fun has(title: List<String>, name: List<String>) = title.windowed(name.size).any { it == name }

    fun namesTeam(title: String, team: String): Boolean = words(title).let { t -> names(team).any { has(t, it) } }

    /** Non è un videogioco, un pronostico, una conferenza o un'altra categoria. */
    fun wanted(c: Clip): Boolean = !UNWANTED.containsMatchIn(MatchChannels.normalize(c.title))

    /**
     * Gli highlights di [m]: entrambe le squadre nel titolo, uscito dalla fine della partita ai quattro giorni dopo e, se il titolo
     * porta un risultato, quello giusto (le due gare di una coppa, o l'andata, hanno gli stessi nomi).
     */
    fun fits(m: Match, c: Clip): Boolean {
        val t = MatchChannels.normalize(c.title)
        if (!WANTED.containsMatchIn(t) || !wanted(c) || !namesTeam(c.title, m.home) || !namesTeam(c.title, m.away)) return false
        if (c.publishedMs <= 0 || c.publishedMs < m.startMs + HOUR || c.publishedMs - c.slackMs > m.startMs + 4 * DAY) return false
        val scores = SCORE.findAll(t).map { it.groupValues[1] to it.groupValues[2] }.toList()
        return scores.isEmpty() || m.homeScore.isEmpty() || scores.any { it == m.homeScore to m.awayScore || it == m.awayScore to m.homeScore }
    }

    /** Prima i canali ufficiali, poi l'ordine della fonte. */
    fun forMatch(m: Match, clips: List<Clip>): List<Clip> = clips.distinctBy { it.id }.filter { fits(m, it) }.sortedByDescending { it.official }
}
