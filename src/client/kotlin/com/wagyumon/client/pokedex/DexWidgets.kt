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

/** 모서리가 살짝 둥근 버튼. [accent] 는 매 프레임 읽는다 (도감 색이 선택에 따라 바뀜). */
class DexButton(
    x: Int, y: Int, w: Int, h: Int, label: String,
    private val accent: () -> Int,
    private val filled: Boolean = false,
    /** 두 번째 타입 색: 있으면 테두리·바탕이 왼쪽(타입 1) → 오른쪽(타입 2) 그라데이션. */
    private val accent2: (() -> Int)? = null,
    private val onPress: () -> Unit,
) : AbstractButton(x, y, w, h, Component.literal(label)) {
    var label: String = label
        set(value) { field = value; message = Component.literal(value) }

    override fun onPress() = onPress.invoke()

    override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        val color = accent()
        val color2 = accent2?.invoke() ?: color
        val hover = isHoveredOrFocused && active
        val bg = when {
            !active -> 0xFFE4E6EA.toInt()
            filled -> if (hover) DexDraw.lighten(color, 0.15f) else color
            else -> if (hover) DexDraw.lighten(color, 0.82f) else 0xFFFFFFFF.toInt()
        }
        val bg2 = when {
            !active -> bg
            filled -> if (hover) DexDraw.lighten(color2, 0.15f) else color2
            else -> if (hover) DexDraw.lighten(color2, 0.82f) else 0xFFFFFFFF.toInt()
        }
        // 모든 버튼에 테두리: 테두리 색 둥근 사각형 위에 1px 안쪽으로 바탕을 덮는다.
        // 채운 버튼은 진한 강조색, 빈 버튼은 옅은 강조색 테두리.
        fun border(c: Int) = when {
            !active -> 0xFFC9CCD2.toInt()
            filled -> DexDraw.darken(c, 0.3f)
            else -> DexDraw.lighten(c, 0.55f)
        }
        DexDraw.roundRect(g, x, y, width, height, border(color), color2 = border(color2))
        DexDraw.roundRect(g, x + 1, y + 1, width - 2, height - 2, bg, BUTTON_RADIUS - 1f, bg2)
        val font = net.minecraft.client.Minecraft.getInstance().font
        // 버튼보다 긴 글자는 잘라서 … 를 붙인다 (편집기의 긴 이름 등)
        var shown = label
        if (font.width(DexDraw.bold(shown)) > width - 6) {
            while (shown.isNotEmpty() && font.width(DexDraw.bold("$shown…")) > width - 6) shown = shown.dropLast(1)
            shown += "…"
        }
        val text = DexDraw.bold(shown)
        val textColor = when {
            !active -> 0xFF9AA0A8.toInt()
            filled -> -1
            else -> color
        }
        if (label == "✕") {
            val pose = g.pose()
            pose.pushPose()
            pose.translate(x + width / 2f, y + height / 2f, 0f)
            pose.mulPose(Quaternionf().rotateZ((Math.PI / 4).toFloat()))
            g.fill(-5, -1, 5, 1, textColor)
            g.fill(-1, -5, 1, 5, textColor)
            pose.popPose()
        } else {
            g.drawString(font, text, x + (width - font.width(text)) / 2, y + (height - 8) / 2, textColor, false)
        }
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)

    companion object {
        const val BUTTON_RADIUS = 3f
    }
}

/** 도감 화면 그리기 도우미. */
object DexDraw {
    fun bold(text: String): Component = Component.literal(text).withStyle { it.withFont(WagyumonFonts.BOLD) }

    /** 도감 번호 글꼴 (K리그 베이직, 고해상도라 확대해도 선명). */
    fun number(text: String): Component = Component.literal(text).withStyle { it.withFont(WagyumonFonts.NUMBER) }

    /** 확대용 고해상도 굵은 글씨 (폭은 [bold] 와 같다). */
    fun big(text: String): Component = Component.literal(text).withStyle { it.withFont(WagyumonFonts.BOLD_LARGE) }

