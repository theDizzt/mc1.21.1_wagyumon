package com.wagyumon.client.battle

import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress
import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleGeneralActionSelection
import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleMoveSelection
import com.cobblemon.mod.common.pokemon.Gender
import com.cobblemon.mod.common.pokemon.Pokemon
import com.cobblemon.mod.common.pokemon.status.PersistentStatus
import com.cobblemon.mod.common.util.lang
import com.wagyumon.client.battle.BattleTheme.argb
import com.wagyumon.client.battle.BattleTheme.mix
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import kotlin.math.ceil
import kotlin.math.roundToInt
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.resources.ResourceLocation

/**
 * 와규몬 배틀 HUD. Cobblemon 타일 텍스처 대신 납작한 칩·바 디자인으로 다시 그린다.
 * (초상화 3D 모델과 몬스터볼 연출만 Cobblemon 이 그대로 그린다.)
 *
 * - 내 포켓몬: 왼쪽 아래 / 상대: 오른쪽 위 / 로그: 왼쪽 위 / 행동·기술 버튼: 오른쪽 아래
 * - 타일: 반투명 파랑/빨강 초상화 패널 + 레벨·성별 + 이름 + 방향별 체력바·내 포켓몬 경험치
 * - 아군 숫자는 왼쪽, 상대 퍼센트는 오른쪽. 타일 위 반짝이 장식.
 */
object BattleHud {
    private var battleId: java.util.UUID? = null
    private val gauges = mutableMapOf<Int, com.wagyumon.feature.battle.GaugeMotion>()

    fun registerEffects() {
        com.wagyumon.client.network.WagyumonClientNetwork.receive(com.wagyumon.feature.battle.CriticalHitPayload.TYPE) { packet, _ ->
            if (packet.battle == battleId) gauges.values.forEach { it.crit(packet.target, net.minecraft.Util.getMillis()) }
        }
    }

    private const val INSET = 10
    private const val TILE_HEIGHT = 40
    private const val COMPACT_TILE_HEIGHT = 28
    private const val TILE_X = 12
    private const val TILE_WIDTH = 140
    private const val COMPACT_TILE_WIDTH = 128
    private const val HOTBAR_HALF = 91
    private const val HOTBAR_HEIGHT = 22
    const val LOG_X = 6
    const val LOG_Y = 3
    private val healthDigits = ResourceLocation.fromNamespaceAndPath("wagyumon", "textures/health_digits.png")
    // Visual width / height, printed by scripts/HealthDigits.java in atlas order.
    private const val healthChars = "0123456789/%"
    private val healthWidths = floatArrayOf(
        0.50893754f, 0.29323158f, 0.5372565f, 0.50391644f, 0.55412734f, 0.49889535f,
        0.5091384f, 0.50391644f, 0.5246033f, 0.5091384f, 0.4231508f, 0.9f
    )

    private val height get() = Minecraft.getInstance().window.guiScaledHeight
    private val width get() = Minecraft.getInstance().window.guiScaledWidth

    /** 화면이 좁아 타일이 핫바와 겹치면 핫바 위로 올린다. */
    private fun bottomInset(): Int =
        if (TILE_X + TILE_WIDTH > width / 2 - HOTBAR_HALF - 2) HOTBAR_HEIGHT + 2 else INSET

    /** 원래 y(위에서부터 rank 순, 첫 칸 INSET) → 아래에서부터 같은 간격으로. */
    @JvmStatic fun playerTileY(originalY: Float, compact: Boolean): Float {
        val tile = if (compact) COMPACT_TILE_HEIGHT else TILE_HEIGHT
        return height - tile - bottomInset() - (originalY - INSET)
    }

// 로그: 글자 0.8배, 줄 높이 8, 판 크기도 그만큼 줄인다 (원래 169x55 / 펼침 101).
    const val LOG_TEXT_SCALE = 0.8f
    const val LOG_LINE_HEIGHT = 8
    const val LOG_ROW_WIDTH = 118
    const val LOG_BOX_WIDTH = 124
    const val LOG_BOX_HEIGHT = 37
    const val LOG_BOX_EXPANDED_HEIGHT = 74
    const val LOG_WIDTH = 138
    @JvmStatic fun logBoxHeight(expanded: Boolean) = if (expanded) LOG_BOX_EXPANDED_HEIGHT else LOG_BOX_HEIGHT
    @JvmStatic fun logHeight(expanded: Boolean) = logBoxHeight(expanded) + 9

