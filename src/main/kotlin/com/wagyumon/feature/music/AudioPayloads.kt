package com.wagyumon.feature.music

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

const val AUDIO_CHUNK_BYTES = 16 * 1024
const val MAX_AUDIO_BYTES = 32 * 1024 * 1024
fun isAudioHash(value: String) = value.matches(Regex("[a-f0-9]{64}"))

data class AudioRequestPayload(val hash: String, val offset: Int = 0) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE: CustomPacketPayload.Type<AudioRequestPayload> = WagyumonNetwork.type("audio_request_v2")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, AudioRequestPayload> {
            override fun decode(buffer: RegistryFriendlyByteBuf) = AudioRequestPayload(buffer.readUtf(64), buffer.readVarInt()).also {
                require(isAudioHash(it.hash) && it.offset in 0 until MAX_AUDIO_BYTES)
            }
            override fun encode(buffer: RegistryFriendlyByteBuf, value: AudioRequestPayload) { buffer.writeUtf(value.hash, 64).writeVarInt(value.offset) }
        }
    }
}

/** total=0, offset=0, bytes=[] reports an unavailable file. */
data class AudioChunkPayload(val hash: String, val total: Int, val offset: Int, val bytes: ByteArray) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE: CustomPacketPayload.Type<AudioChunkPayload> = WagyumonNetwork.type("audio_chunk")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, AudioChunkPayload> {
            override fun decode(buffer: RegistryFriendlyByteBuf): AudioChunkPayload {
                val hash = buffer.readUtf(64)
                val total = buffer.readVarInt()
                val offset = buffer.readVarInt()
                val bytes = buffer.readByteArray(AUDIO_CHUNK_BYTES)
                require(isAudioHash(hash) && total in 0..MAX_AUDIO_BYTES && offset in 0..total)
                require(bytes.size <= total - offset && (bytes.isNotEmpty() || total == 0))
                return AudioChunkPayload(hash, total, offset, bytes)
            }
            override fun encode(buffer: RegistryFriendlyByteBuf, value: AudioChunkPayload) {
                buffer.writeUtf(value.hash, 64); buffer.writeVarInt(value.total)
                buffer.writeVarInt(value.offset); buffer.writeByteArray(value.bytes)
            }
        }
    }
}
