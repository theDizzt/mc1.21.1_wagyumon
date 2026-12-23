package com.wagyumon.feature.townmap

import com.google.gson.JsonObject
import com.wagyumon.feature.region.RegionDefinition
import com.wagyumon.feature.region.RegionShape
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class TownMapArtworkTest {
    @Test
    fun facilityCoordinatesAreOptionalAndBounded() {
        assertTrue(MapFacility.parse(" 상점 ") == MapFacility("상점"))
        assertTrue(MapFacility.parse("포켓몬센터@120:-350") == MapFacility("포켓몬센터", 120, -350))
        assertTrue(MapFacility.parse("상점@0:0") == MapFacility("상점", 0, 0))
        for (raw in listOf("상점@동쪽", "항구@1:", "항구@30000001:0", "역@0:999999999999")) {
            assertTrue(MapFacility.parse(raw) == MapFacility(raw))
        }
    }

    @Test fun weatherUsesUpperFloorThenExplicitPriority() {
        val map = TownMapConfig(minX = 0.0, minZ = 0.0, maxX = 256.0, maxZ = 192.0)
        val lower = RegionDefinition(id = "cave", shapes = listOf(
            RegionShape(min = listOf(20.0, 0.0, 20.0), max = listOf(120.0, 64.0, 120.0))))
        val upper = RegionDefinition(id = "surface", shapes = listOf(
            RegionShape(min = listOf(50.0, 64.0, 50.0), max = listOf(120.0, 210.0, 120.0))))
        val rules = mapOf("cave" to 6, "surface" to 7)
        fun draw(priority: Int) = TownMapArtwork.weatherMask(map, listOf(upper, lower.copy(priority = priority)), rules)
        val pixels = draw(0)
        assertTrue(pixels[0].toInt() == 0)
        assertTrue(pixels[30 * 256 + 30].toInt() == 6)
        assertTrue(pixels[80 * 256 + 80].toInt() == 7)
        assertTrue(draw(1)[80 * 256 + 80].toInt() == 6)
        assertTrue(TownMapArtwork.weatherMask(map, listOf(upper), emptyMap()).all { it.toInt() == 0 })
    }

    @Test fun palettePreservesDepthAndLandContrast() {
        fun color(sample: Int) = SatelliteArtwork.terrainColor(sample)
        assertTrue(color(0x24040FF) > color(0x22E2EBA))
        assertTrue(color(0x1000000) < color(0x1FFFFFF))
        assertTrue(color(0x1000000) != 0)
        assertTrue(color(0x100FF00) != 0x00FF00)
    }

    @Test fun onlyWaterTouchingTheBoundaryExtendsIntoTheForest() {
        val w = 96
        val mask = IntArray(w * w)
        val surface = IntArray(mask.size)
        for (y in 12..83) for (x in 8..47) {
            mask[y * w + x] = 1
            surface[y * w + x] = 0x1AABBCC
        }
        fun render() = ImageIO.read(SatelliteArtwork.compose(w, w, mask, surface).inputStream())
        val land = render()
        for (y in 28..67) surface[y * w + 46] = 0x2123456
        val lake = render()
        for (x in 48..70) assertTrue(lake.getRGB(x, 48) == land.getRGB(x, 48))
        for (y in 28..67) surface[y * w + 47] = 0x2123456
        val bay = render()
        assertTrue((bay.getRGB(47, 48) and 0xFFFFFF) == SatelliteArtwork.terrainColor(0x2123456))
        assertTrue(bay.getRGB(47, 48) == bay.getRGB(48, 48))
        for (x in 48..57) {
            val rgb = bay.getRGB(x, 48)
            assertTrue((rgb and 255) > (rgb ushr 8 and 255))
        }
        for (y in 28..67) {
            mask[y * w + 47] = 2
            surface[y * w + 47] = 0x1AABBCC
        }
        val port = render()
        assertTrue((port.getRGB(47, 48) and 0xFFFFFF) == SatelliteArtwork.terrainColor(0x1AABBCC))
        assertTrue((port.getRGB(48, 48) and 0xFFFFFF) == 0x407FBA)
    }

    @Test fun registeredLandAndWaterNeverUseGeneratedScenery() {
        val mask = intArrayOf(1, 2, 1, 2)
        val surface = intArrayOf(0, 0, 0x1AABBCC, 0x2123456)
        val image = ImageIO.read(SatelliteArtwork.compose(4, 1, mask, surface).inputStream())
        val colors = (0..3).map { image.getRGB(it, 0) and 0xFFFFFF }
        org.junit.jupiter.api.Assertions.assertEquals(surface.map { SatelliteArtwork.terrainColor(it) }, colors)
    }

    @Test fun satelliteHidesCachedTerrainOutsideRegisteredShapes() {
        val map = TownMapConfig(minX = 0.0, minZ = 0.0, maxX = 256.0, maxZ = 256.0)
        val triangle = RegionShape(type = "polygon", points = listOf(
            listOf(80.0, 80.0), listOf(176.0, 80.0), listOf(80.0, 176.0)))
        val land = RegionDefinition(id = "land", shapes = listOf(triangle))
        val box = RegionShape(min = listOf(10.0, 0.0, 10.0), max = listOf(30.0, 100.0, 30.0))
        val other = RegionDefinition(id = "outside", shapes = listOf(box), dimension = "minecraft:the_end")
        val placeholder = other.copy(id = "draft", dimension = map.dimension,
            properties = JsonObject().apply { addProperty("placeholder", true) })
        val mask = TownMapArtwork.coverage(map, listOf(land, other, placeholder), 256, 256)
        val surface = IntArray(mask.size) { 0x1FF00FF }
        val png = SatelliteArtwork.compose(256, 256, mask, surface)
        val result = ImageIO.read(png.inputStream())
        fun rgb(x: Int, y: Int) = result.getRGB(x, y) and 0xFFFFFF
        val visible = SatelliteArtwork.terrainColor(0x1FF00FF)
        assertTrue(rgb(100, 100) == visible)
        assertTrue(rgb(160, 160) != visible)
        assertTrue(rgb(20, 20) == 0x407FBA)
        assertTrue(rgb(78, 100) != 0x407FBA && rgb(78, 100) != visible)
        surface.indices.filter { mask[it] == 0 }.forEach { surface[it] = 0x20000FF }
        assertTrue(png.contentEquals(SatelliteArtwork.compose(256, 256, mask, surface)))
    }

    @Test fun harborAndSeaUseTheSameFootprint() {
        val map = TownMapConfig(minX = 0.0, minZ = 0.0, maxX = 128.0, maxZ = 128.0)
        val shape = RegionShape(min = listOf(32.0, 0.0, 32.0), max = listOf(96.0, 64.0, 96.0))
        val png = ByteArrayOutputStream().also {
            ImageIO.write(BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB), "png", it)
        }.toByteArray()
        for (background in listOf(byteArrayOf(), png)) {
            fun render(type: String): BufferedImage {
                val region = RegionDefinition(id = "test", shapes = listOf(shape),
                    properties = JsonObject().apply { addProperty("mapType", type) })
                return ImageIO.read(TownMapArtwork.render(map, listOf(region), background).inputStream())
            }
            val port = render("harbor")
            val sea = render("sea")
            fun has(image: BufferedImage, rgb: Int, bottom: Boolean): Boolean {
                val y0 = if (bottom) image.height / 2 else image.height / 4
                return (y0 until y0 + image.height / 4).any { y ->
                    (image.width / 4 until 3 * image.width / 4).any { x -> image.getRGB(x, y) and 0xFFFFFF == rgb }
                }
            }
            assertTrue(has(port, 0xF1D49A, false))
            assertTrue(has(port, 0xFFD492, true))
            assertTrue(has(sea, 0xB8E4F5, false))
            assertTrue(has(sea, 0x7CC6E6, true))
        }
    }
}
