package com.wagyumon.feature.battle

import com.wagyumon.feature.region.RegionTitleTheme
import java.util.UUID
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class GaugeMotionTest {
    private val id = UUID.randomUUID()
    private val motion = GaugeMotion()

    @Test fun damageHoldsThenDecays() {
        motion.update(id, 100, 1f, 0)
        motion.update(id, 100, .5f, 100)
        motion.update(id, 100, .5f, 250)
        assertEquals(1f, motion.trail)
        motion.update(id, 100, .5f, 450)
        assertTrue(motion.trail > .5f && motion.trail < 1f)
        motion.update(id, 100, .5f, 650)
        assertEquals(.5f, motion.trail)
    }

    @Test fun recoveryAndSwitchResetEffects() {
        motion.update(id, 100, 1f, 0)
        motion.update(id, 100, .2f, 50)
        motion.update(id, 100, .4f, 100)
        assertEquals(.4f, motion.trail)
        assertEquals(0f, motion.sweep)
        motion.crit(id, 120)
        motion.update(id, 100, .4f, 130)
        assertTrue(motion.flash > 0f)
        motion.update(UUID.randomUUID(), 100, .1f, 150)
        assertEquals(.1f, motion.trail)
        assertEquals(1f, motion.sweep)
        assertEquals(0f, motion.flash)
    }

    @Test fun themePriority() {
        assertEquals(RegionTitleTheme.FOREST, RegionTitleTheme.resolve("auto", "초록숲", false))
        assertEquals(RegionTitleTheme.CENTER, RegionTitleTheme.resolve("auto", "초록숲", true))
        assertEquals(RegionTitleTheme.SNOW, RegionTitleTheme.resolve("snow", "초록숲", true))
        assertEquals(RegionTitleTheme.TOWN, RegionTitleTheme.resolve("", "마을", false))
    }
}
