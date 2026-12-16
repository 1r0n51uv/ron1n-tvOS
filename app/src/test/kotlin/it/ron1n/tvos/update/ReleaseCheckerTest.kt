package it.ron1n.tvos.update

import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseCheckerTest {

    private val checker = ReleaseChecker(OkHttpClient(), Json { ignoreUnknownKeys = true }, "0.1.0")

    @Test fun `confronto delle versioni`() {
        assertTrue(ReleaseChecker.isNewer("0.1.0", "v0.1.1"))
        assertTrue(ReleaseChecker.isNewer("0.9.9", "1.0.0"))
        assertTrue(ReleaseChecker.isNewer("1.2", "1.2.1"))
        assertFalse(ReleaseChecker.isNewer("1.0.0", "v1.0.0"))
        assertFalse(ReleaseChecker.isNewer("1.10.0", "1.9.9"))
        assertFalse(ReleaseChecker.isNewer("1.0.0", ""))
        assertTrue(ReleaseChecker.isNewer("", "0.0.1"))
    }

    @Test fun `pulizia del tag`() {
        assertEquals("1.2.3", ReleaseChecker.cleanVersion(" v1.2.3 "))
        assertEquals("1.2.3", ReleaseChecker.cleanVersion("V1.2.3"))
    }

    @Test fun `legge la release di GitHub e prende il primo APK`() {
        val body = """
            {"tag_name":"v0.2.0","name":"0.2.0","body":"- novità","draft":false,
             "assets":[{"name":"note.txt","browser_download_url":"https://x/note.txt"},
                       {"name":"ron1n-tvos-0.2.0.apk","browser_download_url":"https://x/a.apk","size":1}]}
        """.trimIndent()
        val r = checker.parse(body)!!
        assertEquals("0.2.0", r.version)
        assertEquals("https://x/a.apk", r.apkUrl)
        assertEquals("- novità", r.notes)
    }

    @Test fun `senza APK non c'è aggiornamento`() {
        assertNull(checker.parse("""{"tag_name":"v0.2.0","assets":[]}"""))
    }
}
