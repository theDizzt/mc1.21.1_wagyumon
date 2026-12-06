package com.wagyumon.feature.trainer

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.util.UUID

data class TrainerDialoguePayload(val token: UUID, val name: String, val lines: List<String>,
    val status: String, val canChallenge: Boolean) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerDialoguePayload>("trainer_dialogue")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerDialoguePayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): TrainerDialoguePayload {
                val token = buf.readUUID(); val name = buf.readUtf(64); val count = buf.readVarInt()
                require(count in 0..12)
                return TrainerDialoguePayload(token, name, List(count) { buf.readUtf(512) }, buf.readUtf(256), buf.readBoolean())
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerDialoguePayload) {
                buf.writeUUID(value.token); buf.writeUtf(value.name, 64); buf.writeVarInt(value.lines.size)
                value.lines.forEach { buf.writeUtf(it, 512) }; buf.writeUtf(value.status, 256); buf.writeBoolean(value.canChallenge)
            }
        }
    }
}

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
