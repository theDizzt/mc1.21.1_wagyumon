package com.wagyumon.feature.signboard

import java.awt.Color
import java.awt.Graphics2D
import java.awt.image.BufferedImage

/** Fixed pixel grids keep the logos independent of server fonts and GUI scale. */
internal object FacilitySigns {
    val icons = listOf("아이콘_왼쪽", "아이콘_오른쪽", "아이콘_위쪽", "아이콘_아래쪽", "아이콘_안내", "아이콘_위치")

    /** Draw in the final orientation so a direction arrow always points as labelled. */
    fun icon(g: Graphics2D, image: String, width: Int, height: Int, ink: Color) {
        val side = minOf(width, height).toDouble()
        val pen = g.create() as Graphics2D
        try {
            pen.translate(width / 2.0, height / 2.0)
            pen.scale(side / 64.0, side / 64.0)
            pen.color = ink
            when (image) {
                "아이콘_안내" -> {
                    pen.stroke = java.awt.BasicStroke(5f)
                    pen.drawOval(-27, -27, 54, 54)
                    pen.fillOval(-4, -17, 8, 8)
                    pen.fillRoundRect(-4, -5, 8, 22, 6, 6)
                }
                "아이콘_위치" -> {
                    val pin = java.awt.geom.Area(java.awt.geom.Ellipse2D.Double(-21.0, -29.0, 42.0, 42.0))
                    pin.add(java.awt.geom.Area(java.awt.Polygon(intArrayOf(-17, 0, 17), intArrayOf(4, 30, 4), 3)))
                    pin.subtract(java.awt.geom.Area(java.awt.geom.Ellipse2D.Double(-9.0, -17.0, 18.0, 18.0)))
                    pen.fill(pin)
                }
                else -> {
                    pen.rotate(when (image) {
                        "아이콘_왼쪽" -> Math.PI
                        "아이콘_위쪽" -> -Math.PI / 2
                        "아이콘_아래쪽" -> Math.PI / 2
                        else -> 0.0
                    })
                    pen.stroke = java.awt.BasicStroke(9f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
                    pen.drawLine(-24, 0, 23, 0)
                    pen.drawPolyline(intArrayOf(5, 25, 5), intArrayOf(-20, 0, 20), 3)
                }
            }
        } finally { pen.dispose() }
    }

    private fun preset(name: String, w: Float, h: Float) = SignBoardLibrary.Spec(
        id = name, text = "", image = "내장_$name", width = w, height = h,
        board = false, emissive = true, vertical = false
    )

    val designs = listOf(
        preset("프랜들리숍", 4f, 1f),
        preset("포켓몬센터", 3f, 2f),
        preset("체육관", 2f, 2.5f)
    )

    fun draw(g: Graphics2D, image: String, width: Int, height: Int) {
        val spec = designs.first { it.image == image }
        val pixels = BufferedImage((spec.width * 16).toInt(), (spec.height * 16).toInt(), BufferedImage.TYPE_INT_ARGB)
        val pen = pixels.createGraphics()
        try {
            pen.color = Color(0xFFF9F1)
            when (spec.id) {
                "프랜들리숍" -> shop(pen)
                "포켓몬센터" -> center(pen)
                "체육관" -> gym(pen)
            }
            g.drawImage(pixels, 0, 0, width, height, null)
        } finally {
            pen.dispose()
            pixels.flush()
        }
    }

    private fun shop(g: Graphics2D) {
        val white = g.color
        val aqua = Color(0x39D6E9)
        val blue = Color(0x3871EC)
        val sky = Color(0x36B7ED)
        val rows = listOf(
            ".....CCCCCC......CCCCCCC",
            "...CCCCCCCCCC....CCCCCCCCC",
            "..CCCCCCCCCCCC...SSS...SSSS",
            ".CCCCCCCCCCCCCC..SSS.....SSS",
            ".CCCCCCCCCCCCCC..SSS.....SSS",
            "CCCCCCCCCCCCCCCC.BBB.....SSS",
            "CCCCCC....CCCCCC.BBB...BBBB",
            ".......WW........BBBBBBBBB",
            ".......WW........BBBBBBB",
            "WWWWWW....WWWWWW.BBB",
            "W....WWWWWW....W.BBB",
            ".W............W..SSS",
            ".W............W..SSS",
            "..W..........W...SSS",
            "...WW......WW....CCC",
            ".....WWWWWW......CCC"
        )
        rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, c ->
                if (c != '.') {
                    g.color = when (c) { 'C' -> aqua; 'S' -> sky; 'B' -> blue; else -> white }
                    g.fillRect(x, y, 1, 1)
                }
            }
        }
        // Connected, slanted 'mart' lettering.
        g.color = white
        fun line(vararg xy: Int) {
            for (i in 2 until xy.size step 2) g.drawLine(xy[i-2], xy[i-1], xy[i], xy[i+1])
        }
        line(29,7, 30,7, 32,9, 31,14, 30,15)
        line(32,9, 34,7, 36,9, 35,14, 34,15)
        line(36,9, 38,7, 40,9, 39,14, 40,15)
        line(42,9, 43,8, 46,8, 48,10, 47,14, 48,15, 50,13)
        line(48,10, 45,10, 42,13, 42,14, 43,15, 45,15, 47,13)
        line(49,7, 50,7, 52,9, 51,14, 50,15)
        line(52,9, 54,7, 56,7, 57,8, 56,10)
        line(60,5, 61,5, 62,6, 58,14, 59,15, 61,15, 62,14)
        line(57,8, 63,8)
    }

    private fun center(g: Graphics2D) {
        g.clipRect(0, 0, 48, 23)
        g.fillOval(1, 1, 44, 43)
        g.clip = null
        g.fillRoundRect(1, 19, 44, 7, 7, 7)
        g.composite = java.awt.AlphaComposite.Clear
        g.fillOval(15, 17, 16, 16)
        g.fillOval(34, 4, 13, 12)
        g.composite = java.awt.AlphaComposite.SrcOver
        g.fillOval(16, 19, 14, 13)
        g.fillRoundRect(39, 1, 5, 12, 2, 2)
        g.fillRoundRect(35, 5, 13, 4, 2, 2)
    }

    private fun gym(g: Graphics2D) {
        val white = g.color
        val ink = Color(0x514A52)
        g.color = ink
        g.fillOval(1, 1, 20, 20)
        g.fillPolygon(intArrayOf(5, 31, 17), intArrayOf(18, 5, 39), 3)
        g.color = Color(0xF6524B)
        g.fillOval(2, 2, 18, 18)
        g.color = ink
        g.fillPolygon(intArrayOf(1, 31, 17, 3), intArrayOf(12, 5, 39, 17), 4)
        g.color = white
        g.fillPolygon(intArrayOf(3, 28, 17, 11, 6, 4), intArrayOf(13, 7, 34, 21, 19, 17), 6)
        g.color = ink
        g.fillOval(6, 6, 10, 10)
        g.color = Color(0xAA9E9D)
        g.fillOval(8, 8, 6, 6)
        g.color = white
        g.fillRect(10, 10, 2, 2)
    }
}
