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

/**
 * 와규몬 배틀 HUD. Cobblemon 타일 텍스처 대신 납작한 칩·바 디자인으로 다시 그린다.
 * (초상화 3D 모델과 몬스터볼 연출만 Cobblemon 이 그대로 그린다.)
 *
 * - 내 포켓몬: 왼쪽 아래 / 상대: 오른쪽 위 / 로그: 내 타일 위 / 행동·기술 버튼: 오른쪽 아래
 * - 타일: 초상화(배경 없음) + 레벨 칩·성별 + 이름 + 체력바(눈금) + 내 포켓몬은 경험치바
 * - 별·섬광: 레벨 칩의 반짝이는 별, 타일 위 반짝이, 바를 훑는 섬광
 */
object BattleHud {
    private const val INSET = 10
    private const val TILE_HEIGHT = 40
    private const val COMPACT_TILE_HEIGHT = 28
    private const val TILE_X = 12
    private const val TILE_WIDTH = 140
    private const val COMPACT_TILE_WIDTH = 128
    private const val HOTBAR_HALF = 91
    private const val HOTBAR_HEIGHT = 22
    private const val LOG_GAP = 4
    /** 왼쪽 가장자리의 파티 볼 표시줄(폭 약 20)을 비켜 선다. */
    private const val LOG_X = 24

    private val height get() = Minecraft.getInstance().window.guiScaledHeight
    private val width get() = Minecraft.getInstance().window.guiScaledWidth

    /** 이번 프레임에 그린 내 타일 중 가장 위쪽 y. 로그 위치에 쓴다 (한 프레임 늦어도 무방). */
    private var frameTop = Int.MAX_VALUE
    private var playerTop = -1

    @JvmStatic fun beginFrame() { frameTop = Int.MAX_VALUE }
    @JvmStatic fun endFrame() { if (frameTop != Int.MAX_VALUE) playerTop = frameTop }

    /** 화면이 좁아 타일이 핫바와 겹치면 핫바 위로 올린다. */
    private fun bottomInset(): Int =
        if (TILE_X + TILE_WIDTH > width / 2 - HOTBAR_HALF - 2) HOTBAR_HEIGHT + 2 else INSET

    /** 원래 y(위에서부터 rank 순, 첫 칸 INSET) → 아래에서부터 같은 간격으로. */
    @JvmStatic fun playerTileY(originalY: Float, compact: Boolean): Float {
        val tile = if (compact) COMPACT_TILE_HEIGHT else TILE_HEIGHT
        val y = height - tile - bottomInset() - (originalY - INSET)
        frameTop = minOf(frameTop, y.toInt())
        return y
    }

    @JvmStatic fun logX() = LOG_X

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

    @JvmStatic fun logY(frameHeight: Int): Int {
        val top = if (playerTop >= 0) playerTop else height - bottomInset() - TILE_HEIGHT
        return top - LOG_GAP - frameHeight
    }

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

    /** 초상화보다 먼저 그릴 것: 없음 (초상화 뒤 배경·정보 바탕을 두지 않는다). */
    @JvmStatic fun drawTileBack(g: GuiGraphics, x: Float, y: Float, compact: Boolean, reversed: Boolean, player: Boolean, opacity: Float) {}

