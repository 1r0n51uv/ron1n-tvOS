package it.ron1n.tvos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppLocaleTest {
    @Test fun `1080p diventa una tela di 1440 dp`() = assertEquals(213, AppLocale.densityFor(1920, 1080))
    @Test fun `720p scala di 0,89x`() = assertEquals(142, AppLocale.densityFor(1280, 720))
    @Test fun `4K usa il lato lungo anche in verticale`() = assertEquals(426, AppLocale.densityFor(2160, 3840))
    @Test fun `schermo sconosciuto non cambia nulla`() = assertNull(AppLocale.densityFor(0, 0))
    @Test fun `zoom al 120 per cento ingrandisce tutto`() = assertEquals(256, AppLocale.densityFor(1920, 1080, zoom = 120))
}
