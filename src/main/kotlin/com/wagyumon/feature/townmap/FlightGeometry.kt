package com.wagyumon.feature.townmap

import org.joml.Quaternionf
import org.joml.Vector3f
import org.joml.Vector3fc
import kotlin.math.PI

/** Local-space geometry only. Atlas coordinates are resolved by the client after resource reloads. */
object FlightGeometry {
    const val RANGE = 64
    const val DETAIL = 32
    enum class Material(val texture: String) {
        BLUE("lapis_block"), GOLD("gold_block"), WHITE("quartz_block_side"),
        CAP("quartz_block_top"), CRYSTAL("diamond_block")
    }
    class Face(val material: Material, val normal: Vector3fc, val corners: Array<Vector3fc>)

    private class Mesh {
        val near = mutableListOf<Face>()
        val far = mutableListOf<Face>()
        fun box(material: Material, x: Float, y: Float, z: Float, width: Float, height: Float,
                depth: Float, rotation: Quaternionf, floor: Boolean) {
            fun corner(i: Int): Vector3fc = Vector3f(
                x + (if (i and 1 == 0) -width else width) / 2,
                y + (if (i and 2 == 0) -height else height) / 2,
                z + (if (i and 4 == 0) -depth else depth) / 2
            ).rotate(rotation)
            val vertices = Array(8, ::corner)
            fun face(nx: Int, ny: Int, nz: Int, a: Int, b: Int, c: Int, d: Int) {
                val texture = if (material == Material.WHITE && ny != 0) Material.CAP else material
                val normal = Vector3f(nx.toFloat(), ny.toFloat(), nz.toFloat()).rotate(rotation)
                val quad = Face(texture, normal, arrayOf(vertices[a], vertices[b], vertices[c], vertices[d]))
                near.add(quad)
                // At long range keep both sides of each silhouette, including views from below.
                if (if (floor) ny != 0 else nz != 0) far.add(quad)
            }
            face(0, 1, 0, 2, 6, 7, 3)
            face(0, -1, 0, 4, 0, 1, 5)
            face(0, 0, 1, 6, 4, 5, 7)
            face(0, 0, -1, 3, 1, 0, 2)
            face(1, 0, 0, 7, 5, 1, 3)
            face(-1, 0, 0, 2, 0, 4, 6)
        }
    }

    private val ring = Mesh().apply {
        repeat(8) { i ->
            val turn = Quaternionf().rotationY((i * PI / 4).toFloat())
            box(Material.BLUE, 0f, .022f, .73f, .64f, .04f, .15f, turn, true)
            val cardinal = i % 2 == 0
            box(if (cardinal) Material.GOLD else Material.WHITE, 0f, .05f, .73f,
                if (cardinal) .20f else .47f, .025f, .09f, turn, true)
        }
    }
    private val wings = Mesh().apply {
        val straight = Quaternionf()
        for (side in -1..1 step 2) for (i in 0..2) {
            box(Material.WHITE, side * (.36f + i * .14f), -.12f + i * .14f, 0f,
                .35f + i * .06f, .125f, .14f, straight, false)
            box(Material.GOLD, side * (.525f + i * .17f), -.12f + i * .14f, 0f,
                .06f, .125f, .15f, straight, false)
        }
        val tilt = Quaternionf().rotationZ((PI / 4).toFloat())
        box(Material.GOLD, 0f, 0f, 0f, .49f, .49f, .24f, tilt, false)
        box(Material.CRYSTAL, 0f, 0f, 0f, .36f, .36f, .30f, tilt, false)
    }

    fun floor(detailed: Boolean): List<Face> = if (detailed) ring.near else ring.far
    fun crest(detailed: Boolean): List<Face> = if (detailed) wings.near else wings.far
}
