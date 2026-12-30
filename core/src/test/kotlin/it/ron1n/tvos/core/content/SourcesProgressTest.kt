package it.ron1n.tvos.core.content

import org.junit.Assert.assertEquals
import org.junit.Test

/** L'elenco dei fornitori nella selezione delle fonti: tutti da subito, poi uno alla volta smettono di caricare. */
class SourcesProgressTest {
    private fun s(addon: String, title: String) = AddonStream(addon, addon, title, url = "http://x/$title")

    @Test fun `tutti i fornitori si vedono prima che rispondano`() {
        val u = SourcesProgress(listOf(listOf("Addon"), listOf("AnimeUnity", "AnimeSaturn"), listOf("On Demand"))).now()
        assertEquals(listOf("Addon", "AnimeUnity", "AnimeSaturn", "On Demand"), u.providers)
        assertEquals(u.providers.toSet(), u.pending)
    }

    @Test fun `chi risponde smette di caricare e resta al suo posto anche senza sorgenti`() {
        val p = SourcesProgress(listOf(listOf("Addon"), listOf("AnimeUnity", "AnimeSaturn")))
        p.answer(1, "AnimeSaturn", listOf(s("AnimeSaturn", "b")))
        val u = p.answer(0, "Addon", emptyList())
        assertEquals(listOf("Addon", "AnimeUnity", "AnimeSaturn"), u.providers)
        assertEquals(setOf("AnimeUnity"), u.pending)
        assertEquals(listOf("b"), u.streams.map { it.title })
    }

    @Test fun `le sorgenti restano nell'ordine dei gruppi`() {
        val p = SourcesProgress(listOf(listOf("A"), listOf("P")))
        p.answer(1, "P", listOf(s("P", "plugin")))
        assertEquals(listOf("addon", "plugin"), p.answer(0, "A", listOf(s("A", "addon"))).streams.map { it.title })
    }

    @Test fun `due fornitori con lo stesso nome finiscono insieme`() {
        val p = SourcesProgress(listOf(listOf("Torrentio", "Torrentio")))
        assertEquals(listOf("Torrentio"), p.now().providers)
        assertEquals(setOf("Torrentio"), p.answer(0, "Torrentio", emptyList()).pending)
        assertEquals(emptySet<String>(), p.answer(0, "Torrentio", emptyList()).pending)
    }

    @Test fun `chi ha sorgenti sale uno dopo l'altro, chi cerca o non ha niente resta in fondo`() {
        val p = SourcesProgress(listOf(listOf("A", "B", "C", "D")))
        assertEquals(listOf("A", "B", "C", "D"), p.now().ordered())
        assertEquals(listOf("C", "A", "B", "D"), p.answer(0, "C", listOf(s("C", "c"))).ordered())
        assertEquals(listOf("C", "B", "D", "A"), p.answer(0, "A", emptyList()).ordered())
        assertEquals(listOf("C", "B", "D", "A"), p.answer(0, "B", listOf(s("B", "b"))).ordered())
        assertEquals(listOf("C", "B", "D", "A"), p.answer(0, "D", listOf(s("D", "d"))).ordered())
    }

    @Test fun `il predefinito è il primo del suo gruppo, in cima solo quando ha sorgenti`() {
        val p = SourcesProgress(listOf(listOf("A", "B", "C")))
        assertEquals(listOf("C", "A", "B"), p.now().ordered("C"))
        assertEquals(listOf("A", "C", "B"), p.answer(0, "A", listOf(s("A", "a"))).ordered("C"))
        assertEquals(listOf("C", "A", "B"), p.answer(0, "C", listOf(s("C", "c"))).ordered("C"))
    }
}
