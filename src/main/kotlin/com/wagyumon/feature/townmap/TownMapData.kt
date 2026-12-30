package com.wagyumon.feature.townmap

import com.google.gson.GsonBuilder
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import java.util.UUID

const val MAP_IMAGE_LIMIT = 4 * 1024 * 1024
const val MAP_CHUNK = 16 * 1024
/** Map category shared by the server artwork and the client markers. `id` is the value stored in MapPlace.kind. */
enum class MapKind(val id: String, val label: String, val color: Int) {
    TOWN("town", "마을·도시", 0x4C74E0), MOUNTAIN("mountain", "산", 0xA86B3C),
    FOREST("forest", "숲", 0x3E9A3E), ROUTE("route", "도로·와일드 존", 0xF3CF5B),
    BEACH("beach", "해변", 0xF6EBC4), SEA("sea", "수로·바다", 0x4FA6DA),
    ISLAND("island", "섬", 0x8FD35C), HARBOR("harbor", "항구", 0x268DA3), LANDMARK("landmark", "기타", 0xB596DE);
    companion object {
        fun of(id: String): MapKind? = entries.firstOrNull { it.id == id }
        /** Same keyword rules the region classifier uses when `mapType` is not given. */
        fun guess(name: String): MapKind {
            val n = name.lowercase()
            return when {
                listOf("해변", "beach").any { it in n } -> BEACH
                listOf("수로", "해협", "바다", "sea").any { it in n } -> SEA
                listOf("와일드", "도로", "게이트", "route", "wild").any { it in n } -> ROUTE
                listOf("섬", "제도", "island").any { it in n } -> ISLAND
                listOf("마을", "시티", "도시", "town", "city").any { it in n } -> TOWN
                listOf("숲", "수림", "forest", "woods").any { it in n } -> FOREST
                listOf("산", "봉우리", "고개", "mountain", "mount").any { it in n } -> MOUNTAIN
                else -> LANDMARK
            }
        }
    }
}
/** Normalized map position, independent of the editable region label. */
data class FlightPin(val x: Double, val y: Double)

data class MapPlace(val region: String = "", val name: String = "", val x: Double = 0.5, val y: Double = 0.5,
                    /** Filled by the server from the region; leave out in region.json. */
                    val kind: String = "",
                    /** 마을 분위기 색 `RRGGBB` (서버가 채움, 마을이 아니면 빈 문자열). */
                    val color: String = "",
                    val flightPin: FlightPin? = null, val facilities: String = "", val flightName: String = "", val center: Boolean = false,
                    val parentRegion: String? = null)
data class RailStation(val name: String, val x: Int, val z: Int)
data class RailLine(val name: String, val prefix: String, val color: String,
                    val numbers: Map<String, Int>, val loop: Boolean = false) {
    fun orderedStops(): List<String> = numbers.entries.sortedBy { it.value }.map { it.key }
}

/** Update only the overlay, without opening a map or replacing its image transfer. */
data class RailwayUpdate(val stations: List<RailStation>, val lines: List<RailLine>) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<RailwayUpdate>("town_map_railways")
        private val gson = GsonBuilder().create()
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, RailwayUpdate> {
            override fun decode(buf: RegistryFriendlyByteBuf): RailwayUpdate {
                val update = gson.fromJson(buf.readUtf(262144), RailwayUpdate::class.java)
                TownMapConfig(railStations = update.stations, railLines = update.lines).validate()
                return update
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: RailwayUpdate) {
                buf.writeUtf(gson.toJson(value), 262144)
            }
        }
    }
}

data class TownMapConfig(
    val title: String = "타운맵", val dimension: String = "minecraft:overworld",
    val minX: Double = -2048.0, val maxX: Double = 2048.0,
    val minZ: Double = -2048.0, val maxZ: Double = 2048.0,
    val places: List<MapPlace> = emptyList(),
    val requiredFlyBadges: List<String> = emptyList(),
    val railStations: List<RailStation> = emptyList(),
    val railLines: List<RailLine> = emptyList(),
) {
    fun validate() {
        val stations = railStations.map { it.name }.toSet()
        require(railStations.size <= 256 && stations.size == railStations.size && stations.all { it.isNotBlank() && it.length <= 64 })
        require(railLines.size <= 32 && railLines.all { line ->
            line.name.length in 1..40 && line.prefix.length <= 8 && line.color.matches(Regex("[0-9A-Fa-f]{6}")) &&
                line.numbers.keys.all { it in stations } && line.numbers.values.all { it in 0..9999 } &&
                line.numbers.values.distinct().size == line.numbers.size
        }) { "철도 노선의 역 이름, 역번호 또는 색상을 확인하세요." }
        require(title.isNotBlank() && title.length <= 80 && ResourceLocation.tryParse(dimension) != null)
        require(listOf(minX, maxX, minZ, maxZ).all { it.isFinite() && it in -30000000.0..30000000.0 })
        require(minX < maxX && minZ < maxZ)
        require(places.size <= 256 && places.map { it.region }.distinct().size == places.size)
        require(requiredFlyBadges.size <= 32 && requiredFlyBadges.distinct().size == requiredFlyBadges.size &&
            requiredFlyBadges.all { it.matches(Regex("[a-z0-9_-]{1,48}")) }) { "공중날기 공통 필수 배지 ID를 확인하세요." }
        require(places.all { it.region.matches(Regex("[a-z0-9_./-]{1,64}")) && it.name.length <= 80 &&
            it.x.isFinite() && it.y.isFinite() && it.x in 0.0..1.0 && it.y in 0.0..1.0 &&
            // Unknown kinds from a newer server fall back to the name on the client.
            it.kind.matches(Regex("[a-z]{0,16}")) && it.facilities.length <= 96 && it.flightName.length <= 40 &&
            it.flightPin?.let { pin -> pin.x in 0.0..1.0 && pin.y in 0.0..1.0 } != false })
    }
}

