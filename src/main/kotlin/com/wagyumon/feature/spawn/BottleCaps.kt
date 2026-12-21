package com.wagyumon.feature.spawn

import com.cobblemon.mod.common.battles.BattleRegistry
import com.cobblemon.mod.common.pokemon.Pokemon
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.CobblemonBridge
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.evpoints.EvPoints
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.CreativeModeTabs
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.level.Level
import java.util.UUID

data class CapUse(val hand: InteractionHand, val gold: Boolean, val pokemon: UUID, val stat: Int) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<CapUse>("cap_use")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, CapUse> {
            override fun decode(b: RegistryFriendlyByteBuf) = CapUse(
                if (b.readBoolean()) InteractionHand.MAIN_HAND else InteractionHand.OFF_HAND,
                b.readBoolean(), b.readUUID(), b.readInt())
            override fun encode(b: RegistryFriendlyByteBuf, value: CapUse) {
                b.writeBoolean(value.hand == InteractionHand.MAIN_HAND)
                b.writeBoolean(value.gold)
                b.writeUUID(value.pokemon)
                b.writeInt(value.stat)
            }
        }
    }
}

object BottleCaps {
    // The client installs the screen opener. Dedicated servers never reference client classes.
    var openScreen: ((InteractionHand, Boolean) -> Unit)? = null
    private class Cap(val all: Boolean) : Item(Item.Properties()) {
        override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
            if (level.isClientSide && !player.isSpectator) openScreen?.invoke(hand, all)
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide)
        }

        override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, lines: MutableList<Component>, flag: TooltipFlag) {
            lines += Component.literal(if (all) "우클릭 · 모든 능력치를 31로 특훈" else "우클릭 · 선택한 능력치 하나를 31로 특훈")
            lines += Component.literal("§7원래 개체값은 유지됩니다.")
        }
    }
    val silver: Item = Cap(false)
    val gold: Item = Cap(true)

    fun register() {
        Registry.register(BuiltInRegistries.ITEM, Wagyumon.id("bottle_cap"), silver)
        Registry.register(BuiltInRegistries.ITEM, Wagyumon.id("gold_bottle_cap"), gold)
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.INGREDIENTS).register {
            it.accept(silver)
            it.accept(gold)
        }
        WagyumonNetwork.c2s(CapUse.TYPE, CapUse.CODEC) { request, player -> train(player, request) }
    }

    fun effective(mon: Pokemon, index: Int): Int {
        val stat = EvPoints.STATS[index]
        return mon.ivs.getEffectiveBattleIV(stat)
    }

    private fun train(player: ServerPlayer, request: CapUse) {
        fun fail(reason: String) = player.sendSystemMessage(Component.literal("§c$reason"))
        if (!player.isAlive || player.isSpectator) return
        if (BattleRegistry.getBattleByParticipatingPlayer(player) != null) return fail("배틀 중에는 특훈할 수 없습니다.")
        val stack = player.getItemInHand(request.hand)
        if (stack.isEmpty || !stack.`is`(if (request.gold) gold else silver)) return fail("손에 든 병뚜껑이 변경되었습니다.")
        val mon = CobblemonBridge.party(player)[request.pokemon] ?: return fail("파티에 있는 포켓몬만 특훈할 수 있습니다.")
        if (mon.entity?.isBusy == true || mon.entity?.isBattling == true) return fail("사용 중인 포켓몬입니다.")
        val stats = EvPoints.STATS
        if (request.gold && request.stat != -1 || !request.gold && request.stat !in stats.indices) return
        val targets = stats.indices.filter { (request.gold || it == request.stat) && effective(mon, it) < 31 }
        if (targets.isEmpty()) return fail("이미 최대치입니다.")
        val trained = targets.filter {
            mon.hyperTrainIV(stats[it], 31)
            effective(mon, it) == 31
        }
        if (trained.isEmpty()) return fail("특훈이 취소되었습니다.")
        mon.onChange()
        if (!player.abilities.instabuild) stack.shrink(1)
        player.inventory.setChanged()
        val names = trained.joinToString(", ") { EvPoints.NAMES[it] }
        player.sendSystemMessage(Component.literal("§b[대단한 특훈] §f").append(mon.getDisplayName()).append(" · $names → 31"))
    }
}
