package com.wagyumon.client.region

import com.wagyumon.client.font.LogoText
import com.wagyumon.client.font.WagyumonFonts
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.region.RegionTitlePayload
import com.wagyumon.feature.region.RegionTitleTheme
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback
import net.minecraft.Util
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import net.minecraft.util.Mth
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 영역 진입 연출 (HUD).
 *
 * 타임라인 (ms):
 *  - 0~450     띠가 가운데에서 좌우로 펼쳐지고 장식선이 뻗어 나감
 *  - 250~      지역 이름이 한 글자씩 아래에서 떠오름 (글자당 55ms)
 *              글꼴은 학교안심 엣지, 효과는 와규몬스터 로고 (은빛 테두리 + 하늘-보라 그라데이션) → LogoText
 *  - 이름 완성 후 빛줄기가 이름 위를 지나감
 *  - 설명 → 곡 정보가 차례로 페이드인, 띠 주변에 반짝이가 떠오름
 *  - 3400~4200 전체가 위로 살짝 떠오르며 사라짐
 *
 * 게임 시간 대신 실제 시간을 써서 일시정지/TPS 와 무관하게 부드럽게 움직인다.
 */
object RegionTitleOverlay {
    private const val OPEN_MS = 450f
    private const val LETTER_START_MS = 250f
    private const val LETTER_STEP_MS = 55f
    private const val LETTER_MS = 320f
    private const val FADE_START_MS = 3400f
    private const val TOTAL_MS = 4200f
    private const val SPARKLES = 18

    private class Active(val payload: RegionTitlePayload, val start: Long) {
        val step = min(LETTER_STEP_MS, 1350f / payload.name.length.coerceAtLeast(1))
        val name: Component = Component.literal(payload.name).withStyle { it.withFont(WagyumonFonts.TITLE) }
        val letters: List<Component> = payload.name.codePoints().toArray()
            .map { Component.literal(String(Character.toChars(it))).withStyle { s -> s.withFont(WagyumonFonts.TITLE) } }
        var chimed = 0
    }

    private var active: Active? = null