    /** 행동·기술 선택을 오른쪽 아래로 옮기는 x 이동량. 0 이면 그대로. */
    @JvmStatic fun selectionOffset(widget: Any?): Int = when (widget) {
        // 타일 2열: x 12 + 90 + 3 + 90 = 195
        is BattleGeneralActionSelection -> width - 12 - 195
        // 기술 2열: x 20 + 92 + 13 + 92 = 217
        is BattleMoveSelection -> width - 12 - 217
        else -> 0
    }

    // ── 타일 ───────────────────────────────────────────────────────────────

    /** Cobblemon 이 초상화를 그리는 칸 (drawBattleTile 과 같은 계산). */
    private class Box(x: Float, y: Float, compact: Boolean, reversed: Boolean) {
        val w = if (compact) COMPACT_TILE_WIDTH else TILE_WIDTH
        val portrait = if (compact) 19 else 28
        val pad = if (compact) 4 else 5
        val px = (x + if (reversed) w - portrait - pad else pad).toInt()
        val py = (y + if (compact) 7 else 8).toInt()
        val ix = (x + if (reversed) 5 else pad + portrait + 5).toInt()
        val iw = w - portrait - pad - 10
    }

    private fun accent(player: Boolean) = if (player) BattleTheme.PLAYER else BattleTheme.OPPONENT

    /** 초상화 모델 뒤에 반투명 파랑/빨강 패널을 그린다. */
    @JvmStatic fun drawTileBack(g: GuiGraphics, x: Float, y: Float, compact: Boolean, reversed: Boolean, player: Boolean, opacity: Float) {
        if (opacity <= 0.03f) return
        val b = Box(x, y, compact, reversed)
        BattleTheme.portraitPanel(g, b.px - 1, b.py - 1, b.portrait + 2, !player, opacity)
        // 초상화 모델이 패널의 깎인 모서리 밖으로 나오지 않게 가린다 (drawTileFront 에서 해제).
        BattleTheme.portraitMask(g, b.px - 1, b.py - 1, b.portrait + 2, !player)
        maskActive = true
    }

    /** drawTileBack 이 깊이 마스크를 남겼으면 true: drawTileFront 가 지운다. */
    private var maskActive = false

