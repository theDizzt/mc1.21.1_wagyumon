package com.wagyumon.feature.townmap

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SatelliteSweepTest {
    @Test fun oneLookupPerVisibleChunk() {
        val coords = IntArray(32) { it - 16 }
        val mask = IntArray(1024) { if (it / 32 < 16 && it % 32 < 16) 0 else 1 }
        val scan = SatelliteSweep(coords, coords, mask)
        val calls = mutableListOf<Pair<Int, Int>>()
        val seen = IntArray(mask.size)
        scan.step(8192, { false }, { x, z -> calls.add(x to z); if (x == 0 && z == 0) null else true }) { _, i, x, z ->
            assertEquals((z + 16) * 32 + x + 16, i)
            seen[i]++
        }
        assertTrue(scan.complete)
        assertEquals(listOf(0 to -1, -1 to 0, 0 to 0), calls)
        assertArrayEquals(IntArray(1024) { if ((it / 32 < 16) != (it % 32 < 16)) 1 else 0 }, seen)
    }

    @Test fun resumesWithDuplicateBlockCoordinatesAndTinyBudgets() {
        val xs = IntArray(80) { it / 3 - 8 }
        val zs = intArrayOf(-1, 0, 0, 1)
        val mask = IntArray(320) { it % 3 }
        val scan = SatelliteSweep(xs, zs, mask)
        val seen = IntArray(mask.size)
        var steps = 0
        do {
            var checks = 0
            scan.step(19, { ++checks > 3 }, { _, _ -> true }) { _, i, _, _ -> seen[i]++ }
            assertTrue(++steps < 100)
        } while (!scan.complete)
        assertArrayEquals(IntArray(mask.size) { if (mask[it] == 0) 0 else 1 }, seen)
    }
}
