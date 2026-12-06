package com.wagyumon.client.battle

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.wagyumon.client.font.TextPixelGrid
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.locale.Language
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 와규몬 배틀 UI 공용 그리기 도구: 납작한 반투명 칩·바 + 별·섬광 장식.
 * 텍스처 없이 fill 로만 그려 어느 GUI 배율에서도 픽셀이 또렷하다.
 */
object BattleTheme {
    const val INK = 0x0E1322
    const val PLAYER = 0x3FA9F5
    const val OPPONENT = 0xF0506E
    const val LOG = 0x8F7BFF
    const val STAR = 0xC56BFF

    fun argb(alpha: Float, rgb: Int): Int = ((alpha.coerceIn(0f, 1f) * 255).roundToInt() shl 24) or (rgb and 0xFFFFFF)

    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = (((a shr s) and 255) * (1 - t) + ((b shr s) and 255) * t).roundToInt() shl s
        return ch(16) or ch(8) or ch(0)
    }

    fun now() = (Util.getMillis() % 1_000_000L).toFloat()

    /** 모서리를 2픽셀 깎은 사각형. */
    fun round(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, color: Int) {
        if (w <= 0 || h <= 0) return
        if (w < 4 || h < 4) { g.fill(x, y, x + w, y + h, color); return }
        g.fill(x + 2, y, x + w - 2, y + 1, color)
        g.fill(x + 1, y + 1, x + w - 1, y + 2, color)
        g.fill(x, y + 2, x + w, y + h - 2, color)
        g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, color)
        g.fill(x + 2, y + h - 1, x + w - 2, y + h, color)
    }

    /** 위→아래 그라데이션 둥근 사각형. */
    fun roundGradient(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, top: Int, bottom: Int, alpha: Float) {
        for (r in 0 until h) {
            val inset = when (r) { 0, h - 1 -> 2; 1, h - 2 -> 1; else -> 0 }
            g.fill(x + inset, y + r, x + w - inset, y + r + 1, argb(alpha, mix(top, bottom, r / (h - 1f).coerceAtLeast(1f))))
        }
    }

    /**
     * 버튼·로그 판: 반투명 남색 + 왼쪽 강조색 띠 + 윗줄 광택.
     * [hover] 면 더 밝게, 테두리와 섬광이 붙는다.
     */
    fun panel(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, accent: Int, alpha: Float, hover: Boolean = false, bar: Boolean = true) {
        if (alpha <= 0.02f) return
        val body = if (hover) mix(INK, accent, 0.28f) else INK
        if (hover) round(g, x - 1, y - 1, w + 2, h + 2, argb(alpha * 0.9f, mix(accent, 0xFFFFFF, 0.35f)))
        roundGradient(g, x, y, w, h, mix(body, 0x2A3456, 0.5f), body, alpha * (if (hover) 0.9f else 0.74f))
        g.fill(x + 2, y + 1, x + w - 2, y + 2, argb(alpha * 0.16f, 0xFFFFFF))
        if (bar) {
            g.fill(x + 1, y + 2, x + 3, y + h - 2, argb(alpha, accent))
            g.fill(x + 1, y + 2, x + 3, y + 3, argb(alpha, mix(accent, 0xFFFFFF, 0.5f)))
        }
        if (hover) {
            sweep(g, x + 3, y + 1, w - 5, h - 2, phase = 0, alpha = alpha * 0.55f, width = 12, period = 1600f)
            star(g, (x + w - 3).toFloat(), (y + 1).toFloat(), 3f + 1.5f * pulse(380.0), STAR, alpha)
        }
    }

    fun pulse(speed: Double, seed: Int = 0) = 0.5f + 0.5f * sin(now() / speed + seed).toFloat()

    /** 초록 직선 막대의 왼쪽 아래에 짧은 사선 탭이 붙는 참고 이미지 형태. */
    fun healthBar(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, ratio: Float, alpha: Float) {
        if (w < 3 || h < 3 || alpha <= 0f) return
        val tabH = (h * 0.28f).roundToInt().coerceIn(1, h - 1)
        val bodyH = h - tabH
        val tabW = (w * 0.22f).roundToInt().coerceIn(tabH, w)
        val amount = if (ratio.isFinite()) ratio.coerceIn(0f, 1f) else 0f
        val filled = if (amount > 0f) ((w - 2) * amount).roundToInt().coerceIn(1, w - 2) else 0
        val color = when {
            amount > 0.5f -> 0x38C889
            amount > 0.2f -> 0xEBC34B
            else -> 0xE85A64
        }
        fun rowEnd(row: Int) = if (row < bodyH) w else tabW - (row - bodyH + 1)
        for (row in 0 until h) {
            val end = rowEnd(row)
            if (end <= 0) continue
            // 외곽과 사선 탭을 따라 안쪽으로 1 GUI 픽셀 테두리.
            g.fill(x, y + row, x + end, y + row + 1, argb(alpha, 0x263D39))
            if (row == 0 || row == h - 1) continue
            val innerEnd = minOf(end - 1, rowEnd(row + 1))
            if (innerEnd <= 1) continue
            g.fill(x + 1, y + row, x + innerEnd, y + row + 1, argb(alpha * 0.5f, 0x24483F))
            val fillEnd = minOf(innerEnd, 1 + filled)
            if (fillEnd > 1) g.fill(x + 1, y + row, x + fillEnd, y + row + 1, argb(alpha, color))
        }
    }

    /** 체력바 왼쪽 돌출부 오른편의 빈 공간에 들어가는 얇은 경험치 바. */
    fun healthExperience(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, ratio: Float, alpha: Float) {
        if (w < 3 || h < 3 || alpha <= 0f) return
        val tabH = (h * 0.28f).roundToInt().coerceIn(1, h - 1)
        val tabW = (w * 0.22f).roundToInt().coerceIn(tabH, w)
        val start = x + tabW + 1
        val end = x + w - 1
        val top = y + h - tabH + 1
        if (end <= start || top >= y + h) return
        g.fill(start, top, end, y + h, argb(alpha * 0.55f, 0x244052))
        val amount = if (ratio.isFinite()) ratio.coerceIn(0f, 1f) else 0f
        val filled = if (amount > 0f) ((end - start) * amount).roundToInt().coerceAtLeast(1) else 0
        if (filled > 0) g.fill(start, top, start + filled, y + h, argb(alpha, 0x5DB8FF))
    }

    /** 가로 바. 둥근 끝, 윗줄 하이라이트, 10% 눈금, 주기적 섬광. */
    fun bar(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, ratio: Float, color: Int, alpha: Float, ticks: Boolean, phase: Int) {
        // 검은 테두리·배경 없이, 빈 칸만 옅게 보이게
        round(g, x, y, w, h, argb(alpha * 0.35f, 0x1C2430))
        val filled = (w * ratio.coerceIn(0f, 1f)).roundToInt().let { if (ratio > 0f) it.coerceAtLeast(1) else 0 }
        if (filled > 0) {
            if (h >= 4) round(g, x, y, filled, h, argb(alpha, color)) else g.fill(x, y, x + filled, y + h, argb(alpha, color))
            val inset = if (h >= 4) 2 else 0
            g.fill(x + inset, y + 1, x + filled - inset, y + 2, argb(alpha * 0.6f, mix(color, 0xFFFFFF, 0.5f)))
            sweep(g, x, y, filled, h, phase, alpha * 0.6f)
        }
        if (ticks) for (k in 1 until 10) {
            val tx = x + (w * k / 10f).roundToInt()
            g.fill(tx, y, tx + 1, y + h, argb(alpha * 0.32f, 0x000000))
        }
    }

    fun hpColor(ratio: Float): Int = when {
        ratio > 0.5f -> 0x4ED97A
        ratio > 0.2f -> 0xFFC93C
        else -> 0xFF4D5E
    }

    /** 영역 안을 훑는 비스듬한 빛줄기. 한 주기 중 45% 동안만 움직이고 나머지는 쉰다. */
    fun sweep(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, phase: Int, alpha: Float, width: Int = 7, period: Float = 3200f) {
        if (w <= 0 || h <= 0) return
        val p = ((now() + phase * 37) % period) / period
        if (p > 0.45f) return
        val head = -width - h + ((w + width * 2 + h) * (p / 0.45f)).roundToInt()
        for (row in 0 until h) {
            val sx = head + (h - 1 - row)
            for (i in 0 until width) {
                val px = sx + i
                if (px < 0 || px >= w) continue
                val k = 1f - abs(i - width / 2f) / (width / 2f)
                val a = alpha * 0.6f * k
                if (a > 0.02f) g.fill(x + px, y + row, x + px + 1, y + row + 1, argb(a, 0xFFFFFF))
            }
        }
    }

    /** 네 꼭짓점 별 (지역 타이틀과 같은 모양). */
    fun star(g: GuiGraphics, x: Float, y: Float, size: Float, color: Int, alpha: Float) {
        if (size < 1f || alpha <= 0.02f) return
        val cx = x.roundToInt(); val cy = y.roundToInt()
        val n = size.roundToInt()
        for (d in 0..n) {
            val k = d / size
            val half = ((1f - k) * size * 0.22f).roundToInt()
            val c = argb(alpha * (1f - k * 0.6f), if (k < 0.35f) 0xFFFFFF else color)
            g.fill(cx - half, cy - d, cx + half + 1, cy - d + 1, c)
            if (d == 0) continue
            g.fill(cx - half, cy + d, cx + half + 1, cy + d + 1, c)
            g.fill(cx - d, cy - half, cx - d + 1, cy + half + 1, c)
            g.fill(cx + d, cy - half, cx + d + 1, cy + half + 1, c)
        }
        val glow = (size * 0.9f).roundToInt()
        for (r in glow downTo 1 step 2) {
            val a = 0.16f * alpha * (1f - r.toFloat() / glow)
            if (a > 0.01f) g.fill(cx - r, cy - r / 3, cx + r + 1, cy + r / 3 + 1, argb(a, color))
        }
    }

    /** 위로 피어오르는 작은 반짝이들. */
    fun sparkles(g: GuiGraphics, x: Int, y: Int, w: Int, count: Int, seed: Int, accent: Int, alpha: Float) {
        val t = now()
        for (i in 0 until count) {
            val r1 = hash(seed + i * 3 + 1); val r2 = hash(seed + i * 3 + 2); val r3 = hash(seed + i * 3 + 3)
            val life = 1400f + r2 * 1200f
            val p = ((t + r1 * 5000f) % (life + 2200f)) / life
            if (p > 1f) continue
            val sx = x + (r3 * w).roundToInt()
            val sy = (y + r2 * 4 - p * 9f).roundToInt()
            val a = alpha * sin(p * PI).toFloat() * (0.6f + 0.4f * cos(t / 90.0 + i).toFloat())
            if (a <= 0.03f) continue
            val c = argb(a, if (i % 3 == 0) 0xFFFFFF else accent)
            if (r1 > 0.55f) {
                g.fill(sx, sy - 1, sx + 1, sy + 2, c)
                g.fill(sx - 1, sy, sx + 2, sy + 1, c)
            } else g.fill(sx, sy, sx + 1, sy + 1, c)
        }
    }

    private fun hash(n: Int): Float {
        var v = n * 374761393 + 668265263
        v = (v xor (v ushr 13)) * 1274126177
        return ((v xor (v ushr 16)) and 0xFFFF) / 65535f
    }

    // ── 글자 ───────────────────────────────────────────────────────────────

    fun textWidth(text: Component, scale: Float) = Minecraft.getInstance().font.width(text) * scale

    /** 그림자 있는 글자. [right] 면 x 가 오른쪽 끝. [maxWidth] 를 넘으면 자른다 (GUI 단위). */
    fun text(g: GuiGraphics, text: Component, x: Float, y: Float, scale: Float, color: Int, alpha: Float,
             right: Boolean = false, maxWidth: Float = 0f, center: Boolean = false) {
        if (alpha <= 0.03f) return
        val font = Minecraft.getInstance().font
        val limit = if (maxWidth > 0f) (maxWidth / scale).toInt() else Int.MAX_VALUE
        val seq = if (font.width(text) > limit) Language.getInstance().getVisualOrder(font.substrByWidth(text, limit))
                  else text.visualOrderText
        val w = font.width(seq) * scale
        val pose = g.pose()
        pose.pushPose()
        pose.translate(if (right) x - w else if (center) x - w / 2f else x, y, 0f)
        pose.scale(scale, scale, 1f)
        val previous = TextPixelGrid.forceShadow
        TextPixelGrid.forceShadow = true
        try {
            g.drawString(font, seq, 0, 0, argb(alpha.coerceAtLeast(0.04f), color), true)
        } finally {
            TextPixelGrid.forceShadow = previous
        }
        pose.popPose()
    }

    // ── 행동 버튼 아이콘 ───────────────────────────────────────────────────

    class Icon(val texture: ResourceLocation?, val accent: Int)

    private val icons = HashMap<ResourceLocation, Icon>()
    const val ICON_SIZE = 22

    /**
     * Cobblemon 행동 버튼 텍스처(90x52)에서 흰 아이콘만 떼어낸 텍스처와 오른쪽 색 띠의 색.
     * 회색 판·어두운 배경은 투명하게 지운다.
     */
    fun icon(resource: ResourceLocation): Icon = icons.getOrPut(resource) {
        runCatching {
            val mc = Minecraft.getInstance()
            mc.resourceManager.getResourceOrThrow(resource).open().use { NativeImage.read(it) }.use { src ->
                val stripe = src.getPixelRGBA(minOf(88, src.width - 1), 12)
                val accent = ((stripe and 255) shl 16) or (((stripe shr 8) and 255) shl 8) or ((stripe shr 16) and 255)
                val out = NativeImage(ICON_SIZE, ICON_SIZE, true)
                for (yy in 0 until ICON_SIZE) for (xx in 0 until ICON_SIZE) {
                    val sx = 63 + xx; val sy = 2 + yy
                    val p = if (sx < src.width && sy < src.height) src.getPixelRGBA(sx, sy) else 0
                    val a = (p ushr 24) and 255
                    val lo = minOf(p and 255, (p shr 8) and 255, (p shr 16) and 255)
                    out.setPixelRGBA(xx, yy, if (a > 0 && lo > 170) p else 0)
                }
                val id = ResourceLocation.fromNamespaceAndPath("wagyumon",
                    "battle_icon/" + resource.path.substringAfterLast('/').removeSuffix(".png"))
                mc.textureManager.register(id, DynamicTexture(out))
                Icon(id, accent)
            }
        }.getOrElse { Icon(null, LOG) }
    }

    fun drawIcon(g: GuiGraphics, icon: Icon, x: Int, y: Int, alpha: Float) {
        val texture = icon.texture ?: return
        RenderSystem.enableBlend()
        RenderSystem.setShaderColor(1f, 1f, 1f, alpha.coerceIn(0f, 1f))
        g.blit(texture, x, y, 0f, 0f, ICON_SIZE, ICON_SIZE, ICON_SIZE, ICON_SIZE)
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
    }
}
