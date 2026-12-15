package com.wagyumon.feature.trainer

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.util.UUID

data class TrainerChallengePayload(val token: UUID, val accept: Boolean, val selection: List<UUID> = emptyList()) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerChallengePayload>("trainer_challenge")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerChallengePayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): TrainerChallengePayload {
                val token = buf.readUUID()
                val accept = buf.readBoolean()
                val count = if (buf.isReadable) buf.readVarInt() else 0
                require(count in 0..6)
                return TrainerChallengePayload(token, accept, List(count) { buf.readUUID() })
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerChallengePayload) {
                buf.writeUUID(value.token); buf.writeBoolean(value.accept)
                if (value.selection.isNotEmpty()) {
                    buf.writeVarInt(value.selection.size)
                    value.selection.forEach { buf.writeUUID(it) }
                }
            }
        }
    }
}
