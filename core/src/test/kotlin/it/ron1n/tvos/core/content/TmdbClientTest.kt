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
        // Senza loghi su TMDB: quello di Cinemeta per l'id IMDb.
        assertEquals("https://images.metahub.space/logo/medium/tt0068646/img", d.logo)
    }

    @Test fun `il logo SVG si salta`() {
        val d = TmdbClient.parseDetail(kotlinx.serialization.json.Json.parseToJsonElement("""{"id":10681,"title":"WALL·E","external_ids":{"imdb_id":"tt0910970"},
            "images":{"logos":[{"iso_639_1":"en","file_path":"/a.svg"},{"iso_639_1":"en","file_path":"/b.png"}]}}""").let { it as kotlinx.serialization.json.JsonObject }, MediaType.MOVIE)
        assertTrue(d.logo.endsWith("/b.png"))
    }

    @Test fun `dettaglio legge data, paesi, regia, divieto italiano e trailer italiano`() {
        val d = TmdbClient.parseDetail(obj("""{"id":550,"title":"Fight Club","release_date":"1999-10-15","poster_path":"/a.jpg",
            "production_countries":[{"iso_3166_1":"US"},{"iso_3166_1":"DE"}],
            "credits":{"cast":[],"crew":[{"job":"Producer","name":"X"},{"job":"Director","name":"David Fincher"}]},
            "release_dates":{"results":[{"iso_3166_1":"US","release_dates":[{"certification":"R"}]},{"iso_3166_1":"IT","release_dates":[{"certification":""},{"certification":"VM14"}]}]},
            "videos":{"results":[{"site":"YouTube","type":"Trailer","iso_639_1":"en","official":true,"key":"EN1"},
                {"site":"YouTube","type":"Featurette","iso_639_1":"it","key":"F1"},{"site":"YouTube","type":"Trailer","iso_639_1":"it","official":true,"key":"IT1"}]}}"""), MediaType.MOVIE)
        assertEquals("1999-10-15", d.releaseDate)
        assertEquals(listOf("US", "DE"), d.countries)
        assertEquals(listOf("David Fincher"), d.directors)
        assertEquals("VM14", d.certification)
        assertEquals("IT1", d.trailer)
    }

    @Test fun `serie con ideatori, paese d'origine e divieto USA se manca l'italiano`() {
        val d = TmdbClient.parseDetail(obj("""{"id":1,"name":"Dark","first_air_date":"2017-12-01","poster_path":"/d.jpg","origin_country":["DE"],
            "created_by":[{"name":"Baran bo Odar"},{"name":"Jantje Friese"}],
            "content_ratings":{"results":[{"iso_3166_1":"US","rating":"TV-MA"}]}}"""), MediaType.SERIES)
        assertEquals(listOf("DE"), d.countries)
        assertEquals(listOf("Baran bo Odar", "Jantje Friese"), d.directors)
        assertEquals("TV-MA", d.certification)
        assertEquals("", d.status)
        assertEquals("", d.trailer)
    }

    @Test fun `il logo preferisce l'italiano, poi l'inglese, e ignora le altre lingue`() {
        val d = TmdbClient.parseDetail(obj("""{"id":1,"title":"Dune","poster_path":"/a.jpg","images":{"logos":[
            {"iso_639_1":"fr","file_path":"/fr.png"},{"iso_639_1":"en","file_path":"/en.png"},{"iso_639_1":"it","file_path":"/it.png"}]}}"""), MediaType.MOVIE)
        assertEquals("https://image.tmdb.org/t/p/w500/it.png", d.logo)
        val e = TmdbClient.parseDetail(obj("""{"id":1,"title":"Dune","poster_path":"/a.jpg","images":{"logos":[{"iso_639_1":"fr","file_path":"/fr.png"}]}}"""), MediaType.MOVIE)
        assertEquals("", e.logo)
    }

    @Test fun `dettaglio di una serie salta le stagioni zero e legge gli episodi`() {
        val d = TmdbClient.parseDetail(obj("""{"id":9,"name":"Dark","first_air_date":"2017-12-01","poster_path":"/d.jpg","episode_run_time":[55],
            "seasons":[{"season_number":0,"name":"Extra","episode_count":2},{"season_number":1,"name":"Stagione 1","episode_count":10}]}"""), MediaType.SERIES)
        assertEquals(55, d.runtimeMin)
        assertEquals(listOf(1), d.seasons.map { it.number })
        val eps = TmdbClient.parseEpisodes(obj("""{"episodes":[{"season_number":1,"episode_number":3,"name":"Passato e presente","still_path":"/s.jpg","runtime":50,"vote_average":8.4,"air_date":"2017-12-01"}]}"""))
        assertEquals(8.4, eps.single().rating, 0.001)
        assertEquals("2017-12-01", eps.single().airDate)
        assertEquals("https://image.tmdb.org/t/p/w1280/s.jpg", eps.single().stillLarge)
        assertEquals(3, eps.single().number)
        assertEquals("https://image.tmdb.org/t/p/w300/s.jpg", eps.single().still)
    }
}
