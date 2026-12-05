package com.wagyumon.feature.spawn

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class RegionSpawnFormatTest {
    private fun json(text: String): JsonObject = JsonParser.parseString(text).asJsonObject

    @Test fun `habitat maps to Cobblemon position types and fills defaults`() {
        val parsed = RegionSpawnFormat.parse(json("""
            {"enabled": true, "regions": {"zone02": {"spawns": [
              {"pokemon": "pidgey", "habitat": "land", "level": "3-6", "weight": 10},
              {"pokemon": "magikarp", "habitat": "water", "weight": 5, "bucket": "uncommon"}
            ]}}}
        """))
        assertTrue(parsed.enabled)
        val table = parsed.tables.single()
        assertTrue(table.replaceDefault)
        val (land, water) = table.spawns
        assertEquals("grounded", land.get("spawnablePositionType").asString)
        assertEquals("pokemon", land.get("type").asString)
        assertEquals("common", land.get("bucket").asString)
        assertEquals("wagyumon-zone02-1", land.get("id").asString)
        assertFalse(land.has("habitat"))
        assertEquals("submerged", water.get("spawnablePositionType").asString)
        assertEquals("uncommon", water.get("bucket").asString)
    }

    @Test fun `air spawns need open sky unless the entry says otherwise`() {
        val air = RegionSpawnFormat.toCobblemon("z", 0, json("""{"pokemon": "pidgey", "habitat": "air", "weight": 1}"""))
        assertEquals("grounded", air.get("spawnablePositionType").asString)
        assertTrue(air.getAsJsonObject("condition").get("canSeeSky").asBoolean)
        val custom = RegionSpawnFormat.toCobblemon("z", 0,
            json("""{"pokemon": "zubat", "habitat": "air", "weight": 1, "condition": {"canSeeSky": false, "timeRange": "night"}}"""))
        assertFalse(custom.getAsJsonObject("condition").get("canSeeSky").asBoolean)
        assertEquals("night", custom.getAsJsonObject("condition").get("timeRange").asString)
    }

    @Test fun `original entry is not modified`() {
        val entry = json("""{"pokemon": "pidgey", "habitat": "land", "weight": 1}""")
        RegionSpawnFormat.toCobblemon("z", 0, entry)
        assertTrue(entry.has("habitat"))
        assertFalse(entry.has("spawnablePositionType"))
    }

    @Test fun `replaceDefault can be turned off`() {
        val parsed = RegionSpawnFormat.parse(json("""{"regions": {"town": {"replaceDefault": false, "spawns": []}}}"""))
        assertFalse(parsed.enabled)
        assertFalse(parsed.tables.single().replaceDefault)
    }

    @Test fun `mistakes are reported with their location`() {
        fun fails(entry: String) = assertThrows<IllegalArgumentException> {
            RegionSpawnFormat.parse(json("""{"regions": {"zone02": {"spawns": [$entry]}}}"""))
        }.message!!
        assertTrue(fails("""{"habitat": "land", "weight": 1}""").contains("zone02.spawns[0]"))
        assertTrue(fails("""{"pokemon": "pidgey", "habitat": "sky", "weight": 1}""").contains("habitat"))
        assertTrue(fails("""{"pokemon": "pidgey", "weight": 0}""").contains("weight"))
        assertTrue(fails("""{"pokemon": "pidgey", "weight": 1, "level": "high"}""").contains("level"))
        assertTrue(fails("""{"pokemon": "pidgey", "weight": 1, "habitat": "land", "spawnablePositionType": "surface"}""").contains("하나만"))
        assertTrue(fails("""{"pokemon": "a", "weight": 1, "id": "x"}, {"pokemon": "b", "weight": 1, "id": "x"}""").contains("id"))
    }
}
