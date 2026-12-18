package it.ron1n.tvos.core.content

/**
 * I nomi delle righe dei cataloghi come in ron1n-tv (`RonCatalogNames`): i nomi inglesi più comuni in italiano, la prima
 * lettera maiuscola e il tipo dopo il trattino («Popular» di un catalogo di film → «Popolari - Film»).
 * I nomi che non conosce restano come li manda l'addon.
 */
object CatalogNames {
    private val names = mapOf(
        "trending" to "Di tendenza", "trending movies" to "Film di tendenza", "trending series" to "Serie di tendenza",
        "trending shows" to "Serie di tendenza", "trending now" to "Di tendenza ora",
        "popular" to "Popolari", "popular movies" to "Film popolari", "popular series" to "Serie popolari", "popular shows" to "Serie popolari",
        "top rated" to "I più votati", "top rated movies" to "Film più votati", "top rated series" to "Serie più votate", "top" to "I migliori",
        "featured" to "In evidenza", "new" to "Novità", "new movies" to "Nuovi film", "new series" to "Nuove serie",
        "latest" to "Ultime uscite", "latest movies" to "Ultimi film", "latest series" to "Ultime serie",
        "upcoming" to "In arrivo", "now playing" to "Al cinema", "in theaters" to "Al cinema", "airing today" to "In onda oggi",
        "on the air" to "In onda", "recently added" to "Aggiunti di recente", "most watched" to "I più visti",
        "movies" to "Film", "series" to "Serie TV", "tv shows" to "Serie TV", "anime" to "Anime", "documentaries" to "Documentari",
        "kids" to "Bambini", "watchlist" to "Da guardare", "continue watching" to "Continua a guardare",
        "year" to "Anno", "language" to "Lingua", "genres" to "Generi",
    )

    /** Il nome tradotto, con la prima lettera maiuscola. */
    fun italian(name: String): String = (names[name.trim().lowercase()] ?: name.trim()).replaceFirstChar { it.uppercase() }

    /** «Nome - Film» / «Nome - Serie»; altri tipi con la prima lettera maiuscola. Senza nome, l'id del catalogo. */
    fun title(name: String, id: String, type: String): String {
        val base = italian(name.ifBlank { id })
        val kind = when (type.lowercase()) { "movie" -> "Film"; "series" -> "Serie"; else -> type.replaceFirstChar { it.uppercase() } }
        return if (kind.isBlank()) base else "$base - $kind"
    }
}