    /** 초상화 다음: 글자, 바, 장식. */
    @JvmStatic fun drawTileFront(g: GuiGraphics, x: Float, y: Float, compact: Boolean, reversed: Boolean, player: Boolean,
                                 level: Int, name: Component, gender: Gender?, status: PersistentStatus?,
                                 maxHealth: Int, health: Float, flatHealth: Boolean, dex: PokedexEntryProgress?,
                                 pokemon: Pokemon?, opacity: Float) {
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
        BattleTheme.round(g, b.ix, chipY, chipW, chipH, argb(opacity * 0.9f, 0x4A5462))
        BattleTheme.text(g, lv, b.ix + 3f, chipY + 1f, chipScale, 0xFFFFFF, opacity)
        var cursor = b.ix + chipW + 2
        if (gender == Gender.MALE || gender == Gender.FEMALE) {
            val male = gender == Gender.MALE
            BattleTheme.round(g, cursor, chipY, chipH, chipH, argb(opacity * 0.9f, if (male) 0x3E7BE0 else 0xE0507E))
            BattleTheme.text(g, Component.literal(if (male) "♂" else "♀"), cursor + chipH / 2f, chipY + 0.5f, chipScale,
                0xFFFFFF, opacity, center = true)
            cursor += chipH + 2
        }
        if (dex == PokedexEntryProgress.OWNED) { ownedBall(g, cursor, chipY + (chipH - 5) / 2, opacity); cursor += 7 }
        val star = BattleTheme.pulse(420.0, if (player) 0 else 3)
        BattleTheme.star(g, cursor + 2f, chipY + 1f, 1.5f + 1.2f * star, BattleTheme.STAR, opacity * (0.4f + 0.6f * star))

        // 2줄: 이름 (+ 상태이상 칩)
        val nameScale = if (compact) 0.7f else 1f
        val nameY = chipY + chipH + 1f
        var nameMax = b.iw.toFloat()
        if (status != null) {
            val label = lang("ui.status.${status.showdownName}")
            val s = if (compact) 0.5f else 0.6f
            val w = BattleTheme.textWidth(label, s).toInt() + 5
            val sx = b.ix + b.iw - w
            val sy = nameY.toInt() + 1
            BattleTheme.round(g, sx, sy, w, if (compact) 6 else 7, argb(opacity, statusColor(status.showdownName)))
            BattleTheme.text(g, label, sx + 3f, sy + 1f, s, 0xFFFFFF, opacity)
            nameMax -= w + 3
        }
        BattleTheme.text(g, name, b.ix.toFloat(), nameY, nameScale, 0xFFFFFF, opacity, maxWidth = nameMax)

        // 체력바와 숫자. 내 포켓몬의 경험치는 돌출부 옆 빈 공간에 표시한다.
        val barH = if (compact) 6 else 9
        val barY = if (compact) b.py + 12 else b.py + b.portrait - barH - (if (player && pokemon != null) 3 else 0) + 1
        val barX = if (reversed) b.ix else b.ix - 3
        val barW = b.iw + 3
        BattleTheme.healthBar(g, barX, barY, barW, barH, ratio, opacity)
        // 현재 체력은 크게, 최대 체력은 작게 표시하고 아랫선을 맞춘다.
        val bigScale = if (compact) 0.6f else 0.85f
        val smallScale = if (compact) 0.45f else 0.6f
        val right = (barX + barW - 3).toFloat()
        val bigY = barY + (barH - 8 * bigScale) / 2f
        val smallY = bigY + 7 * (bigScale - smallScale)
        if (flatHealth) {
            val max = bold("/$maxHealth")
            BattleTheme.text(g, max, right, smallY, smallScale, 0xFFFFFF, opacity, right = true)
            BattleTheme.text(g, bold("${ceil(health).toInt()}"), right - BattleTheme.textWidth(max, smallScale), bigY,
                bigScale, 0xFFFFFF, opacity, right = true)
        } else {
            val pct = bold("%")
            BattleTheme.text(g, pct, right, smallY, smallScale, 0xFFFFFF, opacity, right = true)
            BattleTheme.text(g, bold("${ceil(ratio * 100f).toInt()}"), right - BattleTheme.textWidth(pct, smallScale), bigY,
                bigScale, 0xFFFFFF, opacity, right = true)
        }
        if (player && pokemon != null) {
            BattleTheme.healthExperience(g, barX, barY, barW, barH, expProgress(pokemon), opacity)
        }

        // 반짝이
        BattleTheme.sparkles(g, b.ix, b.py - 3, b.iw, 4, if (player) 0 else 50, accent, opacity)
        pose.popPose()
    }

    /** 굵은 Wagyumon 글꼴 (wght 900). */
    private fun bold(text: String): Component =
        Component.literal(text).withStyle { it.withFont(com.wagyumon.client.font.WagyumonFonts.BOLD) }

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
