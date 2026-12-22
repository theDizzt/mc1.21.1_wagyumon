package com.wagyumon

import com.wagyumon.feature.weather.WeatherType
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class WeatherBattleTest {
    @Test fun regionWeatherMapping() {
        assertNull(WeatherType.CLEAR.battleWeather())
        assertNull(WeatherType.FOG.battleWeather())
        assertEquals("raindance", WeatherType.RAIN.battleWeather())
        assertEquals("raindance", WeatherType.THUNDER.battleWeather())
        assertEquals("sandstorm", WeatherType.SANDSTORM.battleWeather())
        assertEquals("snow", WeatherType.SNOW.battleWeather())
        assertEquals("wagyuheat", WeatherType.byId("heat")?.battleWeather())
        assertEquals("wagyuash", WeatherType.byId("ash")?.battleWeather())
        assertFalse(WeatherType.HEAT.raining)
        assertFalse(WeatherType.ASH.raining)
    }
}
