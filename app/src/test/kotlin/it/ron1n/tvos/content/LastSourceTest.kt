package it.ron1n.tvos.content

import it.ron1n.tvos.core.content.AddonStream
import it.ron1n.tvos.core.content.PlayingSource
import it.ron1n.tvos.player.PlaybackPositions
import it.ron1n.tvos.player.WatchEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** «Continua a guardare» senza predefinita: si riparte dall'ultima fonte riprodotta. */
class LastSourceTest {
    private fun direct(name: String, url: String, addon: String = "A") = AddonStream(addon, name, "", url = url)
    private fun torrent(name: String, hash: String, idx: Int? = null) = AddonStream("A", name, "", infoHash = hash, fileIdx = idx)
    private fun entry(key: String, addon: String = "A", tmdb: Int = 1) = WatchEntry(key, key, type = "SERIES", tmdbId = tmdb, addon = addon)

    @Test fun `indirizzo scaduto, si ritrova la stessa fonte e non la migliore`() {
        val best = direct("4K", "https://c/1?t=new"); val used = direct("720p", "https://c/2?t=new")
        val last = entry("tt1:1:1").copy(url = "https://c/2?t=old", quality = "HD")
        assertEquals(used, SourcesSearch.lastPick(listOf(best, used), last))
        assertEquals(used, SourcesSearch.lastPick(listOf(best, used), last.copy(url = "https://altro/x", quality = "", label = PlayingSource.labelOf(used))))
    }

    @Test fun `un torrent si ritrova dall'hash`() {
        val a = torrent("1080p uno", "aaa"); val b = torrent("1080p due", "bbb")
        assertEquals(b, SourcesSearch.lastPick(listOf(direct("4K", "https://c/1"), a, b), entry("tt1:1:1").copy(url = "http://127.0.0.1:9/x", infoHash = "BBB")))
    }

    @Test fun `episodio dopo, stesso genere e stessa qualità`() {
        val list = listOf(direct("4K", "https://c/1"), direct("1080p", "https://c/2"), torrent("4K", "aaa"), torrent("1080p", "bbb"))
        assertEquals("https://c/2", SourcesSearch.lastPick(list, entry("tt1:1:1").copy(quality = "FHD"))?.url)
        assertEquals("bbb", SourcesSearch.lastPick(list, entry("tt1:1:1").copy(quality = "FHD", infoHash = "zzz"))?.infoHash)
        // Quel genere non c'è più: quello che resta del fornitore.
        assertEquals("https://c/1", SourcesSearch.lastPick(list.take(2), entry("tt1:1:1").copy(infoHash = "zzz"))?.url)
    }

    @Test fun `gli altri fornitori non contano`() =
        assertNull(SourcesSearch.lastPick(listOf(direct("4K", "https://c/1", addon = "B")), entry("tt1:1:1")))

    @Test fun `senza fonte vale quella dell'episodio più recente della serie`() {
        val all = listOf(entry("tt9:1:1", tmdb = 9), entry("tt1:1:3", addon = ""), entry("tt1:1:2", addon = "B"), entry("tt1:1:1"))
        assertEquals("B", PlaybackPositions.lastSource(entry("tt1:1:4", addon = ""), all)?.addon)
        assertEquals("C", PlaybackPositions.lastSource(entry("tt1:1:4", addon = "C"), all)?.addon)
        assertNull(PlaybackPositions.lastSource(entry("tt5:1:1", addon = "", tmdb = 5), all))
    }

    @Test fun `la voce passa intera da una schermata all'altra`() {
        val e = entry("tt1:1:1").copy(infoHash = "abc", fileIdx = 3, label = "n|t", headers = mapOf("Referer" to "x"))
        assertEquals(e, WatchEntry.fromText(e.toText()))
        assertNull(WatchEntry.fromText(null))
    }
}
