package it.ron1n.tvos.plugins

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Test

class PluginResultsTest {
    @Test fun `legge fonti, intestazioni e sottotitoli`() {
        val r = PluginResults(Gson()).parseJsonResults(
            """[{"name":"A","title":"T","url":"https://x/v.mkv","seeders":5,"headers":{"Referer":"https://x"},"subtitles":[{"url":"https://x/s.srt","language":"it"}],"behaviorHints":{"audioDelayMs":250}},
               {"url":{"url":"https://y/v.mp4"}},{"name":"senza indirizzo"},"testo"]""",
        )
        assertEquals(listOf("https://x/v.mkv", "https://y/v.mp4"), r.map { it.url })
        assertEquals(mapOf("Referer" to "https://x"), r[0].headers)
        assertEquals("it", r[0].subtitles.single().lang)
        assertEquals(5, r[0].seeders)
        assertEquals(250, r[0].audioDelayMs)
    }
}
