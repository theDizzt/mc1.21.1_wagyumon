package com.wagyumon.feature.trainer

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TrainerBattleRulesTest {
    @Test fun `fixed mode keeps written levels`() {
        assertEquals(listOf(8, 7), TrainerBattleRules.scaledLevels("fixed", listOf(8, 7), 50))
    }

    @Test fun `scaling moves the top member to player top plus offset and keeps gaps`() {
        assertEquals(listOf(55, 52, 50), TrainerBattleRules.scaledLevels("common", listOf(20, 17, 15), 50))
        assertEquals(listOf(30, 28), TrainerBattleRules.scaledLevels("equal", listOf(60, 58), 30))
    }

    @Test fun `scaled levels are clamped to 1-100`() {
        assertEquals(listOf(100, 100), TrainerBattleRules.scaledLevels("drowned", listOf(10, 9), 70))
        assertEquals(listOf(5, 1), TrainerBattleRules.scaledLevels("equal", listOf(50, 30), 5))
    }

    @Test fun `level cap lowers and optionally raises`() {
        assertEquals(50, TrainerBattleRules.cappedLevel(72, 50, raise = false))
        assertEquals(30, TrainerBattleRules.cappedLevel(30, 50, raise = false))
        assertEquals(50, TrainerBattleRules.cappedLevel(30, 50, raise = true))
        assertEquals(72, TrainerBattleRules.cappedLevel(72, 0, raise = true))
    }

    @Test fun `participants skip fainted members only when limited and not healed`() {
        val alive = listOf(false, true, true, false, true)
        assertEquals(listOf(1, 2), TrainerBattleRules.participants(alive, 2, heal = false))
        assertEquals(listOf(0, 1), TrainerBattleRules.participants(alive, 2, heal = true))
        assertEquals(alive.indices.toList(), TrainerBattleRules.participants(alive, 0, heal = false))
    }

    @Test fun `copies are used only for party size or level cap`() {
        assertFalse(TrainerBattleRules(fullHeal = true, format = "doubles", levelMode = "rare").usesCopies())
        assertTrue(TrainerBattleRules(partySize = 3).usesCopies())
        assertTrue(TrainerBattleRules(levelCap = 50).usesCopies())
    }

    @Test fun `validation rejects bad values`() {
        TrainerBattleRules(levelMode = "epic", format = "triples", partySize = 6, levelCap = 100, raiseToCap = true).validate("t")
        assertThrows(IllegalArgumentException::class.java) { TrainerBattleRules(levelMode = "boss").validate("t") }
        assertThrows(IllegalArgumentException::class.java) { TrainerBattleRules(format = "rotation").validate("t") }
        assertThrows(IllegalArgumentException::class.java) { TrainerBattleRules(partySize = 7).validate("t") }
        assertThrows(IllegalArgumentException::class.java) { TrainerBattleRules(raiseToCap = true).validate("t") }
    }
}
