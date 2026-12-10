package com.wagyumon.client.font

import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.network.chat.Component
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 와규몬스터 로고 느낌의 글자: 부드러운 후광 → 은빛 크롬 테두리 → 남색 안쪽 테두리 → 하늘색-파랑-보라-분홍 그라데이션 채움.
 *
 * 그라데이션은 글리프 정점 색을 화면 좌표로 정해서 만든다. 그래서 글자가 여러 개로 나뉘어 그려져도
 * [Box] 로 준 영역 전체에 하나로 이어진 색이 깔린다.
 * 층마다 한 번씩 [GuiGraphics.flush] 하므로, 글리프가 다른 아틀라스에 있어도 층 순서가 지켜진다.
 */
object LogoText {
    /** 그라데이션 기준 영역 (GUI 좌표) */
    class Box(val left: Float, val top: Float, val right: Float, val bottom: Float)

    /** 한 층. [draw] 는 이 층을 글자마다 한 번씩 호출해야 한다. */
    enum class Layer { GLOW, SHADOW, CHROME, INNER, FILL }

    // GLOW(네온 후광)는 셰이더 환경에서 번져 보이는 버그가 있어 잠시 끈다. 다시 켜려면 Layer.entries 로 되돌린다.
    val LAYERS = Layer.entries.filter { it != Layer.GLOW }

    // 테두리 두께 (글꼴 단위, 9 = 글자 높이)
    private const val CHROME_R = 1.15f
    private const val INNER_R = 0.6f

    /**
     * 테두리 = 글자를 원 둘레 위 여러 지점에 겹쳐 그린 것. 지점 사이가 화면에서 1px 보다 벌어지면
     * 글자 모서리 사본이 하나씩 튀어나와 톱날처럼 보이므로, 실제 화면 크기에 맞춰 지점 수를 정한다.
     * 큰 반지름 테두리는 안쪽 고리도 함께 그려 가는 획 주변에 틈이 생기지 않게 한다.
     */
    private val rings = HashMap<Int, List<Pair<Float, Float>>>()
    private fun outline(pose: com.mojang.blaze3d.vertex.PoseStack, radius: Float, inner: Boolean): List<Pair<Float, Float>> {
        val m = pose.last().pose()
        val unitPx = kotlin.math.sqrt(m.m00() * m.m00() + m.m01() * m.m01()) *
            net.minecraft.client.Minecraft.getInstance().window.guiScale.toFloat()
        val radiusPx = radius * unitPx
        val n = kotlin.math.ceil(2 * Math.PI * radiusPx / 0.8).toInt().coerceIn(16, 160)
        // 반지름별로 따로 캐시 (키: 반지름 1/100 단위 * 1000 + 지점 수)
        val outer = rings.getOrPut((radius * 100).roundToInt() * 1000 + n) { ring(radius, n) }
        if (!inner) return outer
        val r2 = radius * 0.55f
        val n2 = (n * 0.55f).toInt().coerceAtLeast(12)
        return outer + rings.getOrPut((r2 * 100).roundToInt() * 1000 + n2) { ring(r2, n2, phase = 0.5f) }
    }

    /**
     * 후광: 반지름을 조금씩 키운 옅은 고리를 겹친다. 글자에 가까울수록 많이 겹쳐 진하고,
     * 바깥으로 갈수록 자연스럽게 옅어진다. 고리마다 각도를 엇갈려 틈이 보이지 않게 한다.
     */
    private val GLOW_RINGS: List<Pair<List<Pair<Float, Float>>, Float>> =
        listOf(1.5f, 1.9f, 2.35f, 2.85f, 3.4f).mapIndexed { i, r ->
            ring(r, 20, phase = i * 0.5f) to (0.085f - i * 0.013f)
        }

    private val FILL_STOPS = intArrayOf(0x8FF3FF, 0x37B8FF, 0x2F6BFF, 0x9A4DFF, 0xF04BE0)

    /**
     * 현재 pose 기준 (0, 0) 에 [text] 의 [layer] 를 그린다. [alpha] 0..1.
     * 같은 층의 글자를 모두 그린 뒤 [GuiGraphics.flush] 를 불러야 다음 층이 위에 올라간다.
     */
    fun draw(g: GuiGraphics, font: Font, text: Component, layer: Layer, box: Box, alpha: Float, glow: Float = 1f) {
        val a = (alpha.coerceIn(0f, 1f) * 255).roundToInt()
        if (a <= 3) return
        val pose = g.pose()
        when (layer) {
            Layer.GLOW -> {
                val src = tinted(g.bufferSource()) { x, _ -> glowColor(box, x) }
                for ((ring, strength) in GLOW_RINGS) {
                    val ga = (a * strength * glow.coerceIn(0f, 1.5f)).roundToInt()
                    if (ga < 1) continue
                    for ((ox, oy) in ring) put(pose, font, text, ox, oy, ga, src)
                }
            }
            Layer.SHADOW -> {
                val src = tinted(g.bufferSource()) { _, _ -> 0x04040C }
                for ((ox, oy) in outline(pose, CHROME_R, false)) put(pose, font, text, ox + 0.45f, oy + 0.9f, (a * 0.45f).roundToInt(), src)
            }
            Layer.CHROME -> {
                val src = tinted(g.bufferSource()) { _, y -> chrome(box, y) }
                for ((ox, oy) in outline(pose, CHROME_R, true)) put(pose, font, text, ox, oy, a, src)
            }
            Layer.INNER -> {
                val src = tinted(g.bufferSource()) { _, _ -> 0x0A0F2E }
                for ((ox, oy) in outline(pose, INNER_R, false)) put(pose, font, text, ox, oy, a, src)
                put(pose, font, text, 0f, 0f, a, src)
            }
            Layer.FILL -> put(pose, font, text, 0f, 0f, a, tinted(g.bufferSource()) { x, y -> fill(box, x, y) })
        }
    }

