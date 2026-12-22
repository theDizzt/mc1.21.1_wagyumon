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
        assertTrue((bay.getRGB(47, 48) and 0xFFFFFF) == 0x123456)
        for (x in 48..57) assertTrue((bay.getRGB(x, 48) and 0xFFFFFF) == 0x407FBA)
        for (y in 28..67) {
            mask[y * w + 47] = 2
            surface[y * w + 47] = 0x1AABBCC
        }
        val port = render()
        assertTrue((port.getRGB(47, 48) and 0xFFFFFF) == 0xAABBCC)
        assertTrue((port.getRGB(48, 48) and 0xFFFFFF) == 0x407FBA)
    }

    @Test fun registeredLandAndWaterNeverUseGeneratedScenery() {
        val mask = intArrayOf(1, 2, 1, 2)
        val surface = intArrayOf(0, 0, 0x1AABBCC, 0x2123456)
        val image = ImageIO.read(SatelliteArtwork.compose(4, 1, mask, surface).inputStream())
        val colors = (0..3).map { image.getRGB(it, 0) and 0xFFFFFF }
        org.junit.jupiter.api.Assertions.assertEquals(listOf(0xCBD3D9, 0xCBD3D9, 0xAABBCC, 0x123456), colors)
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
        assertTrue(rgb(100, 100) == 0xFF00FF)
        assertTrue(rgb(160, 160) != 0xFF00FF)
        assertTrue(rgb(20, 20) == 0x407FBA)
        assertTrue(rgb(78, 100) != 0x407FBA && rgb(78, 100) != 0xFF00FF)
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
