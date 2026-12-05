package com.wagyumon.feature.polesign

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

const val POLE_CHUNK_BYTES = 16 * 1024
const val MAX_POLE_IMAGE_BYTES = 4 * 1024 * 1024
const val MAX_POLE_LIBRARY_BYTES = 32 * 1024 * 1024
const val MAX_POLE_LIBRARY_PIXELS = 16 * 1024 * 1024

data class PoleImageInfo(val hash: String, val size: Int, val width: Int, val height: Int) {
    fun valid() = hash.matches(Regex("[a-f0-9]{64}")) && size in 1..MAX_POLE_IMAGE_BYTES &&
        width in 1..4096 && height in 1..4096 && width.toLong() * height <= 4 * 1024 * 1024
}

data class PoleImageListPayload(val generation: Int, val images: List<PoleImageInfo>) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<PoleImageListPayload>("pole_image_list")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, PoleImageListPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): PoleImageListPayload {
                val generation = buf.readVarInt()
                val count = buf.readVarInt()
                require(count in 0..32)
                val images = List(count) { PoleImageInfo(buf.readUtf(64), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()) }
                require(images.all { it.valid() } && images.sumOf { it.size.toLong() } <= MAX_POLE_LIBRARY_BYTES &&
                    images.sumOf { it.width.toLong() * it.height } <= MAX_POLE_LIBRARY_PIXELS)
                return PoleImageListPayload(generation, images)
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: PoleImageListPayload) {
                buf.writeVarInt(value.generation); buf.writeVarInt(value.images.size)
                value.images.forEach { buf.writeUtf(it.hash, 64); buf.writeVarInt(it.size); buf.writeVarInt(it.width); buf.writeVarInt(it.height) }
            }
        }
    }
}

data class PoleImageChunkPayload(val generation: Int, val hash: String, val offset: Int, val bytes: ByteArray) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<PoleImageChunkPayload>("pole_image_chunk")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, PoleImageChunkPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): PoleImageChunkPayload {
                val generation = buf.readVarInt()
                val hash = buf.readUtf(64)
                val offset = buf.readVarInt()
                val bytes = buf.readByteArray(POLE_CHUNK_BYTES)
                require(hash.matches(Regex("[a-f0-9]{64}")) && offset in 0 until MAX_POLE_IMAGE_BYTES && bytes.isNotEmpty())
                require(bytes.size <= MAX_POLE_IMAGE_BYTES - offset)
                return PoleImageChunkPayload(generation, hash, offset, bytes)
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: PoleImageChunkPayload) {
                buf.writeVarInt(value.generation); buf.writeUtf(value.hash, 64); buf.writeVarInt(value.offset); buf.writeByteArray(value.bytes)
            }
        }
    }
}
