package it.ron1n.tvos.core.content

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbClientTest {
    private fun obj(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun `le righe tengono solo titoli con locandina e leggono film e serie`() {
        val movies = TmdbClient.parseList(obj("""{"results":[
            {"id":1,"title":"Il Padrino","release_date":"1972-03-14","poster_path":"/a.jpg","backdrop_path":"/b.jpg","vote_average":8.7,"overview":"Trama"},
            {"id":2,"title":"Senza locandina","poster_path":null},
            {"id":0,"title":"Id zero","poster_path":"/z.jpg"}]}"""), MediaType.MOVIE)
        assertEquals(1, movies.size)
        assertEquals("Il Padrino", movies[0].name)
        assertEquals("1972", movies[0].year)
        assertEquals("https://image.tmdb.org/t/p/w342/a.jpg", movies[0].poster)
        assertEquals("https://image.tmdb.org/t/p/w1280/b.jpg", movies[0].backdrop)

        val series = TmdbClient.parseList(obj("""{"results":[{"id":9,"name":"Dark","first_air_date":"2017-12-01","poster_path":"/d.jpg"}]}"""), MediaType.SERIES)
        assertEquals("Dark", series.single().name)
        assertEquals(MediaType.SERIES, series.single().type)
    }

    @Test fun `dettaglio di un film con cast, generi e imdb`() {
        val d = TmdbClient.parseDetail(obj("""{"id":1,"title":"Il Padrino","release_date":"1972-03-14","poster_path":"/a.jpg","runtime":175,
            "tagline":"Un'offerta che non potrai rifiutare","genres":[{"id":1,"name":"Drammatico"}],
            "external_ids":{"imdb_id":"tt0068646"},
            "credits":{"cast":[{"name":"Marlon Brando","character":"Vito","profile_path":"/m.jpg"}]}}"""), MediaType.MOVIE)
        assertEquals("tt0068646", d.imdbId)
        assertEquals(175, d.runtimeMin)
        assertEquals(listOf("Drammatico"), d.genres)
        assertEquals("Marlon Brando", d.cast.single().name)
        assertTrue(d.seasons.isEmpty())
    }

    @Test fun `dettaglio di una serie salta le stagioni zero e legge gli episodi`() {
        val d = TmdbClient.parseDetail(obj("""{"id":9,"name":"Dark","first_air_date":"2017-12-01","poster_path":"/d.jpg","episode_run_time":[55],
            "seasons":[{"season_number":0,"name":"Extra","episode_count":2},{"season_number":1,"name":"Stagione 1","episode_count":10}]}"""), MediaType.SERIES)
        assertEquals(55, d.runtimeMin)
        assertEquals(listOf(1), d.seasons.map { it.number })
        val eps = TmdbClient.parseEpisodes(obj("""{"episodes":[{"season_number":1,"episode_number":3,"name":"Passato e presente","still_path":"/s.jpg","runtime":50}]}"""))
        assertEquals(3, eps.single().number)
        assertEquals("https://image.tmdb.org/t/p/w300/s.jpg", eps.single().still)
    }
}
