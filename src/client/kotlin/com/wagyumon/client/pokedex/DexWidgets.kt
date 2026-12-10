package com.wagyumon.client.pokedex

import com.cobblemon.mod.common.client.gui.drawProfilePokemon
import com.cobblemon.mod.common.client.render.models.blockbench.FloatingState
import com.cobblemon.mod.common.entity.PoseType
import com.cobblemon.mod.common.pokemon.RenderablePokemon
import com.cobblemon.mod.common.pokemon.Species
import com.wagyumon.Wagyumon
import com.wagyumon.client.font.WagyumonFonts
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractButton
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import org.joml.Quaternionf

/** 반듯한 직사각형 버튼. [accent] 는 매 프레임 읽는다 (도감 색이 선택에 따라 바뀜). */
class DexButton(
    x: Int, y: Int, w: Int, h: Int, label: String,
    private val accent: () -> Int,
    private val filled: Boolean = false,
    private val onPress: () -> Unit,
) : AbstractButton(x, y, w, h, Component.literal(label)) {
    var label: String = label
        set(value) { field = value; message = Component.literal(value) }

    override fun onPress() = onPress.invoke()

    override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        val color = accent()
        val hover = isHoveredOrFocused && active
        val bg = when {
            !active -> 0xFFE4E6EA.toInt()
            filled -> if (hover) DexDraw.lighten(color, 0.15f) else color
            else -> if (hover) DexDraw.lighten(color, 0.82f) else 0xFFFFFFFF.toInt()
        }
        DexDraw.pill(g, x, y, width, height, bg)
        if (!filled) DexDraw.pillOutline(g, x, y, width, height, DexDraw.lighten(color, 0.55f))
        val font = net.minecraft.client.Minecraft.getInstance().font
        val text = DexDraw.bold(label)
        val textColor = when {
            !active -> 0xFF9AA0A8.toInt()
            filled -> -1
            else -> color
        }
        g.drawString(font, text, x + (width - font.width(text)) / 2, y + (height - 8) / 2, textColor, false)
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
}

/** 도감 화면 그리기 도우미. */
object DexDraw {
    fun bold(text: String): Component = Component.literal(text).withStyle { it.withFont(WagyumonFonts.BOLD) }

