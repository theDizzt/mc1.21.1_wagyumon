package com.wagyumon.feature.townmap

import com.wagyumon.feature.region.RegionDefinition
import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/** Render region footprints on the server so the normal cached PNG transfer can be reused. */
object TownMapArtwork {
    enum class Kind(val label: String, val color: Int) {
        TOWN("마을·도시", 0x829DEB), MOUNTAIN("산", 0xB99B70),
        FOREST("숲", 0x58AD70), ROUTE("도로·와일드 존", 0xFFF0BC),
        LANDMARK("기타", 0xB6A0D4)
    }

    private fun kind(region: RegionDefinition): Kind {
        val explicit = region.properties.get("mapType")?.takeIf { it.isJsonPrimitive }?.asString
        if (explicit != null) return when (explicit) {
            "town", "city" -> Kind.TOWN
            "mountain" -> Kind.MOUNTAIN
            "forest" -> Kind.FOREST
            "route", "wild" -> Kind.ROUTE
            "landmark" -> Kind.LANDMARK
            else -> error("${region.id}: 알 수 없는 mapType: $explicit")
        }
        val name = region.name.lowercase()
        return when {
            listOf("와일드", "도로", "게이트", "route", "wild").any { it in name } -> Kind.ROUTE
            listOf("마을", "시티", "도시", "town", "city").any { it in name } -> Kind.TOWN
            listOf("숲", "수림", "forest", "woods").any { it in name } -> Kind.FOREST
            listOf("산", "봉우리", "고개", "mountain", "mount").any { it in name } -> Kind.MOUNTAIN
            else -> Kind.LANDMARK
        }
    }

    fun render(map: TownMapConfig, regions: List<RegionDefinition>, background: ByteArray): ByteArray {
        val canvas = if (background.isNotEmpty()) ImageIO.read(ByteArrayInputStream(background))
            ?: error("지도 PNG를 읽을 수 없습니다.") else BufferedImage(1024, 768, BufferedImage.TYPE_INT_ARGB)
        val g = canvas.createGraphics()
        try {
            if (background.isEmpty()) {
                g.color = Color(0x9CD4CA)
                g.fillRect(0, 0, canvas.width, canvas.height)
            }
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.stroke = BasicStroke((canvas.width / 512f).coerceAtLeast(1f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            regions.filter { it.dimension == map.dimension &&
                it.properties.get("placeholder")?.takeIf { p -> p.isJsonPrimitive }?.asBoolean != true }
                .sortedBy { it.priority }.forEach { region ->
                    val color = Color(kind(region).color)
                    region.shapes.forEach { shape ->
                        val points = if (shape.type == "cuboid") listOf(
                            listOf(shape.min[0], shape.min[2]), listOf(shape.max[0], shape.min[2]),
                            listOf(shape.max[0], shape.max[2]), listOf(shape.min[0], shape.max[2])
                        ) else shape.points
                        val path = Path2D.Double()
                        points.forEachIndexed { index, point ->
                            val x = (point[0] - map.minX) / (map.maxX - map.minX) * canvas.width
                            val y = (point[1] - map.minZ) / (map.maxZ - map.minZ) * canvas.height
                            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        path.closePath()
                        g.color = color
                        g.fill(path)
                        g.color = color.darker()
                        g.draw(path)
                    }
                }
            return ByteArrayOutputStream().use { output ->
                check(ImageIO.write(canvas, "png", output))
                output.toByteArray().also { require(it.size <= MAP_IMAGE_LIMIT) { "구역 합성 지도 최대 4 MiB" } }
            }
        } finally {
            g.dispose()
            canvas.flush()
        }
    }
}
