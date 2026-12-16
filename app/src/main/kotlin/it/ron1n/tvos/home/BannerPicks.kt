package it.ron1n.tvos.home

/** Un titolo del banner. In Fase 1 sono finti; dalla Fase 2 arrivano da TMDB e dagli addon. */
data class BannerPick(val title: String, val subtitle: String, val backdrop: String, val source: it.ron1n.tvos.core.content.Title? = null)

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
