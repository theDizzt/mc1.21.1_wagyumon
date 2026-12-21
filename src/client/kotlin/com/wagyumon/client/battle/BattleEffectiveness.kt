package com.wagyumon.client.battle

import com.cobblemon.mod.common.api.moves.categories.DamageCategories
import com.cobblemon.mod.common.api.types.ElementalTypes
import com.cobblemon.mod.common.battles.ai.strongBattleAI.AIUtility
import com.cobblemon.mod.common.client.CobblemonClient
import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleMoveSelection
import com.wagyumon.client.pokedex.DexDraw
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics

object BattleEffectiveness {
    @JvmStatic
    fun draw(g: GuiGraphics, tile: BattleMoveSelection.MoveTile, x: Float, y: Float, alpha: Float) {
        if (alpha < 0.03f) return
        val move = tile.moveTemplate
        if (move.damageCategory == DamageCategories.STATUS) return
        val mc = Minecraft.getInstance()
        val battle = CobblemonClient.battle ?: return
        val own = battle.getParticipatingActor(mc.player?.uuid ?: return)?.side ?: return
        val foe = battle.sides.firstOrNull { it !== own } ?: return
        val rates = foe.activeClientBattlePokemon.mapNotNull { slot ->
            val target = slot.battlePokemon ?: return@mapNotNull null
            if (target.hpValue <= 0f) return@mapNotNull null
            target.species.getForm(target.state.currentAspects).types.fold(1.0) { rate, type ->
                val base = AIUtility.getDamageMultiplier(tile.elementalType, type)
                rate * when {
                    move.name == "freezedry" && type == ElementalTypes.WATER -> 2.0
                    move.name == "thousandarrows" && type == ElementalTypes.FLYING -> 1.0
                    move.name == "flyingpress" -> base * AIUtility.getDamageMultiplier(ElementalTypes.FLYING, type)
                    else -> base
                }
            }
        }
        val rate = rates.firstOrNull() ?: return
        val mixed = rates.any { it != rate }
        val (label, rgb) = when {
            mixed -> "" to 0xFFE59D
            rate == 0.0 -> "무효" to 0xFF9999
            rate > 1.0 -> "굉장" to 0x71FFD2
            rate < 1.0 -> "별로" to 0xFFC078
            else -> "보통" to 0xDBE3F5
        }
        fun factor(v: Double) = "×" + v.toString().removeSuffix(".0")
        val text = DexDraw.bold(if (mixed) rates.joinToString(" / ") { factor(it) } else "$label ${factor(rate)}")
        // 92×24 버튼의 타입 아이콘과 기술 분류 아이콘 사이.
        val scale = minOf(0.72f, 31f / mc.font.width(text).coerceAtLeast(1))
        DexDraw.scaled(g, mc.font, text, x + 13f, y + 15f, scale, rgb or ((255 * alpha).toInt() shl 24), true)
    }
}
