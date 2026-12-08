package com.wagyumon.feature.clock

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

data class ClockPayload(val enabled: Boolean, val epochMillis: Long, val zone: String, val phaseMinutes: Int, val scale: Float) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<ClockPayload>("world_clock")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, ClockPayload> {
            override fun encode(b: RegistryFriendlyByteBuf, p: ClockPayload) {
                b.writeBoolean(p.enabled); b.writeLong(p.epochMillis); b.writeUtf(p.zone, 64); b.writeVarInt(p.phaseMinutes); b.writeFloat(p.scale)
            }
            override fun decode(b: RegistryFriendlyByteBuf) = ClockPayload(b.readBoolean(), b.readLong(), b.readUtf(64), b.readVarInt(), b.readFloat())
        }
    }
}