    fun lighten(color: Int, k: Float): Int {
        fun ch(s: Int) = (((color shr s) and 255) + (255 - ((color shr s) and 255)) * k).toInt().coerceIn(0, 255)
        return (color and 0xFF000000.toInt()) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    fun darken(color: Int, k: Float): Int {
        fun ch(s: Int) = (((color shr s) and 255) * (1 - k)).toInt().coerceIn(0, 255)
        return (color and 0xFF000000.toInt()) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** 두 색 사이 (t=0 → a, t=1 → b), 알파 포함. */
    fun mix(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        fun ch(s: Int) = ((((a ushr s) and 255) * (1 - k) + ((b ushr s) and 255) * k).toInt() and 255) shl s
        return ch(24) or ch(16) or ch(8) or ch(0)
    }

    /** 원을 위→아래 그라데이션으로 (top..bottom 은 [gTop]..[gBottom] 높이 기준, 기본은 원 자체). */
    fun discGradient(g: GuiGraphics, cx: Int, cy: Int, r: Int, top: Int, bottom: Int,
                     gTop: Int = cy - r, gBottom: Int = cy + r, clipTop: Int = Int.MIN_VALUE) {
        if (top == bottom) { disc(g, cx, cy, r, top, clipTop); return }
        val span = (gBottom - gTop).coerceAtLeast(1).toFloat()
        for (dy in -r..r) {
            val y = cy + dy
            if (y < clipTop) continue
            val h = kotlin.math.sqrt((r * r - dy * dy).toDouble()).toInt()
            g.fill(cx - h, y, cx + h + 1, y + 1, mix(top, bottom, (y - gTop) / span))
        }
    }

    fun alpha(color: Int, a: Int) = (color and 0xFFFFFF) or (a.coerceIn(0, 255) shl 24)

    /** 반듯한 직사각형 (버튼·칩·막대 공통). */
    fun pill(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, color: Int) {
        if (w > 0 && h > 0) g.fill(x, y, x + w, y + h, color)
    }

    fun pillOutline(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, color: Int) {
        if (w > 0 && h > 0) g.renderOutline(x, y, w, h, color)
    }

    fun disc(g: GuiGraphics, cx: Int, cy: Int, r: Int, color: Int, clipTop: Int = Int.MIN_VALUE, clipBottom: Int = Int.MAX_VALUE) {
        for (dy in -r..r) {
            val y = cy + dy
            if (y < clipTop || y >= clipBottom) continue
            val h = kotlin.math.sqrt((r * r - dy * dy).toDouble()).toInt()
            g.fill(cx - h, y, cx + h + 1, y + 1, color)
        }
    }

    /** 굵은 글씨 + 1px 테두리 (그림자 없음). */
    fun outlined(g: GuiGraphics, font: Font, text: String, x: Float, y: Float, scale: Float, fill: Int, outline: Int) {
        val c = bold(text)
        val pose = g.pose()
        pose.pushPose()
        pose.translate(x, y, 0f)
        pose.scale(scale, scale, 1f)
        for (dx in -1..1) for (dy in -1..1) if (dx != 0 || dy != 0) g.drawString(font, c, dx, dy, outline, false)
        g.drawString(font, c, 0, 0, fill, false)
        pose.popPose()
    }

    fun scaled(g: GuiGraphics, font: Font, text: Component, x: Float, y: Float, scale: Float, color: Int, shadow: Boolean = false) {
        val pose = g.pose()
        pose.pushPose()
        pose.translate(x, y, 0f)
        pose.scale(scale, scale, 1f)
        g.drawString(font, text, 0, 0, color, shadow)
        pose.popPose()
    }

    private const val TYPE_ICON = 14

    fun typeChipWidth(font: Font, type: com.cobblemon.mod.common.api.types.ElementalType) =
        TYPE_ICON + 3 + font.width(bold(DexData.typeName(type)))

    /**
     * 타입 표기: 타입 아이콘(색 원 + 문양) + 이름. 너비를 돌려준다.
     * [onColor] 면 색 바탕 위라 흰 글씨 + 테두리, 아니면 타입 색을 진하게 한 글씨.
     */
    fun typeChip(g: GuiGraphics, font: Font, type: com.cobblemon.mod.common.api.types.ElementalType, x: Int, y: Int, onColor: Boolean = false): Int {
        com.wagyumon.client.TypeMarks.icon(g, type.name, x, y - 1, TYPE_ICON)
        val tx = x + TYPE_ICON + 3
        if (onColor) outlined(g, font, DexData.typeName(type), tx.toFloat(), y + 3f, 1f, -1, 0xFF111111.toInt())
        else g.drawString(font, bold(DexData.typeName(type)), tx, y + 3, darken(DexData.color(type), 0.25f), false)
        return typeChipWidth(font, type)
    }

    /** 옅은 색 칩 (타입 상성). */
    fun softChip(g: GuiGraphics, font: Font, text: String, x: Int, y: Int, color: Int): Int {
        val c = bold(text)
        val w = font.width(c) + 12
        pill(g, x, y, w, 12, lighten(color, 0.78f))
        g.drawString(font, c, x + 6, y + 2, darken(color, 0.15f), false)
        return w
    }
}

/**
 * 도감 모델 그리기. 종·모양별 상태를 기억해 애니메이션이 이어지게 한다.
 * 그리다 실패한 종은 다시 시도하지 않는다 (로그 한 번).
 */
object DexModels {
    private val states = HashMap<String, FloatingState>()
    private val failed = HashSet<String>()

    fun stateFor(key: String, aspects: Set<String>): FloatingState =
        states.getOrPut(key) { FloatingState() }.also { it.currentAspects = aspects }

    fun clear() { states.clear() }

    /**
     * Cobblemon 도감 칸과 같은 방식: ([x],[y]) = 칸 위쪽 가운데, [size] = 칸 크기(25 기준 2.5배).
     * [silhouette] 면 검은 그림자.
     */
    fun portrait(g: GuiGraphics, species: Species, aspects: Set<String>, x: Float, y: Float, size: Float, silhouette: Boolean, ticks: Float) {
        draw(g, species, aspects, "grid:" + species.resourceIdentifier, x, y, size / 25f * 2.5f, 4.5f,
            Quaternionf().rotationXYZ(Math.toRadians(13.0).toFloat(), Math.toRadians(35.0).toFloat(), 0f), PoseType.PROFILE, silhouette, ticks)
    }

    fun draw(
        g: GuiGraphics, species: Species, aspects: Set<String>, key: String, x: Float, y: Float, matrixScale: Float, modelScale: Float,
        rotation: Quaternionf, pose: PoseType, silhouette: Boolean, ticks: Float, state: FloatingState = stateFor(key, aspects),
    ) {
        val fail = species.resourceIdentifier.toString() + aspects.sorted()
        if (fail in failed) return
        val stack = g.pose()
        stack.pushPose()
        try {
            stack.translate(x, y, 100f)
            stack.scale(matrixScale, matrixScale, matrixScale)
            state.currentAspects = aspects
            state.updateAge(ticks.toInt())
            state.updatePartialTicks(ticks - ticks.toInt())
            val shade = if (silhouette) 0f else 1f
            drawProfilePokemon(
                renderablePokemon = RenderablePokemon(species, aspects, ItemStack.EMPTY),
                matrixStack = stack,
                rotation = rotation,
                poseType = pose,
                state = state,
                partialTicks = ticks - ticks.toInt(),
                scale = modelScale,
                r = shade, g = shade, b = shade,
            )
            g.flush()
        } catch (e: Exception) {
            failed += fail
            Wagyumon.LOGGER.warn("도감 모델을 그릴 수 없습니다: {}", species.resourceIdentifier, e)
        } finally {
            stack.popPose()
        }
    }
}