data class TownMapPayload(val token: UUID, val config: TownMapConfig, val visited: Set<String>,
                          val imageSize: Int, val imageWidth: Int, val imageHeight: Int, val hash: String,
                          val flyTargets: Set<String> = emptySet(), val flyReason: String = "",
                          val flyLocks: Map<String, String> = emptyMap(), val editing: Boolean = false) : CustomPacketPayload {
    // Badge and quest restrictions affect travel, not the saved checkpoint.
    fun checkpointActive(region: String) =
        region in flyTargets && region in visited && flyLocks[region] != STEP_REQUIRED

    override fun type() = TYPE
    companion object {
        const val STEP_REQUIRED = "공중날기 체크포인트를 직접 밟아 활성화하세요."
        val TYPE = WagyumonNetwork.type<TownMapPayload>("town_map")
        private val gson = GsonBuilder().create()
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TownMapPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): TownMapPayload {
                val token = buf.readUUID()
                val config = gson.fromJson(buf.readUtf(262144), TownMapConfig::class.java).also { it.validate() }
                val count = buf.readVarInt(); require(count in 0..256)
                val visited = List(count) { buf.readUtf(64) }.toSet()
                val size = buf.readVarInt(); val width = buf.readVarInt(); val height = buf.readVarInt(); val hash = buf.readUtf(64)
                require(size in 0..MAP_IMAGE_LIMIT)
                require(if (size == 0) width == 0 && height == 0 && hash.isEmpty() else
                    width in 1..2048 && height in 1..2048 && hash.matches(Regex("[a-f0-9]{64}")))
                val flyCount = buf.readVarInt(); require(flyCount in 0..256)
                val targets = List(flyCount) { buf.readUtf(64) }.toSet()
                val reason = buf.readUtf(512)
                val lockCount = buf.readVarInt(); require(lockCount in 0..256)
                val locks = buildMap { repeat(lockCount) { put(buf.readUtf(64), buf.readUtf(512)) } }
                return TownMapPayload(token, config, visited, size, width, height, hash, targets, reason, locks, buf.isReadable && buf.readBoolean())
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: TownMapPayload) {
                buf.writeUUID(value.token); buf.writeUtf(gson.toJson(value.config), 262144)
                buf.writeVarInt(value.visited.size); value.visited.forEach { buf.writeUtf(it, 64) }
                buf.writeVarInt(value.imageSize); buf.writeVarInt(value.imageWidth); buf.writeVarInt(value.imageHeight); buf.writeUtf(value.hash, 64)
                buf.writeVarInt(value.flyTargets.size); value.flyTargets.forEach { buf.writeUtf(it, 64) }; buf.writeUtf(value.flyReason, 512)
                buf.writeVarInt(value.flyLocks.size); value.flyLocks.forEach { (id, reason) -> buf.writeUtf(id, 64); buf.writeUtf(reason, 512) }
                if (value.editing) buf.writeBoolean(true)
            }
        }
    }
}
data class TownMapChunk(val token: UUID, val offset: Int, val bytes: ByteArray) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TownMapChunk>("town_map_chunk")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TownMapChunk> {
            override fun decode(buf: RegistryFriendlyByteBuf): TownMapChunk {
                val token = buf.readUUID(); val offset = buf.readVarInt(); val bytes = buf.readByteArray(MAP_CHUNK)
                require(offset in 0 until MAP_IMAGE_LIMIT && bytes.isNotEmpty() && bytes.size <= MAP_IMAGE_LIMIT - offset)
                return TownMapChunk(token, offset, bytes)
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: TownMapChunk) {
                buf.writeUUID(value.token); buf.writeVarInt(value.offset); buf.writeByteArray(value.bytes)
            }
        }
    }
}

/** Admin → server from the town map's edit mode: `move` saves dragged markers, `region`/`settings` open the edit forms. */
data class TownMapEditRequest(val action: String, val region: String = "",
                              val moves: List<Triple<String, Double, Double>> = emptyList(),
                              val terrain: Map<String, String> = emptyMap()) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TownMapEditRequest>("town_map_edit")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TownMapEditRequest> {
            override fun decode(buf: RegistryFriendlyByteBuf): TownMapEditRequest {
                val action = buf.readUtf(16); val region = buf.readUtf(64)
                val count = buf.readVarInt(); require(count in 0..256)
                val moves = List(count) { Triple(buf.readUtf(64), buf.readDouble(), buf.readDouble()) }
                val terrain = mutableMapOf<String, String>()
                if (action == "paint") {
                    val size = buf.readVarInt()
                    require(size in 1..256)
                    repeat(size) { terrain[buf.readUtf(64)] = buf.readUtf(16) }
                }
                return TownMapEditRequest(action, region, moves, terrain)
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: TownMapEditRequest) {
                require(value.moves.size <= 256)
                buf.writeUtf(value.action, 16); buf.writeUtf(value.region, 64)
                buf.writeVarInt(value.moves.size)
                value.moves.forEach { (id, x, y) -> buf.writeUtf(id, 64); buf.writeDouble(x); buf.writeDouble(y) }
                if (value.action == "paint") {
                    require(value.terrain.size in 1..256)
                    buf.writeVarInt(value.terrain.size)
                    value.terrain.forEach { (id, kind) -> buf.writeUtf(id, 64); buf.writeUtf(kind, 16) }
                }
            }
        }
    }
}
