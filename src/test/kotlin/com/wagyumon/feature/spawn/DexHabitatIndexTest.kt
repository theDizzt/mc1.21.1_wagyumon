package com.wagyumon.feature.spawn

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class DexHabitatIndexTest {
    private val first = DexHabitats.Entry("a", "", "Area", "land", "1-3", "common", "", "", "z")

    @Test fun preservesOrderAndConditions() {
        val night = first.copy(time = "night", bucket = "boss:2.5")
        val other = first.copy(regionId = "a")
        val form = first.copy(form = "winter")
        val index = DexHabitatIndex(listOf(first, other, night, first, form, first.copy(species = "b")))
        assertEquals(listOf("z", "a"), index.regionsFor("a").keys.toList())
        assertEquals(listOf(first, night, first, form), index.regionsFor("a")["z"])
        assertEquals(listOf(first, night, form, first.copy(species = "b")), index.byRegion["z"])
        assertEquals(setOf("a", "b"), index.speciesByRegion["z"])
        assertEquals(setOf("z"), index.bossRegions)
    }

    @Test fun emptySnapshotHasNoRegions() {
        val index = DexHabitatIndex(emptyList())
        assertTrue(index.regionsFor("a").isEmpty())
        assertTrue(index.speciesByRegion.isEmpty())
        assertTrue(index.bossRegions.isEmpty())
    }
}
