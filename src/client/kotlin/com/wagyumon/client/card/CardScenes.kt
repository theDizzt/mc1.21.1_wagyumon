package com.wagyumon.client.card

import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import kotlin.math.cos
import kotlin.math.sin

/**
 * 트레이너 카드 배경 그림 (시설물·자연·크로마키·단색·타입). 텍스처 없이 사각형만으로 그린다.
 * 좌표는 카드 기준 0..W, 0..H. 번호는 CardStyle.DESIGN_LIST 의 "패턴" 다음부터 같은 순서.
 */
object CardScenes {
    private const val W = CardArt.W
    private const val H = CardArt.H
    private fun c(v: Long) = v.toInt()

    fun travel(g: GuiGraphics, index: Int, ticks: Float) {
        val r = Rand(172 + index)
        if (index == 0) {
            g.fillGradient(0, 0, W, H, c(0xFF5DB9DB), c(0xFFFFE69C))
            CardArt.disc(g, 36, 45, 18, c(0xFFFFF2AC))
            cloud(g, 96, 27, 9, -1)
            cloud(g, 52, 64, 6, -1)
            hills(g, 89, 12f, 24f, 1f, c(0xFF678C60))
            hills(g, 106, 9f, 30f, 0f, c(0xFFD08A30))
            for (i in 0..110) {
                val x = r.int(W - 4)
                val y = 116 + r.int(73)
                g.fill(x, y, x + 1, y + 12, c(0xFF9F6022))
                for (j in 0..3) {
                    val u = x + j % 2 * 2
                    g.fill(u, y - j * 2, u + 2, y - j * 2 + 3, c(0xFFFFDD75))
                }
            }
            return
        }
        g.fillGradient(0, 0, W, 116, c(0xFF101739), if (index == 3) c(0xFFFF81AB) else c(0xFF398497))
        stars(g, 82, 54, 80, ticks)
        if (index == 2) {
            for (x in 0 until W step 2) {
                val y = 36 + (14 * sin(x / 23f + ticks / 50f)).toInt()
                g.fillGradient(x, y - 30, x + 2, y + 8, 0x004CFFE1, c(0xCC58FFD3))
                g.fillGradient(x, y + 8, x + 2, y + 24, c(0xCC58FFD3), 0x007DDCFF)
            }
            for (x in 0..W step 32) peak(g, x, 69 + r.int(24), 116, 39, c(0xFF1B3250))
        } else if (index == 1) {
            CardArt.disc(g, 124, 33, 16, c(0xFFFFEDC3))
            g.fill(24, 59, 38, 116, -1)
            for (y in 65..105 step 20) g.fill(24, y, 38, y + 9, c(0xFFD94852))
            g.fill(21, 48, 41, 60, c(0xFF223046))
            g.fill(24, 50, 38, 57, c(0xFFFFDC78))
            peak(g, 31, 39, 48, 12, c(0xFFDC4859))
            hills(g, 106, 7f, 23f, 0f, c(0xFF172C42))
        } else {
            for (x in 0 until W step 10) {
                val y = 42 + r.int(54)
                g.fill(x, y, x + 10, 116, c(0xFF282251))
                for (v in y + 4..111 step 6) for (u in x + 2..x + 6 step 4)
                    if (r.int(3) == 0) g.fill(u, v, u + 2, v + 3, c(0xFFFFCE82))
            }
        }
        g.fillGradient(0, 116, W, H, c(0xFF315B82), c(0xFF101737))
        for (i in 0..65) {
            val x = r.int(W - 10)
            val y = 117 + r.int(81)
            g.fill(x, y, x + 3 + r.int(8), y + 1, if (index == 3) 0x77FF9BCD else 0x7793FFE7)
        }
    }

    fun draw(g: GuiGraphics, index: Int, ticks: Float) {
        when (index) {
            0 -> pokemonCenter(g)
            1 -> mart(g)
            2 -> gym(g)
            3 -> battleTower(g)
            4 -> lab(g)
            5 -> stadium(g)
            6 -> forest(g)
            7 -> sea(g, ticks)
            8 -> clouds(g, ticks)
            9 -> sunset(g)
            10 -> snow(g, ticks)
            11 -> desert(g)
            12 -> night(g, ticks)
            13 -> cave(g, ticks)
            14 -> blossom(g, ticks)
            15 -> g.fill(0, 0, W, H, c(0xFF00B140))
            16 -> g.fill(0, 0, W, H, c(0xFF0047BB))
            17 -> g.fill(0, 0, W, H, c(0xFFFF00FF))
            18 -> g.fill(0, 0, W, H, -1)
            else -> g.fill(0, 0, W, H, c(0xFF141414))
        }
    }

