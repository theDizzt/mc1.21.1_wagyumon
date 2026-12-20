package com.wagyumon.feature.spawn

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SpawnCatalogEntryTest {
    @Test fun filtersKeepOriginalSlotsAndDistinguishRareTiers() {
        val habitats = mapOf("land" to "육상", "water" to "수중")
        val tiers = mapOf("rare" to "희귀", "ultra-rare" to "초희귀")
        val first = SpawnCatalogEntry(0, "pikachu", "피카츄", "5-10", "land", "rare", "1")
        val rows = listOf(first, first.copy(index = 128, area = "water"), first.copy(index = 129, tier = "ultra-rare"))
        fun find(vararg terms: String) = rows.filter { it.matches(terms.toList(), habitats, tiers) }.map { it.index }
        assertEquals(listOf(0, 128), find("희귀"))
        assertEquals(listOf(0), find("피카", "육상", "rare"))
        assertEquals(listOf(128), find("pika", "수중"))
        assertEquals(listOf(129), find("#130"))
        assertEquals(emptyList<Int>(), find("water", "초희귀"))
    }
}