    /** 초상화 다음: 글자, 바, 장식. */
    @JvmStatic fun drawTileFront(g: GuiGraphics, x: Float, y: Float, compact: Boolean, reversed: Boolean, player: Boolean,
                                 level: Int, name: Component, gender: Gender?, status: PersistentStatus?,
                                 maxHealth: Int, health: Float, flatHealth: Boolean, dex: PokedexEntryProgress?,
                                 pokemon: Pokemon?, opacity: Float, rank: Int, target: java.util.UUID?, stages: List<Pair<String, Int>> = emptyList()) {
        if (maskActive) { BattleTheme.endPortraitMask(g); maskActive = false }
        if (opacity <= 0.03f) return
        val b = Box(x, y, compact, reversed)
        val accent = accent(player)
        val ratio = if (flatHealth) health / maxHealth.coerceAtLeast(1) else health
        val pose = g.pose()
        pose.pushPose()
        pose.translate(0f, 0f, 60f)

        // 1줄: 레벨 칩 · 성별 칩 · (잡은 적 있음)
        val chipScale = if (compact) 0.55f else 0.7f
        val chipY = b.py - 1
        val chipH = if (compact) 6 else 8
        val lv = bold("Lv. $level")
        val chipW = BattleTheme.textWidth(lv, chipScale).toInt() + 6
        val headerWidth = chipW + (if (gender == Gender.MALE || gender == Gender.FEMALE) chipH + 2 else 0) + (if (dex == PokedexEntryProgress.OWNED) 7 else 0)
        val headerX = if (reversed) b.ix + b.iw - headerWidth else b.ix
        BattleTheme.text(g, lv, headerX + 3f, chipY + 1f, chipScale, 0xFFFFFF, opacity)
        var cursor = headerX + chipW + 2
        if (gender == Gender.MALE || gender == Gender.FEMALE) {
            val male = gender == Gender.MALE
            BattleTheme.text(g, bold(if (male) "♂" else "♀"), cursor + chipH / 2f, chipY + 0.5f, chipScale,
                if (male) 0x72BEFF else 0xFF788A, opacity, center = true)
            cursor += chipH + 2
        }
        if (dex == PokedexEntryProgress.OWNED) { ownedBall(g, cursor, chipY + (chipH - 5) / 2, opacity); cursor += 7 }

        // 2줄: 이름 (+ 상태이상 칩)
        val nameScale = if (compact) 0.7f else 1f
        val nameY = chipY + chipH + 1f
        var nameMax = b.iw.toFloat()
        if (status != null) {
            val label = hudLabel(lang("ui.status.${status.showdownName}"))
            val s = if (compact) 0.5f else 0.6f
            val w = BattleTheme.textWidth(label, s).toInt() + 5
            val sx = b.ix + b.iw - w
            val sy = nameY.toInt() + 1
            BattleTheme.round(g, sx, sy, w, if (compact) 6 else 7, argb(opacity, statusColor(status.showdownName)))
            BattleTheme.text(g, label, sx + 3f, sy + 1f, s, 0xFFFFFF, opacity)
            nameMax -= w + 3
        }
        BattleTheme.text(g, hudLabel(name), if (reversed) b.ix + nameMax else b.ix.toFloat(), nameY, nameScale, 0xFFFFFF, opacity, right = reversed, maxWidth = nameMax)

        // 체력바와 숫자. 내 포켓몬의 경험치는 돌출부 옆 빈 공간에 표시한다.
        val barH = if (compact) 7 else 11
        val barY = maxOf(b.py + b.portrait - barH + 1, (nameY + 8 * nameScale + 1).toInt())
        val barX = if (reversed) b.ix else b.ix - 3
        val barW = b.iw + 3
        val current = com.cobblemon.mod.common.client.CobblemonClient.battle?.battleId
        if (current != battleId) {
            gauges.clear()
            battleId = current
        }
        val motion = gauges.getOrPut(if (player) rank else rank.inv()) { com.wagyumon.feature.battle.GaugeMotion() }
        motion.update(target, maxHealth, ratio, net.minecraft.Util.getMillis())
        BattleTheme.battleGauge(g, barX, barY, barW, barH, ratio,
            if (player && pokemon != null) expProgress(pokemon) else null, reversed, opacity, motion)
        // 실제 화면 픽셀 크기에 맞춘 숫자와 외곽선을 한 번에 그린다.
        val gui = Minecraft.getInstance().window.guiScale.toFloat()
        val main = ceil(if (flatHealth) health else ratio * 100f).toInt().coerceAtLeast(0).toString()
        val label = if (flatHealth) "$main/$maxHealth" else "$main%"
        val h = ((if (compact) 4f else 5.25f) * gui).roundToInt().coerceIn(1, 48)
        val suffixH = (h * 0.90f).roundToInt().coerceAtLeast(1)
        fun advance(column: Int, size: Int): Int {
            val stroke = maxOf(1.5f, size * .15f)
            return (healthWidths[column] * size + stroke + size * .05f).roundToInt()
        }
        val baseline = ((barY + barH / 2f) * gui + h / 2f).roundToInt()
        var x = if (flatHealth) ((barX + 3) * gui).roundToInt()
            else ((barX + barW - 3) * gui).roundToInt() - label.sumOf { advance(healthChars.indexOf(it), h) }
        g.pose().pushPose()
        g.pose().scale(1f / gui, 1f / gui, 1f)
        RenderSystem.enableBlend()
        RenderSystem.setShaderColor(1f, 1f, 1f, opacity.coerceIn(0f, 1f))
        for ((index, c) in label.withIndex()) {
            val size = if (flatHealth && index >= main.length) suffixH else h
            val column = healthChars.indexOf(c)
            g.blit(healthDigits, x - 8, baseline - size - 8, column * 64f, (size - 1) * 64f,
                size + 16, size + 16, 768, 3072)
            x += advance(column, size)
        }
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
        g.pose().popPose()
        // 능력치 랭크: 체력바 바로 아래 작은 칩 (올라감 파랑 +, 내려감 빨강 -). 아군은 왼쪽부터, 상대는 오른쪽부터.
        if (stages.isNotEmpty()) {
            val s = if (compact) 0.45f else 0.55f
            val h = if (compact) 6 else 7
            val sy = barY + barH + 1
            var cx = if (reversed) barX + barW else barX + 3
            for ((label, value) in stages) {
                val text = bold("$label${if (value > 0) "+" else "-"}${kotlin.math.abs(value)}")
                val w = BattleTheme.textWidth(text, s).toInt() + 5
                val x0 = if (reversed) cx - w else cx
                BattleTheme.round(g, x0, sy, w, h, argb(opacity * 0.85f, if (value > 0) 0x2F6FD6 else 0xD6455A))
                BattleTheme.text(g, text, x0 + 2.5f, sy + (h - 7 * s) / 2f, s, 0xFFFFFF, opacity, shadow = false)
                cx = if (reversed) x0 - 2 else x0 + w + 2
            }
        }

        // 반짝이
        BattleTheme.sparkles(g, b.ix, b.py - 3, b.iw, 4, if (player) 0 else 50, accent, opacity)
        pose.popPose()
    }

