package com.wagyumon.feature.spawn

import com.cobblemon.mod.common.api.spawning.CobblemonSpawnPools
import com.cobblemon.mod.common.api.spawning.SpawnSet
import com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail
import com.cobblemon.mod.common.api.spawning.detail.SpawnDetail
import com.cobblemon.mod.common.api.spawning.influence.SpawningInfluence
import com.cobblemon.mod.common.api.spawning.position.SpawnablePosition
import com.cobblemon.mod.common.api.spawning.spawner.PlayerSpawnerFactory
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.SpawnPopulationAccess
import net.minecraft.server.level.ServerPlayer
import com.wagyumon.core.Messages
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.chat.Component
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.feature.region.RegionDefinition
import com.wagyumon.feature.region.RegionIndex
import com.wagyumon.feature.region.RegionModule
import com.wagyumon.feature.weather.RegionWeatherModule
import com.wagyumon.feature.weather.WeatherType
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.server.MinecraftServer
import java.nio.file.Files
import java.util.Collections
import java.util.IdentityHashMap

/**
 * 영역별 야생 포켓몬 스폰 (육상/수중/공중). 설정: config/wagyumon/region_spawns.json, 설명: docs/REGION_SPAWNS.md
 *
 * Cobblemon 의 플레이어 스포너에 [Influence] 하나를 붙여서
 * - 영역 안의 스폰 위치에 그 영역의 스폰 항목을 끼워 넣고 ([SpawningInfluence.injectSpawns])
 * - `replaceDefault` 인 영역에서는 Cobblemon/다른 모드의 야생 포켓몬 스폰을 막는다 ([SpawningInfluence.affectSpawnable]).
 * 스폰 풀 자체는 건드리지 않으므로 /reload 로 Cobblemon 데이터가 다시 읽혀도 영향이 없다.
 * 낚시는 플레이어 스포너가 아니라서 바뀌지 않는다.
 */
object RegionSpawnModule : WagyumonModule {
    override val id = "region_spawns"

    private class Table(val regionId: String, val replaceDefault: Boolean, val details: List<SpawnDetail>, val weather: Map<SpawnDetail, Set<WeatherType>>, val air: Set<SpawnDetail>, val airHeights: IntRange, val bucketChances: Map<String, Double>?, val maxWild: Int, val interval: Int, val distribution: Distribution,
                        /** Cobblemon JSON of each detail (same order), for the admin view: level, timeRange. */
                        val raw: List<JsonObject> = emptyList(), val target: Int = 0, val outbreak: Outbreak? = null) {
        val targets = if (outbreak == null) emptyList() else details.filterIndexed { i, _ ->
            raw[i]["pokemon"].asString == outbreak.pokemon
        }
        fun active(now: Long) = outbreak?.takeIf { maxWild != 0 && targets.isNotEmpty() && it.endAt(now) != null }
    }
    private class Snapshot(val enabled: Boolean, val tables: Map<String, Table>, val ours: Set<SpawnDetail>, val blockDefaultSpawns: Boolean = true,
                           val excludedGround: GroundFilter = GroundFilter.DEFAULT)

