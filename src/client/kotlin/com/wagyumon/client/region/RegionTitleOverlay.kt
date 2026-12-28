package com.wagyumon.client.region

import com.wagyumon.client.pokedex.DexDraw
import net.minecraft.client.renderer.RenderType
import com.wagyumon.client.font.WagyumonFonts
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.region.RegionTitlePayload
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback
import net.minecraft.Util
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import kotlin.math.min
import kotlin.math.roundToInt

/** 지역 진입 시 명패, 지명, 설명, 곡 정보를 순서대로 표시한다. */
object RegionTitleOverlay {
    private const val OPEN_MS = 450f
    private const val LETTER_START_MS = 250f
    private const val LETTER_STEP_MS = 55f
    private const val LETTER_MS = 320f
    private const val FADE_START_MS = 3400f
    private const val TOTAL_MS = 4200f
    private const val GOLD = 0xFFDA79
    private val musicNote = Component.literal("♪ ")
    private const val INK = 0x062D26
    private val wildZone = Regex("""와일드\s*존\s*\d+""")

    private class Active(val payload: RegionTitlePayload, val start: Long) {
        private val namedZone = wildZone.matches(payload.name.trim()) && payload.description.isNotBlank()
        private val title = if (namedZone) payload.description.trim() else payload.name
        val badge = Component.literal(if (namedZone) payload.name else "회화지방")
            .withStyle { it.withFont(WagyumonFonts.TITLE) }
        val description = if (namedZone || payload.description.isBlank()) null else Component.literal(payload.description)
        val song = payload.song.takeIf { it.isNotBlank() }?.let { Component.literal(it) }
        val letters = title.codePoints().toArray().map {
            Component.literal(String(Character.toChars(it))).withStyle { style -> style.withFont(WagyumonFonts.TITLE) }
        }
        val step = min(LETTER_STEP_MS, 1350f / letters.size.coerceAtLeast(1))
        val name = Component.literal(title).withStyle { it.withFont(WagyumonFonts.TITLE) }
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
        val open = easeOutCubic(clamp01(t / OPEN_MS))
        val fade = 1f - easeInCubic(clamp01((t - FADE_START_MS) / (TOTAL_MS - FADE_START_MS)))
        if (fade < .02f) return
        val cx = w / 2f
        val top = (h * .08f).coerceIn(12f, 36f) - (1f - fade) * 8f
        val widthLimit = min(w * .82f, 420f)
        val badgeWidth = font.width(state.badge).toFloat()
        val half = (badgeWidth / 2 + 11f).coerceIn(32f, w * .36f)
        val badgeScale = min(1f, (half * 2 - 18f) / badgeWidth.coerceAtLeast(1f))
        val accent = DexDraw.mix(0xFF004838.toInt(), argb(255, state.payload.accent), .15f)
        drawPlaque(graphics, cx, top + 7f, half * open, accent, fade * open)
        val badgeAlpha = (255 * fade * clamp01((open - .65f) / .35f)).roundToInt()
        if (badgeAlpha > 4) {
            DexDraw.scaled(graphics, font, state.badge, cx - badgeWidth * badgeScale / 2,
                top + 7f - 4f * badgeScale, badgeScale, argb(badgeAlpha, GOLD))
        }

        val nameScale = min(2.35f, widthLimit / font.width(state.name).coerceAtLeast(1))
        val nameY = top + 18f
        val textStart = LETTER_START_MS + state.letters.size * state.step
        val nameWidth = font.width(state.name) * nameScale
        if (t >= textStart + LETTER_MS) {
            outlined(graphics, state.name, cx - nameWidth / 2f, nameY, nameScale, 0xFFE18B, fade, .85f)
        } else {
            var x = cx - nameWidth / 2f
            for ((i, letter) in state.letters.withIndex()) {
                val progress = easeOutCubic(clamp01((t - LETTER_START_MS - i * state.step) / LETTER_MS))
                outlined(graphics, letter, x, nameY + (1 - progress) * 5f, nameScale, 0xFFE18B, progress * fade, .85f)
                x += font.width(letter) * nameScale
            }
        }

        var y = nameY + font.lineHeight * nameScale + 3f
        fun subtitle(text: Component, color: Int, delay: Float, note: Boolean = false) {
            val amount = easeOutCubic(clamp01((t - textStart - delay) / 400f))
            val prefix = if (note) font.width(musicNote) else 0
            val length = (prefix + font.width(text)).coerceAtLeast(1)
            val scale = min(.95f, widthLimit / length)
            val start = cx - length * scale / 2f
            val lineY = y + (1 - amount) * 3f
            if (note) outlined(graphics, musicNote, start, lineY, scale, GOLD, amount * fade, .55f)
            outlined(graphics, text, start + prefix * scale, lineY, scale, color, amount * fade, .55f)
            y += 12f
        }
        state.description?.let { subtitle(it, 0xFFF4CA, 60f) }
        state.song?.let { subtitle(it, 0xBDFFDA, if (state.description == null) 100f else 320f, note = true) }
    }

    private fun outlined(g: GuiGraphics, text: Component, x: Float, y: Float, scale: Float,
                         color: Int, opacity: Float, edge: Float) {
        val alpha = (255 * opacity).roundToInt()
        if (alpha < 5) return
        val font = Minecraft.getInstance().font
        for (dx in -1..1) for (dy in -1..1) {
            if (dx == 0 && dy == 0) continue
            DexDraw.scaled(g, font, text, x + dx * edge, y + dy * edge, scale, argb(alpha / 2 + 2, INK))
        }
        DexDraw.scaled(g, font, text, x, y, scale, argb(alpha, color))
    }

    private fun drawPlaque(g: GuiGraphics, cx: Float, cy: Float, half: Float, jade: Int, opacity: Float) {
        if (half < 2f) return
        val alpha = (255 * opacity).roundToInt()
        val gold = argb(alpha, GOLD)
        val matrix = g.pose().last().pose()
        val out = g.bufferSource().getBuffer(RenderType.gui())
        fun vertex(x: Float, y: Float, color: Int) {
            out.addVertex(matrix, cx + x, cy + y, 0f).setColor(color)
        }
        fun plate(w: Float, h: Float, color: Int) {
            val inner = (w - h * .83f).coerceAtLeast(0f)
            vertex(-inner, -h, color); vertex(-w, 0f, color)
            vertex(w, 0f, color); vertex(inner, -h, color)
            vertex(-w, 0f, color); vertex(-inner, h, color)
            vertex(inner, h, color); vertex(w, 0f, color)
        }
        plate(half + .6f, 7.2f, argb(alpha, INK))
        plate(half, 6.6f, gold)
        plate(half - 1f, 5.8f, argb(alpha, jade))
        val near = half + 3f
        val tip = near + 20f * opacity
        vertex(-tip, 0f, gold); vertex(-near, .75f, gold)
        vertex(-near, -.75f, gold); vertex(-tip, 0f, gold)
        vertex(near, -.75f, gold); vertex(near, .75f, gold)
        vertex(tip, 0f, gold); vertex(tip, 0f, gold)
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

    private fun argb(alpha: Int, rgb: Int) = (alpha.coerceIn(0, 255) shl 24) or (rgb and 0xFFFFFF)
    private fun clamp01(v: Float) = v.coerceIn(0f, 1f)
    private fun easeOutCubic(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)
    private fun easeInCubic(x: Float) = x * x * x
}