    // ---------- 도우미 ----------

    /** 고정 씨앗 난수 (매 프레임 같은 자리에 그린다). */
    private class Rand(seed: Int) {
        private var s = seed.toLong() * 6364136223846793005L + 1442695040888963407L
        fun next(): Float { s = s * 6364136223846793005L + 1442695040888963407L; return ((s ushr 33) and 0xFFFFFF).toFloat() / 0xFFFFFF }
        fun int(n: Int) = (next() * n).toInt().coerceAtMost(n - 1)
    }

    /** 위로 뾰족한 삼각형 (나무·산·결정). */
    private fun peak(g: GuiGraphics, cx: Int, top: Int, bottom: Int, half: Int, color: Int) {
        val h = (bottom - top).coerceAtLeast(1)
        for (i in 0 until h) { val w = half * (i + 1) / h; g.fill(cx - w, top + i, cx + w + 1, top + i + 1, color) }
    }

    /** 아래로 뾰족한 삼각형 (종유석). */
    private fun spike(g: GuiGraphics, cx: Int, top: Int, len: Int, half: Int, color: Int) {
        for (i in 0 until len) { val w = half * (len - i) / len; g.fill(cx - w, top + i, cx + w + 1, top + i + 1, color) }
    }

    /** 사인 곡선 언덕: [base] 높이에서 [amp] 만큼 출렁이고 그 아래를 칠한다. */
    private fun hills(g: GuiGraphics, base: Int, amp: Float, period: Float, phase: Float, color: Int) {
        for (x in 0 until W) {
            val y = (base - amp * sin(x / period + phase)).toInt()
            g.fill(x, y, x + 1, H, color)
        }
    }

    private fun ring(g: GuiGraphics, cx: Int, cy: Int, r: Int, color: Int) {
        var a = 0
        while (a < 360) {
            val t = Math.toRadians(a.toDouble())
            val x = cx + (cos(t) * r).toInt(); val y = cy + (sin(t) * r).toInt()
            g.fill(x, y, x + 1, y + 1, color)
            a += 2
        }
    }

    private fun stars(g: GuiGraphics, seed: Int, count: Int, maxY: Int, ticks: Float, color: Int = -1) {
        val r = Rand(seed)
        repeat(count) { i ->
            val x = r.int(W); val y = r.int(maxY)
            val tw = 0.5f + 0.5f * sin(ticks / 9f + i * 1.7f)
            val a = (90 + 165 * tw).toInt().coerceIn(0, 255)
            g.fill(x, y, x + 1, y + 1, (a shl 24) or (color and 0xFFFFFF))
            if (i % 7 == 0) { g.fill(x - 1, y, x + 2, y + 1, (a / 2 shl 24) or (color and 0xFFFFFF)); g.fill(x, y - 1, x + 1, y + 2, (a / 2 shl 24) or (color and 0xFFFFFF)) }
        }
    }

    private fun cloud(g: GuiGraphics, x: Int, y: Int, size: Int, color: Int) {
        CardArt.disc(g, x, y, size, color)
        CardArt.disc(g, x + size, y - size / 2, size + 2, color)
        CardArt.disc(g, x + size * 2, y, size, color)
        g.fill(x - size, y, x + size * 3, y + size, color)
    }

    // ---------- 시설물 ----------

    private fun pokemonCenter(g: GuiGraphics) {
        val mid = (H * 0.55f).toInt()
        g.fillGradient(0, 0, W, mid, c(0xFFF0595C), c(0xFFCF3A40))
        g.fill(0, mid, W, H, c(0xFFF8F4F0))
        var y = mid + 10
        while (y < H) { g.fill(0, y, W, y + 1, c(0xFFE5DED6)); y += 14 }
        for (x in 0..W step 20) g.fill(x, mid, x + 1, H, c(0xFFE5DED6))
        g.fill(0, mid - 4, W, mid, -1)
        // 커다란 십자 무늬
        g.fill(W / 2 - 9, 26, W / 2 + 9, 86, 0x40FFFFFF)
        g.fill(W / 2 - 30, 47, W / 2 + 30, 65, 0x40FFFFFF)
        ring(g, W / 2, 56, 44, 0x30FFFFFF)
    }

