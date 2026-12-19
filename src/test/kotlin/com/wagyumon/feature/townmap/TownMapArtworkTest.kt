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
