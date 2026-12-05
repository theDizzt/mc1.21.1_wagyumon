package com.wagyumon.feature.signboard

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

const val MAX_SIGN_BYTES = 128 * 1024
data class SignDesign(val id: String, val width: Float, val height: Float, val depth: Float,
    val board: Boolean, val boardColor: Int, val emissive: Boolean, val png: ByteArray)

data class SignCatalogPayload(val generation: Int, val ids: List<String>) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<SignCatalogPayload>("sign_catalog")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SignCatalogPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): SignCatalogPayload {
                val generation = buf.readVarInt(); val count = buf.readVarInt(); require(count in 0..32)
                return SignCatalogPayload(generation, List(count) { buf.readUtf(64) })
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: SignCatalogPayload) {
                buf.writeVarInt(value.generation); buf.writeVarInt(value.ids.size); value.ids.forEach { buf.writeUtf(it, 64) }
            }
        }
    }
}
data class SignDesignPayload(val generation: Int, val design: SignDesign) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<SignDesignPayload>("sign_design")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SignDesignPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): SignDesignPayload {
                val generation = buf.readVarInt()
                val design = SignDesign(buf.readUtf(64), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                    buf.readBoolean(), buf.readInt(), buf.readBoolean(), buf.readByteArray(MAX_SIGN_BYTES))
                require(design.width in 0.25f..8f && design.height in 0.25f..8f && design.depth in 0.01f..0.5f)
                return SignDesignPayload(generation, design)
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: SignDesignPayload) {
                val d = value.design
                buf.writeVarInt(value.generation); buf.writeUtf(d.id, 64); buf.writeFloat(d.width); buf.writeFloat(d.height)
                buf.writeFloat(d.depth); buf.writeBoolean(d.board); buf.writeInt(d.boardColor); buf.writeBoolean(d.emissive); buf.writeByteArray(d.png)
            }
        }
    }
}
