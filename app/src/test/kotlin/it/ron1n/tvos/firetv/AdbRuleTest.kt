package it.ron1n.tvos.firetv

import it.ron1n.tvos.firetv.AdbRule.Step
import org.junit.Assert.assertEquals
import org.junit.Test

class AdbRuleTest {
    @Test fun `spento si riaccende, qualunque cosa risponda`() {
        listOf(true, false, null).forEach { assertEquals(Step.TURN_ON, AdbRule.step(enabled = false, listening = it)) }
    }

    @Test fun `acceso ma muto si riavvia`() = assertEquals(Step.RESTART, AdbRule.step(enabled = true, listening = false))

    @Test fun `se risponde, o non si sa, non si tocca`() {
        assertEquals(Step.NONE, AdbRule.step(enabled = true, listening = true))
        assertEquals(Step.NONE, AdbRule.step(enabled = true, listening = null))
    }
}
