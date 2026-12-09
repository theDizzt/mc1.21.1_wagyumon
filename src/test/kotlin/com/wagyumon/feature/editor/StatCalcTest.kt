package com.wagyumon.feature.editor

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class StatCalcTest {
    private val garchomp = listOf(108, 130, 95, 80, 85, 102)

    @Test fun `matches the reference garchomp example`() {
        // Lv.78 Adamant (Atk up, Sp. Atk down), the standard worked example of the stat formula.
        val stats = StatCalc.stats(garchomp, listOf(24, 12, 30, 16, 23, 5), listOf(74, 190, 91, 48, 84, 23), 78, raised = 1, lowered = 3)
        assertEquals(listOf(289, 278, 193, 135, 171, 171), stats)
    }

    @Test fun `neutral nature and level 50`() {
        val stats = StatCalc.stats(garchomp, List(6) { 31 }, List(6) { 0 }, 50, raised = null, lowered = null)
        assertEquals(listOf(183, 150, 115, 100, 105, 122), stats)
        assertEquals(stats, StatCalc.stats(garchomp, List(6) { 31 }, List(6) { 0 }, 50, raised = 2, lowered = 2))
    }

    @Test fun `shedinja hp is always one and inputs are clamped`() {
        val stats = StatCalc.stats(listOf(1, 90, 45, 30, 30, 40), List(6) { 99 }, List(6) { 999 }, 200, null, null, singleHp = true)
        assertEquals(1, stats[0])
        assertEquals(StatCalc.stats(listOf(1, 90, 45, 30, 30, 40), List(6) { 31 }, List(6) { 252 }, 100, null, null, singleHp = true), stats)
    }
}
