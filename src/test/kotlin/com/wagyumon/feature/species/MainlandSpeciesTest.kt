package com.wagyumon.feature.species

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class MainlandSpeciesTest {
    private fun read(path: String) = checkNotNull(javaClass.getResourceAsStream(path))
        .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    private val changes = read("/hoehwa_a_species.json")

    @Test fun onlyMainlandSpeciesAndRequestedFields() {
        val dex = read("/data/wagyumon/dexes/hoehwa_a.json")["entries"].asJsonArray
            .map { it.asString.substringAfter(':').substringBefore('-') }.toSet()
        assertEquals(455, dex.size)
        for ((key, value) in changes.entrySet()) {
            assertTrue(key.substringBefore('/') in dex, key)
            val row = value.asJsonObject
            assertTrue(row.keySet().all { it in setOf("stats", "types", "abilities", "moves") }, key)
            row.getAsJsonArray("stats")?.let { stats ->
                assertEquals(6, stats.size(), key)
                assertTrue(stats.all { it.asInt in 1..255 }, key)
            }
        }
    }

    @Test fun recallMovesAndFormIsolation() {
        fun moves(key: String) = changes.getAsJsonObject(key).getAsJsonArray("moves")?.map { it.asString }.orEmpty()
        for (key in listOf("azurill", "marill", "azumarill")) assertTrue("poweruppunch" in moves(key))
        assertTrue("vcreate" in moves("rayquaza"))
        assertTrue("icebeam" in moves("rotom/Frost"))
        assertFalse("icebeam" in moves("rotom"))
        assertFalse("recover" in moves("tauros/Paldea-Blaze"))
        assertTrue("recover" in moves("tauros/Paldea-Combat"))
    }
}
