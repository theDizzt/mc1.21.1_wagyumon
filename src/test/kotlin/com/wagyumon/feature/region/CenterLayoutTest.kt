package com.wagyumon.feature.region

import com.google.gson.JsonObject
import net.minecraft.world.phys.AABB
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CenterLayoutTest {
    @Test fun allEntrancesKeepTheLandingOutsideMusic() {
        for ((dx, dz) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
            val layout = CenterLayout(-20, 64, 30, dx, dz)
            val shapes = layout.round()
            shapes.forEach { it.validate() }
            assertTrue(shapes.size <= 256)
            val center = RegionDefinition(shapes = shapes, properties = JsonObject().apply { addProperty("facility", "pokemon_center") })
            val landing = layout.landing(shapes, true)
            val bounds = AABB(landing.x, 64.0, landing.z, landing.x, 65.0, landing.z)
            fun inside(offset: Int) = center.contains(center.dimension, -19.5 + dx * offset, 64.0, 30.5 + dz * offset, bounds)
            assertTrue(inside(0))
            assertTrue(inside(8))
            assertFalse(inside(9))
            assertFalse(inside(-8))
            assertFalse(inside(11))
            assertEquals(-19.5 + dx * 11, landing.x)
            assertEquals(30.5 + dz * 11, landing.z)
            assertTrue(center.acceptsLanding(landing.x, landing.y, landing.z, bounds))
            assertFalse(center.copy(properties = JsonObject()).acceptsLanding(landing.x, landing.y, landing.z, bounds))
        }
    }

    @Test fun rectangleRespectsFacingAndSize() {
        val layout = CenterLayout(0, 64, 0, -1, 0)
        val box = layout.rectangle(7, 11, 5)
        assertEquals(listOf(-5.0, 64.0, -3.0), box.single().min)
        assertEquals(listOf(6.0, 69.0, 4.0), box.single().max)
        assertEquals(-6.5, layout.landing(box, false).x)
        assertThrows(IllegalArgumentException::class.java) { layout.rectangle(0, 1, 1) }
    }
}
