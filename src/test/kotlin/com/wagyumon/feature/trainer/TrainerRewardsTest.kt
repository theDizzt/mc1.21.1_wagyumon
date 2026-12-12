package com.wagyumon.feature.trainer

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TrainerRewardsTest {
    @Test fun `level bonus applies only with scaling`() {
        assertEquals(1.5, TrainerRewards.multiplier(1.5, "fixed", true), 1e-9)
        assertEquals(1.5, TrainerRewards.multiplier(1.5, "rare", false), 1e-9)
        assertEquals(2.1, TrainerRewards.multiplier(1.5, "rare", true), 1e-9)
        assertEquals(2.5, TrainerRewards.multiplier(1.0, "drowned", true), 1e-9)
    }

    @Test fun `counts round and keep at least one`() {
        assertEquals(3, TrainerRewards.count(2, 1.5))
        assertEquals(1, TrainerRewards.count(1, 0.1))
        assertEquals(0, TrainerRewards.count(5, 0.0))
        assertEquals(TrainerRewards.MAX_COUNT, TrainerRewards.count(64, 100.0))
        assertEquals(150, TrainerRewards.experience(100, 1.5))
        assertEquals(0, TrainerRewards.experience(100, 0.0))
    }

    @Test fun `commands scale x placeholders only`() {
        assertEquals("cobbledollars give {player} 750", TrainerRewards.command("cobbledollars give {player} {x:500}", 1.5))
        assertEquals("give {player} minecraft:apple 5", TrainerRewards.command("give {player} minecraft:apple 5", 3.0))
    }

    @Test fun `format trims zeros`() {
        assertEquals("1.5", TrainerRewards.format(1.5))
        assertEquals("2", TrainerRewards.format(2.0))
        assertEquals("0.25", TrainerRewards.format(0.25))
    }

    @Test fun `prize from base and top level, fixed, amulet coin`() {
        assertEquals(1600L, TrainerRewards.prize(0, 16, 100, 1.0, false))
        assertEquals(3000L, TrainerRewards.prize(0, 100, 20, 1.5, false))
        assertEquals(6000L, TrainerRewards.prize(0, 100, 20, 1.5, true))
        assertEquals(0L, TrainerRewards.prize(0, 0, 50, 1.0, true))
        assertEquals(0L, TrainerRewards.prize(0, 16, 50, 0.0, false))
        assertEquals(5000L, TrainerRewards.prize(5000, 16, 50, 3.0, false)) // fixed ignores multiplier
        assertEquals(10000L, TrainerRewards.prize(5000, 16, 50, 3.0, true))
        assertEquals(com.wagyumon.feature.economy.MoneyRules.MAX, TrainerRewards.prize(com.wagyumon.feature.economy.MoneyRules.MAX, 0, 1, 1.0, true))
    }

    @Test fun `reward money scales, rounds and caps without amulet coin`() {
        assertEquals(0L, TrainerRewards.money(0, 2.0))
        assertEquals(0L, TrainerRewards.money(1000, 0.0))
        assertEquals(1000L, TrainerRewards.money(1000, 1.0))
        assertEquals(1500L, TrainerRewards.money(1000, 1.5))
        assertEquals(3L, TrainerRewards.money(5, 0.5)) // 2.5 → 3
        assertEquals(com.wagyumon.feature.economy.MoneyRules.MAX, TrainerRewards.money(com.wagyumon.feature.economy.MoneyRules.MAX, 10.0))
    }
}
