package it.ron1n.tvos.home

import it.ron1n.tvos.content.ContentRepository
import it.ron1n.tvos.content.FavoritesRepository
import it.ron1n.tvos.content.RecommendationsRepository
import it.ron1n.tvos.content.UpcomingRepository
import it.ron1n.tvos.iptv.IptvRepository
import it.ron1n.tvos.player.PlaybackPositions
import it.ron1n.tvos.widgets.CachedData
import it.ron1n.tvos.widgets.FootballRepository
import it.ron1n.tvos.widgets.WeatherRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Le copie salvate che servono alla Home (righe, canali, meteo, calcio), lette tutte insieme fuori dal thread principale. Sono decine di
 * file: letti uno dopo l'altro dalla schermata tenevano ferma l'interfaccia all'avvio.
 */
class SavedHome(
    private val content: ContentRepository,
    private val recs: RecommendationsRepository,
    private val upcoming: UpcomingRepository,
    private val iptv: IptvRepository,
    private val weather: WeatherRepository,
    private val football: FootballRepository,
    private val favorites: FavoritesRepository,
    private val positions: PlaybackPositions,
) {
    /** Già letto in questo processo: la schermata può usare i dati subito. */
    @Volatile var ready = false
        private set
    private val mutex = Mutex()

    suspend fun load() = mutex.withLock {
        if (ready) return@withLock
        withContext(Dispatchers.IO) {
            val saved: List<CachedData<*>> = listOf(weather.cache, football.cache, content.movies, content.series, upcoming.items, iptv.channels) + recs.slots
            // Quattro alla volta: tanti quanti i core delle TV, senza togliere il processore all'interfaccia che intanto si costruisce.
            saved.chunked((saved.size + LANES - 1) / LANES).forEach { part -> launch { part.forEach { it.preload() } } }
            launch { favorites.all(); positions.all() }
        }
        ready = true
    }

    private companion object { const val LANES = 4 }
}
