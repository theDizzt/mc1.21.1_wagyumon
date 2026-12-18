package com.wagyumon.feature.spawn

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class DistributionTest {
    private val d = Distribution(enabled = true)
    private val p = Distribution.Point(0.0, 64.0, 0.0, "a")

    @Test fun boundaries() {
        val adjacent = p.copy(x = -0.1)
        assertEquals(-1 to 0, d.cell(adjacent))
        assertEquals("최소 거리", d.rejection(p, listOf(adjacent), 0))
        assertEquals("동종 거리", d.rejection(p, listOf(p.copy(x = -5.0)), 0))
        assertNull(d.rejection(p, listOf(p.copy(x = -5.0, species = "b")), 0))
        assertNull(d.rejection(p, listOf(p.copy(y = 72.0)), 99))
    }

    @Test fun odds() {
        val points = List(4) { p.copy(x = 10.0 + it) }
        listOf(100, 70, 30, 10).forEachIndexed { n, probability ->
            assertEquals(probability, (0..99).count { d.rejection(p, points.take(n), it) == null })
        }
        assertEquals("격자 한도", d.rejection(p, points, 0))
    }

    @Test fun config() {
        fun read(json: String) = Distribution.read(JsonParser.parseString(json).asJsonObject)
        assertNull(read("{}").rejection(p, listOf(p), 99))
        assertEquals(d, read("""{"distribution":{"enabled":true}}"""))
        assertThrows<IllegalArgumentException> { read("""{"distribution":{"gridSize":0}}""") }
        assertThrows<IllegalArgumentException> { read("""{"distribution":{"enabled":"true"}}""") }
    }
}
