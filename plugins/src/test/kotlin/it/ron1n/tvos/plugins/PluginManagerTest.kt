package it.ron1n.tvos.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginManagerTest {
    @Test fun `legge il manifest di un repository di plugin Nuvio`() {
        val repo = PluginManager.parseManifest("https://x.io/m/manifest.json", """{"name":"PriSynx","version":"1","scrapers":[
            {"id":"a","name":"DualSync","filename":"providers/a.js","supportedTypes":["movie","series","tv"],"enabled":true},
            {"id":"b","name":"Spento","filename":"providers/b.js","enabled":false},
            {"name":"Senza id","filename":"x.js"}]}""")
        assertEquals("PriSynx", repo.name)
        assertEquals(listOf("a", "b"), repo.scrapers.map { it.id })
        assertTrue(!repo.scrapers[1].enabled)
        assertEquals(listOf("movie", "series", "tv"), repo.scrapers[0].supportedTypes)
    }

    @Test fun `un addon Stremio non è un repository di plugin`() {
        val r = runCatching { PluginManager.parseManifest("https://x.io/manifest.json", """{"id":"org.x","name":"X","resources":["catalog"]}""") }
        assertTrue(r.isFailure)
    }
}