    /** 굵은 Wagyumon 글꼴 (wght 900). */
    private fun bold(text: String): Component = hudLabel(Component.literal(text))

    private fun hudLabel(text: Component): Component =
        text.copy().withStyle { it.withFont(com.wagyumon.client.font.WagyumonFonts.BOLD_LARGE) }

    private fun statusColor(id: String) = when (id) {
        "par" -> 0xE0B51E
        "brn" -> 0xE8603A
        "frz" -> 0x5CC8E8
        "slp" -> 0x8C8FA8
        "psn", "tox" -> 0xA35BD6
        else -> 0x707890
    }

    /** 잡은 적 있는 포켓몬 표시: 작은 몬스터볼. */
    private fun ownedBall(g: GuiGraphics, x: Int, y: Int, opacity: Float) {
        g.fill(x + 1, y, x + 4, y + 1, argb(opacity, 0xFF4D5E))
        g.fill(x, y + 1, x + 5, y + 2, argb(opacity, 0xFF4D5E))
        g.fill(x, y + 2, x + 5, y + 3, argb(opacity, 0x1A1A1A))
        g.fill(x, y + 3, x + 5, y + 4, argb(opacity, 0xFFFFFF))
        g.fill(x + 1, y + 4, x + 4, y + 5, argb(opacity, 0xFFFFFF))
        g.fill(x + 2, y + 2, x + 3, y + 3, argb(opacity, 0xFFFFFF))
    }

    private fun expProgress(pokemon: Pokemon): Float = runCatching {
        val group = pokemon.experienceGroup
        val current = group.getExperience(pokemon.level)
        val next = group.getExperience(pokemon.level + 1)
        if (next <= current) 1f else ((pokemon.experience - current).toFloat() / (next - current)).coerceIn(0f, 1f)
    }.getOrDefault(0f)
}
