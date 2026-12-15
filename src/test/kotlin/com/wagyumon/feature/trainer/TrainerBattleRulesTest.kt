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

    @Test fun `selection preserves order and rejects stale duplicate or incomplete lists`() {
        val available = mapOf(1 to "A", 2 to "B", 3 to "C")
        assertEquals(listOf("C", "A"), TrainerBattleRules.selectedTeam(available, listOf(3, 1), 2))
        assertEquals(null, TrainerBattleRules.selectedTeam(available, listOf(1, 1), 2))
        assertEquals(null, TrainerBattleRules.selectedTeam(available, listOf(1, 4), 2))
        assertEquals(null, TrainerBattleRules.selectedTeam(available, listOf(1), 2))
        assertEquals(listOf("B", "C", "A"), TrainerBattleRules.selectedTeam(available, listOf(2, 3, 1), 6))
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

    private fun member(name: String, dex: Int, types: List<String> = listOf("normal"), item: String? = null,
                       legendary: Boolean = false, moves: List<String> = listOf("tackle")) =
        TrainerBattleRules.Member(name, dex, types, item, legendary, moves)

    @Test fun `no clauses never block`() {
        val team = listOf(member("a", 1, item = "x", legendary = true, moves = listOf("fissure")), member("b", 1, item = "x"))
        assertNull(TrainerBattleRules.clauseViolation(emptyList(), team))
    }

    @Test fun `species item and legendary clauses`() {
        assertNotNull(TrainerBattleRules.clauseViolation(listOf("species"), listOf(member("a", 25), member("b", 25))))
        assertNull(TrainerBattleRules.clauseViolation(listOf("species"), listOf(member("a", 25), member("b", 26))))
        assertNotNull(TrainerBattleRules.clauseViolation(listOf("item"), listOf(member("a", 1, item = "cobblemon:leftovers"), member("b", 2, item = "cobblemon:leftovers"))))
        assertNull(TrainerBattleRules.clauseViolation(listOf("item"), listOf(member("a", 1), member("b", 2))))
        assertNotNull(TrainerBattleRules.clauseViolation(listOf("legendary"), listOf(member("a", 150, legendary = true))))
    }

    @Test fun `monotype needs one shared type`() {
        val ok = listOf(member("a", 1, listOf("grass", "poison")), member("b", 2, listOf("Poison")))
        assertNull(TrainerBattleRules.clauseViolation(listOf("monotype"), ok))
        assertNotNull(TrainerBattleRules.clauseViolation(listOf("monotype"), ok + member("c", 3, listOf("fire"))))
    }

    @Test fun `move clauses match move ids`() {
        assertNotNull(TrainerBattleRules.clauseViolation(listOf("ohko"), listOf(member("a", 1, moves = listOf("Sheer Cold")))))
        assertNotNull(TrainerBattleRules.clauseViolation(listOf("evasion"), listOf(member("a", 1, moves = listOf("doubleteam")))))
        assertNotNull(TrainerBattleRules.clauseViolation(listOf("batonpass"), listOf(member("a", 1, moves = listOf("batonpass")))))
        assertNull(TrainerBattleRules.clauseViolation(listOf("ohko", "sleep", "bag"), listOf(member("a", 1))))
    }

    @Test fun `battle-time clauses go to the format and unknown clauses are rejected`() {
        assertEquals(listOf("Sleep Clause Mod", "Bag Clause"), TrainerBattleRules(clauses = mutableListOf("sleep", "species", "bag")).formatRules())
        assertThrows(IllegalArgumentException::class.java) { TrainerBattleRules(clauses = mutableListOf("nope")).validate("t") }
        assertThrows(IllegalArgumentException::class.java) { TrainerBattleRules(clauses = mutableListOf("bag", "bag")).validate("t") }
    }
}
