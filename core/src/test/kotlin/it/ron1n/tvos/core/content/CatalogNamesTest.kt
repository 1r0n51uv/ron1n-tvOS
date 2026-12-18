package it.ron1n.tvos.core.content

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogNamesTest {
    @Test fun `nomi in italiano col tipo, come ron1n-tv`() {
        assertEquals("Popolari - Film", CatalogNames.title("Popular", "top", "movie"))
        assertEquals("Novità - Serie", CatalogNames.title("new", "x", "series"))
        assertEquals("Per te - Film", CatalogNames.title("per te", "for-you", "movie"))
        assertEquals("Anime - Anime", CatalogNames.title("Anime", "a", "anime"))
        assertEquals("For-you - Film", CatalogNames.title("", "for-you", "movie"))
    }

    @Test fun `showInHome falso solo se esplicito`() {
        val m = StremioAddonClient.parseManifest(Json.parseToJsonElement("""{"id":"r","name":"R","catalogs":[
            {"type":"movie","id":"a","name":"A"},{"type":"movie","id":"b","name":"B","showInHome":false},{"type":"series","id":"c","name":"C","showInHome":true}]}""").jsonObject, "https://r")
        assertTrue(m.catalogs[0].showInHome)
        assertFalse(m.catalogs[1].showInHome)
        assertTrue(m.catalogs[2].showInHome)
    }

    @Test fun `parametri obbligatori con opzioni si riempiono, senza opzioni escludono il catalogo`() {
        val m = StremioAddonClient.parseManifest(Json.parseToJsonElement("""{"id":"c","name":"Cinemeta","catalogs":[
            {"type":"movie","id":"top","name":"Popular","extra":[{"name":"genre","options":["Action"]},{"name":"search"},{"name":"skip"}]},
            {"type":"movie","id":"year","name":"New","extra":[{"name":"genre","options":["2026","2025"],"isRequired":true},{"name":"skip"}],"extraRequired":["genre"]},
            {"type":"series","id":"last-videos","name":"Last videos","extra":[{"name":"lastVideosIds","isRequired":true}],"extraRequired":["lastVideosIds"]},
            {"type":"movie","id":"s","name":"Search","extra":[{"name":"search","isRequired":true}]}]}""").jsonObject, "https://c")
        val (top, year, last, search) = m.catalogs
        assertFalse(top.needsExtra); assertEquals("", top.defaultExtra)
        assertFalse(year.needsExtra); assertEquals("genre=2026", year.defaultExtra)
        assertTrue(last.needsExtra)
        assertTrue(search.needsExtra)
    }
}
