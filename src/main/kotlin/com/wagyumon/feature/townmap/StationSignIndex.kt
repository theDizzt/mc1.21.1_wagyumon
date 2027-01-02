package com.wagyumon.feature.townmap

import com.wagyumon.feature.station.StationLine

import com.wagyumon.Wagyumon
import com.wagyumon.feature.station.StationSignEntity
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.visitors.CollectFields
import net.minecraft.nbt.visitors.FieldSelector
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.ChunkPos
import java.util.concurrent.CompletableFuture
import kotlin.math.floor
import kotlin.math.roundToInt

/** Scan saved block entities without generating terrain. Loaded chunks always win over disk. */
internal object StationSignIndex {
    private data class Stop(val name: String, val x: Int, val z: Int, val prefix: String,
                            val number: Int, val color: String, val line: String, val entrance: Boolean)
    private val code = Regex("([A-Za-z]{0,8})[ -]?([0-9]{1,4})")
    private val known = mutableMapOf<ChunkPos, List<Stop>>()
    private val touched = mutableSetOf<ChunkPos>()
    private val pending = mutableMapOf<ChunkPos, CompletableFuture<List<Stop>>>()
    private val queue = ArrayDeque<ChunkPos>()
    private var area = emptyList<Any>()
    private var indexed = false
    private var hadSigns = false
    var failed = false
        private set
    val busy get() = queue.isNotEmpty() || pending.isNotEmpty()

    fun register() {
        ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.register { entity, level ->
            if (entity is StationSignEntity && level.dimension().location().toString() == area.firstOrNull())
                touched.add(ChunkPos(entity.blockPos))
        }
    }

    fun clear() {
        known.clear(); touched.clear(); pending.clear(); queue.clear()
        area = emptyList(); indexed = false; hadSigns = false; failed = false
    }

    private fun parse(tag: CompoundTag): List<Stop> {
        val station = tag.getCompound("Station1")
        val name = station.getString("Name").trim().take(40)
        val number = station.getString("Number").trim()
        if (name.isEmpty() || (name == "부전" && number == "K001") || (name == "지축" && number == "319"))
            return emptyList()
        // Older signs did not persist their block variant.
        val entrance = if (tag.contains("Entrance")) tag.getBoolean("Entrance") else
            tag.getCompound("Station0").getString("Number") == "K000" || tag.contains("Route0")
        return buildList {
            fun route(value: CompoundTag, line: String) {
                val match = code.matchEntire(value.getString("Number").trim()) ?: return
                val prefix = match.groupValues[1].ifEmpty {
                    StationLine.find("", line)?.prefix ?: line.takeIf { it.matches(Regex("[A-Za-z]{1,8}")) }.orEmpty()
                }
                if (prefix.isBlank() && (line.isBlank() || line == "1호선")) return
                add(Stop(name, tag.getInt("x"), tag.getInt("z"), prefix.uppercase(),
                    match.groupValues[2].toInt(), "%06X".format(value.getInt("Color") and 0xFFFFFF),
                    line.trim().take(40), entrance))
            }
            route(station, tag.getString("Line"))
            for (i in 0 until StationSignEntity.MAX_ROUTES - 1) {
                val extra = tag.getCompound("Route$i")
                if (!extra.isEmpty) route(extra, extra.getString("Line"))
            }
        }
    }

    private fun live(level: ServerLevel, pos: ChunkPos): List<Stop>? {
        val chunk = level.chunkSource.getChunkNow(pos.x, pos.z) ?: return null
        return chunk.blockEntities.values.filterIsInstance<StationSignEntity>().flatMap { entity ->
            parse(entity.saveWithFullMetadata(level.registryAccess()))
        }
    }

    private fun record(pos: ChunkPos, stops: List<Stop>) {
        if (stops.isEmpty()) known.remove(pos) else known[pos] = stops
    }

    fun start(level: ServerLevel, map: TownMapConfig) {
        val bounds = listOf(map.dimension, map.minX, map.maxX, map.minZ, map.maxZ)
        if (area != bounds) { clear(); area = bounds }
        fun chunk(value: Double) = floor(value / 16).toInt()
        val xs = chunk(map.minX)..chunk(map.maxX)
        val zs = chunk(map.minZ)..chunk(map.maxZ)
        if (!indexed && !busy) {
            if (xs.count().toLong() * zs.count() > 262144) {
                Wagyumon.LOGGER.warn("역명판 조회 범위 초과: {}", bounds)
                failed = true
                return
            }
            failed = false
            for (x in xs) for (z in zs) queue.addLast(ChunkPos(x, z))
        }
        val refresh = (touched + known.keys + map.railStations.map { ChunkPos(it.x shr 4, it.z shr 4) })
        touched.clear()
        for (pos in refresh) {
            if (pos.x !in xs || pos.z !in zs) continue
            val loaded = live(level, pos)
            if (loaded != null) record(pos, loaded)
            else if (pos !in pending) queue.addFirst(pos)
        }
    }

