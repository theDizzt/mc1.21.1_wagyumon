package com.wagyumon.feature.tower

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.util.UUID

data class TowerView(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TowerView>("tower_view")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TowerView> {
            override fun encode(b: RegistryFriendlyByteBuf, p: TowerView) { b.writeUtf(p.json, 16384) }
            override fun decode(b: RegistryFriendlyByteBuf) = TowerView(b.readUtf(16384))
        }
    }
}
data class TowerRequest(val token: UUID, val action: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TowerRequest>("tower_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TowerRequest> {
            override fun encode(b: RegistryFriendlyByteBuf, p: TowerRequest) { b.writeUUID(p.token); b.writeUtf(p.action, 16) }
            override fun decode(b: RegistryFriendlyByteBuf) = TowerRequest(b.readUUID(), b.readUtf(16))
        }
    }
}
