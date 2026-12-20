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

class HomeFixRulesGoogleTest {
    @Test fun `la home di Google TV torna subito indietro`() {
        val r = HomeFixRules()
        assertEquals(HomeFixRules.Action.NOW, r.onWindow("com.google.android.apps.tv.launcherx", "com.google.android.apps.tv.launcherx.home.HomeActivity", 1_000))
        assertEquals(HomeFixRules.Action.NOW, r.onWindow("com.google.android.tvlauncher", "com.google.android.tvlauncher.MainActivity", 2_000))
    }

    @Test fun `le altre schermate del launcher Google restano`() {
        assertEquals(HomeFixRules.Action.NONE, HomeFixRules().onWindow("com.google.android.apps.tv.launcherx", "com.google.android.apps.tv.launcherx.dashboard.DashboardActivity", 1_000))
    }

    @Test fun `una home di sistema trovata sul dispositivo torna indietro`() {
        val r = HomeFixRules().apply { stockHomes = setOf("com.mitv.tvhome/com.mitv.tvhome.MainActivity2") }
        assertEquals(HomeFixRules.Action.NOW, r.onWindow("com.mitv.tvhome", "com.mitv.tvhome.MainActivity2", 1_000))
        assertEquals(HomeFixRules.Action.NONE, r.onWindow("com.mitv.tvhome", "com.mitv.tvhome.Other", 2_000))
    }

    @Test fun `non si rimandano indietro noi stessi né la home di ripiego`() {
        assertEquals(false, HomeFixRules.isCandidateHome("it.ron1n.tvos", "it.ron1n.tvos"))
        assertEquals(false, HomeFixRules.isCandidateHome("com.android.tv.settings", "it.ron1n.tvos"))
        assertEquals(false, HomeFixRules.isCandidateHome("android", "it.ron1n.tvos"))
        assertEquals(true, HomeFixRules.isCandidateHome("com.google.android.apps.tv.launcherx", "it.ron1n.tvos"))
    }
}