    fun step(level: ServerLevel): Boolean {
        if (!busy) return false
        val source = level.chunkSource
        val iterator = pending.iterator()
        while (iterator.hasNext()) {
            val (pos, task) = iterator.next()
            if (!task.isDone) continue
            iterator.remove()
            try {
                record(pos, live(level, pos) ?: task.join())
            } catch (e: Exception) {
                if (!failed) Wagyumon.LOGGER.warn("역명판 청크 읽기 실패: {}", pos, e)
                failed = true
            }
        }
        var budget = 96
        while (queue.isNotEmpty() && pending.size < 96 && budget-- > 0) {
            val pos = queue.removeFirst()
            if (pos in pending) continue
            val loaded = live(level, pos)
            if (loaded != null) { record(pos, loaded); continue }
            val fields = CollectFields(FieldSelector(ListTag.TYPE, "block_entities"))
            pending[pos] = source.chunkMap.chunkScanner().scanChunk(pos, fields).thenApply {
                val root = fields.result as? CompoundTag ?: return@thenApply emptyList<Stop>()
                root.getList("block_entities", 10).filterIsInstance<CompoundTag>()
                    .filter { it.getString("id") == "wagyumon:station_sign" }.flatMap(::parse)
            }
        }
        if (busy) return false
        indexed = !failed
        return true
    }

    fun status() = when {
        failed -> "역명판 조회 실패 · 서버 로그 확인"
        busy -> "역명판 조회 중 · 완료 시 자동 반영"
        else -> "역명판 갱신 완료"
    }

    fun apply(map: TownMapConfig): TownMapConfig {
        val stops = known.values.flatten().filter { it.x.toDouble() in map.minX..map.maxX && it.z.toDouble() in map.minZ..map.maxZ }
        if (stops.isEmpty() && !hadSigns) return map
        val groups = stops.groupBy { it.prefix.ifEmpty { it.line } }
        val lines = groups.toSortedMap().map { (key, entries) ->
            val first = entries.first()
            val old = map.railLines.find { if (first.prefix.isEmpty()) it.name == key else it.prefix.equals(key, true) }
            val preferred = entries.filter { it.entrance }.ifEmpty { entries }
            fun common(values: List<String>) = values.groupingBy { it }.eachCount().toSortedMap().maxBy { it.value }.key
            val names = preferred.map { it.line }.filter { it.isNotBlank() && it != "1호선" && it != first.prefix }
            val name = if (names.isEmpty()) old?.name ?: StationLine.find(first.prefix, "")?.title ?: key else common(names)
            val numbers = sortedMapOf<String, Int>()
            for ((station, signs) in entries.groupBy { it.name }.toSortedMap()) {
                val choices = signs.filter { it.entrance }.ifEmpty { signs }
                val counts = choices.groupingBy { it.number }.eachCount()
                val highest = counts.values.max()
                val number = counts.filterValues { it == highest }.keys.singleOrNull()
                    ?: old?.numbers?.get(station)?.takeUnless { configured ->
                        entries.any { it.name != station && it.number == configured }
                    }
                if (number == null) {
                    Wagyumon.LOGGER.warn("{} {} 역번호 불일치 · 해당 노선만 제외: {}", name, station,
                        choices.joinToString { "${it.prefix}${it.number} (X ${it.x}, Z ${it.z})" })
                    continue
                }
                numbers[station] = number
            }
            require(numbers.values.distinct().size == numbers.size) { "$name 역번호 중복: $numbers" }
            RailLine(name, first.prefix, common(preferred.map { it.color }), numbers, old?.loop ?: (name == "순환선"))
        }
        val stations = stops.groupBy { it.name }.toSortedMap().map { (name, signs) ->
            val points = signs.filter { it.entrance }.ifEmpty { signs }.distinctBy { it.x to it.z }
            RailStation(name, points.map { it.x }.average().roundToInt(), points.map { it.z }.average().roundToInt())
        }
        return map.copy(railStations = stations, railLines = lines.sortedBy { StationLine.order(it.prefix, it.name) }).also {
            it.validate()
            hadSigns = true
        }
    }
}
