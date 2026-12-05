package com.wagyumon.feature.region

import com.wagyumon.feature.music.MusicTrack
import net.minecraft.world.phys.AABB
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RegionDefinitionTest {
    private fun body(x: Double, y: Double, z: Double) = AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3)
    private val box = RegionShape(min = listOf(0.0, 0.0, 0.0), max = listOf(10.0, 10.0, 10.0))

    @Test fun `cuboid includes minimum but excludes maximum`() {
        assertTrue(box.contains(0.0, 0.0, 0.0, body(0.0, 0.0, 0.0)))
        assertFalse(box.contains(10.0, 1.0, 1.0, body(10.0, 1.0, 1.0)))
    }

    @Test fun `imported selectors test the player bounding box rather than feet`() {
        val imported = box.copy(intersectPlayer = true)
        assertTrue(imported.contains(-0.2, 1.0, 1.0, body(-0.2, 1.0, 1.0)))
        assertFalse(imported.contains(-0.4, 1.0, 1.0, body(-0.4, 1.0, 1.0)))
        assertFalse(box.contains(-0.2, 1.0, 1.0, body(-0.2, 1.0, 1.0)))
    }

    @Test fun `concave polygon excludes its notch but includes an edge`() {
        val polygon = RegionShape(type = "polygon", minY = 0.0, maxY = 10.0, points = listOf(
            listOf(0.0, 0.0), listOf(4.0, 0.0), listOf(4.0, 2.0),
            listOf(2.0, 2.0), listOf(2.0, 4.0), listOf(0.0, 4.0),
        ))
        polygon.validate()
        assertTrue(polygon.contains(1.0, 1.0, 3.0, body(1.0, 1.0, 3.0)))
        assertFalse(polygon.contains(3.0, 1.0, 3.0, body(3.0, 1.0, 3.0)))
        assertTrue(polygon.contains(2.0, 1.0, 3.0, body(2.0, 1.0, 3.0)))
        assertFalse(polygon.contains(1.0, 10.0, 1.0, body(1.0, 10.0, 1.0)))
    }

    @Test fun `invalid polygon and non-finite bounds are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            box.copy(min = listOf(Double.NaN, 0.0, 0.0)).validate()
        }
        assertThrows(IllegalArgumentException::class.java) {
            RegionShape(type = "polygon", points = listOf(
                listOf(0.0, 0.0), listOf(4.0, 4.0), listOf(0.0, 4.0), listOf(4.0, 0.0),
            )).validate()
        }
    }

    @Test fun `regions are dimension specific and support disjoint gate boxes`() {
        val region = RegionDefinition(id = "gate", shapes = listOf(box,
            box.copy(min = listOf(20.0, 0.0, 0.0), max = listOf(30.0, 10.0, 10.0))))
        assertTrue(region.contains("minecraft:overworld", 25.0, 1.0, 1.0, body(25.0, 1.0, 1.0)))
        assertFalse(region.contains("minecraft:the_nether", 25.0, 1.0, 1.0, body(25.0, 1.0, 1.0)))
    }

    @Test fun `multiple regions share a track but duplicate tracks and broken references fail`() {
        val track = MusicTrack(id = "bgm28", file = "bgm28.ogg")
        val first = RegionDefinition(id = "zone18", name = "해변", music = track.id, shapes = listOf(box))
        val second = first.copy(id = "zone29", name = "정원")
        val config = RegionConfig(tracks = listOf(track), regions = listOf(first, second))
        config.validate()
        assertThrows(IllegalArgumentException::class.java) { config.copy(tracks = listOf(track, track)).validate() }
        assertThrows(IllegalArgumentException::class.java) { config.copy(tracks = emptyList()).validate() }
        assertThrows(IllegalArgumentException::class.java) { track.copy(file = "../secret.ogg").validate() }
    }
}
