package com.wagyumon.compat.cobblemon

import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionModule
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

data class CaptureRecord(val id: UUID, val date: String = "", val place: String = "") : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        private const val KEY = "wagyumon_capture"
        val TYPE = WagyumonNetwork.type<CaptureRecord>("capture_record")
        private val codec = object : StreamCodec<RegistryFriendlyByteBuf, CaptureRecord> {
            override fun decode(buf: RegistryFriendlyByteBuf) =
                CaptureRecord(buf.readUUID(), buf.readUtf(10), buf.readUtf(128))
            override fun encode(buf: RegistryFriendlyByteBuf, value: CaptureRecord) {
                buf.writeUUID(value.id).writeUtf(value.date, 10).writeUtf(value.place, 128)
            }
        }

        fun register() {
            CobblemonEvents.POKEMON_CAPTURED.subscribe { event ->
                val ball = event.pokeBallEntity
                val dimension = ball.level().dimension().location().toString()
                val place = RegionModule.regionsAt(dimension, ball.x, ball.y, ball.z).firstOrNull()?.name
                    ?: ball.level().getBiome(ball.blockPosition()).unwrapKey().orElse(null)?.location()?.path
                    ?: dimension
                val tag = event.pokemon.persistentData
                if (!tag.contains(KEY)) tag.put(KEY, net.minecraft.nbt.CompoundTag().apply {
                    putString("date", LocalDate.now(ZoneId.of("Asia/Seoul")).toString())
                    putString("place", place.take(128))
                })
            }
            WagyumonNetwork.s2c(TYPE, codec)
            WagyumonNetwork.c2s(TYPE, codec) { request, player ->
                val mon = CobblemonBridge.party(player)[request.id] ?: CobblemonBridge.pc(player)[request.id]
                val tag = mon?.persistentData?.getCompound(KEY)
                WagyumonNetwork.send(player, CaptureRecord(request.id,
                    tag?.getString("date").orEmpty().take(10), tag?.getString("place").orEmpty().take(128)))
            }
        }
    }
}
