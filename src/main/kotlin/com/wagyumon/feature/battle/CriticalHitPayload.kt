package com.wagyumon.feature.battle

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.util.UUID

data class CriticalHitPayload(val battle: UUID, val target: UUID) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = WagyumonNetwork.type<CriticalHitPayload>("critical_hit")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, CriticalHitPayload> {
            override fun decode(buffer: RegistryFriendlyByteBuf) = CriticalHitPayload(buffer.readUUID(), buffer.readUUID())
            override fun encode(buffer: RegistryFriendlyByteBuf, value: CriticalHitPayload) {
                buffer.writeUUID(value.battle)
                buffer.writeUUID(value.target)
            }
        }

        fun register() = WagyumonNetwork.s2c(TYPE, CODEC)
    }
}
