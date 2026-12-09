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
}
