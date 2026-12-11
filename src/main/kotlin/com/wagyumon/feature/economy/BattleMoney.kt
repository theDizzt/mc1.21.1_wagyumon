package com.wagyumon.feature.economy

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.battles.interpreter.BattleMessage
import com.cobblemon.mod.common.api.battles.model.PokemonBattle
import com.cobblemon.mod.common.api.battles.model.actor.BattleActor
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.api.moves.MoveTemplate
import com.cobblemon.mod.common.battles.BattleRegistry
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor
import com.cobblemon.mod.common.battles.pokemon.BattlePokemon
import com.wagyumon.Wagyumon
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import java.util.UUID

/**
 * 배틀에서 생기는 포켓달러: 고양이돈받기(Pay Day)와 부적금화(Amulet Coin).
 *
 * - 고양이돈받기: Showdown 이 기술이 맞았을 때 보내는 `-fieldactivate|move: Pay Day` 를 바로 앞 기술 사용자에게 돌려
 *   "사용 포켓몬 레벨 × 5" 를 모은다 (mixin: PayDayMoveMixin·PayDayFieldMixin). 그 플레이어 편이 이기면 지급, 지거나 도망치면 없음.
 * - 부적금화: 지닌 포켓몬이 배틀에서 상대와 마주쳤으면(나왔으면) 그 배틀의 상금·고양이돈받기 금액 2배.
 */
object BattleMoney {
    /** Cobblemon 의 부적금화에 효과를 붙인다 (와규몬 전용 아이템은 따로 없다). */
    val AMULET_COIN_ID: net.minecraft.resources.ResourceLocation = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("cobblemon", "amulet_coin")
    const val PAY_DAY_PER_LEVEL = 5L

    /** battleId → (player → 주운 금액) */
    private val payDay = HashMap<UUID, HashMap<UUID, Long>>()
    /** battleId → 마지막으로 고양이돈받기를 쓴 포켓몬 */
    private val lastPayDayUser = HashMap<UUID, BattlePokemon>()

    fun register() {
        CobblemonEvents.BATTLE_VICTORY.subscribe(Priority.LOW) { event ->
            runCatching {
                val pool = payDay.remove(event.battle.battleId) ?: return@runCatching
                lastPayDayUser.remove(event.battle.battleId)
                event.winners.filterIsInstance<PlayerBattleActor>().forEach { actor ->
                    val base = pool[actor.uuid] ?: return@forEach
                    val doubled = amuletCoin(actor)
                    val amount = if (doubled) base * 2 else base
                    val given = Money.give(actor.uuid, amount, "payday:${event.battle.battleId}", notify = false)
                    actor.entity?.sendSystemMessage(Component.literal("§e고양이돈받기로 ${MoneyRules.format(given)}를 주웠습니다!${if (doubled) " (부적금화 ×2)" else ""}"))
                }
            }.onFailure { Wagyumon.LOGGER.error("[포켓달러] 고양이돈받기 지급 실패", it) }
        }
    }

    private fun isPayDay(id: String?) = id != null && id.lowercase().filter(Char::isLetterOrDigit) == "payday"

    /** MoveInstruction 시작 시 (mixin). */
    @JvmStatic fun onMove(battle: PokemonBattle, message: BattleMessage, move: MoveTemplate?) {
        try {
            if (!isPayDay(move?.name)) return
            val user = message.battlePokemon(0, battle) ?: return
            lastPayDayUser[battle.battleId] = user
        } catch (e: Exception) { Wagyumon.LOGGER.debug("[포켓달러] 고양이돈받기 사용자 확인 실패", e) }
    }

    /** FieldActivateInstruction 시작 시 (mixin): 맞았을 때만 Showdown 이 보낸다. */
    @JvmStatic fun onFieldActivate(battle: PokemonBattle, message: BattleMessage) {
        try {
            if (!isPayDay(message.effectAt(0)?.id)) return
            val user = lastPayDayUser.remove(battle.battleId) ?: return
            val actor = user.actor as? PlayerBattleActor ?: return
            purge()
            val pool = payDay.getOrPut(battle.battleId) { HashMap() }
            pool[actor.uuid] = (pool[actor.uuid] ?: 0L) + PAY_DAY_PER_LEVEL * user.effectedPokemon.level
        } catch (e: Exception) { Wagyumon.LOGGER.debug("[포켓달러] 고양이돈받기 처리 실패", e) }
    }

    /** 끝난(도주·중단 포함) 배틀의 기록을 지운다. */
    private fun purge() {
        payDay.keys.removeIf { BattleRegistry.getBattle(it) == null }
        lastPayDayUser.keys.removeIf { BattleRegistry.getBattle(it) == null }
    }

    /** 이 편의 포켓몬 중 부적금화를 지니고 상대와 마주친(배틀에 나온) 포켓몬이 있는가. */
    fun amuletCoin(actor: BattleActor): Boolean = actor.pokemonList.any { bp ->
        bp.facedOpponents.isNotEmpty() && BuiltInRegistries.ITEM.getKey(bp.originalPokemon.heldItem().item) == AMULET_COIN_ID
    }

    fun clear() { payDay.clear(); lastPayDayUser.clear() }
}
