package com.wagyumon.feature.economy

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ExpRulesTest {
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
