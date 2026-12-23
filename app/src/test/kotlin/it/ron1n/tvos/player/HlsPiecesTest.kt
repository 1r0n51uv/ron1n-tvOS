package it.ron1n.tvos.player

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class HlsPiecesTest {
    private val master = """
        #EXTM3U
        #EXT-X-STREAM-INF:BANDWIDTH=4500000,CODECS="avc1.640028,mp4a.40.2",RESOLUTION=1920x1080
        video?rendition=1080p
        #EXT-X-STREAM-INF:BANDWIDTH=1200000,CODECS="avc1.640028,mp4a.40.2",RESOLUTION=854x480
        video?rendition=480p
        #EXT-X-STREAM-INF:BANDWIDTH=64000,CODECS="mp4a.40.2"
        audio
    """.trimIndent()

    @Test fun `sceglie la qualità più leggera con le immagini`() {
        assertEquals("https://h/playlist/video?rendition=480p", HlsPieces.lightest(master, "https://h/playlist/1?token=x"))
        assertNull(HlsPieces.lightest("#EXTM3U\n#EXTINF:4,\na.ts", "https://h/a.m3u8"))
    }

    @Test fun `l'audio a parte si preferisce al video`() {
        val apart = "#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"English\",DEFAULT=NO,URI=\"en?t=1\"\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"Italian\",DEFAULT=YES,URI=\"it?t=1\"\n#EXT-X-STREAM-INF:BANDWIDTH=1,RESOLUTION=1x1\nv"
        assertEquals("https://h/p/it?t=1", HlsPieces.soundtrack(apart, "https://h/p/m"))
        assertEquals("https://h/playlist/audio", HlsPieces.soundtrack(master, "https://h/playlist/1"))
        assertNull(HlsPieces.soundtrack("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,CODECS=\"avc1.640028,mp4a.40.2\",RESOLUTION=1x1\nv", "https://h/m"))
    }

    @Test fun `i pezzi hanno inizio, intervallo e numero`() {
        val s = HlsPieces.parse("#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:5\n#EXT-X-MAP:URI=\"i.mp4\",BYTERANGE=\"100@0\"\n#EXTINF:4.5,\n#EXT-X-BYTERANGE:200@100\nv.mp4\n#EXTINF:4.5,\n#EXT-X-BYTERANGE:300\nv.mp4", "https://h/x/a.m3u8")
        assertEquals(listOf(0L, 4_500L), s.map { it.startMs })
        assertEquals(listOf(5L, 6L), s.map { it.sequence })
        assertEquals(listOf(HlsPieces.Range(200, 100), HlsPieces.Range(300, 300)), s.map { it.range })
        assertEquals("https://h/x/i.mp4", s[1].initUri)
    }

    @Test fun `la playlist può stare nell'indirizzo`() {
        assertEquals("#EXTM3U\na+b", HlsPieces.inline("data:application/x-mpegURL;base64,I0VYVE0zVQphK2I="))
        assertEquals("#EXTM3U\na+b", HlsPieces.inline("data:application/x-mpegURL,%23EXTM3U%0Aa+b"))
    }

    @Test fun `i flussi protetti non si leggono`() {
        assertThrows(HlsPieces.Unsupported::class.java) { HlsPieces.parse("#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"k\"\n#EXTINF:4,\na.ts", "https://h/a") }
    }

    @Test fun `scarica e decifra solo il pezzo cercato`() {
        val key = ByteArray(16) { it.toByte() }
        val plain = "secondo pezzo".toByteArray()
        val crypted = Cipher.getInstance("AES/CBC/PKCS5Padding").run { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(HlsPieces.iv(1))); doFinal(plain) }
        val asked = ArrayList<String>()
        val pages = mapOf("/m" to master.toByteArray(), "/video" to "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"/key\"\n#EXTINF:10,\n/0.ts\n#EXTINF:10,\n/1.ts\n#EXT-X-ENDLIST".toByteArray(), "/key" to key, "/1.ts" to crypted)
        // Un server finto: risponde l'interceptor, senza rete.
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val r = chain.request()
            asked += r.url.encodedPath + "|" + r.header("Referer")
            val b = pages[r.url.encodedPath]
            Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(if (b == null) 404 else 200).message("").body((b ?: ByteArray(0)).toResponseBody()).build()
        }.build()
        val into = File.createTempFile("pezzo", ".tmp")
        try {
            val p = HlsPieces(http, "http://h/m", mapOf("Referer" to "r"))
            assertEquals(3_000L, p.pieceAt(13_000, into))
            assertArrayEquals(plain, into.readBytes())
            assertNull("oltre la fine", p.pieceAt(60_000, into))
            assertEquals(listOf("/m|r", "/video|r", "/key|r", "/1.ts|r"), asked)
        } finally { into.delete() }
    }

    @Test fun `dell'inizio di un pezzo si scarica solo quello che serve`() {
        val key = ByteArray(16) { it.toByte() }
        val plain = ByteArray(HlsPieces.HEAD_BYTES.toInt() * 2) { (it / 7).toByte() }
        val crypted = Cipher.getInstance("AES/CBC/PKCS5Padding").run { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(HlsPieces.iv(0))); doFinal(plain) }
        val head = HlsPieces.HEAD_BYTES.toInt()
        for (ranges in listOf(true, false)) {
            val asked = ArrayList<String?>()
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                val r = chain.request()
                val b = when (r.url.encodedPath) {
                    "/key" -> key
                    "/0.ts" -> { asked += r.header("Range"); if (ranges) crypted.copyOf(head) else crypted }
                    else -> "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"/key\"\n#EXTINF:10,\n/0.ts\n#EXT-X-ENDLIST".toByteArray()
                }
                Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(if (ranges) 206 else 200).message("").body(b.toResponseBody()).build()
            }.build()
            val into = File.createTempFile("pezzo", ".tmp")
            try {
                assertEquals(0L, HlsPieces(http, "http://h/m", emptyMap()).pieceAt(7_000, into, head = true))
                assertArrayEquals(plain.copyOf(head), into.readBytes())
                assertEquals(listOf<String?>("bytes=0-${head - 1}"), asked)
            } finally { into.delete() }
        }
    }
}
