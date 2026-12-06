package com.wagyumon.feature.music

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.util.UUID

/** Null battle id prefetches a track. A real id binds playback/clearing to exactly one battle. */
data class TrainerMusicPayload(val battle: UUID?, val track: MusicTrack?) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerMusicPayload>("trainer_music")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerMusicPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): TrainerMusicPayload {
                val battle = if (buf.readBoolean()) buf.readUUID() else null
                return TrainerMusicPayload(battle, MusicPayload.CODEC.decode(buf).track)
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerMusicPayload) {
                buf.writeBoolean(value.battle != null); value.battle?.let(buf::writeUUID)
                // Reuse the existing bounded track codec without changing its wire format/channel.
                MusicPayload.CODEC.encode(buf, MusicPayload("preview", value.track))
            }
        }
    }
}
