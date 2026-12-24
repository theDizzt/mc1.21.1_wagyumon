package com.wagyumon.feature.species

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class DexPatchTest {
    private val base = SpeciesData("water", "", listOf(50, 60, 70, 80, 90, 100), listOf("torrent"),
        emptyList(), listOf(LevelMove(5, "watergun"), LevelMove(10, "watergun")),
        listOf("surf", "protect"), listOf("yawn"), emptyList(), emptyList(), emptyList())

    @Test fun ignoresReorderingAndUnrelatedFields() {
        val next = base.copy(tm = base.tm.reversed(), levelUp = base.levelUp.reversed(), secondaryType = "ice")
        assertNull(DexPatch.compare("test", base, next))
    }

    @Test fun equalTotalStillShowsBuffAndNerf() {
        val next = base.copy(baseStats = listOf(60, 50, 70, 80, 90, 100))
        val diff = requireNotNull(DexPatch.compare("test", base, next))
        assertEquals(base.baseStats, diff.originalStats)
        assertTrue(diff.moves.isEmpty())
    }

    @Test fun tracksLevelSourceAndRemovedMoves() {
        val next = base.copy(levelUp = listOf(LevelMove(5, "watergun"), LevelMove(8, "watergun")),
            tm = listOf("protect", "icebeam"), egg = emptyList(), tutor = listOf("surf"))
        val diff = requireNotNull(DexPatch.compare("test", base, next))
        assertTrue(diff.originalStats.isEmpty())
        assertEquals(setOf(
            LearnChange("watergun", listOf("Lv.10"), listOf("Lv.8")),
            LearnChange("surf", listOf("기술머신"), listOf("가르침")),
            LearnChange("yawn", listOf("알 기술"), emptyList()),
            LearnChange("icebeam", emptyList(), listOf("기술머신"))
        ), diff.moves.toSet())
    }
}