    /** 한 줄짜리 텍스트를 모든 층으로 그린다 (현재 pose 기준 [x], [y], [scale]배). */
    fun drawLine(g: GuiGraphics, font: Font, text: Component, x: Float, y: Float, scale: Float, alpha: Float, glow: Float = 1f) {
        val w = font.width(text) * scale
        val box = Box(x, y, x + w, y + font.lineHeight * scale)
        for (layer in LAYERS) {
            g.pose().pushPose()
            g.pose().translate(x, y, 0f)
            g.pose().scale(scale, scale, 1f)
            draw(g, font, text, layer, box, alpha, glow)
            g.pose().popPose()
            g.flush()
        }
    }

    private fun put(
        pose: com.mojang.blaze3d.vertex.PoseStack, font: Font, text: Component,
        x: Float, y: Float, alpha: Int, src: MultiBufferSource,
    ) {
        font.drawInBatch(
            text, x, y, (alpha shl 24) or 0xFFFFFF, false, pose.last().pose(), src,
            Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT,
        )
    }

    /** 은빛 크롬: 위는 밝고 아래로 갈수록 차가운 회색. */
    private fun chrome(box: Box, y: Float): Int {
        val v = ((y - box.top) / (box.bottom - box.top)).coerceIn(0f, 1f)
        return if (v < 0.55f) lerp(0xFFFFFF, 0xB9C3D6, v / 0.55f) else lerp(0x8792AB, 0xDCE3EE, (v - 0.55f) / 0.45f)
    }

    /** 가로로 하늘색→파랑→보라→분홍, 위쪽은 흰빛이 돈다. */
    private fun fill(box: Box, x: Float, y: Float): Int {
        val u = ((x - box.left) / (box.right - box.left)).coerceIn(0f, 1f)
        val v = ((y - box.top) / (box.bottom - box.top)).coerceIn(0f, 1f)
        val f = u * (FILL_STOPS.size - 1)
        val i = f.toInt().coerceAtMost(FILL_STOPS.size - 2)
        val base = lerp(FILL_STOPS[i], FILL_STOPS[i + 1], f - i)
        val shine = (1f - v / 0.6f).coerceIn(0f, 1f)
        val lit = lerp(base, 0xFFFFFF, shine * shine * 0.8f)
        return lerp(lit, 0x000000, (v - 0.7f).coerceAtLeast(0f) * 0.5f)
    }

    /** 후광 색: 채움과 같은 색 흐름에서 흰빛을 빼고 채도를 살린 색. */
    private fun glowColor(box: Box, x: Float): Int {
        val u = ((x - box.left) / (box.right - box.left)).coerceIn(0f, 1f)
        val f = u * (FILL_STOPS.size - 1)
        val i = f.toInt().coerceAtMost(FILL_STOPS.size - 2)
        return lerp(FILL_STOPS[i], FILL_STOPS[i + 1], f - i)
    }

    private fun ring(r: Float, n: Int, phase: Float = 0f) = List(n) { i ->
        val t = (i + phase) * 2.0 * Math.PI / n
        (cos(t) * r).toFloat() to (sin(t) * r).toFloat()
    }

    private fun lerp(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        fun ch(s: Int) = (((a shr s) and 255) + (((b shr s) and 255) - ((a shr s) and 255)) * k).roundToInt()
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun tinted(src: MultiBufferSource, tint: (Float, Float) -> Int) =
        MultiBufferSource { type -> Tint(src.getBuffer(type), tint) }

    /** 정점 위치(GUI 좌표)로 색을 정하는 VertexConsumer. 알파는 원래 값을 쓴다. */
    private class Tint(private val out: VertexConsumer, private val tint: (Float, Float) -> Int) : VertexConsumer {
        private var x = 0f
        private var y = 0f

        override fun addVertex(x: Float, y: Float, z: Float): VertexConsumer {
            this.x = x; this.y = y
            out.addVertex(x, y, z)
            return this
        }

        override fun setColor(r: Int, g: Int, b: Int, a: Int): VertexConsumer {
            val c = tint(x, y)
            out.setColor((c shr 16) and 255, (c shr 8) and 255, c and 255, a)
            return this
        }

        override fun setUv(u: Float, v: Float): VertexConsumer { out.setUv(u, v); return this }
        override fun setUv1(u: Int, v: Int): VertexConsumer { out.setUv1(u, v); return this }
        override fun setUv2(u: Int, v: Int): VertexConsumer { out.setUv2(u, v); return this }
        override fun setNormal(x: Float, y: Float, z: Float): VertexConsumer { out.setNormal(x, y, z); return this }
    }
}
