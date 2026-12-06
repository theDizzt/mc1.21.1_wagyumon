package com.wagyumon.feature.stats

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

data class StatsPayload(val name: String, val rows: List<String>) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<StatsPayload>("stats")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, StatsPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): StatsPayload {
                val name = buf.readUtf(64)
                val count = buf.readVarInt()
                require(count in 0..32)
                return StatsPayload(name, List(count) { buf.readUtf(256) })
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: StatsPayload) {
                require(value.rows.size <= 32)
                buf.writeUtf(value.name, 64)
                buf.writeVarInt(value.rows.size)
                value.rows.forEach { buf.writeUtf(it, 256) }
            }
        }
    }
}
