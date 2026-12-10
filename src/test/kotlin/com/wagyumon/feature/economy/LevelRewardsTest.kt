package com.wagyumon.feature.economy

import com.wagyumon.feature.trainer.TrainerReward
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class LevelRewardsTest {
    private val items = { id: String -> id == "minecraft:bread" }

    @Test fun `valid rewards pass`() {
        LevelRewards.validate(listOf(
            LevelReward(5, money = 1000),
            LevelReward(10, items = mutableListOf(TrainerReward("minecraft:bread", 3)), commands = mutableListOf("say {player}")),
        ), items)
    }

    @Test fun `bad rewards are rejected`() {
        assertThrows(IllegalArgumentException::class.java) { LevelRewards.validate(listOf(LevelReward(1)), items) }
        assertThrows(IllegalArgumentException::class.java) { LevelRewards.validate(listOf(LevelReward(101)), items) }
        assertThrows(IllegalArgumentException::class.java) { LevelRewards.validate(listOf(LevelReward(5), LevelReward(5)), items) }
        assertThrows(IllegalArgumentException::class.java) {
            LevelRewards.validate(listOf(LevelReward(5, items = mutableListOf(TrainerReward("minecraft:stone", 1)))), items)
        }
        assertThrows(IllegalArgumentException::class.java) { LevelRewards.validate(listOf(LevelReward(5, commands = mutableListOf(" "))), items) }
    }
}