    /** 1.5배 이상 키우면 고해상도 글꼴로 바꾼다 (굵은 글씨만). */
    private fun sharp(text: Component, scale: Float): Component =
        if (scale >= 1.5f && text.style.font == WagyumonFonts.BOLD && text.siblings.isEmpty()) big(text.string) else text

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

    /** 두 타입 그라데이션: 위 35% 는 위 색, 아래 35% 는 아래 색 그대로, 가운데 30% 에서만 섞인다. */
    const val SPLIT_START = 0.35f
    const val SPLIT_END = 0.65f

    fun split(t: Float) = ((t - SPLIT_START) / (SPLIT_END - SPLIT_START)).coerceIn(0f, 1f)

    /** 사각형 세로 두 색: 위·아래는 단색, 가운데 구간만 그라데이션. */
    fun fillSplit(g: GuiGraphics, x1: Int, y1: Int, x2: Int, y2: Int, top: Int, bottom: Int) {
        if (top == bottom) { g.fill(x1, y1, x2, y2, top); return }
        val a = y1 + ((y2 - y1) * SPLIT_START).toInt()
        val b = y1 + ((y2 - y1) * SPLIT_END).toInt()
        g.fill(x1, y1, x2, a, top)
        g.fillGradient(x1, a, x2, b, top, bottom)
        g.fill(x1, b, x2, y2, bottom)
    }

    /** 원을 위→아래 그라데이션으로 (top..bottom 은 [gTop]..[gBottom] 높이 기준, 기본은 원 자체). */
    fun discGradient(g: GuiGraphics, cx: Int, cy: Int, r: Int, top: Int, bottom: Int,
                     gTop: Int = cy - r, gBottom: Int = cy + r, clipTop: Int = Int.MIN_VALUE) {
        circle(g, cx, cy, r, top, bottom, gTop, gBottom, clipTop, Int.MAX_VALUE)
    }

    /** 가로 그라데이션 사각형 (왼쪽 [left] → 오른쪽 [right]). */
    fun hGradient(g: GuiGraphics, x1: Int, y1: Int, x2: Int, y2: Int, left: Int, right: Int) {
        if (left == right) { g.fill(x1, y1, x2, y2, left); return }
        val n = (x2 - x1).coerceAtLeast(1)
        for (i in 0 until n) g.fill(x1 + i, y1, x1 + i + 1, y2, mix(left, right, i / (n - 1f).coerceAtLeast(1f)))
    }

    fun alpha(color: Int, a: Int) = (color and 0xFFFFFF) or (a.coerceIn(0, 255) shl 24)

    /** 반듯한 직사각형 (버튼·칩·막대 공통). */
    fun pill(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, color: Int) {
        if (w > 0 && h > 0) g.fill(x, y, x + w, y + h, color)
    }

    /**
     * 모서리가 둥근 사각형. 둥근 부분은 화면 픽셀 단위로 그려 GUI 배율이 커도 계단이 거칠지 않다.
     * [radius] 는 GUI 픽셀 기준.
     */
    fun roundRect(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, color: Int, radius: Float = DexButton.BUTTON_RADIUS, color2: Int = color) {
        if (w <= 0 || h <= 0) return
        val gs = net.minecraft.client.Minecraft.getInstance().window.guiScale.toFloat().coerceAtLeast(1f)
        val pw = (w * gs).toInt()
        val ph = (h * gs).toInt()
        val r = (radius * gs).toInt().coerceIn(0, minOf(pw, ph) / 2)
        val pose = g.pose()
        pose.pushPose()
        pose.translate(x.toFloat(), y.toFloat(), 0f)
        pose.scale(1f / gs, 1f / gs, 1f)
        if (color2 != color) {
            // 가로 그라데이션: 화면 픽셀 세로줄마다 색을 섞고, 모서리 줄은 둥근 만큼 위아래를 깎는다.
            for (cx in 0 until pw) {
                val edge = minOf(cx, pw - 1 - cx)
                val inset = if (edge >= r) 0 else {
                    val d = r - edge - 0.5
                    (r - kotlin.math.sqrt((r * r - d * d).coerceAtLeast(0.0))).toInt()
                }
                g.fill(cx, inset, cx + 1, ph - inset, mix(color, color2, cx / (pw - 1f).coerceAtLeast(1f)))
            }
            pose.popPose()
            return
        }
        g.fill(0, r, pw, ph - r, color)
        for (dy in 0 until r) {
            val d = r - dy - 0.5
            val inset = (r - kotlin.math.sqrt((r * r - d * d).coerceAtLeast(0.0))).toInt()
            g.fill(inset, dy, pw - inset, dy + 1, color)
            g.fill(inset, ph - dy - 1, pw - inset, ph - dy, color)
        }
        pose.popPose()
    }

