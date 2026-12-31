package it.ron1n.tvos.core.content

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StremioAddonTest {
    private fun obj(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun `normalizza gli indirizzi degli addon`() {
        assertEquals("https://x.io/abc", StremioAddonClient.normalize("stremio://x.io/abc/manifest.json"))
        assertEquals("https://x.io/abc", StremioAddonClient.normalize(" https://x.io/abc/ "))
    }

    @Test fun `manifest con risorse come nomi o come oggetti`() {
        val m = StremioAddonClient.parseManifest(obj("""{"id":"org.cinemeta","name":"Cinemeta","version":"3.0.0",
            "types":["movie","series"],"resources":["catalog",{"name":"stream","types":["movie"]}],
            "catalogs":[{"type":"movie","id":"top","name":"Popolari"}]}"""), "https://v3-cinemeta.strem.io")
        assertTrue(m.provides("catalog"))
        assertTrue(m.provides("stream"))
        assertEquals("top", m.catalogs.single().id)
    }

    @Test fun `catalogo salta i tipi sconosciuti`() {
        val items = StremioAddonClient.parseCatalog(obj("""{"metas":[
            {"id":"tt0068646","type":"movie","name":"Il Padrino","poster":"p","releaseInfo":"1972"},
            {"id":"x","type":"channel","name":"Canale"}]}"""))
        assertEquals(listOf("tt0068646"), items.map { it.id })
        assertEquals("1972", items[0].year)
    }

    @Test fun `fonti dirette e torrent, senza quelle vuote`() {
        val s = StremioAddonClient.parseStreams(obj("""{"streams":[
            {"name":"Prova","title":"1080p","url":"https://v/1.mp4"},
            {"infoHash":"abcd","fileIdx":3,"description":"4K"},
            {"name":"Vuota"}]}"""), "Addon")
        assertEquals(2, s.size)
        assertEquals("https://v/1.mp4", s[0].url)
        assertEquals(3, s[1].fileIdx)
        assertEquals("Addon", s[1].name)
    }

    @Test fun `un manifest si riscarica se è vecchio o letto con una versione precedente`() {
        val m = AddonManifest("https://a.it", "a", "A", fetchedAt = 1_000, schema = AddonManifest.SCHEMA)
        assertFalse(m.stale(now = 61_000, maxAgeMs = 60_000))
        assertTrue(m.stale(now = 61_001, maxAgeMs = 60_000))
        assertTrue(m.copy(schema = AddonManifest.SCHEMA - 1).stale(now = 1_000, maxAgeMs = 60_000))
    }

    @Test fun `di un torrent si tengono i tracker della fonte e il nome del file`() {
        val o = Json.parseToJsonElement("""{"streams":[
            {"infoHash":"abcdef0123456789abcdef0123456789abcdef01","fileIdx":2,"sources":["tracker:udp://a.org:80","dht:abc"],"behaviorHints":{"filename":"Film.mkv"}},
            {"url":"magnet:?xt=urn:btih:abcdef0123456789abcdef0123456789abcdef02&tr=udp%3A%2F%2Fb.org%3A81"}]}""").jsonObject
        val (a, b) = StremioAddonClient.parseStreams(o, "x")
        assertEquals(listOf("udp://a.org:80"), a.trackers); assertEquals("Film.mkv", a.filename)
        assertEquals("", b.url); assertEquals("abcdef0123456789abcdef0123456789abcdef02", b.infoHash); assertEquals(listOf("udp://b.org:81"), b.trackers)
    }
}
