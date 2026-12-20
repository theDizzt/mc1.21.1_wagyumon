package com.wagyumon.compat.cobblemon

import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionModule
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import com.cobblemon.mod.common.pokemon.Pokemon
import com.wagyumon.feature.region.RegionDefinition
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

internal object CapturePlaces {
    const val UNKNOWN = "알 수 없는 장소"
    private val zone = Regex("(?:zone)?([0-9]+)")
    fun number(id: String): String? = zone.matchEntire(id)?.groupValues?.get(1)?.toIntOrNull()?.toString()

    private fun display(name: String) = name.trim().replaceFirst(Regex("^와일드\\s*존\\s*(?=\\d)"), "와일드존 ")

    fun resolve(value: String, regions: List<RegionDefinition>): RegionDefinition? {
        if (value.isBlank()) return null
        val id = number(value.trim())
        if (id != null) return regions.singleOrNull { number(it.id) == id }
        // Older saves contain the display name, or an unregistered biome/dimension.
        val name = display(value)
        return regions.singleOrNull { number(it.id) != null && display(it.name) == name }
    }

    fun label(value: String, regions: List<RegionDefinition>) =
        resolve(value, regions)?.name?.takeIf { it.isNotBlank() }?.let(::display) ?: UNKNOWN
}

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
        val registered = CapturePlaces.resolve(place, RegionModule.allRegions())
        tag.putString("place", registered?.let { CapturePlaces.number(it.id) }.orEmpty())
        tag.putString("time", time)
        mon.persistentData.put(KEY, tag)
        mon.onChange()
    }

    fun forSummary() = CaptureRecord(id, place = CapturePlaces.label(place, RegionModule.allRegions()).take(128))

    fun writeFields(buf: RegistryFriendlyByteBuf) {
        buf.writeUtf(date, 10).writeUtf(place, 128).writeUtf(time, 5)
    }

    companion object {
        fun readFields(buf: RegistryFriendlyByteBuf, id: UUID) =
            CaptureRecord(id, buf.readUtf(10), buf.readUtf(128), buf.readUtf(5))

        fun of(mon: Pokemon): CaptureRecord {
            val tag = mon.persistentData.getCompound(KEY)
            val place = CapturePlaces.resolve(tag.getString("place"), RegionModule.allRegions())
            return CaptureRecord(mon.uuid, tag.getString("date").take(10),
                place?.let { CapturePlaces.number(it.id) }.orEmpty(), tag.getString("time").take(5))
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
                val region = RegionModule.regionsAt(dimension, ball.x, ball.y, ball.z).firstOrNull()
                val place = region?.let { CapturePlaces.number(it.id) }.orEmpty()
                val tag = event.pokemon.persistentData
                if (!tag.contains(KEY)) tag.put(KEY, net.minecraft.nbt.CompoundTag().apply {
                    putString("date", LocalDate.now(ZoneId.of("Asia/Seoul")).toString())
                    putString("place", place)
                })
            }
            WagyumonNetwork.s2c(TYPE, codec)
            WagyumonNetwork.c2s(TYPE, codec) { request, player ->
                val mon = CobblemonBridge.party(player)[request.id] ?: CobblemonBridge.pc(player)[request.id]
                WagyumonNetwork.send(player, mon?.let { of(it).forSummary() } ?: CaptureRecord(request.id))
            }
        }
    }
}
