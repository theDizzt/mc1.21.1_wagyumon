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
import com.wagyumon.core.Messages
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.feature.region.RegionDefinition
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

    private class Table(val regionId: String, val replaceDefault: Boolean, val details: List<SpawnDetail>, val weather: Map<SpawnDetail, Set<WeatherType>>, val air: Set<SpawnDetail>, val airHeights: IntRange, val bucketChances: Map<String, Double>?, val maxWild: Int, val interval: Int)
    private class Snapshot(val enabled: Boolean, val tables: Map<String, Table>, val ours: Set<SpawnDetail>, val blockDefaultSpawns: Boolean = true)

    @Volatile private var snapshot = Snapshot(false, emptyMap(), emptySet())
    /** Regions that own a table, cached per region-list instance (the list is replaced on every region reload). */
    @Volatile private var spawnRegions: Pair<List<RegionDefinition>, List<RegionDefinition>> = emptyList<RegionDefinition>() to emptyList()

    val path get() = ConfigManager.configDir.resolve("region_spawns.json")
    internal fun managedRegionIds(): Set<String> = if (snapshot.enabled)
        snapshot.tables.keys.intersect(RegionModule.definitions().map { it.id }.toSet()) else emptySet()
    internal fun populationStatus(id: String): String {
        val table = snapshot.tables[id]
        val active = snapshot.enabled && RegionModule.definitions().any { it.id == id }
        return "${if (active && table != null) "활성" else "미적용/비활성"} · " + SpawnPopulation.status(id, table?.maxWild ?: -1, table?.interval ?: 0)
    }

    override fun onInitialize() {
        SpawnEditorGui.register()
        AirSpawns.register()
        SpawnPopulation.register()
        // Builders run when a player's spawner is created (on join), so register once at startup.
        PlayerSpawnerFactory.influenceBuilders.add { _ -> Influence }
    }

    override fun onServerStarted(server: MinecraftServer) { reload(server) }
    override fun onReload() { Wagyumon.server?.let { reload(it) } }
    override fun onServerStopping(server: MinecraftServer) { snapshot = Snapshot(false, emptyMap(), emptySet()) }
    override fun onDisabled() { snapshot = Snapshot(false, emptyMap(), emptySet()) }

    /** 파일 전체가 올바를 때만 바꾼다. 실패하면 기존 설정을 유지하고 이유를 돌려준다. */
    fun reload(server: MinecraftServer): String? {
        val next = try {
            read(server)
        } catch (e: Exception) {
            Wagyumon.LOGGER.error("region_spawns.json 로드 실패: 기존 스폰 설정 유지", e)
            return e.message ?: e.javaClass.simpleName
        }
        snapshot = next
        spawnRegions = emptyList<RegionDefinition>() to emptyList()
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

    private fun read(server: MinecraftServer): Snapshot = prepare(server, readJson())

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
                detail.onServerLoad(server)
            }
            ours += details
            val weather = IdentityHashMap<SpawnDetail, Set<WeatherType>>()
            details.forEachIndexed { index, detail -> raw.spawns[index].weather.takeIf { it.isNotEmpty() }?.let { weather[detail] = it } }
            val air = details.filterIndexed { index, _ -> raw.spawns[index].air }.toSet()
            raw.regionId to Table(raw.regionId, raw.replaceDefault, details, weather, air, raw.airMinHeight..raw.airMaxHeight, raw.bucketChances, raw.maxWild, raw.spawnIntervalSeconds)
        }
        return Snapshot(parsed.enabled && ModuleManager.isEnabled(this), tables, ours, parsed.blockDefaultSpawns)
    }

    /**
     * 도감용: 종 → 그 종이 스폰 목록에 있는 활성 영역의 이름 (영역 순서대로). 기능이 꺼져 있으면 빈 맵.
     */
    internal fun speciesRegions(): Map<net.minecraft.resources.ResourceLocation, List<String>> {
        val current = snapshot
        if (!current.enabled) return emptyMap()
        val result = LinkedHashMap<net.minecraft.resources.ResourceLocation, MutableList<String>>()
        RegionModule.definitions().forEach { region ->
            val table = current.tables[region.id] ?: return@forEach
            val name = region.name.ifEmpty { region.id }
            table.details.filterIsInstance<com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail>().forEach { detail ->
                val raw = detail.pokemon.species ?: return@forEach
                val species = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByName(raw.lowercase().substringAfter(':'))
                    ?: return@forEach
                val list = result.getOrPut(species.resourceIdentifier) { mutableListOf() }
                if (name !in list) list += name
            }
        }
        return result
    }

    /** 이 위치에 적용되는 표: 표가 있는 영역 중 우선순위가 가장 높은 것. */
    private fun tableAt(position: SpawnablePosition): Table? {
        val current = snapshot
        if (!current.enabled || current.tables.isEmpty()) return null
        val all = RegionModule.definitions()
        var cached = spawnRegions
        if (cached.first !== all) {
            cached = all to all.filter { it.id in current.tables }
            spawnRegions = cached
        }
        if (cached.second.isEmpty()) return null
        val dimension = position.world.dimension().location().toString()
        val pos = position.position
        val box = net.minecraft.world.phys.AABB(pos.x + 0.2, pos.y.toDouble(), pos.z + 0.2, pos.x + 0.8, pos.y + 1.8, pos.z + 0.8)
        val region = cached.second.firstOrNull { it.contains(dimension, pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5, box) }
        return region?.let { current.tables[it.id] }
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
            if (action.detail in table.details) SpawnPopulation.prepare(action.spawnablePosition, table.regionId, table.maxWild, table.interval)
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
                    it.isSatisfiedBy(spawnablePosition)
            }
            if (candidates.isEmpty()) SpawnPopulation.note(table.regionId, "$bucket 후보 없음 (서식지·시간·날씨·목록 확인)")
            return candidates
        }

        override fun affectSpawnable(detail: SpawnDetail, spawnablePosition: SpawnablePosition): Boolean {
            val current = snapshot
            if (!current.enabled || detail.type !in SpawnDetail.pokemonTypes) return true
            // Only our validated regional injections survive the global natural-spawn filter.
            // This influence belongs to PlayerSpawner, not summons, NPC parties or fishing.
            if (detail in current.ours) return tableAt(spawnablePosition)?.details?.contains(detail) == true
            if (current.blockDefaultSpawns) return false
            return tableAt(spawnablePosition)?.replaceDefault != true
        }
    }

    // Native selection first chooses a position. Re-roll only our configured regional entries there,
    // so a player standing across a region boundary cannot lend their region's odds to this position.
    private val choosingRegional = ThreadLocal.withInitial { false }
    @JvmStatic fun usesRegionalOdds(detail: SpawnDetail, position: SpawnablePosition): Boolean =
        !choosingRegional.get() && detail in snapshot.ours && tableAt(position)?.bucketChances != null

    @JvmStatic fun chooseRegional(position: SpawnablePosition, data: com.cobblemon.mod.common.api.spawning.selection.SpawnSelectionData): com.cobblemon.mod.common.api.spawning.detail.SpawnAction<*>? {
        val table = tableAt(position) ?: return null
        val chances = table.bucketChances ?: return null
        var roll = position.world.random.nextDouble() * chances.values.sum()
        val bucket = chances.entries.firstOrNull { roll -= it.value; roll < 0.0 }?.key ?: return null
        val weather = currentWeather(position)
        val eligible = table.details.filter {
            it.bucket == bucket && it.spawnablePositionType.clazz.isInstance(position) &&
                (table.weather[it]?.contains(weather) ?: true) && it.isSatisfiedBy(position) &&
                position.preFilter(it) && position.postFilter(it)
        }.map { it to position.getWeight(it).toDouble() }.filter { it.second.isFinite() && it.second > 0.0 }
        if (eligible.isEmpty()) { SpawnPopulation.note(table.regionId, "$bucket 등급의 서식지·시간·날씨·가중치 후보 없음"); return null }
        var pick = position.world.random.nextDouble() * eligible.sumOf { it.second }
        val selected = eligible.firstOrNull { pick -= it.second; pick < 0.0 }?.first ?: eligible.last().first
        choosingRegional.set(true)
        return try { selected.choose(position, bucket, data) } finally { choosingRegional.remove() }
    }

    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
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
            .then(Commands.literal("here").executes { ctx ->
                val player = ctx.source.playerOrException
                val current = snapshot
                val dimension = player.serverLevel().dimension().location().toString()
                val region = RegionModule.regionsAt(dimension, player.x, player.y, player.z).firstOrNull { it.id in current.tables }
                val table = region?.let { current.tables[it.id] }
                if (table == null) {
                    Messages.success(ctx.source, if (current.enabled && current.blockDefaultSpawns)
                        "이곳에는 영역 스폰 설정이 없습니다. 야생 자연 스폰이 차단됩니다."
                        else "이곳에는 적용 중인 영역 스폰 설정이 없습니다. Cobblemon 기본 스폰을 따릅니다.")
                } else {
                    Messages.success(ctx.source, populationStatus(table.regionId))
                    Messages.success(ctx.source, "${region.name} (${table.regionId})${if (current.enabled) "" else " [비활성]"}: " +
                        if (!current.enabled) "Cobblemon 기본 스폰을 따릅니다." else if (current.blockDefaultSpawns || table.replaceDefault) "이 영역 목록만 스폰" else "기본 스폰 + 이 영역 목록")
                    table.details.forEach { detail ->
                        val habitat = detail.spawnablePositionType.name
                        val level = (detail as? PokemonSpawnDetail)?.levelRange?.let { "Lv.${it.first}-${it.last}" } ?: ""
                        val weather = table.weather[detail]?.joinToString("/") { it.label }?.let { ", 날씨 $it" } ?: ""
                        Messages.success(ctx.source, "· ${detail.getName().string} $level [$habitat, ${detail.bucket}, 가중치 ${detail.weight}$weather]")
                    }
                }
                1
            }))
    }
}