    /**
     * Ground that land Pokémon must not spawn on: leaves (tree tops), walls/fences/gates (taller than a block, so
     * Cobblemon still counts their top as floor), barriers, plus `excludedGround` from region_spawns.json.
     * Any block whose collision reaches above a full block is excluded too, which covers modded walls.
     */
    internal class GroundFilter(val blocks: Set<net.minecraft.world.level.block.Block>,
                                val tags: List<net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block>>) {
        fun excludes(position: SpawnablePosition): Boolean {
            val floored = position as? com.cobblemon.mod.common.api.spawning.position.FlooredSpawnablePosition ?: return false
            if (position !is com.cobblemon.mod.common.api.spawning.position.GroundedSpawnablePosition) return false
            val state = floored.baseBlock
            if (state.block in blocks || tags.any { state.`is`(it) }) return true
            val below = position.position.below()
            val shape = state.getCollisionShape(position.world, below)
            return !shape.isEmpty && shape.max(net.minecraft.core.Direction.Axis.Y) > 1.0
        }
        companion object {
            private val BASE_TAGS = listOf(net.minecraft.tags.BlockTags.LEAVES, net.minecraft.tags.BlockTags.WALLS,
                net.minecraft.tags.BlockTags.FENCES, net.minecraft.tags.BlockTags.FENCE_GATES)
            val DEFAULT = GroundFilter(setOf(net.minecraft.world.level.block.Blocks.BARRIER), BASE_TAGS)
            fun of(ids: List<String>): GroundFilter {
                val blocks = DEFAULT.blocks.toMutableSet()
                val tags = BASE_TAGS.toMutableList()
                ids.forEachIndexed { i, id ->
                    if (id.startsWith("#")) {
                        tags += net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK,
                            net.minecraft.resources.ResourceLocation.parse(id.substring(1)))
                    } else {
                        val key = net.minecraft.resources.ResourceLocation.parse(id)
                        val block = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(key).orElse(null)
                        requireNotNull(block) { "excludedGround[$i]: 없는 블록 '$id'" }
                        blocks += block
                    }
                }
                return GroundFilter(blocks, tags)
            }
        }
    }

    @Volatile private var snapshot = Snapshot(false, emptyMap(), emptySet())
    /** Regions that own a table, cached per region-list instance (the list is replaced on every region reload). */
    @Volatile private var spawnRegions: Pair<List<RegionDefinition>, RegionIndex> = emptyList<RegionDefinition>() to RegionIndex.EMPTY
    /**
     * Cobblemon asks about one spawn position several times in a row (affectAction, injectSpawns, the
     * default-spawn filter, bucket odds); the last answer per thread is reused while position and config match.
     */
    private class LastTable(val world: java.lang.ref.WeakReference<Any>, val x: Int, val y: Int, val z: Int, val snapshot: Snapshot, val index: RegionIndex, val table: Table?)
    private val lastTable = ThreadLocal<LastTable?>()

    val path get() = ConfigManager.configDir.resolve("region_spawns.json")
    internal fun managedRegionsAt(entity: com.cobblemon.mod.common.entity.pokemon.PokemonEntity): Set<String> {
        val current = snapshot
        if (!current.enabled) return emptySet()
        return orderedSpawnRegions(current).all(entity.level().dimension().location().toString(),
            entity.x, entity.y, entity.z, entity.boundingBox).mapTo(mutableSetOf()) { it.id }
    }

    internal fun managedRegionIds(): Set<String> = if (snapshot.enabled)
        snapshot.tables.keys.intersect(RegionModule.definitions().map { it.id }.toSet()) else emptySet()
    internal fun outbreakCount() = live.size
    internal fun populationStatus(id: String): String {
        val table = snapshot.tables[id]
        val active = snapshot.enabled && RegionModule.definitions().any { it.id == id }
        val target = table?.target?.takeIf { it > 0 }?.toString() ?: "꺼짐"
        return "${if (active && table != null) "활성" else "미적용/비활성"} · 보충 $target · " + SpawnPopulation.status(id, table?.maxWild ?: -1, table?.interval ?: 0)
    }

    override fun onInitialize() {
        WagyumonNetwork.s2c(OutbreakPayload.TYPE, OutbreakPayload.CODEC)
        SpawnEditorGui.register()
        AirSpawns.register()
        SpawnPopulation.register()
        WildBoss.register()
        com.wagyumon.feature.region.RegionEvents.CHANGE.register { player, previous, current ->
            for (region in current) if (previous.none { it.id == region.id }) {
                live[region.id]?.let { notifyOutbreak(player, it) }
            }
            val config = snapshot
            if (config.enabled && player.isAlive && !player.isSpectator && current.any { region ->
                    val table = config.tables[region.id]
                    table != null && table.details.isNotEmpty() && table.maxWild != 0 &&
                        previous.none { it.id == region.id } && SpawnPopulation.remaining(region.id, table.interval) == 0
                }) {
                com.wagyumon.compat.cobblemon.SpawnPopulationAccess.requestSpawnAttempt(player)
            }
        }
        DexHabitats.register()
        // Builders run when a player's spawner is created (on join), so register once at startup.
        PlayerSpawnerFactory.influenceBuilders.add { _ -> Influence }
    }

    private data class Anchor(val region: String, val x: Double, val z: Double)
    private val anchors = mutableMapOf<java.util.UUID, Anchor>()
    private val attempted = mutableMapOf<String, Int>()
    private var cursor = 0

    internal fun monitor(id: String, player: ServerPlayer): JsonObject {
        val table = snapshot.tables[id]
        return SpawnPopulation.monitor(id, table?.distribution ?: Distribution(), table?.maxWild ?: 0,
            table?.target ?: 0, player)
    }

    @JvmStatic fun protectFromAging(entity: com.cobblemon.mod.common.entity.pokemon.PokemonEntity): Boolean {
        val config = snapshot
        if (!config.enabled || entity.level().isClientSide || !SpawnPopulationAccess.wild(entity)) return false
        val region = orderedSpawnRegions(config).first(entity.level().dimension().location().toString(),
            entity.x, entity.y, entity.z, entity.boundingBox) ?: return false
        val table = config.tables[region.id] ?: return false
        if (table.target == 0 || table.details.isEmpty() || table.maxWild == 0) return false
        return !SpawnPopulationAccess.removable(entity) || SpawnPopulation.nearPlayer(region.id, entity)
    }

    private fun refill(server: MinecraftServer, config: Snapshot) {
        val tick = server.tickCount
        if (tick % 10 != 0 || server.averageTickTimeNanos >= 45_000_000L) return
        val settings = com.cobblemon.mod.common.Cobblemon.config
        if (!settings.enableSpawning || settings.maximumSpawnsPerPass < 1 ||
            config.tables.values.none { it.target > 0 }) return
        val players = server.playerList.players
        if (players.isEmpty()) return
        for (i in players.indices) {
            cursor %= players.size
            val player = players[cursor++]
            if (!player.isAlive || player.isSpectator || player.level().dimension().location() in settings.worldSpawningBlocklist ||
                !player.serverLevel().gameRules.getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING)) continue
            val region = orderedSpawnRegions(config).first(player.level().dimension().location().toString(),
                player.x, player.y, player.z, player.boundingBox) ?: continue
            val id = region.id
            val table = config.tables[id] ?: continue
            if (table.target == 0 || table.maxWild == 0 || table.details.none { it.bucket == "common" } ||
                (table.bucketChances?.let { (it["common"] ?: 0.0) <= 0 } == true) ||
                attempted[id]?.let { tick - it < 40 } == true || SpawnPopulation.remaining(id, table.interval) > 0) continue
            val nearby = SpawnPopulation.refillMembers(id, table.maxWild, table.target, player) ?: continue
            attempted[id] = tick
            runCatching {
                val action = SpawnPopulationAccess.candidate(player) { zone ->
                    val center = zone.getCenter()
                    if (!zone.world.hasChunksAt(zone.baseX - 1, zone.baseZ - 1, zone.baseX + zone.length, zone.baseZ + zone.width) ||
                        !region.contains(zone.world.dimension().location().toString(), center.x, center.y, center.z,
                            net.minecraft.world.phys.AABB.ofSize(center, 0.6, 1.8, 0.6))) Int.MAX_VALUE
                    else nearby.count { it.distanceToSqr(center) < 16.0 * 16.0 }
                }
                when {
                    action == null -> SpawnPopulation.record(id, "보충 후보 없음")
                    action.detail.bucket != "common" -> SpawnPopulation.record(id, "보충 희귀 등급 제외")
                    tableAt(action.spawnablePosition) !== table || action.detail !in table.details ->
                        SpawnPopulation.record(id, "보충 영역 경계 제외")
                    nearby.any { it.blockPosition().closerThan(action.spawnablePosition.position, 5.0) } ->
                        SpawnPopulation.record(id, "보충 근거리 밀집")
                    else -> {
                        SpawnPopulation.record(id, "보충 시도")
                        val result = action.complete()
                        SpawnPopulation.record(id, if (result == null) "보충 생성 취소" else "보충 완료")
                    }
                }
            }.onFailure {
                Wagyumon.LOGGER.warn("영역 {} 자동 보충 실패", id, it)
                SpawnPopulation.record(id, "보충 오류")
            }
            return
        }
    }

    private var live = emptyMap<String, OutbreakInfo>()

    private fun notifyOutbreak(player: ServerPlayer, info: OutbreakInfo) {
        val remaining = info.end - Outbreak.now()
        if (remaining <= 0) return
        val region = RegionModule.definitions().firstOrNull { it.id == info.region } ?: return
        player.displayClientMessage(Component.literal("§6[대량발생] §f${region.name} · ")
            .append(Component.translatable("cobblemon.species.${info.species}.name"))
            .append(" §e${(remaining + 59) / 60}분 남음"), false)
    }

    private fun refreshOutbreaks(server: MinecraftServer) {
        val now = Outbreak.now()
        val config = snapshot
        val next = if (!config.enabled) emptyMap() else RegionModule.definitions().mapNotNull { region ->
            val event = config.tables[region.id]?.active(now) ?: return@mapNotNull null
            region.id to OutbreakInfo(region.id, event.species, event.endAt(now)!!, event.chance)
        }.toMap()
        if (next == live) return
        val old = live
        live = next
        WagyumonNetwork.broadcast(server, OutbreakPayload(now, next.values.toList()))
        for (player in server.playerList.players) for (region in RegionModule.current(player)) {
            val info = next[region.id]
            if (info == old[region.id]) continue
            if (info != null) notifyOutbreak(player, info)
            else player.displayClientMessage(Component.literal("§6[대량발생] §f${region.name}에서 대량발생이 끝났습니다."), false)
        }
    }

    override fun onServerTick(server: MinecraftServer) {
        if (server.tickCount % 20 == 0) refreshOutbreaks(server)
        val config = snapshot
        if (!config.enabled) return
        refill(server, config)
        for (player in server.playerList.players) {
            // Spread the more expensive population checks across two seconds.
            if ((server.tickCount + player.id) % 40 != 0) continue
            val id = player.uuid
            val region = RegionModule.current(player).firstOrNull { it.id in config.tables }
            if (region == null || !player.isAlive || player.isSpectator || region.footprintArea < WideSpawn.MIN_AREA) {
                anchors.remove(id)
                continue
            }
            val previous = anchors[id]
            val entered = previous == null || previous.region != region.id
            if (!entered && !WideSpawn.moved(player.x - previous.x, player.z - previous.z)) continue
            anchors[id] = Anchor(region.id, player.x, player.z)
            if (entered) continue // RegionEvents.CHANGE already requests the first attempt.
            val table = config.tables.getValue(region.id)
            if (table.target == 0 && table.details.isNotEmpty() && table.maxWild != 0 &&
                SpawnPopulation.remaining(region.id, table.interval) == 0 &&
                SpawnPopulation.sparseAround(region.id, table.maxWild, player)) {
                com.wagyumon.compat.cobblemon.SpawnPopulationAccess.requestSpawnAttempt(player)
            }
        }
    }
    override fun onPlayerLeave(player: net.minecraft.server.level.ServerPlayer) { anchors.remove(player.uuid) }
    override fun onServerStarted(server: MinecraftServer) { reload(server) }
    override fun onReload() { Wagyumon.server?.let { reload(it) } }
    override fun onServerStopping(server: MinecraftServer) { live = emptyMap(); anchors.clear(); attempted.clear(); snapshot = Snapshot(false, emptyMap(), emptySet()); DexHabitats.clear() }
    override fun onDisabled() {
        live = emptyMap()
        Wagyumon.server?.let { WagyumonNetwork.broadcast(it, OutbreakPayload(Outbreak.now(), emptyList())) }
        anchors.clear()
        snapshot = Snapshot(false, emptyMap(), emptySet())
        Wagyumon.server?.let { DexHabitats.update(it, JsonObject(), false) } ?: DexHabitats.clear()
    }
    /** 도감 서식지 탭 데이터 */
    override fun onPlayerJoin(player: ServerPlayer) {
        DexHabitats.send(player)
        WagyumonNetwork.send(player, OutbreakPayload(Outbreak.now(), live.values.toList()))
    }

    /** 파일 전체가 올바를 때만 바꾼다. 실패하면 기존 설정을 유지하고 이유를 돌려준다. */
    fun reload(server: MinecraftServer): String? {
        var root: JsonObject? = null
        val next = try {
            prepare(server, readJson().also { root = it })
        } catch (e: Exception) {
            Wagyumon.LOGGER.error("region_spawns.json 로드 실패: 기존 스폰 설정 유지", e)
            return e.message ?: e.javaClass.simpleName
        }
        snapshot = next
        refreshOutbreaks(server)
        attempted.clear()
        spawnRegions = emptyList<RegionDefinition>() to RegionIndex.EMPTY
        overlaps().filter { it.tie }.forEach {
            Wagyumon.LOGGER.warn("region_spawns: {} 와 {} 의 범위가 겹치고 우선순위({})가 같습니다. 더 작은 영역 {} 의 스폰을 씁니다.",
                it.winner.id, it.loser.id, it.winner.priority, it.winner.id)
        }
        root?.let { DexHabitats.update(server, it, next.enabled) }
        val known = RegionModule.definitions().map { it.id }.toSet()
        val unknown = next.tables.keys - known
        if (unknown.isNotEmpty()) Wagyumon.LOGGER.warn("region_spawns.json: region.json 에 없는(또는 비활성) 영역 {}", unknown)
        Wagyumon.LOGGER.info("영역 스폰 {}개 영역 / {}개 항목 로드 (활성: {})",
            next.tables.size, next.tables.values.sumOf { it.details.size }, next.enabled)
        return null
    }

    internal fun readJson(): JsonObject {
        Files.createDirectories(path.parent)
        if (!Files.exists(path)) {
            val stream = checkNotNull(javaClass.getResourceAsStream("/data/wagyumon/defaults/region_spawns.json"))
            stream.use { Files.copy(it, path) }
        }
        require(Files.size(path) <= 8 * 1024 * 1024) { "$path exceeds 8 MiB" }
        val root = Files.newBufferedReader(path).use { JsonParser.parseReader(it) }
        require(root.isJsonObject) { "region_spawns.json must contain an object" }
        return root.asJsonObject
    }

    internal fun validate(server: MinecraftServer, root: JsonObject) { prepare(server, root) }

    private fun prepare(server: MinecraftServer, root: JsonObject): Snapshot {
        val parsed = RegionSpawnFormat.parse(root)

        // Let Cobblemon's own deserializer build the details so presets, conditions and
        // weight multipliers behave exactly like datapack spawn files.
        val pool = CobblemonSpawnPools.WORLD_SPAWN_POOL
        val ours = Collections.newSetFromMap(IdentityHashMap<SpawnDetail, Boolean>())
        val tables = parsed.tables.associate { raw ->
            val set = JsonObject().apply {
                addProperty("enabled", true)
                add("spawns", JsonArray().also { array -> raw.spawns.forEach { array.add(it.json) } })
            }
            val details = pool.gson.fromJson(set, SpawnSet::class.java).spawns
            details.forEachIndexed { index, detail ->
                require(detail.isValid()) { "${raw.regionId}.spawns[$index] (${detail.id}): 존재하지 않는 포켓몬이거나 잘못된 항목입니다" }
                // Without a level Cobblemon derives one from nearby parties and can build an empty range (crash 2026-12-12).
                require((detail as? PokemonSpawnDetail)?.levelRange != null) {
                    "${raw.regionId}.spawns[$index] (${detail.id}): 레벨이 없습니다 — 항목 level 또는 영역 levels 를 지정하세요" }
                detail.onServerLoad(server)
            }
            ours += details
            val weather = IdentityHashMap<SpawnDetail, Set<WeatherType>>()
            details.forEachIndexed { index, detail -> raw.spawns[index].weather.takeIf { it.isNotEmpty() }?.let { weather[detail] = it } }
            val air = details.filterIndexed { index, _ -> raw.spawns[index].air }.toSet()
            raw.regionId to Table(raw.regionId, raw.replaceDefault, details, weather, air, raw.airMinHeight..raw.airMaxHeight, raw.bucketChances, raw.maxWild, raw.spawnIntervalSeconds, raw.distribution,
                raw.spawns.map { it.json }, raw.targetWild,
                root.getAsJsonObject("regions").getAsJsonObject(raw.regionId).getAsJsonObject("outbreak")?.let { Outbreak.read(it) })
        }
        require(tables.values.count { it.outbreak != null } <= 256) { "대량발생 설정은 최대 256개입니다." }
        return Snapshot(parsed.enabled && ModuleManager.isEnabled(this), tables, ours, parsed.blockDefaultSpawns,
            GroundFilter.of(parsed.excludedGround))
    }

    // ------------------------------------------------------------------ 겹친 영역의 적용 순서

    /**
     * 스폰 표가 있는 영역의 적용 순서. 한 위치에 여러 영역이 겹치면 앞의 것 하나만 적용된다 (표를 합치지 않음).
     * 1. 우선순위(`priority`)가 높은 영역
     * 2. 같으면 더 작은 영역 (큰 영역 안의 작은 구역이 그 자리를 덮어씀)
     * 3. 그래도 같으면 영역 ID 사전순
     */
    private val spawnOrder: Comparator<RegionDefinition> =
        compareByDescending<RegionDefinition> { it.priority }.thenBy { size(it) }.thenBy { it.id }

    /** 영역 크기: 모양별 바닥 넓이 × 높이의 합 (겹친 모양은 중복 계산, 순서 결정용). */
    private fun size(region: RegionDefinition): Double = region.shapes.sumOf { shape ->
        if (shape.type == "cuboid" && shape.min.size == 3 && shape.max.size == 3)
            (shape.max[0] - shape.min[0]) * (shape.max[1] - shape.min[1]) * (shape.max[2] - shape.min[2])
        else {
            val pts = shape.points
            val area = kotlin.math.abs(pts.indices.sumOf { i -> val a = pts[i]; val b = pts[(i + 1) % pts.size]; a[0] * b[1] - b[0] * a[1] }) / 2.0
            area * (shape.maxY - shape.minY)
        }
    }

    /** 표가 있는 활성 영역, 적용 순서대로. */
    private fun orderedSpawnRegions(current: Snapshot): RegionIndex {
        val all = RegionModule.definitions()
        var cached = spawnRegions
        if (cached.first !== all) {
            cached = all to RegionIndex(all.filter { it.id in current.tables }.sortedWith(spawnOrder))
            spawnRegions = cached
        }
        return cached.second
    }

    /** 블록 [x],[y],[z] 에 서 있는 포켓몬 크기로 본, 이 위치를 덮는 스폰 영역들 (적용 순서, 첫 번째가 적용됨). */
    private fun spawnRegionsAt(current: Snapshot, dimension: String, x: Int, y: Int, z: Int): List<RegionDefinition> {
        val box = net.minecraft.world.phys.AABB(x + 0.2, y.toDouble(), z + 0.2, x + 0.8, y + 1.8, z + 0.8)
        return orderedSpawnRegions(current).all(dimension, x + 0.5, y.toDouble(), z + 0.5, box)
    }

    /** 이 위치에 적용되는 표: [spawnOrder] 로 첫 번째 영역의 표. */
    private fun tableAt(position: SpawnablePosition): Table? {
        val current = snapshot
        if (!current.enabled || current.tables.isEmpty()) return null
        val index = orderedSpawnRegions(current)
        if (index.isEmpty()) return null
        val pos = position.position
        val world = position.world
        lastTable.get()?.let { last ->
            if (last.world.get() === world && last.x == pos.x && last.y == pos.y && last.z == pos.z && last.snapshot === current && last.index === index) return last.table
        }
        val box = net.minecraft.world.phys.AABB(pos.x + 0.2, pos.y.toDouble(), pos.z + 0.2, pos.x + 0.8, pos.y + 1.8, pos.z + 0.8)
        val region = index.first(world.dimension().location().toString(), pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5, box)
        val table = region?.let { current.tables[it.id] }
        lastTable.set(LastTable(java.lang.ref.WeakReference<Any>(world), pos.x, pos.y, pos.z, current, index, table))
        return table
    }

    /** 범위(외곽 상자 기준)가 겹치는 스폰 영역 쌍. [tie]: 우선순위가 같아 크기로 정해진 경우. */
    internal class Overlap(val winner: RegionDefinition, val loser: RegionDefinition, val tie: Boolean)

    private fun bounds(region: RegionDefinition): net.minecraft.world.phys.AABB? = region.shapes.mapNotNull { shape ->
        if (shape.type == "cuboid" && shape.min.size == 3 && shape.max.size == 3)
            net.minecraft.world.phys.AABB(shape.min[0], shape.min[1], shape.min[2], shape.max[0], shape.max[1], shape.max[2])
        else if (shape.points.isNotEmpty())
            net.minecraft.world.phys.AABB(shape.points.minOf { it[0] }, shape.minY, shape.points.minOf { it[1] },
                shape.points.maxOf { it[0] }, shape.maxY, shape.points.maxOf { it[1] })
        else null
    }.reduceOrNull { a, b -> a.minmax(b) }

    internal fun overlaps(): List<Overlap> {
        val current = snapshot
        val regions = RegionModule.definitions().filter { it.id in current.tables }.sortedWith(spawnOrder)
        val boxes = regions.associateWith { bounds(it) }
        val result = mutableListOf<Overlap>()
        for (i in regions.indices) for (j in i + 1 until regions.size) {
            val a = regions[i]; val b = regions[j]
            val boxA = boxes[a] ?: continue; val boxB = boxes[b] ?: continue
            if (a.dimension == b.dimension && boxA.intersects(boxB)) result += Overlap(a, b, a.priority == b.priority)
        }
        return result
    }

    /** 영역 날씨, 없으면 월드 날씨 (맑음/비/뇌우). */
    private fun currentWeather(position: SpawnablePosition): WeatherType =
        RegionWeatherModule.weatherAt(position) ?: when {
            position.world.isThundering -> WeatherType.THUNDER
            position.world.isRaining -> WeatherType.RAIN
            else -> WeatherType.CLEAR
        }

    private object Influence : SpawningInfluence {
        override fun affectAction(action: com.cobblemon.mod.common.api.spawning.detail.SpawnAction<*>) {
            AirSpawns.clear(action.spawnablePosition)
            SpawnPopulation.prepare(action.spawnablePosition, null)
            val table = tableAt(action.spawnablePosition) ?: return
            if (action.detail in table.details) SpawnPopulation.prepare(action.spawnablePosition, table.regionId, table.maxWild, table.interval, table.distribution,
                table.outbreak?.takeIf { action.detail in table.targets }, action.detail.bucket == "boss")
            if (action.detail in table.air) AirSpawns.prepare(action.spawnablePosition, table.regionId, table.airHeights)
        }
        override fun injectSpawns(bucket: String, spawnablePosition: SpawnablePosition): List<SpawnDetail> {
            val table = tableAt(spawnablePosition) ?: return emptyList()
            // Cobblemon does not re-check injected details, so apply type/condition checks here.
            val weather by lazy { currentWeather(spawnablePosition) }
            val candidates = table.details.filter {
                (table.bucketChances != null || it.bucket == bucket) &&
                    it.spawnablePositionType.clazz.isInstance(spawnablePosition) &&
                    (table.weather[it]?.contains(weather) ?: true) &&
                    groundOk(table, it, spawnablePosition) &&
                    it.isSatisfiedBy(spawnablePosition)
            }
            if (candidates.isEmpty()) SpawnPopulation.note(table.regionId, "$bucket 후보 없음 (서식지·시간·날씨·목록 확인)")
            return candidates
        }

        override fun affectSpawnable(detail: SpawnDetail, spawnablePosition: SpawnablePosition): Boolean {
            val current = snapshot
            if (!current.enabled || detail.type !in SpawnDetail.pokemonTypes) return true
            if (onCactus(spawnablePosition)) return false
            // Land Pokémon on leaves or walls: refuse the spot (air spawns only start there and fly up, so keep them).
            if (current.excludedGround.excludes(spawnablePosition) &&
                tableAt(spawnablePosition)?.air?.contains(detail) != true) return false
            // Only our validated regional injections survive the global natural-spawn filter.
            // This influence belongs to PlayerSpawner, not summons, NPC parties or fishing.
            if (detail in current.ours) return tableAt(spawnablePosition)?.details?.contains(detail) == true
            if (current.blockDefaultSpawns) return false
            return tableAt(spawnablePosition)?.replaceDefault != true
        }
    }

    // Air entries also materialize at the base before flying up. Never start them on damaging cactus.
    private fun onCactus(position: SpawnablePosition): Boolean =
        position is com.cobblemon.mod.common.api.spawning.position.GroundedSpawnablePosition &&
            position.baseBlock.`is`(net.minecraft.world.level.block.Blocks.CACTUS)

    private fun groundOk(table: Table, detail: SpawnDetail, position: SpawnablePosition): Boolean =
        !onCactus(position) && (detail in table.air || !snapshot.excludedGround.excludes(position))

    // Native selection first chooses a position. Re-roll only our configured regional entries there,
    // so a player standing across a region boundary cannot lend their region's odds to this position.
    private val choosingRegional = ThreadLocal.withInitial { false }
    // A failed bonus roll leaves the original bucket selection untouched.
    @JvmStatic fun outbreakChoice(original: SpawnDetail, position: SpawnablePosition,
        data: com.cobblemon.mod.common.api.spawning.selection.SpawnSelectionData): com.cobblemon.mod.common.api.spawning.detail.SpawnAction<*>? {
        if (choosingRegional.get() || original !in snapshot.ours) return null
        val table = tableAt(position) ?: return null
        val event = table.active(Outbreak.now()) ?: return null
        if (position.world.random.nextInt(100) >= event.chance) return null
        return chooseEligible(table, position, data, null)
    }
    @JvmStatic fun usesRegionalOdds(detail: SpawnDetail, position: SpawnablePosition): Boolean =
        !choosingRegional.get() && detail in snapshot.ours && tableAt(position)?.bucketChances != null

    @JvmStatic fun chooseRegional(position: SpawnablePosition, data: com.cobblemon.mod.common.api.spawning.selection.SpawnSelectionData): com.cobblemon.mod.common.api.spawning.detail.SpawnAction<*>? {
        val table = tableAt(position) ?: return null
        val chances = table.bucketChances ?: return null
        var roll = position.world.random.nextDouble() * chances.values.sum()
        val bucket = chances.entries.firstOrNull { roll -= it.value; roll < 0.0 }?.key ?: return null
        return chooseEligible(table, position, data, bucket)
    }

    private fun chooseEligible(table: Table, position: SpawnablePosition,
        data: com.cobblemon.mod.common.api.spawning.selection.SpawnSelectionData, bucket: String?): com.cobblemon.mod.common.api.spawning.detail.SpawnAction<*>? {
        val weather = currentWeather(position)
        val candidates = if (bucket == null) table.targets else table.details
        val eligible = candidates.filter {
            (bucket == null || it.bucket == bucket) && it.spawnablePositionType.clazz.isInstance(position) &&
                (table.weather[it]?.contains(weather) ?: true) && groundOk(table, it, position) && it.isSatisfiedBy(position) &&
                position.preFilter(it) && position.postFilter(it)
        }.map { it to position.getWeight(it).toDouble() }.filter { it.second.isFinite() && it.second > 0.0 }
        if (eligible.isEmpty()) {
            if (bucket != null) SpawnPopulation.note(table.regionId, "$bucket 등급의 서식지·시간·날씨·가중치 후보 없음")
            return null
        }
        var pick = position.world.random.nextDouble() * eligible.sumOf { it.second }
        val selected = eligible.firstOrNull { pick -= it.second; pick < 0.0 }?.first ?: eligible.last().first
        choosingRegional.set(true)
        return try { selected.choose(position, bucket ?: selected.bucket, data) } finally { choosingRegional.remove() }
    }

    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("outbreak").executes { ctx ->
            val now = Outbreak.now()
            val active = live.values.filter { it.end > now }
            if (active.isEmpty()) Messages.success(ctx.source, "진행 중인 대량발생이 없습니다.")
            for (info in active) {
                val region = RegionModule.definitions().firstOrNull { it.id == info.region }?.name ?: info.region
                ctx.source.sendSuccess({ Component.literal("§6[대량발생] §f$region · ")
                    .append(Component.translatable("cobblemon.species.${info.species}.name"))
                    .append(" · ${(info.end - now + 59) / 60}분 남음 · 우선 추첨 ${info.chance}%") }, false)
            }
            1
        })
        root.then(Commands.literal("spawn").requires(Permissions::isAdmin)
            .then(RegionSpawnEditor.commands())
            .then(Commands.literal("status").then(Commands.argument("region", com.mojang.brigadier.arguments.StringArgumentType.string()).executes { ctx ->
                val id = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "region")
                if (RegionModule.allRegions().none { it.id == id }) { Messages.error(ctx.source, "없는 영역입니다."); 0 }
                else { Messages.success(ctx.source, populationStatus(id)); 1 }
            }))
            .then(Commands.literal("reload").executes { ctx ->
                val error = reload(ctx.source.server)
                if (error == null) {
                    val current = snapshot
                    Messages.success(ctx.source, "영역 스폰을 다시 불러왔습니다: ${current.tables.size}개 영역 (활성: ${current.enabled})")
                    1
                } else {
                    Messages.error(ctx.source, "로드 실패, 기존 설정 유지: $error")
                    0
                }
            })
            .then(Commands.literal("list").executes { ctx ->
                val current = snapshot
                Messages.success(ctx.source, "영역 스폰 ${current.tables.size}개 영역 / 활성: ${current.enabled} / 전역 기본 스폰 차단: ${current.enabled && current.blockDefaultSpawns}")
                current.tables.values.forEach {
                    Messages.success(ctx.source, "${it.regionId}: ${it.details.size}개 항목${if (current.blockDefaultSpawns || it.replaceDefault) " (기본 스폰 대체)" else " (기본 스폰에 추가)"}")
                }
                1
            })
            .then(Commands.literal("overlaps").executes { ctx ->
                val list = overlaps()
                if (list.isEmpty()) { Messages.success(ctx.source, "범위가 겹치는 스폰 영역이 없습니다."); return@executes 1 }
                Messages.success(ctx.source, "범위가 겹치는 스폰 영역 ${list.size}쌍 (겹친 자리에서는 앞쪽 영역의 목록만 씁니다. 외곽 상자 기준이라 다각형은 실제로 안 겹칠 수 있음)")
                list.forEach {
                    val why = if (it.tie) "우선순위 ${it.winner.priority} 같음 → 더 작은 영역" else "우선순위 ${it.winner.priority} > ${it.loser.priority}"
                    Messages.success(ctx.source, "· ${it.winner.name} (${it.winner.id}) 적용 > ${it.loser.name} (${it.loser.id}) [$why]")
                }
                1
            })
            .then(Commands.literal("density").executes { density(it.source, "") }
                .then(Commands.literal("map").executes { density(it.source, "map") })
                .then(Commands.literal("debug").executes { density(it.source, "debug") }))
            .then(Commands.literal("here").executes { ctx -> here(ctx.source); 1 }))
    }

    private val HABITAT_NAMES = mapOf("grounded" to "땅 위 (육상·공중)", "submerged" to "물속", "surface" to "수면",
        "seafloor" to "물 바닥", "lavafloor" to "용암 바닥")

    /**
     * 관리자가 선 자리의 실제 적용 목록: 겹친 영역과 적용 이유, 서식지별 항목과 지금 조건(날씨·시간)에서의 확률.
     * 확률은 영역 표 안에서의 값이며 빛·하늘·가중치 배율 같은 Cobblemon 세부 조건과 생성 제한은 반영하지 않는다.
     */
    private fun density(source: CommandSourceStack, mode: String): Int {
        val player = source.playerOrException
        val pos = player.blockPosition()
        val current = snapshot
        val region = spawnRegionsAt(current, player.serverLevel().dimension().location().toString(),
            pos.x, pos.y, pos.z).firstOrNull()
        val table = region?.let { current.tables[it.id] }
        if (table == null) {
            Messages.success(source, "현재 위치에 스폰 표가 없습니다.")
            return 0
        }
        Messages.success(source, table.regionId + " · " + populationStatus(table.regionId))
        SpawnPopulation.report(table.regionId, table.distribution, mode, player.x, player.y, player.z)
            .forEach { Messages.success(source, it) }
        return 1
    }

    private fun here(source: CommandSourceStack) {
        val player = source.playerOrException
        val current = snapshot
        val level = player.serverLevel()
        val dimension = level.dimension().location().toString()
        val pos = player.blockPosition()
        val all = RegionModule.regionsAt(dimension, player.x, player.y, player.z)
        val spawning = spawnRegionsAt(current, dimension, pos.x, pos.y, pos.z)
        if (all.isNotEmpty()) Messages.success(source, "이 자리의 영역: " + all.joinToString(" / ") {
            "${it.name} (${it.id}, 우선순위 ${it.priority}${if (it.id in current.tables) ", 스폰 표" else ""})"
        })
        val region = spawning.firstOrNull()
        val table = region?.let { current.tables[it.id] }
        if (region == null || table == null) {
            Messages.success(source, when {
                !current.enabled -> "영역 스폰이 꺼져 있습니다. Cobblemon 기본 스폰을 따릅니다."
                current.blockDefaultSpawns -> "이곳에는 영역 스폰 설정이 없습니다. 야생 자연 스폰이 차단됩니다."
                else -> "이곳에는 적용 중인 영역 스폰 설정이 없습니다. Cobblemon 기본 스폰을 따릅니다."
            })
            return
        }
        if (spawning.size > 1) {
            val next = spawning[1]
            val why = if (next.priority == region.priority) "우선순위 ${region.priority} 같음 → 더 작은 영역" else "우선순위가 가장 높음"
            Messages.success(source, "적용: ${region.name} (${region.id}) — $why. 겹친 " +
                spawning.drop(1).joinToString(", ") { it.id } + " 의 목록은 이 자리에서 쓰지 않습니다.")
        }
        Messages.success(source, populationStatus(table.regionId))
        Messages.success(source, "${region.name} (${table.regionId})${if (current.enabled) "" else " [비활성]"}: " +
            if (!current.enabled) "Cobblemon 기본 스폰을 따릅니다." else if (current.blockDefaultSpawns || table.replaceDefault) "이 영역 목록만 스폰" else "기본 스폰 + 이 영역 목록")

        val weather = RegionWeatherModule.weatherAt(dimension, player.x, player.y, player.z) ?: when {
            level.isThundering -> WeatherType.THUNDER
            level.isRaining -> WeatherType.RAIN
            else -> WeatherType.CLEAR
        }
        val time = Math.floorMod(level.dayTime, 24000L).toInt()
        Messages.success(source, "지금: 날씨 ${weather.label}, 시각 $time 틱. 확률은 이 표 안에서의 값입니다 (빛·하늘·가중치 배율 등 세부 조건 미반영).")
        val chances = table.bucketChances
        if (chances == null) Messages.success(source, "희귀도 확률 미지정: 등급은 Cobblemon 기본 추첨, 아래 %는 같은 등급 안의 비율입니다.")

        class Row(val detail: SpawnDetail, val raw: JsonObject?, val blocked: String?)
        val rows = table.details.mapIndexed { i, detail ->
            val raw = table.raw.getOrNull(i)
            val needWeather = table.weather[detail]
            val timeName = raw?.getAsJsonObject("condition")?.get("timeRange")?.takeIf { it.isJsonPrimitive }?.asString
            val timeOk = timeName == null || com.cobblemon.mod.common.api.spawning.TimeRange.timeRanges[timeName]?.contains(time) ?: true
            val blocked = when {
                needWeather != null && weather !in needWeather -> "지금 날씨에 안 나옴 (${needWeather.joinToString("/") { it.label }})"
                !timeOk -> "지금 시간에 안 나옴 ($timeName)"
                else -> null
            }
            Row(detail, raw, blocked)
        }
        rows.groupBy { it.detail.spawnablePositionType.name }.forEach { (type, group) ->
            Messages.success(source, "[${HABITAT_NAMES[type] ?: type}]")
            val live = group.filter { it.blocked == null }
            val bucketWeight = live.groupBy { it.detail.bucket }.mapValues { (_, list) -> list.sumOf { it.detail.weight.toDouble() } }
            if (chances != null) {
                val empty = chances.filter { (bucket, chance) -> chance > 0.0 && bucket !in bucketWeight }
                if (empty.isNotEmpty()) Messages.success(source, "  ! 이 서식지에 후보가 없는 등급: " +
                    empty.entries.joinToString { "${it.key} ${"%.1f".format(it.value)}%" } + " → 그만큼은 생성되지 않음")
            }
            group.forEach { row ->
                val d = row.detail
                val levelText = row.raw?.get("level")?.asString?.let { "Lv.$it" }
                    ?: (d as? PokemonSpawnDetail)?.levelRange?.let { "Lv.${it.first}-${it.last}" } ?: ""
                val share = bucketWeight[d.bucket]?.takeIf { row.blocked == null && it > 0.0 }?.let { d.weight / it }
                val odds = when {
                    row.blocked != null -> row.blocked
                    share == null -> "-"
                    chances != null -> "%.2f%%".format((chances[d.bucket] ?: 0.0) * share)
                    else -> "${d.bucket} 안에서 %.1f%%".format(share * 100.0)
                }
                val air = if (d in table.air) " 공중" else ""
                Messages.success(source, "  · ${d.getName().string} $levelText [${d.bucket}, 가중치 ${d.weight}$air] → $odds")
            }
        }
    }
}