    fun pillOutline(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, color: Int) {
        if (w > 0 && h > 0) g.renderOutline(x, y, w, h, color)
    }

    fun disc(g: GuiGraphics, cx: Int, cy: Int, r: Int, color: Int, clipTop: Int = Int.MIN_VALUE, clipBottom: Int = Int.MAX_VALUE) {
        circle(g, cx, cy, r, color, color, cy - r, cy + r, clipTop, clipBottom)
    }

    private val circleRows = Array(65) { n ->
        FloatArray(n + 1) { i -> if (n == 0) 0f else ((1 - kotlin.math.cos(Math.PI * i / n)) * .5).toFloat() }
    }

    // The old bounds cover 2r+1 GUI units. Keep the same pixel center at every scale.
    private fun circle(g: GuiGraphics, cx: Int, cy: Int, r: Int, top: Int, bottom: Int,
                       gTop: Int, gBottom: Int, clipTop: Int, clipBottom: Int) {
        if (r < 0 || cy + r < clipTop || cy - r >= clipBottom) return
        val radius = r + .5f
        val x = cx + .5f
        val y = cy + .5f
        val lo = maxOf(-radius, clipTop.toFloat() - y)
        val hi = minOf(radius, clipBottom.toFloat() - y)
        if (hi <= lo) return
        val pose = g.pose().last().pose()
        val out = g.bufferSource().getBuffer(net.minecraft.client.renderer.RenderType.gui())
        val steps = (r * 2 + 6).coerceIn(8, 64)
        val span = (gBottom - gTop).coerceAtLeast(1)
        fun shade(d: Float) = if (top == bottom) top else mix(top, bottom, split((cy + d - gTop) / span))
        fun half(d: Float) = kotlin.math.sqrt(maxOf(0f, radius * radius - d * d))
        var a = lo
        var w = half(a)
        var c = shade(a)
        for (i in 1..steps) {
            val b = lo + (hi - lo) * circleRows[steps][i]
            val v = half(b)
            val color = shade(b)
            out.addVertex(pose, x - w, y + a, 0f).setColor(c)
            out.addVertex(pose, x - v, y + b, 0f).setColor(color)
            out.addVertex(pose, x + v, y + b, 0f).setColor(color)
            out.addVertex(pose, x + w, y + a, 0f).setColor(c)
            a = b
            w = v
            c = color
        }
    }

    /**
     * 굵은 글씨 + 둥근 테두리 (그림자 없음).
     * 테두리는 16방향으로 조금씩 밀어 그린 겹침이라 모서리가 각지지 않고, 두께는 화면 기준으로 일정하다
     * (확대해도 테두리가 같이 굵어지지 않는다). 크게 그릴 땐 고해상도 글꼴을 쓴다.
     */
    fun outlined(g: GuiGraphics, font: Font, text: String, x: Float, y: Float, scale: Float, fill: Int, outline: Int,
                 thickness: Float = if (scale >= 1.5f) 1.4f else 0.9f, number: Boolean = false) {
        val c = if (number) number(text) else if (scale >= 1.5f) big(text) else bold(text)
        val pose = g.pose()
        pose.pushPose()
        pose.translate(x, y, 0f)
        pose.scale(scale, scale, 1f)
        val r = thickness / scale
        for (i in 0 until 16) {
            val a = i * Math.PI / 8
            pose.pushPose()
            pose.translate((Math.cos(a) * r).toFloat(), (Math.sin(a) * r).toFloat(), 0f)
            g.drawString(font, c, 0, 0, outline, false)
            pose.popPose()
        }
        pose.translate(0f, 0f, 0.5f)
        g.drawString(font, c, 0, 0, fill, false)
        pose.popPose()
    }

