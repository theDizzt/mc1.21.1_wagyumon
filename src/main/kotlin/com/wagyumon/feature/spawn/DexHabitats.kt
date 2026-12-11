package com.wagyumon.feature.spawn

import com.google.gson.JsonObject
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionModule
import com.wagyumon.feature.weather.WeatherType
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer

/**
 * 도감 "서식지" 탭용 데이터: region_spawns.json 의 영역별 야생 스폰 목록을 포켓몬 기준으로 정리해 클라이언트에 보낸다.
 * 접속할 때, 그리고 스폰 설정을 다시 읽을 때(저장·리로드) 모두에게 보낸다. 서버에 없는 영역은 빼고,
 * 영역 스폰 기능이 꺼져 있으면 빈 목록.
 */
object DexHabitats {
    /**
     * 한 스폰 항목. [species] = 종 id 경로(예: "vulpix"), [form] = 속성("alolan" 등, 없으면 빈 문자열),
     * [habitat] = land/water/surface/seafloor/lava/air, [time] = Cobblemon timeRange(없으면 빈 문자열),
     * [weather] = 날씨 id 목록(쉼표, 없으면 빈 문자열).
     */
    data class Entry(
        val species: String, val form: String, val region: String, val habitat: String,
        val level: String, val bucket: String, val time: String, val weather: String,
    )

    data class Payload(val entries: List<Entry>) : CustomPacketPayload {
        override fun type() = TYPE

        companion object {
            const val MAX = 8192
            val TYPE: CustomPacketPayload.Type<Payload> = WagyumonNetwork.type("dex_habitats")
            val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, Payload> {
                override fun decode(buf: RegistryFriendlyByteBuf): Payload {
                    val n = buf.readVarInt().coerceIn(0, MAX)
                    return Payload(List(n) {
                        Entry(buf.readUtf(128), buf.readUtf(128), buf.readUtf(128), buf.readUtf(32),
                            buf.readUtf(32), buf.readUtf(32), buf.readUtf(64), buf.readUtf(128))
                    })
                }

                override fun encode(buf: RegistryFriendlyByteBuf, value: Payload) {
                    val list = value.entries.take(MAX)
                    buf.writeVarInt(list.size)
                    list.forEach {
                        buf.writeUtf(it.species.take(128), 128); buf.writeUtf(it.form.take(128), 128)
                        buf.writeUtf(it.region.take(128), 128); buf.writeUtf(it.habitat.take(32), 32)
                        buf.writeUtf(it.level.take(32), 32); buf.writeUtf(it.bucket.take(32), 32)
                        buf.writeUtf(it.time.take(64), 64); buf.writeUtf(it.weather.take(128), 128)
                    }
                }
            }
        }
    }

    @Volatile private var current: List<Entry> = emptyList()

    fun register() {
        WagyumonNetwork.s2c(Payload.TYPE, Payload.CODEC)
    }

    /** 스폰 설정을 새로 읽은 뒤 (형식 검사를 통과한 [root] 로) 다시 만들어 모두에게 보낸다. */
    fun update(server: MinecraftServer, root: JsonObject, enabled: Boolean) {
        current = if (enabled) runCatching { build(root) }.getOrDefault(emptyList()) else emptyList()
        WagyumonNetwork.broadcast(server, Payload(current))
    }

    fun clear() { current = emptyList() }

    fun send(player: ServerPlayer) { WagyumonNetwork.send(player, Payload(current)) }

    private fun build(root: JsonObject): List<Entry> {
        val names = RegionModule.definitions().associate { it.id to it.name.ifBlank { it.id } }
        val regions = root.getAsJsonObject("regions") ?: return emptyList()
        val out = ArrayList<Entry>()
        for ((regionId, value) in regions.entrySet()) {
            val regionName = names[regionId] ?: continue // 서버에 없는(또는 꺼진) 영역
            val spawns = value.takeIf { it.isJsonObject }?.asJsonObject?.getAsJsonArray("spawns") ?: continue
            for (element in spawns) {
                val e = element.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                if (e.get("type")?.asString?.let { it != "pokemon" } == true) continue
                val tokens = e.get("pokemon")?.asString?.trim()?.split(Regex("\\s+")) ?: continue
                val species = tokens.firstOrNull()?.substringAfter(':')?.lowercase()?.takeIf { it.isNotEmpty() } ?: continue
                val habitat = e.get("habitat")?.asString?.lowercase()
                    ?: when (e.get("spawnablePositionType")?.asString) {
                        "submerged" -> "water"; "surface" -> "surface"; "seafloor" -> "seafloor"; "lavafloor" -> "lava"
                        else -> "land"
                    }
                val condition = e.get("condition")?.takeIf { it.isJsonObject }?.asJsonObject
                val weather = e.get("weather")?.let { w -> if (w.isJsonArray) w.asJsonArray.map { it.asString } else listOf(w.asString) }
                    ?.mapNotNull { WeatherType.byId(it)?.id }.orEmpty()
                out += Entry(
                    species = species,
                    form = tokens.drop(1).joinToString(" "),
                    region = regionName,
                    habitat = habitat,
                    level = e.get("level")?.asString.orEmpty(),
                    bucket = e.get("bucket")?.asString ?: "common",
                    time = condition?.get("timeRange")?.asString.orEmpty(),
                    weather = weather.joinToString(","),
                )
            }
        }
        return out
    }
}