    private fun mart(g: GuiGraphics) {
        g.fill(0, 0, W, H, c(0xFFF4F7FB))
        g.fillGradient(0, 0, W, 38, c(0xFF5A93E6), c(0xFF3D7BD9))
        for (x in 0 until W step 20) g.fill(x, 38, x + 10, 48, c(0xFF3D7BD9))
        for (x in 10 until W step 20) g.fill(x, 38, x + 10, 48, -1)
        val colors = intArrayOf(c(0xFFE5484D), c(0xFF3D7BD9), c(0xFFF7D02C), c(0xFF7AC74C), c(0xFFA98FF3), c(0xFFF08A5D))
        val r = Rand(11)
        for (shelf in intArrayOf(78, 112, 146)) {
            g.fill(0, shelf, W, shelf + 3, c(0xFFB9C6D6))
            var x = 6
            while (x < W - 8) {
                val h = 8 + r.int(6); val w = 7 + r.int(4)
                g.fill(x, shelf - h, x + w, shelf, colors[r.int(colors.size)])
                g.fill(x + 1, shelf - h + 2, x + w - 1, shelf - h + 3, 0x66FFFFFF)
                x += w + 3
            }
        }
    }

    private fun gym(g: GuiGraphics) {
        g.fill(0, 0, W, H, c(0xFF39404F))
        g.fillGradient(0, 0, W, H / 2, 0x50FFF6C8, 0x00FFF6C8)
        val cy = (H * 0.62f).toInt()
        val line = c(0xAAFFFFFF)
        g.fill(10, 70, W - 10, 71, line); g.fill(10, H - 10, W - 10, H - 9, line)
        g.fill(10, 70, 11, H - 9, line); g.fill(W - 11, 70, W - 10, H - 9, line)
        g.fill(10, cy, W - 10, cy + 1, line)
        ring(g, W / 2, cy, 30, line)
        ring(g, W / 2, cy, 6, line)
        // 조명 네 개
        for (x in intArrayOf(24, 60, 100, 136)) { CardArt.disc(g, x, 12, 5, c(0xFFFFF6C8)); CardArt.disc(g, x, 12, 8, 0x30FFF6C8) }
    }

    private fun battleTower(g: GuiGraphics) {
        g.fillGradient(0, 0, W, H, c(0xFF1B1740), c(0xFF3A2A6B))
        stars(g, 21, 40, H / 2, 0f)
        val r = Rand(5)
        for ((x, w, top) in listOf(Triple(8, 30, 120), Triple(120, 34, 110), Triple(40, 22, 140), Triple(98, 20, 135))) {
            g.fill(x, top, x + w, H, c(0xFF17132F))
        }
        val tx = W / 2
        g.fill(tx - 22, 40, tx + 22, H, c(0xFF120F2A))
        peak(g, tx, 8, 40, 22, c(0xFF120F2A))
        g.fill(tx - 1, 0, tx + 1, 10, c(0xFFFFD45C))
        var y = 48
        while (y < H - 6) {
            var x = tx - 18
            while (x < tx + 16) { if (r.next() > 0.3f) g.fill(x, y, x + 5, y + 4, c(0xFFFFD45C)); x += 9 }
            y += 10
        }
    }

    private fun lab(g: GuiGraphics) {
        g.fill(0, 0, W, H, c(0xFFE9EEF3))
        for (x in 0..W step 16) g.fill(x, 0, x + 1, H, c(0xFFD3DCE5))
        for (y in 0..H step 16) g.fill(0, y, W, y + 1, c(0xFFD3DCE5))
        g.fill(14, 22, W - 14, 72, c(0xFF1F2A38))
        g.fillGradient(17, 25, W - 17, 69, c(0xFF3D8BE0), c(0xFF1E5FB0))
        var px = 20; var py = 58
        val r = Rand(3)
        while (px < W - 22) {
            val ny = (py + r.int(13) - 6).coerceIn(30, 64)
            g.fill(px, minOf(py, ny), px + 6, maxOf(py, ny) + 1, c(0xFF8FF3FF))
            px += 6; py = ny
        }
        g.fill(0, H - 60, W, H - 54, c(0xFFB9C6D6))
    }

