package com.wagyumon.feature.economy

import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player

/**
 * 바닐라 경험치 차단과 대체 비용 (mixin 에서 호출, 서버 쪽만 처리).
 *
 * - 경험치 구슬은 생기지 않고(ExperienceOrbMixin), 플레이어의 경험치 추가·설정은 모두 무시된다(ServerPlayerExpMixin).
 *   바닐라 경험치 값은 TrainerLevel.apply 가 트레이너 레벨로 덮어쓴다.
 * - 인챈트 테이블: 필요 레벨은 트레이너 레벨로 판정, 레벨 대신 줄(1~3)마다 ExpRules.ENCHANT_PRICE P.
 * - 모루: 필요 레벨은 트레이너 레벨로 판정, 레벨 대신 비용 × ExpRules.ANVIL_PRICE P.
 */
object VanillaExp {
    private fun creative(player: Player) = player.abilities.instabuild

    /** EnchantmentMenu.clickMenuButton 시작. false 면 인챈트하지 않는다. */
    @JvmStatic fun canEnchant(player: Player, slot: Int, levelCost: Int): Boolean {
        if (player !is ServerPlayer || creative(player) || slot !in 0..2 || levelCost <= 0) return true
        if (player.experienceLevel < levelCost) return true // 바닐라가 거절 (트레이너 레벨 부족)
        val price = ExpRules.enchant(slot)
        if (Money.balance(player) >= price) return true
        player.displayClientMessage(Component.literal("§c인챈트 비용 ${MoneyRules.format(price)}가 부족합니다 (보유 ${MoneyRules.format(Money.balance(player))})"), true)
        return false
    }

    /** ServerPlayer.onEnchantmentPerformed 시작: 소모하던 레벨 수만큼 포켓달러 차감. */
    @JvmStatic fun onEnchanted(player: ServerPlayer, levels: Int) {
        if (creative(player) || levels <= 0) return
        Money.take(player.uuid, ExpRules.enchant(levels - 1), "enchant")
    }

    /** AnvilMenu.mayPickup 결과가 true 일 때: 포켓달러가 모자라면 false. */
    @JvmStatic fun canTakeAnvil(player: Player, cost: Int): Boolean {
        if (player !is ServerPlayer || creative(player) || cost <= 0) return true
        val price = ExpRules.anvil(cost)
        if (Money.balance(player) >= price) return true
        player.displayClientMessage(Component.literal("§c모루 비용 ${MoneyRules.format(price)}가 부족합니다 (보유 ${MoneyRules.format(Money.balance(player))})"), true)
        return false
    }

    /** AnvilMenu.onTake 시작. */
    @JvmStatic fun onAnvilTake(player: Player, cost: Int) {
        if (player !is ServerPlayer || creative(player) || cost <= 0) return
        Money.take(player.uuid, ExpRules.anvil(cost), "anvil")
    }
}
