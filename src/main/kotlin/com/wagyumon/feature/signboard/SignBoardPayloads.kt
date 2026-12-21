package com.wagyumon.feature.signboard

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

const val MAX_SIGN_BYTES = 768 * 1024
const val MAX_SIGN_SIDE = 512
const val MAX_SIGN_EDGES = 32768

data class SignPreview(val token: String, val design: SignDesign?, val error: String = "") : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<SignPreview>("sign_preview")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SignPreview> {
            override fun encode(buf: RegistryFriendlyByteBuf, value: SignPreview) {
                buf.writeUtf(value.token, 36)
                buf.writeBoolean(value.design != null)
                if (value.design == null) buf.writeUtf(value.error.take(256), 256)
                else SignDesignPayload.CODEC.encode(buf, SignDesignPayload(0, value.design))
            }
            override fun decode(buf: RegistryFriendlyByteBuf): SignPreview {
                val token = buf.readUtf(36)
                return if (buf.readBoolean()) SignPreview(token, SignDesignPayload.CODEC.decode(buf).design)
                else SignPreview(token, null, buf.readUtf(256))
            }
        }
    }
}

data class SignViewRequest(val pos: net.minecraft.core.BlockPos) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<SignViewRequest>("sign_view")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SignViewRequest> {
            override fun decode(buf: RegistryFriendlyByteBuf) = SignViewRequest(buf.readBlockPos())
            override fun encode(buf: RegistryFriendlyByteBuf, value: SignViewRequest) { buf.writeBlockPos(value.pos) }
        }
    }
}

/** Check the PNG bounds before allocating a client texture. */
fun validateSignPng(png: ByteArray) {
    val header = java.nio.ByteBuffer.wrap(png)
    require(png.size in 33..MAX_SIGN_BYTES && header.getLong(0) == -8552249625308161526L &&
        header.getInt(8) == 13 && header.getInt(12) == 0x49484452) { "간판 PNG 헤더 오류" }
    val width = header.getInt(16)
    val height = header.getInt(20)
    require(width in 1..MAX_SIGN_SIDE && height in 1..MAX_SIGN_SIDE) {
        "간판 PNG 크기 오류: ${width}×$height (한 변 최대 $MAX_SIGN_SIDE)"
    }
}
data class SignDesign(val id: String, val width: Float, val height: Float, val depth: Float,
    val board: Boolean, val boardColor: Int, val emissive: Boolean, val png: ByteArray)

data class SignCatalogPayload(val generation: Int, val ids: List<String>) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<SignCatalogPayload>("sign_catalog")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SignCatalogPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): SignCatalogPayload {
                val generation = buf.readVarInt(); val count = buf.readVarInt(); require(count in 0..96)
                return SignCatalogPayload(generation, List(count) { buf.readUtf(80) })
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: SignCatalogPayload) {
                buf.writeVarInt(value.generation); buf.writeVarInt(value.ids.size); value.ids.forEach { buf.writeUtf(it, 80) }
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
                val design = SignDesign(buf.readUtf(80), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                    buf.readBoolean(), buf.readInt(), buf.readBoolean(), buf.readByteArray(MAX_SIGN_BYTES))
                require(design.width in 0.25f..8f && design.height in 0.25f..8f && design.depth in 0.01f..0.5f)
                return SignDesignPayload(generation, design)
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: SignDesignPayload) {
                val d = value.design
                buf.writeVarInt(value.generation); buf.writeUtf(d.id, 80); buf.writeFloat(d.width); buf.writeFloat(d.height)
                buf.writeFloat(d.depth); buf.writeBoolean(d.board); buf.writeInt(d.boardColor); buf.writeBoolean(d.emissive); buf.writeByteArray(d.png)
            }
        }
    }
}
