package it.ron1n.tvos.core.content

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Dall'id IMDb ai tempi: l'elenco degli anime, le stagioni di TMDB e AniSkip, con una rete finta. */
class AniSkipLookupTest {
    @get:Rule val dir = TemporaryFolder()
    private val failing = mutableSetOf<String>()
    private val asked = mutableListOf<String>()
    private val logs = mutableListOf<String>()
    private var list = LIST
    private var clock = 1_000_000_000_000L
    private lateinit var client: AniSkipClient

    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val url = chain.request().url
        asked += url.host + url.encodedPath
        val body = when (url.host) {
            RAW -> list
            TMDB -> """{"seasons":[{"season_number":0,"episode_count":9},{"season_number":1,"episode_count":61},{"season_number":2,"episode_count":16}]}"""
            else -> """{"found":true,"results":[{"interval":{"startTime":125,"endTime":145},"skipType":"recap","episodeLength":1440}]}"""
        }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("").code(if (url.host in failing) 503 else 200)
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    private fun fresh() { client = AniSkipClient(http, Json, "k", AnimeIds(http, Json, File(dir.root, "ids.tsv"), { logs += it }) { clock }) { logs += it } }
    @Before fun setUp() = fresh()

    /** L'episodio chiesto ad AniSkip, `voce/numero`; null se non è arrivato il riassunto. */
    private fun recap(imdb: String, season: Int, episode: Int): String? = runBlocking {
        client.segments(imdb, season, episode).segments.singleOrNull { it.kind == "recap" }?.let { asked.last().substringAfter("skip-times/") }
    }
    private fun downloads() = asked.count { it.startsWith(RAW) }

    @Test fun `serie con una voce sola, episodio assoluto (One Piece)`() = assertEquals("21/66", recap("tt0388629", 2, 5))

    @Test fun `gli speciali con lo stesso id non nascondono la serie (Naruto)`() = assertEquals("20/66", recap("tt0409591", 2, 5))

    @Test fun `una voce per stagione, anche divisa in due parti (Attack on Titan 3)`() {
        assertEquals("16498/5", recap("tt2560140", 1, 5))
        assertEquals("35760/12", recap("tt2560140", 3, 12))
        assertEquals("38524/1", recap("tt2560140", 3, 13))
    }

    @Test fun `una serie che non è un anime non chiede niente ad AniSkip`() {
        assertEquals(null, recap("tt0903747", 1, 2))
        assertTrue(asked.none { "aniskip" in it })
    }

    @Test fun `l'elenco resta sul dispositivo e si rinnova ogni settimana`() {
        recap("tt0388629", 1, 5); fresh()
        assertEquals("38524/1", recap("tt2560140", 3, 13))
        assertEquals(1, downloads())
        clock += AnimeIds.MAX_AGE_MS + 1
        failing += RAW
        assertEquals("21/5", recap("tt0388629", 1, 5))  // rinnovo fallito: vale quello di prima
        assertEquals(2, downloads())
    }

    @Test fun `un errore o un elenco vuoto non tolgono i salti fino al riavvio`() {
        failing += RAW
        assertEquals(null, recap("tt0388629", 2, 5))
        failing.clear(); list = "[]"
        assertEquals(null, recap("tt0388629", 2, 5))
        list = LIST; failing += TMDB
        assertEquals(null, recap("tt0388629", 2, 5))
        failing.clear()
        assertEquals("21/66", recap("tt0388629", 2, 5))
        assertEquals(3, logs.size)
    }

    private companion object {
        const val RAW = "raw.githubusercontent.com"
        const val TMDB = "api.themoviedb.org"
        const val LIST = """[ {"type":"TV","imdb_id":["tt0388629"],"mal_id":21,"themoviedb_id":{"tv":37854},"tvdb_id":81797},
            {"type":"TV","imdb_id":["tt0409591"],"mal_id":20,"themoviedb_id":{"tv":46260}},
            {"type":"SPECIAL","imdb_id":["tt0409591"],"mal_id":7367,"themoviedb_id":{"tv":46260},"season":{"tvdb":0,"tmdb":0}},
            {"type":"OVA","imdb_id":["tt0409591"],"mal_id":1074,"themoviedb_id":{"tv":46260},"season":{"tvdb":0,"tmdb":0}},
            {"type":"MOVIE","imdb_id":["tt0119698"],"mal_id":164,"themoviedb_id":{"movie":[128]}}, {"type":"ONA","anidb_id":5},
            {"type":"TV","imdb_id":["tt2560140"],"mal_id":16498,"themoviedb_id":{"tv":1429},"season":{"tvdb":1,"tmdb":1}},
            {"type":"TV","imdb_id":["tt2560140"],"mal_id":35760,"themoviedb_id":{"tv":1429},"season":{"tvdb":3,"tmdb":3}},
            {"type":"TV","imdb_id":["tt2560140"],"mal_id":38524,"themoviedb_id":{"tv":1429},"season":{"tvdb":3,"tmdb":3},"episode_offset":{"tvdb":12,"tmdb":12}} ]"""
    }
}