    fun register() {
        WagyumonClientNetwork.receive(RegionTitlePayload.TYPE) { payload, _ ->
            active = Active(payload, Util.getMillis())
        }
        HudRenderCallback.EVENT.register(::render)
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> active = null }
    }

    private fun render(graphics: GuiGraphics, delta: DeltaTracker) {
        val state = active ?: return
        val mc = Minecraft.getInstance()
        val t = (Util.getMillis() - state.start).toFloat()
        if (t >= TOTAL_MS) { active = null; return }
        if (mc.options.hideGui) return
        playChimes(mc, state, t)

        val font = mc.font
        val w = graphics.guiWidth()
        val h = graphics.guiHeight()
        val accent = state.payload.accent

        // 전체 공통: 등장/퇴장
        val open = easeOutCubic(clamp01(t / OPEN_MS))
        val fade = 1f - easeInCubic(clamp01((t - FADE_START_MS) / (TOTAL_MS - FADE_START_MS)))
        val rise = (1f - fade) * 10f

        // 레이아웃
        val nameScale = min(2.5f, (w * 0.8f) / font.width(state.name).coerceAtLeast(1)).coerceAtLeast(1f)
        val nameH = (font.lineHeight * nameScale).roundToInt()
        val hasDesc = state.payload.description.isNotBlank()
        val hasSong = state.payload.song.isNotBlank()
        val bandH = 18 + nameH + (if (hasDesc) 13 else 0) + (if (hasSong) 12 else 0) + 6
        val centerY = (h * 0.22f).roundToInt() - rise.roundToInt()
        val top = centerY - bandH / 2
        val bottom = top + bandH
        val cx = w / 2

        // 띠 배경: 가운데는 진하고 좌우 끝은 투명
        val bandHalf = (w * 0.5f * open).roundToInt()
        drawBand(graphics, cx, top, bottom, bandHalf, (150 * fade).roundToInt())

        // 장식선 + 양 끝 다이아몬드
        val lineHalf = (min(w * 0.36f, 40f + font.width(state.name) * nameScale * 0.75f) * open).roundToInt()
        val lineAlpha = (255 * fade).roundToInt()
        drawLine(graphics, cx, top + 3, lineHalf, accent, lineAlpha)
        drawLine(graphics, cx, bottom - 4, lineHalf, accent, lineAlpha)
        if (open > 0.9f) {
            drawDiamond(graphics, cx - lineHalf - 3, top + 3, accent, lineAlpha)
            drawDiamond(graphics, cx + lineHalf + 3, top + 3, accent, lineAlpha)
            drawDiamond(graphics, cx - lineHalf - 3, bottom - 4, accent, lineAlpha)
            drawDiamond(graphics, cx + lineHalf + 3, bottom - 4, accent, lineAlpha)
        }

        // 반짝이
        drawSparkles(graphics, t, cx, top, bottom, lineHalf, accent, fade, state.payload.theme)

        // 지역 이름: 한 글자씩
        val nameW = font.width(state.name) * nameScale
        val nameY = top + 11f
        val pose = graphics.pose()
        val box = LogoText.Box(cx - nameW / 2f, nameY, cx + nameW / 2f, nameY + nameH)
        // 후광: 이름이 완성될 때 한 번 환하게 피었다가, 이후 천천히 숨 쉬듯 일렁인다.
        val bloomAt = LETTER_START_MS + state.letters.size * state.step + LETTER_MS * 0.6f
        val bloom = clamp01((t - bloomAt) / 500f)
        val glow = 0.85f + 0.55f * sin(bloom * PI).toFloat() + 0.12f * sin(t / 420.0).toFloat()
        // 층(그림자 → 크롬 테두리 → 안쪽 테두리 → 채움)마다 모든 글자를 그리고 flush 해서 순서를 지킨다.
        for (layer in LogoText.LAYERS) {
            var x = cx - nameW / 2f
            state.letters.forEachIndexed { i, letter ->
                val p = clamp01((t - LETTER_START_MS - i * state.step) / LETTER_MS)
                if (p > 0f) {
                    val dy = (1f - easeOutBack(p)) * 8f
                    pose.pushPose()
                    pose.translate(x, nameY + dy, 0f)
                    pose.scale(nameScale, nameScale, 1f)
                    LogoText.draw(graphics, font, letter, layer, box, easeOutCubic(p) * fade, glow)
                    pose.popPose()
                }
                x += font.width(letter) * nameScale
            }
            graphics.flush()
        }

        // 빛줄기: 이름이 다 나온 뒤 한 번 지나감
        val nameDone = LETTER_START_MS + state.letters.size * state.step + LETTER_MS * 0.6f
        // 이름 끝의 별 (로고 오른쪽 별): 이름이 완성되면 튀어나와 반짝인다
        val star = clamp01((t - nameDone) / 380f)
        if (star > 0f) {
            val size = (nameH * 0.42f + 2f * sin(t / 160.0).toFloat()) * easeOutBack(star)
            drawStar(graphics, cx + nameW / 2f + nameH * 0.3f, nameY + nameH * 0.42f, size, 0xC56BFF, easeOutCubic(star) * fade)
        }

        val sweep = clamp01((t - nameDone) / 700f)
        if (sweep in 0.001f..0.999f) {
            val left = (cx - nameW / 2f - 12).roundToInt()
            val right = (cx + nameW / 2f + 12).roundToInt()
            val sx = Mth.lerp(easeInOutSine(sweep), left.toFloat(), right.toFloat()).roundToInt()
            graphics.enableScissor(left, nameY.roundToInt() - 2, right, (nameY + nameH).roundToInt() + 2)
            for (dx in -10..10) {
                val a = ((1f - kotlin.math.abs(dx) / 10f) * 90 * fade).roundToInt()
                if (a > 0) graphics.fill(sx + dx, nameY.roundToInt() - 2, sx + dx + 1, (nameY + nameH).roundToInt() + 2, argb(a, 0xFFFFFF))
            }
            graphics.disableScissor()
        }

        // 설명 / 곡 정보
        var lineY = (nameY + nameH + 4).roundToInt()
        val textStart = LETTER_START_MS + state.letters.size * state.step
        if (hasDesc) {
            val p = clamp01((t - textStart - 50f) / 400f)
            val a = (255 * easeOutCubic(p) * fade).roundToInt()
            if (a > 4) graphics.drawCenteredString(font, state.payload.description, cx, lineY + ((1f - p) * 4).roundToInt(), argb(a, 0xE8E8E8))
            lineY += 13
        }
        if (hasSong) {
            val p = clamp01((t - textStart - 350f) / 400f)
            val a = (255 * easeOutCubic(p) * fade).roundToInt()
            if (a > 4) {
                val note = Component.literal("♪ ").withStyle { it.withColor(accent) }
                val text = note.copy().append(Component.literal(state.payload.song).withStyle { it.withColor(0xB8B8B8) })
                graphics.drawCenteredString(font, text, cx, lineY + ((1f - p) * 4).roundToInt(), argb(a, 0xFFFFFF))
            }
        }
    }

    /** 네 꼭짓점 별: 가운데 흰빛, 끝으로 갈수록 [color] 로 가늘어진다. */
    private fun drawStar(g: GuiGraphics, x: Float, y: Float, size: Float, color: Int, alpha: Float) {
        if (size < 1f || alpha <= 0.02f) return
        val cxI = x.roundToInt(); val cyI = y.roundToInt()
        val n = size.roundToInt()
        for (d in 0..n) {
            val k = d / size
            val half = ((1f - k) * size * 0.22f).roundToInt()
            val a = (255 * alpha * (1f - k * 0.6f)).roundToInt()
            val c = argb(a, if (k < 0.35f) 0xFFFFFF else color)
            g.fill(cxI - half, cyI - d, cxI + half + 1, cyI - d + 1, c)
            g.fill(cxI - half, cyI + d, cxI + half + 1, cyI + d + 1, c)
            g.fill(cxI - d, cyI - half, cxI - d + 1, cyI + half + 1, c)
            g.fill(cxI + d, cyI - half, cxI + d + 1, cyI + half + 1, c)
        }
        // 은은한 광채
        val glow = (size * 0.9f).roundToInt()
        for (r in glow downTo 1 step 2) {
            val a = (40 * alpha * (1f - r.toFloat() / glow)).roundToInt()
            if (a > 0) g.fill(cxI - r, cyI - r / 3, cxI + r + 1, cyI + r / 3 + 1, argb(a, color))
        }
    }

    private fun playChimes(mc: Minecraft, state: Active, t: Float) {
        if (!state.payload.chime) return
        // 두 음 (도 → 솔) 으로 맑은 진입음
        val notes = listOf(0f to 1.0f, 140f to 1.5f)
        while (state.chimed < notes.size && t >= notes[state.chimed].first) {
            val pitch = notes[state.chimed].second
            mc.soundManager.play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_CHIME.value(), pitch, 0.35f))
            if (state.chimed == 0) mc.soundManager.play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME, 1.2f, 0.6f))
            state.chimed++
        }
    }

    private fun drawBand(g: GuiGraphics, cx: Int, top: Int, bottom: Int, half: Int, alpha: Int) {
        if (half <= 0 || alpha <= 0) return
        val steps = 24
        val solid = (half * 0.45f).roundToInt()
        g.fill(cx - solid, top, cx + solid, bottom, argb(alpha, 0x0B0F1A))
        val edge = half - solid
        for (i in 0 until steps) {
            val x0 = solid + edge * i / steps
            val x1 = solid + edge * (i + 1) / steps
            val a = (alpha * (1f - (i + 0.5f) / steps)).roundToInt()
            if (a <= 0 || x1 <= x0) continue
            g.fill(cx - x1, top, cx - x0, bottom, argb(a, 0x0B0F1A))
            g.fill(cx + x0, top, cx + x1, bottom, argb(a, 0x0B0F1A))
        }
    }

    private fun drawLine(g: GuiGraphics, cx: Int, y: Int, half: Int, color: Int, alpha: Int) {
        if (half <= 0 || alpha <= 4) return
        val steps = 16
        for (i in 0 until steps) {
            val x0 = half * i / steps
            val x1 = half * (i + 1) / steps
            val a = (alpha * (1f - i.toFloat() / steps * 0.85f)).roundToInt()
            g.fill(cx - x1, y, cx - x0, y + 1, argb(a, color))
            g.fill(cx + x0, y, cx + x1, y + 1, argb(a, color))
        }
    }

    private fun drawDiamond(g: GuiGraphics, x: Int, y: Int, color: Int, alpha: Int) {
        if (alpha <= 4) return
        val c = argb(alpha, color)
        g.fill(x, y - 1, x + 1, y + 2, c)
        g.fill(x - 1, y, x + 2, y + 1, c)
    }

    private fun drawSparkles(g: GuiGraphics, t: Float, cx: Int, top: Int, bottom: Int, half: Int, accent: Int, fade: Float, theme: RegionTitleTheme) {
        if (half <= 0) return
        for (i in 0 until SPARKLES) {
            // 개체별 고정 난수
            val r1 = hash(i * 3 + 1); val r2 = hash(i * 3 + 2); val r3 = hash(i * 3 + 3)
            val born = 300f + r1 * 1700f
            val life = 800f + r2 * 700f
            val p = (t - born) / life
            if (p !in 0f..1f) continue
            val drift = when (theme) {
                RegionTitleTheme.WILD -> 36f * (p - 0.5f)
                RegionTitleTheme.FOREST, RegionTitleTheme.SNOW, RegionTitleTheme.COAST -> 5f * sin(p * 6f + i)
                else -> 0f
            }
            val fall = theme == RegionTitleTheme.FOREST || theme == RegionTitleTheme.SNOW
            val x = cx + ((r3 * 2f - 1f) * half + drift).roundToInt()
            val y = (Mth.lerp(r2, bottom.toFloat(), top.toFloat()) + (p - 0.5f) * if (fall) 23f else -19f).roundToInt()
            val twinkle = sin(p * PI).toFloat() * (0.6f + 0.4f * cos(t / 90.0 + i).toFloat())
            val a = (230 * twinkle * fade).roundToInt()
            if (a <= 4) continue
            val color = argb(a, if (i % 3 == 0) 0xFFFFFF else accent)
            if (r1 > 0.45f) {
                theme.pixels.forEachIndexed { row, bits ->
                    for (col in 0..4) if (bits and (16 shr col) != 0)
                        g.fill(x + col - 2, y + row - 2, x + col - 1, y + row - 1, color)
                }
            } else if (r1 > 0.3f) {
                g.fill(x, y - 1, x + 1, y + 2, color)
                g.fill(x - 1, y, x + 2, y + 1, color)
            } else {
                g.fill(x, y, x + 1, y + 1, color)
            }
        }
    }

    private fun hash(n: Int): Float {
        var x = n * 374761393 + 668265263
        x = (x xor (x ushr 13)) * 1274126177
        return ((x xor (x ushr 16)) and 0xFFFF) / 65535f
    }

    private fun argb(alpha: Int, rgb: Int) = (alpha.coerceIn(0, 255) shl 24) or (rgb and 0xFFFFFF)
    private fun clamp01(v: Float) = v.coerceIn(0f, 1f)
    private fun easeOutCubic(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)
    private fun easeInCubic(x: Float) = x * x * x
    private fun easeInOutSine(x: Float) = (-(cos(PI * x) - 1) / 2).toFloat()
    private fun easeOutBack(x: Float): Float {
        val c1 = 1.70158f; val c3 = c1 + 1f
        return 1f + c3 * (x - 1f) * (x - 1f) * (x - 1f) + c1 * (x - 1f) * (x - 1f)
    }
}