    private fun stadium(g: GuiGraphics) {
        g.fillGradient(0, 0, W, 60, c(0xFF5A6273), c(0xFF3A404C))
        val r = Rand(8)
        val crowd = intArrayOf(c(0xFFE5484D), c(0xFF3D7BD9), c(0xFFF7D02C), -1, c(0xFF7AC74C))
        for (y in 6 until 56 step 5) for (x in 2 until W step 5) if (r.next() > 0.35f) g.fill(x, y, x + 2, y + 2, crowd[r.int(crowd.size)])
        g.fill(0, 60, W, H, c(0xFF3E9A4C))
        var y = 60
        while (y < H) { g.fill(0, y, W, y + 6, c(0xFF47A856)); y += 12 }
        val line = c(0xDDFFFFFF)
        g.fill(8, 68, W - 8, 69, line); g.fill(8, 68, 9, H - 8, line); g.fill(W - 9, 68, W - 8, H - 8, line)
        g.fill(8, 130, W - 8, 131, line)
        ring(g, W / 2, 130, 22, line)
    }

    // ---------- 자연 ----------

    private fun forest(g: GuiGraphics) {
        g.fillGradient(0, 0, W, 110, c(0xFFBDE8F5), c(0xFF8FD0E8))
        g.fill(0, 110, W, H, c(0xFF3E8F4E))
        val r = Rand(4)
        repeat(9) { peak(g, r.int(W), 40 + r.int(20), 118, 16 + r.int(8), c(0xFF5FAE6A)) }
        repeat(7) { i -> peak(g, i * 26 + r.int(10), 60 + r.int(25), 150, 22 + r.int(8), c(0xFF2F7A42)) }
        g.fill(0, 148, W, H, c(0xFF2E6B3A))
        // 햇살
        g.pose().pushPose(); g.pose().mulPose(Axis.ZP.rotationDegrees(18f))
        for (x in intArrayOf(30, 70, 110)) g.fill(x, -40, x + 8, 200, 0x18FFFFF0)
        g.pose().popPose()
    }

    private fun sea(g: GuiGraphics, ticks: Float) {
        val horizon = (H * 0.45f).toInt()
        g.fillGradient(0, 0, W, horizon, c(0xFF8ED3F7), c(0xFFCDEFFF))
        CardArt.disc(g, 122, 36, 18, 0x40FFF3B0); CardArt.disc(g, 122, 36, 11, c(0xFFFFF3B0))
        g.fillGradient(0, horizon, W, H, c(0xFF2A8BD1), c(0xFF0F4F8C))
        val r = Rand(9)
        repeat(26) { i ->
            val y = horizon + 4 + r.int(H - horizon - 8)
            val x = ((r.int(W) + ticks * (0.2f + (y - horizon) / 300f)) % (W + 20)).toInt() - 10
            val len = 6 + (y - horizon) / 8
            g.fill(x, y, x + len, y + 1, if (i % 3 == 0) 0xCCFFFFFF.toInt() else 0x66FFFFFF)
        }
    }

    private fun clouds(g: GuiGraphics, ticks: Float) {
        g.fillGradient(0, 0, W, H, c(0xFF4FA6EC), c(0xFFBFE6FF))
        val drift = ticks * 0.15f
        for ((i, spec) in listOf(Triple(10, 40, 8), Triple(90, 26, 10), Triple(40, 90, 9), Triple(110, 120, 7), Triple(-10, 150, 10)).withIndex()) {
            val x = ((spec.first + drift * (0.6f + i * 0.15f)) % (W + 60)).toInt() - 30
            cloud(g, x, spec.second, spec.third, if (i % 2 == 0) -1 else c(0xFFEFF8FF))
        }
    }

    private fun sunset(g: GuiGraphics) {
        g.fillGradient(0, 0, W, 90, c(0xFF5B3C8F), c(0xFFF0605A))
        g.fillGradient(0, 90, W, H, c(0xFFF0605A), c(0xFFFFB35C))
        CardArt.disc(g, W / 2, 122, 26, 0x40FFE08A)
        CardArt.disc(g, W / 2, 122, 18, c(0xFFFFE08A))
        hills(g, 140, 10f, 22f, 0.5f, c(0xFF6A3050))
        hills(g, 156, 8f, 15f, 2f, c(0xFF3A2440))
    }

    private fun snow(g: GuiGraphics, ticks: Float) {
        g.fillGradient(0, 0, W, H, c(0xFF9CC7EC), c(0xFFE3F0FA))
        hills(g, 120, 14f, 26f, 1f, c(0xFFDDEAF6))
        hills(g, 146, 10f, 18f, 3f, -1)
        val r = Rand(12)
        repeat(40) {
            val x = r.int(W); val speed = 0.3f + r.next() * 0.4f
            val y = ((r.int(H) + ticks * speed) % H).toInt()
            g.fill(x, y, x + 2, y + 2, 0xDDFFFFFF.toInt())
        }
    }

