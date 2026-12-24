package com.wagyumon.feature.townmap

import com.google.gson.JsonObject
import com.wagyumon.feature.region.FlyDestination
import com.wagyumon.feature.region.RegionDefinition
import com.wagyumon.feature.region.RegionShape
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TownMapImageInputsTest {
    private val map = TownMapConfig(minX = 0.0, maxX = 100.0, minZ = 0.0, maxZ = 100.0)
    private val box = RegionShape(min = listOf(5.0, 0.0, 5.0), max = listOf(85.0, 80.0, 85.0))
    private val town = RegionDefinition(id = "town", name = "A", shapes = listOf(box), titleColor = "#112233",
        properties = JsonObject().apply { addProperty("mapType", "town") })

    private fun key(region: RegionDefinition = town, frame: TownMapConfig = map, satellite: Boolean = false,
                    png: ByteArray = byteArrayOf()) = TownMapArtwork.imageInputs(frame, listOf(region), satellite, png)

    @Test fun metadataOnlyChangesPreservePixels() {
        val next = town.copy(name = "B", music = "bgm03", announce = false,
            fly = FlyDestination(enabled = true, name = "Arrival", x = 20.0, z = 20.0),
            properties = town.properties.deepCopy().apply {
                addProperty("weather", "rain")
                addProperty("mapFacilities", "Shop")
            })
        val updated = map.copy(title = "Other", requiredFlyBadges = listOf("a"),
            places = listOf(MapPlace("town", "B", .8, .7, facilities = "Shop")))
        for (satellite in listOf(false, true)) assertTrue(key(satellite = satellite).matches(key(next, updated, satellite)))
        assertArrayEquals(TownMapArtwork.render(map, listOf(town), byteArrayOf()),
            TownMapArtwork.render(updated, listOf(next), byteArrayOf()))
    }

    @Test fun geometryModeAndSourceBytesInvalidate() {
        val base = key()
        assertFalse(base.matches(null))
        assertFalse(base.matches(key(frame = map.copy(maxZ = 101.0))))
        assertFalse(base.matches(key(satellite = true)))
        assertFalse(base.matches(key(town.copy(priority = 1))))
        assertFalse(base.matches(key(town.copy(shapes = listOf(box.copy(max = listOf(86.0, 80.0, 85.0)))))))
        assertFalse(base.matches(key(town.copy(properties = town.properties.deepCopy().apply { addProperty("placeholder", true) }))))
        val png = key(png = byteArrayOf(1, 2))
        assertTrue(png.matches(key(png = byteArrayOf(1, 2))))
        assertFalse(png.matches(key(png = byteArrayOf(1, 3))))
    }

    @Test fun derivedStylesAndSatelliteCoverage() {
        val changed = town.copy(titleColor = "#FF0000")
        assertFalse(key().matches(key(changed)))
        assertTrue(key(satellite = true).matches(key(changed, satellite = true)))
        assertFalse(key().matches(key(town.copy(name = "Gate"))))
        val sea = town.copy(properties = JsonObject().apply { addProperty("mapType", "sea") })
        assertFalse(key(satellite = true).matches(key(sea, satellite = true)))
        val island = town.copy(properties = town.properties.deepCopy().apply { addProperty("mapWaterHalf", "around") })
        assertFalse(key().matches(key(island)))
        assertFalse(key(island).matches(key(island.copy(properties = island.properties.deepCopy().apply {
            addProperty("mapLandSize", .75)
        }))))
    }
}
