package com.wagyumon.feature

import com.wagyumon.feature.clock.ClockSyncTimer
import com.wagyumon.feature.stats.PlayTimeSchedule
import java.util.UUID
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ServerTickTest {
    @Test fun playTimeMatchesPerPlayerCounters() {
        val schedule = PlayTimeSchedule()
        val players = List(50) { UUID(0, it.toLong()) }
        val counters = mutableMapOf<UUID, Int>()
        repeat(500) { tick ->
            val id = players[tick % players.size]
            if (tick == 250) {
                schedule.clear()
                counters.clear()
            }
            if (tick % 3 == 0) {
                schedule.leave(id)
                counters.remove(id)
            } else {
                schedule.join(id)
                counters.putIfAbsent(id, 0)
            }
            if (tick % 17 == 0) counters.keys.forEach(schedule::join)
            counters.replaceAll { _, n -> (n + 1) % 20 }
            assertEquals(counters.filterValues { it == 0 }.keys, schedule.tick(), "tick $tick")
        }
    }

    @Test fun steadyClockAndForcedRefresh() {
        val timer = ClockSyncTimer()
        assertEquals(listOf(0, 600, 1200), (0..1200).filter { timer.due(it * 50L, it * 50_000_000L) })
        assertTrue(timer.due(60_001, 60_001_000_000, true))
    }

    @Test fun correctsWallClockInBothDirections() {
        val timer = ClockSyncTimer()
        assertTrue(timer.due(10_000, 0))
        assertFalse(timer.due(10_051, 50_000_000))
        assertTrue(timer.due(11_100, 100_000_000))
        assertTrue(timer.due(10_150, 150_000_000))
        assertFalse(timer.due(10_200, 200_000_000))
    }
}
