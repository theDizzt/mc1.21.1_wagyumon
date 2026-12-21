package com.wagyumon.feature.economy

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ExpRulesTest {
    @Test fun `legacy default follows adjusted battle and capture rates`() {
        val rate = 0.8f.toDouble()
        val effective = ExpRules.trainerRate(rate, 2.0, null)
        assertEquals(720L, ExpRules.battle(720L, rate, effective))
        assertEquals(538L, ExpRules.capture(112, 30, 30, effective))
        assertEquals(0.0, ExpRules.trainerRate(rate, 0.0, null))
        assertEquals(1.5, ExpRules.trainerRate(rate, 1.5, null))
        assertEquals(2.0, ExpRules.trainerRate(rate, 2.0, false))
        assertEquals(rate, ExpRules.trainerRate(rate, 1.5, true))
    }

    @Test fun `trainer multiplier replaces the pokemon base rate`() {
        assertEquals(1800L, ExpRules.battle(720L, 0.8f.toDouble(), 2.0))
        assertEquals(1800L, ExpRules.battle(1800L, 2.0, 2.0))
        assertEquals(900L, ExpRules.battle(720L, 0.8, 1.0))
        assertEquals(0L, ExpRules.battle(720L, 0.0, 2.0))
        assertEquals(0L, ExpRules.battle(720L, 0.8, 0.0))
        assertEquals(0L, ExpRules.capture(150, 30, 30, 0.0))
        assertEquals(ExpRules.MAX_GAIN, ExpRules.battle(999999L, 0.8, 2.0))
    }

    @Test fun `capture experience follows the Cobblemon battle formula`() {
        assertEquals(672L, ExpRules.capture(112, 30, 30))      // same level: base × level / 5
        assertEquals(1558L, ExpRules.capture(112, 30, 10))     // lower-level receiver gets more
        assertEquals(3L, ExpRules.capture(64, 5, 50))          // much higher receiver gets little
        assertEquals(1344L, ExpRules.capture(112, 30, 30, 2.0)) // Cobblemon experienceMultiplier
        assertEquals(1L, ExpRules.capture(0, 1, 100))          // minimum 1
    }

    @Test fun `vanilla xp replacement prices`() {
        assertEquals(500L, ExpRules.enchant(0))
        assertEquals(1500L, ExpRules.enchant(2))
        assertEquals(1200L, ExpRules.anvil(12))
        assertEquals(0L, ExpRules.anvil(-1))
    }
}
