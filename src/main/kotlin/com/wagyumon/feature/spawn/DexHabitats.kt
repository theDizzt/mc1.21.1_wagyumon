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
        val regionId: String = region,
    )

    data class Payload(val entries: List<Entry>) : CustomPacketPayload {
        override fun type() = TYPE

        companion object {
            const val MAX = 8192
            val TYPE: CustomPacketPayload.Type<Payload> = WagyumonNetwork.type("dex_habitats_v2")
            val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, Payload> {
                override fun decode(buf: RegistryFriendlyByteBuf): Payload {
                    val n = buf.readVarInt().coerceIn(0, MAX)
                    return Payload(List(n) {
                        Entry(buf.readUtf(128), buf.readUtf(128), buf.readUtf(128), buf.readUtf(32),
                            buf.readUtf(32), buf.readUtf(32), buf.readUtf(64), buf.readUtf(128), buf.readUtf(128))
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
                        buf.writeUtf(it.regionId.take(128), 128)
                    }
                }
            }
        }
    }

    @Volatile private var current: List<Entry> = emptyList()
    // Keep the region ID until publishing so renames and region-only reloads use the latest definitions.
    private var byRegionId: List<Entry> = emptyList()

    fun register() {
        WagyumonNetwork.s2c(Payload.TYPE, Payload.CODEC)
    }

    /** 스폰 설정을 새로 읽은 뒤 (형식 검사를 통과한 [root] 로) 다시 만들어 모두에게 보낸다. */
    fun update(server: MinecraftServer, root: JsonObject, enabled: Boolean) {
        byRegionId = if (enabled) build(root) else emptyList()
        refreshRegions(server)
    }

    fun refreshRegions(server: MinecraftServer) {
        val regions = RegionModule.definitions()
        val repeated = regions.groupingBy { it.name.ifBlank { it.id } }.eachCount()
        val names = regions.associate { region ->
            val name = region.name.ifBlank { region.id }
            region.id to if (repeated.getValue(name) == 1) name else "$name (${region.id})"
        }
        val entries = byRegionId.mapNotNull { entry -> names[entry.region]?.let { entry.copy(region = it) } }
        if (entries == current) return
        current = entries
        WagyumonNetwork.broadcast(server, Payload(entries))
    }

    fun clear() { byRegionId = emptyList(); current = emptyList() }

    fun send(player: ServerPlayer) { WagyumonNetwork.send(player, Payload(current)) }

    private fun build(root: JsonObject): List<Entry> {
        val regions = root.getAsJsonObject("regions") ?: return emptyList()
        val out = ArrayList<Entry>()
        for ((regionId, value) in regions.entrySet()) {
            val table = value.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            if (table.get("maxWild")?.asInt == 0) continue
            val spawns = table.getAsJsonArray("spawns") ?: continue
            val rarity = rarities(table, spawns)
            val levels = runCatching { RegionSpawnFormat.stageLevels(table.get("levels"), regionId) }.getOrDefault(emptyList())
            for ((index, element) in spawns.withIndex()) {
                val e = element.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                if (e.get("type")?.asString?.let { it != "pokemon" } == true) continue
                val tokens = e.get("pokemon")?.asString?.trim()?.split(Regex("\\s+")) ?: continue
                val species = tokens.firstOrNull()?.substringAfter(':')?.lowercase()?.takeIf { it.isNotEmpty() } ?: continue
                val habitat = e.get("habitat")?.asString?.lowercase()
                    ?: when (e.get("spawnablePositionType")?.asString) {
                        "submerged" -> "water"; "surface" -> "surface"; "seafloor" -> "seafloor"; "lavafloor" -> "lava"
                        null -> RegionSpawnFormat.autoHabitat(e.get("pokemon").asString)
                        else -> "land"
                    }
                val condition = e.get("condition")?.takeIf { it.isJsonObject }?.asJsonObject
                val weather = e.get("weather")?.let { w -> if (w.isJsonArray) w.asJsonArray.map { it.asString } else listOf(w.asString) }
                    ?.mapNotNull { WeatherType.byId(it)?.id }.orEmpty()
                out += Entry(
                    species = species,
                    form = tokens.drop(1).joinToString(" "),
                    region = regionId,
                    habitat = habitat,
                    level = e.get("level")?.asString ?: RegionSpawnFormat.autoLevel(levels, e.get("pokemon").asString).orEmpty(),
                    bucket = rarity[index] ?: (e.get("bucket")?.asString ?: "common"),
                    time = condition?.get("timeRange")?.let { if (it.isJsonPrimitive) it.asString else it.toString() }.orEmpty(),
                    weather = weather.joinToString(","),
                )
            }
        }
        return out
    }

    /** Cobblemon's default bucket odds (%), used when a region sets no bucketChances. */
    private val DEFAULT_BUCKETS = mapOf("common" to 93.8, "uncommon" to 5.0, "rare" to 1.0, "ultra-rare" to 0.2)

    /**
     * Dex rarity from the real odds instead of the configured bucket alone: an entry's chance is its bucket's chance
     * × its weight share inside that bucket. That chance is compared with an even split over the region's entries
     * (ratio 1 = average): ≥0.8 흔함, ≥0.45 가끔, ≥0.15 드묾, below that 매우 드묾. Boss entries stay boss.
     * Result per spawn index: "<bucket>:<percent>" (percent of a spawn in this region landing on the entry).
     */
    private fun rarities(table: JsonObject, spawns: com.google.gson.JsonArray): Map<Int, String> {
        val chances = runCatching { RegionSpawnFormat.bucketChances(table.get("bucketChances")) }.getOrNull() ?: DEFAULT_BUCKETS
        class Row(val index: Int, val bucket: String, val weight: Double)
        val rows = spawns.mapIndexedNotNull { i, element ->
            val e = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapIndexedNotNull null
            if (e.get("type")?.asString?.let { it != "pokemon" } == true) return@mapIndexedNotNull null
            val weight = runCatching { e.get("weight")?.asDouble }.getOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return@mapIndexedNotNull null
            Row(i, e.get("bucket")?.asString ?: "common", weight)
        }
        if (rows.isEmpty()) return emptyMap()
        val bucketTotals = rows.groupBy { it.bucket }.mapValues { (_, list) -> list.sumOf { it.weight } }
        // Only buckets that actually have entries count, so the odds add up to 100% of real spawns.
        val bucketSum = bucketTotals.keys.sumOf { chances[it] ?: 0.0 }.takeIf { it > 0 } ?: return emptyMap()
        val even = 1.0 / rows.size
        return rows.associate { row ->
            val share = (chances[row.bucket] ?: 0.0) / bucketSum * row.weight / bucketTotals.getValue(row.bucket)
            val ratio = share / even
            val tier = when {
                row.bucket == "boss" -> "boss"
                ratio >= 0.8 -> "common"
                ratio >= 0.45 -> "uncommon"
                ratio >= 0.15 -> "rare"
                else -> "ultra-rare"
            }
            row.index to "$tier:${"%.1f".format(java.util.Locale.ROOT, share * 100)}"
        }
    }
}
