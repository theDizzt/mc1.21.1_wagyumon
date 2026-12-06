package com.wagyumon.feature.nickname

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

data class NicknameScreenPayload(val name: String, val message: String, val saved: Boolean = false) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<NicknameScreenPayload>("nickname_screen")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, NicknameScreenPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = NicknameScreenPayload(buf.readUtf(64), buf.readUtf(512), buf.readBoolean())
            override fun encode(buf: RegistryFriendlyByteBuf, value: NicknameScreenPayload) {
                buf.writeUtf(value.name, 64); buf.writeUtf(value.message, 512); buf.writeBoolean(value.saved)
            }
        }
    }
}
data class NicknameSubmitPayload(val name: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<NicknameSubmitPayload>("nickname_submit")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, NicknameSubmitPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = NicknameSubmitPayload(buf.readUtf(64))
            override fun encode(buf: RegistryFriendlyByteBuf, value: NicknameSubmitPayload) { buf.writeUtf(value.name, 64) }
        }
    }
}
