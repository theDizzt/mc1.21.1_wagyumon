package com.wagyumon.feature.quest

import com.wagyumon.feature.trainer.TrainerReward
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class QuestRulesTest {
    private class Record(
        val activeIds: Set<String> = emptySet(),
        val done: Map<String, Long> = emptyMap(),
        val progressMap: Map<Pair<String, Int>, Long> = emptyMap(),
        val inventory: Map<String, Int> = emptyMap(),
    ) : QuestRecord {
        override fun active(id: String) = id in activeIds
        override fun completions(id: String) = done[id] ?: 0L
        override fun progress(id: String, index: Int) = progressMap[id to index] ?: 0L
        override fun held(item: String) = inventory[item] ?: 0
    }
    private val items = { id: String -> id == "minecraft:bread" }
    private fun quest(vararg objectives: QuestObjective, requires: List<String> = emptyList(), repeatable: Boolean = false) =
        QuestDefinition("q1", "테스트", objectives = objectives.toMutableList(), requires = requires.toMutableList(), repeatable = repeatable)

    @Test fun `progress and ready`() {
        val q = quest(QuestObjective("trainer", "gym_01", 2), QuestObjective("deliver", "minecraft:bread", 3))
        val partial = Record(activeIds = setOf("q1"), progressMap = mapOf(("q1" to 0) to 2L), inventory = mapOf("minecraft:bread" to 1))
        assertEquals(2, QuestRules.progress(q, 0, partial))
        assertEquals(1, QuestRules.progress(q, 1, partial))
        assertFalse(QuestRules.ready(q, partial))
        val full = Record(activeIds = setOf("q1"), progressMap = mapOf(("q1" to 0) to 5L), inventory = mapOf("minecraft:bread" to 9))
        assertEquals(2, QuestRules.progress(q, 0, full)) // capped
        assertTrue(QuestRules.ready(q, full))
        assertFalse(QuestRules.ready(q, Record(progressMap = mapOf(("q1" to 0) to 5L), inventory = mapOf("minecraft:bread" to 9)))) // not active
    }

    @Test fun `ordered objectives unlock one after another`() {
        val objectives = arrayOf(QuestObjective("talk", "npc"), QuestObjective("trainer", "gym_01", 2), QuestObjective("visit", "town"))
        val free = quest(*objectives)
        val ordered = quest(*objectives).apply { this.ordered = true }
        val start = Record(activeIds = setOf("q1"))
        assertTrue((0..2).all { QuestRules.unlocked(free, it, start) })
        assertEquals(listOf(true, false, false), (0..2).map { QuestRules.unlocked(ordered, it, start) })
        val step = Record(activeIds = setOf("q1"), progressMap = mapOf(("q1" to 0) to 1L, ("q1" to 1) to 1L))
        assertEquals(listOf(true, true, false), (0..2).map { QuestRules.unlocked(ordered, it, step) }) // 1/2 wins: visit still locked
        val two = Record(activeIds = setOf("q1"), progressMap = mapOf(("q1" to 0) to 1L, ("q1" to 1) to 2L))
        assertTrue(QuestRules.unlocked(ordered, 2, two))
    }

    @Test fun `availability and prerequisites`() {
        val q = quest(QuestObjective("talk", "npc"), requires = listOf("intro"))
        assertFalse(QuestRules.available(q, Record()))
        assertNotNull(QuestRules.startBlock(q, Record(), { it }))
        assertTrue(QuestRules.available(q, Record(done = mapOf("intro" to 1))))
        assertNull(QuestRules.startBlock(q, Record(done = mapOf("intro" to 1)), { it }))
        assertFalse(QuestRules.available(q, Record(done = mapOf("intro" to 1, "q1" to 1))))
        val repeat = quest(QuestObjective("talk", "npc"), repeatable = true)
        assertTrue(QuestRules.available(repeat, Record(done = mapOf("q1" to 3))))
        assertTrue(QuestRules.state(repeat, Record(done = mapOf("q1" to 1)), "done"))
        assertTrue(QuestRules.state(repeat, Record(), "not_started"))
        assertFalse(QuestRules.state(repeat, Record(activeIds = setOf("q1")), "not_started"))
    }

    @Test fun `species matching`() {
        assertTrue(QuestRules.speciesMatches("", "cobblemon", "pikachu"))
        assertTrue(QuestRules.speciesMatches("pikachu", "cobblemon", "pikachu"))
        assertTrue(QuestRules.speciesMatches("cobblemon:pikachu", "cobblemon", "pikachu"))
        assertFalse(QuestRules.speciesMatches("other:pikachu", "cobblemon", "pikachu"))
        assertFalse(QuestRules.speciesMatches("raichu", "cobblemon", "pikachu"))
    }

    @Test fun `validation`() {
        val ok = quest(QuestObjective("capture", "", 3)).apply { rewardItems = mutableListOf(TrainerReward("minecraft:bread", 2)) }
        QuestRules.validate(QuestSettings(mutableListOf(ok)), items)
        assertThrows(IllegalArgumentException::class.java) { QuestRules.validate(quest(QuestObjective("deliver", "minecraft:stone", 1)), items) }
        assertThrows(IllegalArgumentException::class.java) { QuestRules.validate(quest(QuestObjective("visit", "town", 2)), items) }
        assertThrows(IllegalArgumentException::class.java) { QuestRules.validate(quest(), items) } // no objectives
        assertThrows(IllegalArgumentException::class.java) { // unknown prerequisite
            QuestRules.validate(QuestSettings(mutableListOf(quest(QuestObjective("talk", "a"), requires = listOf("missing")))), items)
        }
        val talk = { mutableListOf(QuestObjective("talk", "npc")) }
        val a = QuestDefinition("a", "A", requires = mutableListOf("b"), objectives = talk())
        val b = QuestDefinition("b", "B", requires = mutableListOf("a"), objectives = talk())
        QuestRules.validate(QuestSettings(mutableListOf(a, QuestDefinition("b", "B", objectives = talk()))), items) // a needs b: fine
        assertThrows(IllegalArgumentException::class.java) { QuestRules.validate(QuestSettings(mutableListOf(a, b)), items) } // cycle
    }
}
