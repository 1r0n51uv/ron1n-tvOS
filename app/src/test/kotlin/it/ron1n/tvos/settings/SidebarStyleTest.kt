package it.ron1n.tvos.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** Lo stile della barra laterale scelto con la 0.20.9 (solo acceso o spento) resta quello che si vedeva. */
class SidebarStyleTest {
    @Test fun `chi non l'aveva scelta resta sulla sfumata`() = assertEquals(SidebarStyle.FADE, Settings(surface = SurfaceKind.GLASS_DARK).migrated().sidebarStyle)

    @Test fun `il vetro prende il tono che avevano i pannelli`() {
        assertEquals(SidebarStyle.GLASS, Settings(sidebarGlass = true, surface = SurfaceKind.GLASS).migrated().sidebarStyle)
        assertEquals(SidebarStyle.GLASS_DARK, Settings(sidebarGlass = true, surface = SurfaceKind.GLASS_DARK).migrated().sidebarStyle)
        assertEquals(SidebarStyle.GLASS_DARK, Settings(sidebarGlass = true, surface = SurfaceKind.DARK).migrated().sidebarStyle)
    }

    @Test fun `il riassunto si saltava insieme alla sigla, poi va per conto suo`() {
        val s = Settings(autoSkip = true, sidebarStyle = SidebarStyle.GLASS).migrated()
        assertEquals(true, s.autoSkipRecap)
        assertEquals(SidebarStyle.GLASS, s.sidebarStyle)
        assertEquals(false, Settings().migrated().autoSkipRecap)
        assertEquals(true, s.copy(autoSkip = false).migrated().autoSkipRecap)
        assertEquals(false, s.copy(autoSkipRecap = false).migrated().autoSkipRecap)
    }

    @Test fun `ogni tratto segue il suo interruttore`() {
        val s = Settings(autoSkip = false, autoSkipRecap = true, autoSkipEnd = false)
        // Il prossimo episodio: la scelta della serie vale più di quella generale.
        assertEquals(listOf(false, true, false), listOf(null, true, false).map(s.copy(autoNext = false)::startsNext))
        assertEquals(listOf(true, true, false), listOf(null, true, false).map(s.copy(autoNext = true)::startsNext))
        assertEquals(listOf(false, true, false, false), listOf("intro", "recap", "outro", "movie-credits").map(s::autoSkips))
    }

    @Test fun `una scelta fatta non cambia più con i pannelli`() {
        val s = Settings(sidebarGlass = true).migrated()
        assertEquals(SidebarStyle.GLASS, s.copy(surface = SurfaceKind.DARK).migrated().sidebarStyle)
    }
}
