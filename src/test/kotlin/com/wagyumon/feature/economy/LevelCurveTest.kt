package com.wagyumon.feature.economy

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class LevelCurveTest {
    @Test fun `levels follow n cubed minus one`() {
        assertEquals(0L, LevelCurve.total(1))
        assertEquals(7L, LevelCurve.total(2))
        assertEquals(1, LevelCurve.level(0))
        assertEquals(1, LevelCurve.level(6))
        assertEquals(2, LevelCurve.level(7))
        assertEquals(100, LevelCurve.level(LevelCurve.MAX_EXP))
        assertEquals(100, LevelCurve.level(Long.MAX_VALUE))
    }

    @Test fun `progress within level`() {
        assertEquals(0L to 7L, LevelCurve.progress(0))
        assertEquals(3L to 19L, LevelCurve.progress(10)) // level 2: 7..26
        assertEquals(0L to 0L, LevelCurve.progress(LevelCurve.MAX_EXP))
    }
}
