package it.ron1n.tvos.home

/** Un titolo del banner. In Fase 1 sono finti; dalla Fase 2 arrivano da TMDB e dagli addon. */
data class BannerPick(
    val title: String, val subtitle: String, val backdrop: String, val source: it.ron1n.tvos.core.content.Title? = null, val logo: String = "",
    /** Riga dei dati come Nuvio: tipo, generi, durata, data; voti IMDb e TMDB. */
    val meta: List<String> = emptyList(), val imdb: String = "", val tmdb: Double = 0.0, val certification: String = "",
)

/**
 * Cosa mostra lo sfondo della home (hero, ADR 0032) per l'elemento col focus: logo o nome, una
 * riga di dati, la trama e l'immagine di sfondo. [title] serve a chiedere il dettaglio (logo, generi).
 */
data class HeroInfo(
    val name: String,
    val meta: String = "",
    val overview: String = "",
    val backdrop: String = "",
    val logo: String = "",
    val title: it.ron1n.tvos.core.content.Title? = null,
    val imdb: String = "",
    val tmdb: Double = 0.0,
    val certification: String = "",
    /** Le parti della riga dei dati quando ci sono (tipo, generi, durata, data); altrimenti si usa [meta]. */
    val parts: List<String> = emptyList(),
    /** Uno sfondo disegnato al posto dell'immagine (le partite: i colori delle due squadre, come la card). */
    val backdropDrawable: android.graphics.drawable.Drawable? = null,
    /** Una partita: al posto di logo, nome e dati il pannello coi loghi, la forma, la classifica e le notizie. */
    val match: it.ron1n.tvos.widgets.Match? = null,
    /** Una riga sotto il logo (es. «Stagione 1 · Episodio 3 · 19 min rimasti» per Continua a guardare). */
    val extra: String = "",
    /** Per «Continua a guardare»: la voce da riprendere; al posto del trailer si vede lo streaming qualche secondo prima del punto in cui eri. */
    val resume: it.ron1n.tvos.player.WatchEntry? = null,
    /** La trama con lo stile (il nome dell'episodio in grassetto prima della sua trama); se c'è vince su [overview]. */
    val richOverview: CharSequence? = null,
    /** Stagione ed episodio di «Continua a guardare»: nell'hero la trama è quella dell'episodio, preceduta dal suo nome. */
    val episode: Pair<Int, Int>? = null,
)

object BannerPicks {
    private fun art(imdb: String) = "https://images.metahub.space/background/medium/$imdb/img"

    val DEMO = listOf(
        BannerPick("I Simpson", "S2 E11 • Pesce palla… al piede", art("tt0096697")),
        BannerPick("One Piece", "E1089 • In viaggio verso il sogno", art("tt0388629")),
        BannerPick("Bleach", "S1 E12 • Uno shinigami a metà", art("tt0434665")),
        BannerPick("Monster", "S1 E7 • Il dottor Tenma", art("tt0471058")),
    )

    data class ContinueItem(val title: String, val minutesLeft: Int, val backdrop: String)

    val CONTINUE = listOf(
        ContinueItem("I Simpson", 21, art("tt0096697")),
        ContinueItem("One Piece", 21, art("tt0388629")),
        ContinueItem("Bleach", 19, art("tt0434665")),
        ContinueItem("Monster", 19, art("tt0471058")),
    )
}
