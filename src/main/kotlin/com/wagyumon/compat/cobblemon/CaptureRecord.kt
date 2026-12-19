package com.wagyumon.compat.cobblemon

import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionModule
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import com.cobblemon.mod.common.pokemon.Pokemon
import java.time.LocalDateTime
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

data class CaptureRecord(val id: UUID, val date: String = "", val place: String = "", val time: String = "") : CustomPacketPayload {
    override fun type() = TYPE

    fun error(): String? = when {
        date.isNotEmpty() && (date.length != 10 || date.startsWith("0000") || runCatching { LocalDate.parse(date) }.isFailure) ->
            "잡은 날짜를 확인하세요 (YYYY-MM-DD)."
        time.isNotEmpty() && (time.length != 5 || runCatching { LocalTime.parse(time) }.isFailure) ->
            "잡은 시간을 확인하세요 (00:00~23:59)."
        place.any { it.isISOControl() || it == '§' } -> "장소에는 제어 문자나 서식 기호를 사용할 수 없습니다."
        else -> null
    }

    fun save(mon: Pokemon) {
        require(mon.uuid == id)
        val tag = mon.persistentData.getCompound(KEY)
        tag.putString("date", date)
        tag.putString("place", place)
        tag.putString("time", time)
        mon.persistentData.put(KEY, tag)
        mon.onChange()
    }

    fun writeFields(buf: RegistryFriendlyByteBuf) {
        buf.writeUtf(date, 10).writeUtf(place, 128).writeUtf(time, 5)
    }

    companion object {
        fun readFields(buf: RegistryFriendlyByteBuf, id: UUID) =
            CaptureRecord(id, buf.readUtf(10), buf.readUtf(128), buf.readUtf(5))

        fun of(mon: Pokemon): CaptureRecord {
            val tag = mon.persistentData.getCompound(KEY)
            return CaptureRecord(mon.uuid, tag.getString("date").take(10), tag.getString("place").take(128), tag.getString("time").take(5))
        }

        private const val KEY = "wagyumon_capture"
        val TYPE = WagyumonNetwork.type<CaptureRecord>("capture_record")
        private val codec = object : StreamCodec<RegistryFriendlyByteBuf, CaptureRecord> {
            override fun decode(buf: RegistryFriendlyByteBuf) =
                readFields(buf, buf.readUUID())
            override fun encode(buf: RegistryFriendlyByteBuf, value: CaptureRecord) {
                buf.writeUUID(value.id)
                value.writeFields(buf)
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
                    val now = LocalDateTime.now(ZoneId.of("Asia/Seoul"))
                    putString("date", now.toLocalDate().toString())
                    putString("time", now.toLocalTime().withSecond(0).withNano(0).toString())
                    putString("place", place.take(128))
                })
            }
            WagyumonNetwork.s2c(TYPE, codec)
            WagyumonNetwork.c2s(TYPE, codec) { request, player ->
                val mon = CobblemonBridge.party(player)[request.id] ?: CobblemonBridge.pc(player)[request.id]
                WagyumonNetwork.send(player, mon?.let { of(it) } ?: CaptureRecord(request.id))
            }
        }
    }
}
