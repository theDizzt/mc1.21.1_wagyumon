package com.wagyumon.feature.weather

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class RegionWeatherFormatTest {
    private fun json(text: String): JsonObject = JsonParser.parseString(text).asJsonObject

    @Test fun `fixed and cycling rules`() {
        val parsed = RegionWeatherFormat.parse(json("""
            {"enabled": true, "cycleMinutes": 30, "regions": {
              "desert": {"fixed": "sandstorm"},
              "route": {"weights": {"clear": 60, "rain": 30, "thunder": 10, "snow": 0}, "cycleMinutes": 15}}}
        """))
        assertTrue(parsed.enabled)
        val (desert, route) = parsed.rules
        assertEquals(WeatherType.SANDSTORM, desert.fixed)
        assertEquals(30.0, desert.cycleMinutes)
        assertNull(route.fixed)
        assertEquals(15.0, route.cycleMinutes)
        assertEquals(setOf(WeatherType.CLEAR, WeatherType.RAIN, WeatherType.THUNDER), route.weights.keys) // 0 dropped
    }

    @Test fun `pick follows the weights`() {
        val weights = linkedMapOf(WeatherType.CLEAR to 60.0, WeatherType.RAIN to 30.0, WeatherType.THUNDER to 10.0)
        assertEquals(WeatherType.CLEAR, RegionWeatherFormat.pick(weights, 0.0))
        assertEquals(WeatherType.CLEAR, RegionWeatherFormat.pick(weights, 0.59))
        assertEquals(WeatherType.RAIN, RegionWeatherFormat.pick(weights, 0.61))
        assertEquals(WeatherType.THUNDER, RegionWeatherFormat.pick(weights, 0.95))
        assertEquals(WeatherType.THUNDER, RegionWeatherFormat.pick(weights, 0.999999))
    }

    @Test fun `invalid rules are rejected`() {
        fun fails(region: String) = assertThrows<IllegalArgumentException> {
            RegionWeatherFormat.parse(json("""{"regions": {"z": $region}}"""))
        }.message!!
        assertTrue(fails("""{"fixed": "hail"}""").contains("hail"))
        assertTrue(fails("""{}""").contains("하나만"))
        assertTrue(fails("""{"fixed": "rain", "weights": {"rain": 1}}""").contains("하나만"))
        assertTrue(fails("""{"weights": {"rain": 0}}""").contains("0보다 큰"))
        assertTrue(fails("""{"weights": {"rain": -1}}""").contains("0 이상"))
        assertTrue(fails("""{"fixed": "rain", "cycleMinutes": 0}""").contains("cycleMinutes"))
    }
}
