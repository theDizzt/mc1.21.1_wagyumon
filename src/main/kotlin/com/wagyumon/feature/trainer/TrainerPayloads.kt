package com.wagyumon.feature.trainer

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.util.UUID

data class TrainerChallengePayload(val token: UUID, val accept: Boolean) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerChallengePayload>("trainer_challenge")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerChallengePayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TrainerChallengePayload(buf.readUUID(), buf.readBoolean())
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerChallengePayload) {
                buf.writeUUID(value.token); buf.writeBoolean(value.accept)
            }
        }
    }
}
