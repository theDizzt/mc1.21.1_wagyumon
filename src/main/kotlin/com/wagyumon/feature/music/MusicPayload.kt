package com.wagyumon.feature.music

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

/** A null track releases only this music layer; never stops the MUSIC category. */
data class MusicPayload(val layer: String, val track: MusicTrack?) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        // New channel prevents older clients from decoding the extended wire layout.
        val TYPE: CustomPacketPayload.Type<MusicPayload> = WagyumonNetwork.type("music_v2")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, MusicPayload> {
            override fun decode(buffer: RegistryFriendlyByteBuf): MusicPayload {
                val layer = buffer.readUtf(16)
                require(layer in setOf("region", "preview", "wave", "wild", "victory_theme")) { "Unknown music layer" }
                val track = if (!buffer.readBoolean()) null else MusicTrack(
                    id = buffer.readUtf(64), title = buffer.readUtf(256), sound = buffer.readUtf(256),
                    introSound = buffer.readUtf(256), volume = buffer.readFloat(),
                    fadeTicks = buffer.readVarInt(), loop = buffer.readBoolean(),
                    file = buffer.readUtf(100), introFile = buffer.readUtf(100),
                    gameTitle = buffer.readUtf(256),
                    loopStartSeconds = buffer.readDouble(), loopEndSeconds = buffer.readDouble(),
                ).also(MusicTrack::validate)
                if (track != null) require(listOf(track.file, track.introFile).all {
                    it.isEmpty() || it.matches(Regex("[a-f0-9]{64}"))
                }) { "Invalid audio cache key" }
                return MusicPayload(layer, track)
            }

            override fun encode(buffer: RegistryFriendlyByteBuf, value: MusicPayload) {
                buffer.writeUtf(value.layer, 16)
                buffer.writeBoolean(value.track != null)
                value.track?.let {
                    buffer.writeUtf(it.id, 64); buffer.writeUtf(it.title, 256)
                    buffer.writeUtf(it.sound, 256); buffer.writeUtf(it.introSound, 256)
                    buffer.writeFloat(it.volume); buffer.writeVarInt(it.fadeTicks); buffer.writeBoolean(it.loop)
                    buffer.writeUtf(it.file, 100); buffer.writeUtf(it.introFile, 100)
                    buffer.writeUtf(it.gameTitle, 256)
                    buffer.writeDouble(it.loopStartSeconds); buffer.writeDouble(it.loopEndSeconds)
                }
            }
        }
    }
}
