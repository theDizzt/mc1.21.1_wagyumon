package com.wagyumon.feature.spawn

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import com.wagyumon.feature.weather.WeatherType

class RegionSpawnFormatTest {
    @Test fun refillRespectsLocalDensityAndEffectiveLimit() {
        assertEquals(0, WideSpawn.deficit(0, 0, 20, 0))
        assertEquals(0, WideSpawn.deficit(8, 8, 24, 12))
        assertEquals(0, WideSpawn.deficit(10, 2, 10, 12))
        assertEquals(0, WideSpawn.deficit(12, 1, 24, 12))
        assertEquals(2, WideSpawn.deficit(10, 2, 24, 12))
        assertEquals(1, WideSpawn.deficit(10, 7, 24, 12))
    }

    @Test fun refillIsOptInAndBounded() {
        fun target(extra: String) = RegionSpawnFormat.parse(json(
            """{"regions":{"zone02":{"spawns":[]$extra}}}"""
        )).tables.single().targetWild
        assertEquals(0, target(""))
        assertEquals(12, target(""","targetWild":12"""))
        assertThrows<IllegalArgumentException> { target(""","targetWild":33""") }
        assertThrows<IllegalArgumentException> { target(""","targetWild":-1""") }
    }

    @Test fun wideAreasScaleWithoutBypassingCaps() {
        assertEquals(16, wildLimit(32, 1, -1, 4095.0))
        assertEquals(20, wildLimit(32, 1, -1, 4096.0))
        assertEquals(24, wildLimit(32, 1, -1, 8192.0))
        assertEquals(24, wildLimit(32, 1, 32, 1e6))
        assertEquals(32, wildLimit(32, 2, 100, 1e6))
        assertEquals(5, wildLimit(32, 2, 5, 1e6))
        assertEquals(0, wildLimit(32, 0, -1, 1e6))
        assertEquals(0, wildLimit(32, 1, 0, 1e6))
    }

    @Test fun wideAreaMovementAndSpacing() {
        assertFalse(WideSpawn.moved(16.0, -16.0))
        assertTrue(WideSpawn.moved(-24.0, 0.0))
        assertTrue(WideSpawn.sparse(19, 7, 20))
        assertFalse(WideSpawn.sparse(20, 0, 20))
        assertFalse(WideSpawn.sparse(10, 8, 20))
        assertFalse(WideSpawn.crowded(sequenceOf(1.0, 20.0, 64.0)))
        assertTrue(WideSpawn.crowded(sequenceOf(1.0, 20.0, 63.9)))
    }

    @Test fun `population scales with players and respects lower limits`() {
        assertEquals(0, wildLimit(32, 0, -1))
        assertEquals(16, wildLimit(32, 1, -1))
        assertEquals(32, wildLimit(32, 2, 32))
        assertEquals(32, wildLimit(32, 3, 64))
        assertEquals(2, wildLimit(2, 1, 32))
        assertEquals(5, wildLimit(32, 1, 5))
        assertEquals(0, wildLimit(32, 1, 0))
    }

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
        val (land, water) = table.spawns.map { it.json }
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

    @Test fun `weather filter is kept apart from the Cobblemon entry`() {
        val parsed = RegionSpawnFormat.parse(json("""{"regions": {"z": {"spawns": [
            {"pokemon": "sandile", "weight": 1, "weather": ["sandstorm", "clear"]},
            {"pokemon": "pidgey", "weight": 1, "weather": "rain"},
            {"pokemon": "rattata", "weight": 1}]}}}"""))
        val (sand, rain, any) = parsed.tables.single().spawns
        assertEquals(setOf(WeatherType.SANDSTORM, WeatherType.CLEAR), sand.weather)
        assertFalse(sand.json.has("weather"))
        assertEquals(setOf(WeatherType.RAIN), rain.weather)
        assertTrue(any.weather.isEmpty())
        assertThrows<IllegalArgumentException> {
            RegionSpawnFormat.parse(json("""{"regions": {"z": {"spawns": [{"pokemon": "a", "weight": 1, "weather": ["hail"]}]}}}"""))
        }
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
        assertTrue(fails("""{"pokemon": "pidgey", "weight": 1, "level": "0-5"}""").contains("1~100"))
        assertTrue(fails("""{"pokemon": "pidgey", "weight": 1, "level": "90-120"}""").contains("1~100"))
        assertTrue(fails("""{"pokemon": "pidgey", "weight": 1, "level": "9-3"}""").contains("최소값"))
        assertTrue(fails("""{"pokemon": "pidgey", "weight": 1, "habitat": "land", "spawnablePositionType": "surface"}""").contains("하나만"))
        assertTrue(fails("""{"pokemon": "a", "weight": 1, "id": "x"}, {"pokemon": "b", "weight": 1, "id": "x"}""").contains("id"))
    }
}
