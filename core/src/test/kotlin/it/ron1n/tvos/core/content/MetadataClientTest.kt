package it.ron1n.tvos.core.content

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetadataClientTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val asked = mutableListOf<String>()
    private var addonCode = 200
    private var rows = mapOf<String, String>()
    private var clock = 0L
    private var base: String? = "https://addon.it/a/segreto"
    private val ratings = mutableMapOf<String, String>()
    private val logs = mutableListOf<String>()

    /** L'addon risponde con [addonCode]; TMDB dà sempre un titolo riconoscibile. */
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val url = chain.request().url
        asked += url.host + url.encodedPath
        val addon = url.host == "addon.it"
        val row = url.encodedPath.substringAfter("/catalog/", "").removeSuffix(".json")
        val code = if (addon) { if (addonCode == 200 && row.isNotEmpty() && row !in rows) 404 else addonCode } else 200
        val body = if (addon) rows[row] ?: CARD else """{"id":7,"name":"Da TMDB","poster_path":"/p.jpg","tv_results":[]}"""
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("").code(code)
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    private val client = MetadataClient(http, json, TmdbClient(http, json, "k", "https://tmdb.it"), { base }, ratings::put, { logs += it }) { clock }

    @Test fun `la scheda viene dall'addon, con le immagini nella misura dell'app`() = runBlocking {
        val d = client.detail(MediaType.SERIES, 7)
        assertEquals(listOf("addon.it/a/segreto/meta/series/tmdb:7/solo=scheda.json"), asked)
        assertEquals("Serie", d.title.name)
        assertEquals(7, d.title.id)
        assertEquals("tt7", d.imdbId)
        assertEquals("https://image.tmdb.org/t/p/w342/p.jpg", d.title.poster)
        assertEquals("https://image.tmdb.org/t/p/w1280/b.jpg", d.title.backdrop)
        assertEquals(8.1, d.title.rating, 0.0)
        assertEquals(24, d.runtimeMin)
        assertEquals(listOf("JP", "US"), d.countries)
        assertEquals("yt", d.trailer)
        assertEquals("2020-10-03", d.releaseDate)
        assertEquals(Season(1, "Saga", 12, "https://image.tmdb.org/t/p/w342/s.jpg"), d.seasons.single())
        assertEquals("Simile", d.similar.single().name)
        assertEquals(mapOf("tt7" to "8.5"), ratings)
    }

    @Test fun `se l'addon non risponde si usa TMDB, senza richiederlo a ogni titolo`() = runBlocking {
        addonCode = 530
        assertEquals("Da TMDB", client.detail(MediaType.SERIES, 7).title.name)
        client.detail(MediaType.SERIES, 8)
        assertEquals(1, asked.count { it.startsWith("addon.it") })
        assertTrue(logs.none { "segreto" in it })
        clock = MetadataClient.PAUSE_MS
        addonCode = 200
        assertEquals("Serie", client.detail(MediaType.SERIES, 7).title.name)
    }

    @Test fun `un titolo che l'addon non conosce non lo mette in pausa`() = runBlocking {
        addonCode = 404
        client.detail(MediaType.SERIES, 7)
        assertNull(client.findByImdb("tt9", MediaType.SERIES))
        assertEquals(2, asked.count { it.startsWith("addon.it") })
    }

    @Test fun `senza l'addon si va diretti a TMDB`() = runBlocking {
        base = null
        client.detail(MediaType.SERIES, 7)
        assertTrue(asked.all { it.startsWith("tmdb.it") })
    }

    @Test fun `le tendenze vengono solo dall'addon, o dai suoi popolari`() = runBlocking {
        rows = mapOf("movie/popolari" to ROW)
        val t = client.trending(MediaType.MOVIE)!!.single()
        assertEquals(listOf("addon.it/a/segreto/catalog/movie/tendenza.json", "addon.it/a/segreto/catalog/movie/popolari.json"), asked)
        assertEquals("Trama", t.overview)
        assertEquals(12, t.id)
        assertEquals("https://image.tmdb.org/t/p/w1280/b.jpg", t.backdrop)
    }

    @Test fun `con l'addon spento le righe non passano da TMDB`() = runBlocking {
        addonCode = 530
        assertNull(client.trending(MediaType.MOVIE))
        assertNull(client.row(MediaType.SERIES, "anime"))
        assertTrue(asked.all { it.startsWith("addon.it") })
    }

    @Test fun `le righe sono solo di ron1n Metadata, se ne ha`() {
        fun addon(id: String, vararg c: AddonCatalog) = AddonManifest("https://$id", id, id, catalogs = c.toList())
        val other = addon("altro", AddonCatalog("movie", "top"))
        val ours = addon(MetadataClient.ADDON_ID, AddonCatalog("movie", "tendenza"), AddonCatalog("movie", "cerca", needsExtra = true))
        val empty = addon(MetadataClient.ADDON_ID, AddonCatalog("movie", "cerca", needsExtra = true))
        assertEquals(listOf(ours), MetadataClient.rowAddons(listOf(other, ours)))
        assertEquals(listOf(other), MetadataClient.rowAddons(listOf(other)))
        assertEquals(listOf(other, empty), MetadataClient.rowAddons(listOf(other, empty)))
    }

    @Test fun `episodi e uscite`() {
        val meta = json.parseToJsonElement(CARD).jsonObject["meta"]!!.jsonObject
        val e = MetadataClient.parseEpisodes(meta).single()
        assertEquals(1 to 2, e.season to e.number)
        assertEquals("2020-10-10", e.airDate)
        assertEquals("https://image.tmdb.org/t/p/w1280/e.jpg", e.stillLarge)
        val a = MetadataClient.parseAiring(meta)
        assertEquals(AiringEpisode(2, 3, "Dopo", "2027-01-05"), a.next)
        assertNull(a.last)
        assertEquals("tt7", a.imdbId)
    }

    @Test fun `un titolo di una riga porta il suo numero TMDB`() {
        val item = StremioAddonClient.parseCatalog(json.parseToJsonElement(
            """{"metas":[{"id":"tmdb:12","type":"movie","name":"A"},{"id":"tt3","type":"movie","name":"B","app_extras":{"tmdbId":3}},{"id":"tt4","type":"movie","name":"C"}]}""").jsonObject)
        assertEquals(listOf(12 to "", 3 to "tt3", 0 to "tt4"), item.map { it.toTitle() }.map { it.id to it.imdbId })
    }

    private companion object {
        const val ROW = """{"metas":[{"id":"tmdb:12","type":"movie","name":"Film","description":"Trama","poster":"https://image.tmdb.org/t/p/w500/p.jpg",
            "background":"https://image.tmdb.org/t/p/original/b.jpg"}]}"""
        const val CARD = """{"meta":{"id":"tt7","type":"series","name":"Serie","poster":"https://image.tmdb.org/t/p/w500/p.jpg",
            "background":"https://image.tmdb.org/t/p/w1920_and_h1080_multi_faces/b.jpg","imdbRating":"8.5","runtime":"24min","country":"JP, US",
            "released":"2020-10-03T00:00:00.000Z","releaseInfo":"2020-","trailers":[{"source":"yt","type":"Trailer"}],
            "app_extras":{"tmdbId":7,"ratings":{"tmdb":{"rating":"8.1"}},"seasons":[{"number":1,"name":"Saga","episodes":12,"poster":"https://image.tmdb.org/t/p/w500/s.jpg"}],
              "nextEpisode":{"season":2,"episode":3,"name":"Dopo","date":"2027-01-05"},
              "similar":[{"id":"tmdb:9","type":"series","name":"Simile","poster":"https://image.tmdb.org/t/p/w500/x.jpg","app_extras":{"tmdbId":9}}]},
            "videos":[{"season":1,"episode":2,"title":"Due","released":"2020-10-10T00:00:00.000Z","thumbnail":"https://image.tmdb.org/t/p/w500/e.jpg"}]}}"""
    }
}
