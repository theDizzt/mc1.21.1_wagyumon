package com.wagyumon.feature.music

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.util.UUID

/** Server-authoritative victory notification, matched to the client's battle before playing. */
data class BattleVictoryPayload(val battleId: UUID) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE: CustomPacketPayload.Type<BattleVictoryPayload> = WagyumonNetwork.type("battle_victory")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, BattleVictoryPayload> {
            override fun decode(buffer: RegistryFriendlyByteBuf) = BattleVictoryPayload(buffer.readUUID())
            override fun encode(buffer: RegistryFriendlyByteBuf, value: BattleVictoryPayload) { buffer.writeUUID(value.battleId) }
        }
    }
}
