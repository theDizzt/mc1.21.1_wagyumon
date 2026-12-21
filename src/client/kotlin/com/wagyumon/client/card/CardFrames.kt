package com.wagyumon.client.card

import net.minecraft.client.gui.GuiGraphics
import kotlin.math.sin

/**
 * 카드 앞면 장식 프레임 (CardStyle.FRAMES 순서). 카드 가장자리 4~5px 안쪽만 칠한다.
 * 저지 넘버·이름은 가장자리에서 7px 떨어져 있어 가리지 않는다.
 */
object CardFrames {
    private const val W = CardArt.W
    private const val H = CardArt.H
    private fun c(v: Long) = v.toInt()

    fun draw(g: GuiGraphics, frame: Int, theme: CardTheme, ticks: Float) {
        when (frame) {
            1 -> metal(g, c(0xFFFFE08A), c(0xFFE0A93A), c(0xFF8A5A12))
            2 -> metal(g, c(0xFFF4F6F8), c(0xFFB9BEC5), c(0xFF5E636B))
            3 -> holo(g, ticks)
            4 -> neon(g, theme, ticks)
            5 -> starry(g, ticks)
            6 -> pokeBall(g)
            7 -> classic(g)
            8 -> metal(g, c(0xFFFFE7DF), c(0xFFEE988C), c(0xFF863F51))
            9 -> metal(g, c(0xFFBEFFE0), c(0xFF2CB28D), c(0xFF09463D))
            10 -> {
                border(g, 0, 5, c(0xFF151822))
                for (x in listOf(1, W - 4)) for (y in 6 until H - 5 step 8)
                    g.fill(x, y, x + 3, y + 4, c(0xFFFFF4D8))
            }
            11 -> {
                border(g, 0, 3, c(0x99374699))
                border(g, 3, 1, c(0xFFC2ECFF))
                for (x in listOf(4, W - 5)) for (y in listOf(8, H / 2, H - 9)) {
                    g.fill(x - 3, y, x + 4, y + 1, -1)
                    g.fill(x, y - 5, x + 1, y + 6, -1)
                }
            }
            else -> {}
        }
    }

    /** 바깥 [t] px 테두리를 [color] 로. */
    private fun border(g: GuiGraphics, inset: Int, t: Int, color: Int) {
        g.fill(inset, inset, W - inset, inset + t, color)
        g.fill(inset, H - inset - t, W - inset, H - inset, color)
        g.fill(inset, inset + t, inset + t, H - inset - t, color)
        g.fill(W - inset - t, inset + t, W - inset, H - inset - t, color)
    }

    /** 금속 테: 밝은 선 + 본색 + 어두운 안쪽 선, 네 모서리 장식. */
    private fun metal(g: GuiGraphics, light: Int, main: Int, dark: Int) {
        border(g, 0, 1, dark)
        border(g, 1, 1, light)
        border(g, 2, 2, main)
        border(g, 4, 1, dark)
        for ((x, y) in listOf(0 to 0, W - 12 to 0, 0 to H - 12, W - 12 to H - 12)) {
            g.fill(x, y, x + 12, y + 12, main)
            g.fill(x + 2, y + 2, x + 10, y + 10, light)
            g.fill(x + 4, y + 4, x + 8, y + 8, dark)
            g.fill(x + 5, y + 5, x + 7, y + 7, light)
        }
    }

    /** 무지개 홀로그램: 둘레를 따라 색이 흘러간다. */
    private fun holo(g: GuiGraphics, ticks: Float) {
        val perimeter = 2 * (W + H)
        val step = 2
        var p = 0
        while (p < perimeter) {
            val hue = ((p.toFloat() / perimeter) + ticks / 120f) % 1f
            val color = java.awt.Color.HSBtoRGB(hue, 0.55f, 1f) or c(0xFF000000)
            val (x, y) = when {
                p < W -> p to 0
                p < W + H -> W - 4 to p - W
                p < 2 * W + H -> (2 * W + H - p - step) to H - 4
                else -> 0 to (perimeter - p - step)
            }
            val horizontal = p < W || (p >= W + H && p < 2 * W + H)
            if (horizontal) g.fill(x, y, x + step, y + 4, color) else g.fill(x, y, x + 4, y + step, color)
            p += step
        }
        border(g, 4, 1, 0x66FFFFFF)
    }

    /** 네온: 디자인 강조색으로 빛나는 이중 선, 천천히 깜빡인다. */
    private fun neon(g: GuiGraphics, theme: CardTheme, ticks: Float) {
        val glow = 0.75f + 0.25f * sin(ticks / 10f)
        val rgb = theme.line and 0xFFFFFF
        fun a(v: Float) = ((v * glow * 255).toInt().coerceIn(0, 255) shl 24) or rgb
        border(g, 0, 5, a(0.18f))
        border(g, 1, 3, a(0.35f))
        border(g, 2, 1, a(1f))
        border(g, 6, 1, a(0.6f))
    }

    /** 흰 테두리에 반짝이는 별 장식. */
    private fun starry(g: GuiGraphics, ticks: Float) {
        border(g, 0, 4, c(0xF0FFFFFF))
        border(g, 4, 1, c(0x40000000))
        val spots = listOf(6 to 6, W - 7 to 6, 6 to H - 7, W - 7 to H - 7, W / 2 to 2, W / 2 to H - 3, 2 to H / 2, W - 3 to H / 2)
        spots.forEachIndexed { i, (x, y) ->
            val s = 2 + ((1 + sin(ticks / 8f + i)) * 1.5f).toInt()
            val color = c(0xFFFFD54A)
            g.fill(x - s, y, x + s + 1, y + 1, color)
            g.fill(x, y - s, x + 1, y + s + 1, color)
            g.fill(x - 1, y - 1, x + 2, y + 2, color)
        }
    }

    /** 몬스터볼: 위쪽 빨강, 아래쪽 흰색, 가운데 검은 띠와 버튼. */
    private fun pokeBall(g: GuiGraphics) {
        val red = c(0xFFE5484D)
        val black = c(0xFF1E1E1E)
        val mid = H / 2
        g.fill(0, 0, W, 4, red)
        g.fill(0, 4, 4, mid, red); g.fill(W - 4, 4, W, mid, red)
        g.fill(0, H - 4, W, H, -1)
        g.fill(0, mid, 4, H - 4, -1); g.fill(W - 4, mid, W, H - 4, -1)
        g.fill(0, mid - 1, 6, mid + 2, black); g.fill(W - 6, mid - 1, W, mid + 2, black)
        for (x in intArrayOf(5, W - 6)) {
            CardArt.disc(g, x, mid, 5, black)
            CardArt.disc(g, x, mid, 3, -1)
        }
        border(g, 0, 1, black)
        border(g, 4, 1, c(0x55000000))
    }

    /** 클래식: 굵은 검정 테 + 안쪽 금색 실선. */
    private fun classic(g: GuiGraphics) {
        border(g, 0, 5, c(0xFF141414))
        border(g, 3, 1, c(0xFFC9A54A))
    }
}
