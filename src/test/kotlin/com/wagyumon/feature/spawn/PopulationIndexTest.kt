package com.wagyumon.feature.spawn

import com.wagyumon.feature.region.RegionDefinition
import com.wagyumon.feature.region.RegionShape
import net.minecraft.world.phys.AABB
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.math.floor
import kotlin.random.Random

class PopulationIndexTest {
    private class Mob(var x: Double, var z: Double, val dim: String = "overworld", var wild: Boolean = true) {
        val id = UUID.randomUUID()
        val cx get() = floor(x / 16).toInt()
        val cz get() = floor(z / 16).toInt()
        fun inRegion(r: RegionDefinition) = wild && r.contains(dim, x, 65.0, z, AABB(x-1, 65.0, z-1, x+1, 67.0, z+1))
    }
    private val index = PopulationIndex<Mob>()
    private fun add(m: Mob) = index.load(m.id, m, m.dim, m.cx, m.cz)
    private fun box(min: Double, max: Double, intersect: Boolean = false) =
        RegionShape(min = listOf(min, 60.0, min), max = listOf(max, 70.0, max), intersectPlayer = intersect)
    private val local = RegionDefinition(id = "local", dimension = "overworld", shapes = listOf(box(-4.0, 4.0)))
    private fun members(r: RegionDefinition) = index.candidates(r).filter { it.inRegion(r) }

    @Test fun movementOwnershipAndReplacement() {
        val m = Mob(-.1, 0.0)
        add(m)
        val snapshot = index.candidates(local)
        assertSame(snapshot, index.candidates(local))
        m.x = -5.0
        assertTrue(members(local).isEmpty())
        m.x = -2.0
        m.wild = false
        assertTrue(members(local).isEmpty())
        m.wild = true
        assertEquals(listOf(m), members(local))
        m.x = -16.1
        index.move(m.id, m, m.cx, m.cz)
        assertTrue(index.candidates(local).isEmpty())
        val replacement = Mob(1.0, 2.0)
        index.load(m.id, replacement, replacement.dim, 0, 0)
        index.unload(m.id, m)
        index.move(m.id, m, -2, 0)
        assertSame(replacement, index[m.id])
        assertEquals(listOf(replacement), members(local))
        index.unload(m.id, replacement)
        assertTrue(members(local).isEmpty())
        assertEquals(listOf(m), snapshot)
    }

    @Test fun shapeEdgesDimensionsAndReload() {
        val edge = Mob(16.0, 0.0)
        add(edge)
        add(Mob(16.0, 0.0, "nether"))
        val triangle = RegionShape(type = "polygon", points = listOf(listOf(0.0,0.0),listOf(16.0,0.0),listOf(0.0,16.0)))
        assertTrue(members(local).isEmpty())
        assertEquals(listOf(edge), members(local.copy(shapes = listOf(triangle, triangle))))
        assertTrue(members(local.copy(shapes = listOf(box(0.0,16.0)))).isEmpty())
        assertEquals(listOf(edge), members(local.copy(shapes = listOf(box(0.0,15.5,true)))))
        assertEquals(listOf(edge), members(local.copy(shapes = listOf(box(-30000000.0,30000000.0)))))
        index.clear()
        assertNull(index[edge.id])
        assertTrue(index.candidates(local).isEmpty())
    }

    @Test fun largeHitboxCanEnterFromManyChunksAway() {
        val region = local.copy(shapes = listOf(box(-4.0, 4.0, true)))
        val huge = Mob(128.0, 0.0)
        add(huge)
        assertTrue(index.candidates(region).isEmpty())
        index.markOversized(huge.id, huge)
        assertEquals(listOf(huge), index.candidates(region))
        assertTrue(index.candidates(local).isEmpty())
        huge.x = 0.0
        index.move(huge.id, huge, huge.cx, huge.cz)
        assertEquals(listOf(huge), index.candidates(region))
        index.unload(huge.id, huge)
        assertTrue(index.candidates(region).isEmpty())
    }

    @Test fun matchesFullScanAcrossMovementAndOverlappingRegions() {
        val random = Random(203)
        val mobs = List(1500) { Mob(random.nextDouble(-500.0,500.0), random.nextDouble(-500.0,500.0),
            if (it % 3 == 0) "nether" else "overworld", it % 4 != 0).also(::add) }
        val regions = listOf(local, local.copy(id = "touch", shapes = listOf(box(-32.0, 32.0, true))),
            local.copy(id = "medium", shapes = listOf(box(-95.0,87.0))),
            local.copy(id = "overlap", shapes = listOf(box(-155.0, 1.0), box(-10.0,178.0))))
        repeat(80) {
            val mob = mobs.random(random)
            mob.x = random.nextDouble(-50.0,50.0)
            mob.z = random.nextDouble(-50.0,50.0)
            index.move(mob.id, mob, mob.cx, mob.cz)
            for (r in regions) assertEquals(mobs.filter { it.inRegion(r) }, members(r))
        }
        assertTrue(index.candidates(local).size < mobs.size / 10)
    }
}