    private fun desert(g: GuiGraphics) {
        g.fillGradient(0, 0, W, 120, c(0xFFFFC56B), c(0xFFFFE6A8))
        CardArt.disc(g, 40, 40, 22, 0x40FFFFFF); CardArt.disc(g, 40, 40, 14, c(0xFFFFF6D8))
        hills(g, 118, 8f, 30f, 0f, c(0xFFEBC27A))
        hills(g, 140, 10f, 22f, 2f, c(0xFFE6B566))
        hills(g, 164, 8f, 16f, 4f, c(0xFFD49A4A))
    }

    private fun night(g: GuiGraphics, ticks: Float) {
        g.fillGradient(0, 0, W, H, c(0xFF0B0F2E), c(0xFF26306B))
        stars(g, 7, 70, H - 40, ticks)
        CardArt.disc(g, 118, 38, 16, 0x30FFF0A8)
        CardArt.disc(g, 118, 38, 11, c(0xFFFFF0A8))
        CardArt.disc(g, 123, 34, 9, c(0xFF141A45))
        hills(g, 168, 8f, 20f, 1f, c(0xFF070A1E))
    }

    private fun cave(g: GuiGraphics, ticks: Float) {
        g.fillGradient(0, 0, W, H, c(0xFF2A201B), c(0xFF4A3A30))
        val r = Rand(15)
        repeat(9) { spike(g, r.int(W), 0, 18 + r.int(34), 5 + r.int(6), c(0xFF3B2D26)) }
        hills(g, 168, 6f, 14f, 0f, c(0xFF2A201B))
        val glow = 0.6f + 0.4f * sin(ticks / 15f)
        for ((x, color) in listOf(26 to c(0xFF8FE3FF), 128 to c(0xFFB18CFF), 76 to c(0xFF8FE3FF))) {
            CardArt.disc(g, x, 150, 16, ((0x30 * glow).toInt() shl 24) or (color and 0xFFFFFF))
            peak(g, x, 128, 160, 6, color)
            peak(g, x + 8, 140, 160, 4, CardArt.lighten(color, 0.3f))
        }
    }

    private fun blossom(g: GuiGraphics, ticks: Float) {
        g.fillGradient(0, 0, W, H, c(0xFFFFE6EE), c(0xFFF7C6D6))
        g.pose().pushPose()
        g.pose().translate(-10f, 30f, 0f)
        g.pose().mulPose(Axis.ZP.rotationDegrees(-20f))
        g.fill(0, 0, 120, 4, c(0xFF6B4636)); g.fill(60, 0, 100, 3, c(0xFF6B4636))
        g.pose().popPose()
        val r = Rand(19)
        repeat(14) {
            val x = r.int(110); val y = 8 + r.int(60) - x / 4
            CardArt.disc(g, x, y + 20, 5 + r.int(3), if (it % 2 == 0) c(0xFFF59AB8) else c(0xFFFFC2D6))
        }
        repeat(24) {
            val x = ((r.int(W) + ticks * 0.25f) % W).toInt(); val y = ((r.int(H) + ticks * (0.3f + r.next() * 0.3f)) % H).toInt()
            g.fill(x, y, x + 2, y + 1, c(0xFFF59AB8))
        }
    }

    // ---------- 타입 ----------

    fun type(g: GuiGraphics, color: Int, index: Int) {
        g.fillGradient(0, 0, W, H, CardArt.lighten(color, 0.25f), CardArt.darken(color, 0.3f))
        val pose = g.pose()
        pose.pushPose()
        pose.translate(W / 2f, H * 0.42f, 0f)
        for (i in 0 until 12) {
            pose.pushPose()
            pose.mulPose(Axis.ZP.rotationDegrees(i * 30f))
            g.fill(0, -7, 220, 7, 0x1EFFFFFF)
            pose.popPose()
        }
        pose.popPose()
        for (rr in intArrayOf(26, 44, 62)) ring(g, W / 2, (H * 0.42f).toInt(), rr, 0x40FFFFFF)
        // 타입 문양을 크게, 옅게 (고리 가운데)
        val size = 96
        com.wagyumon.client.TypeMarks.draw(g, com.wagyumon.client.TypeMarks.NAMES.getOrElse(index) { "" },
            W / 2 - size / 2, (H * 0.42f).toInt() - size / 2, size, 0x40FFFFFF)
    }
}
