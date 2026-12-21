package com.wagyumon.feature.spawn

import kotlin.random.Random
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class BossRulesTest {
    @Test fun `all initial perfect stat combinations retain at least three perfect IVs`() {
        for (mask in 0..63) for (seed in 0..31) {
            val before = List(6) { if (mask and (1 shl it) != 0) 31 else it }
            val changes = BossRules.upgrades(before, Random(seed))
            assertEquals(changes.size, changes.distinct().size)
            assertTrue(changes.all { before[it] < 31 })
            val after = before.mapIndexed { i, v -> if (i in changes) 31 else v }
            assertEquals(maxOf(3, before.count { it == 31 }), after.count { it == 31 })
            assertTrue(BossRules.upgrades(after).isEmpty())
        }
    }

    @Test fun `spawn and reward chance boundaries`() {
        assertFalse(BossRules.roll(0.0))
        assertFalse(BossRules.roll(Double.NaN))
        assertTrue(BossRules.roll(100.0))
    }
}
