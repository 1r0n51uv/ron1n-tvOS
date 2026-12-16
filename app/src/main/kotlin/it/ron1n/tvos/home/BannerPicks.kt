package it.ron1n.tvos.home

/** Un titolo del banner. In Fase 1 sono finti; dalla Fase 2 arrivano da TMDB e dagli addon. */
data class BannerPick(val title: String, val subtitle: String, val backdrop: String)

object BannerPicks {
    private fun art(imdb: String) = "https://images.metahub.space/background/medium/$imdb/img"

    val DEMO = listOf(
        BannerPick("Inception", "2010 · Fantascienza · 2 h 28 min", art("tt1375666")),
        BannerPick("Breaking Bad", "2008 · Serie · 5 stagioni", art("tt0903747")),
        BannerPick("Il padrino", "1972 · Drammatico · 2 h 55 min", art("tt0068646")),
        BannerPick("Interstellar", "2014 · Fantascienza · 2 h 49 min", art("tt0816692")),
    )
}