    fun scaled(g: GuiGraphics, font: Font, text: Component, x: Float, y: Float, scale: Float, color: Int, shadow: Boolean = false) {
        val pose = g.pose()
        pose.pushPose()
        pose.translate(x, y, 0f)
        pose.scale(scale, scale, 1f)
        g.drawString(font, sharp(text, scale), 0, 0, color, shadow)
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
    /** 목록에서 같은 폼을 그리는 동안 재사용한다. 애니메이션 상태는 표시 위치별로 관리한다. */
    class Prepared(val species: Species, val aspects: Set<String>) {
        private val sorted = aspects.sorted()
        val failureKey = species.resourceIdentifier.toString() + sorted
        val portraitKey = "grid:" + species.resourceIdentifier + "/" + sorted
        val pokemon by lazy(LazyThreadSafetyMode.NONE) { RenderablePokemon(species, aspects, ItemStack.EMPTY) }
    }

    private val states = HashMap<String, FloatingState>()
    private val lastPartialTicks = java.util.WeakHashMap<FloatingState, Float>()
    private val failed = HashSet<String>()

    fun stateFor(key: String, aspects: Set<String>): FloatingState =
        states.getOrPut(key) { FloatingState() }.also { it.currentAspects = aspects }

    fun clear() { states.clear() }

    /**
     * Cobblemon 도감 칸과 같은 방식: ([x],[y]) = 칸 위쪽 가운데, [size] = 칸 크기(25 기준 2.5배).
     * [silhouette] 면 검은 그림자.
     */
    fun portrait(g: GuiGraphics, species: Species, aspects: Set<String>, x: Float, y: Float, size: Float, silhouette: Boolean, ticks: Float,
                 prepared: Prepared? = null) {
        val key = prepared?.portraitKey ?: ("grid:" + species.resourceIdentifier + "/" + aspects.sorted())
        draw(g, species, aspects, key, x, y, size / 25f * 2.5f, 4.5f,
            Quaternionf().rotationXYZ(Math.toRadians(13.0).toFloat(), Math.toRadians(35.0).toFloat(), 0f), PoseType.PROFILE, silhouette, ticks, prepared = prepared)
    }

    fun draw(
        g: GuiGraphics, species: Species, aspects: Set<String>, key: String, x: Float, y: Float, matrixScale: Float, modelScale: Float,
        rotation: Quaternionf, pose: PoseType, silhouette: Boolean, ticks: Float, state: FloatingState = stateFor(key, aspects),
        prepared: Prepared? = null,
    ) {
        val fail = prepared?.failureKey ?: (species.resourceIdentifier.toString() + aspects.sorted())
        if (fail in failed) return
        val stack = g.pose()
        stack.pushPose()
        try {
            stack.translate(x, y, 100f)
            stack.scale(matrixScale, matrixScale, matrixScale)
            state.currentAspects = aspects
            state.updateAge(ticks.toInt())
            val partialTick = ticks - ticks.toInt()
            val partialTickDelta = partialTick - (lastPartialTicks.put(state, partialTick) ?: 0f)
            val shade = if (silhouette) 0f else 1f
            drawProfilePokemon(
                renderablePokemon = prepared?.pokemon ?: RenderablePokemon(species, aspects, ItemStack.EMPTY),
                matrixStack = stack,
                rotation = rotation,
                poseType = pose,
                state = state,
                partialTicks = partialTickDelta,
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
