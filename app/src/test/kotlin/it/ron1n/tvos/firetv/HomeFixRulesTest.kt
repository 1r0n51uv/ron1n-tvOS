package it.ron1n.tvos.firetv

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeFixRulesTest {
    private val home = "com.amazon.tv.launcher.ui.HomeActivity_vNext"

    @Test fun `la home di Amazon torna subito indietro`() {
        val r = HomeFixRules()
        r.onWindow("com.netflix.ninja", "Main", 1_000)
        assertEquals(HomeFixRules.Action.NOW, r.onWindow(HomeFixRules.AMAZON_HOME, home, 2_000))
    }

    @Test fun `le impostazioni di Fire OS restano raggiungibili`() {
        val r = HomeFixRules()
        assertEquals(HomeFixRules.Action.NONE, r.onWindow(HomeFixRules.AMAZON_HOME, "com.amazon.tv.launcher.ui.MainSettingsActivity", 1_000))
        r.onWindow("com.amazon.tv.settings.v2", "Trampoline", 2_000)
        assertEquals(HomeFixRules.Action.AFTER_SETTLE, r.onWindow(HomeFixRules.AMAZON_HOME, home, 2_200))
    }

    @Test fun `le altre app non si toccano`() {
        assertEquals(HomeFixRules.Action.NONE, HomeFixRules().onWindow("com.google.android.youtube.tv", "HomeActivity", 1_000))
    }
}
