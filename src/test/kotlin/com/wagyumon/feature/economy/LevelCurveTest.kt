package com.wagyumon.feature.economy

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class LevelCurveTest {
    @Test fun `levels follow the design table`() {
        assertEquals(0L, LevelCurve.total(1))
        assertEquals(377L, LevelCurve.total(2))
        assertEquals(17_870L, LevelCurve.total(11))
        assertEquals(12_334_889L, LevelCurve.total(100))
        assertEquals(12_334_889L, LevelCurve.MAX_EXP)
        assertEquals(1, LevelCurve.level(0))
        assertEquals(1, LevelCurve.level(376))
        assertEquals(2, LevelCurve.level(377))
        assertEquals(99, LevelCurve.level(12_334_888))
        assertEquals(100, LevelCurve.level(LevelCurve.MAX_EXP))
        assertEquals(100, LevelCurve.level(Long.MAX_VALUE))
        for (level in 1 until LevelCurve.MAX_LEVEL) assertTrue(LevelCurve.total(level) < LevelCurve.total(level + 1))
    }

    @Test fun `progress within level`() {
        assertEquals(0L to 377L, LevelCurve.progress(0))
        assertEquals(123L to 509L, LevelCurve.progress(500)) // level 2: 377..886
        assertEquals(0L to 0L, LevelCurve.progress(LevelCurve.MAX_EXP))
    }
}
