package com.wagyumon.feature.weather

import com.cobblemon.mod.common.api.spawning.position.SpawnablePosition
import com.google.gson.JsonParser
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.Messages
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionModule
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LightningBolt
import net.minecraft.world.level.levelgen.Heightmap
import java.nio.file.Files
import java.util.UUID
import kotlin.random.Random

/**
 * 영역별 날씨. 설정: config/wagyumon/region_weather.json, 설명: docs/REGION_WEATHER.md
 *
 * 마인크래프트는 월드마다 날씨가 하나라서 영역 날씨는 실제 월드 날씨를 바꾸지 않는다.
 * - 화면: 플레이어가 있는 영역의 날씨를 [RegionWeatherPayload] 로 보내고 Wagyumon 클라이언트가 그린다.
 * - 스폰: Cobblemon 스폰 조건의 isRaining/isThundering 을 스폰 위치의 영역 날씨로 판정한다
 *   (SpawningConditionWeatherMixin), 영역 스폰 항목의 `weather` 도 이것을 쓴다.
 * - 농작물, 번개, 몹 행동 등 나머지 바닐라 동작은 월드 날씨를 그대로 따른다.
 * 영역이 겹치면 날씨 설정이 있는 영역 중 우선순위가 가장 높은 영역을 따른다.
 */
object RegionWeatherModule : WagyumonModule {
    override val id = "region_weather"

    private class Snapshot(val enabled: Boolean, val rules: Map<String, RegionWeatherFormat.Rule>)

    @Volatile private var snapshot = Snapshot(false, emptyMap())
    /** 영역별 지금 날씨. 서버 스레드에서만 바꾸고, 통째로 바꿔 끼워 스폰 쪽(다른 스레드일 수 있음)에서 안전하게 읽는다. */
    @Volatile private var current: Map<String, WeatherType> = emptyMap()
    private val nextChange = mutableMapOf<String, Int>()
    private val sent = mutableMapOf<UUID, String>()
    private val nextFlash = mutableMapOf<String, Int>()

    val path get() = ConfigManager.configDir.resolve("region_weather.json")

    private val openingWeather = java.util.Collections.synchronizedMap(
        java.util.WeakHashMap<com.cobblemon.mod.common.api.battles.model.PokemonBattle, String>())

    fun takeWeather(battle: com.cobblemon.mod.common.api.battles.model.PokemonBattle): String? =
        openingWeather.remove(battle)

    override fun onInitialize() {
        com.cobblemon.mod.common.api.events.CobblemonEvents.BATTLE_STARTED_PRE.subscribe(
            com.cobblemon.mod.common.api.Priority.LOWEST
        ) { event ->
            if (!snapshot.enabled || event.isCanceled) return@subscribe
            val weather = event.battle.players.map { player ->
                weatherAt(player.level().dimension().location().toString(), player.x, player.y, player.z)?.battleWeather()
            }.distinct().singleOrNull() ?: return@subscribe
            openingWeather[event.battle] = weather
        }
        com.wagyumon.feature.region.RegionEvents.CHANGE.register { player, _, _ ->
            // Initial delivery belongs to onPlayerJoin. Reuse the membership just published by RegionModule.
            if (player.uuid in sent && snapshot.enabled) sync(player)
        }
        WagyumonNetwork.s2c(RegionWeatherPayload.TYPE, RegionWeatherPayload.CODEC)
        WagyumonNetwork.s2c(BattleWeatherPayload.TYPE, BattleWeatherPayload.CODEC)
    }

    override fun onServerStarted(server: MinecraftServer) { reload(server) }
    override fun onReload() { Wagyumon.server?.let { reload(it) } }
    override fun onServerStopping(server: MinecraftServer) { clear() }
    override fun onPlayerLeave(player: ServerPlayer) { sent.remove(player.uuid) }
    override fun onPlayerJoin(player: ServerPlayer) { sent.remove(player.uuid); sync(player) }

    override fun onDisabled() {
        Wagyumon.server?.playerList?.players?.forEach { WagyumonNetwork.send(it, RegionWeatherPayload("")) }
        clear()
    }

    private fun clear() {
        snapshot = Snapshot(false, emptyMap())
        current = emptyMap()
        openingWeather.clear()
        nextFlash.clear()
        BattleWeatherSync.clear()
        nextChange.clear()
        sent.clear()
    }

    /** 파일 전체가 올바를 때만 바꾼다. 실패하면 기존 설정을 유지하고 이유를 돌려준다. */
    fun reload(server: MinecraftServer): String? {
        val parsed = try {
            Files.createDirectories(path.parent)
            if (!Files.exists(path)) {
                val stream = checkNotNull(javaClass.getResourceAsStream("/data/wagyumon/defaults/region_weather.json"))
                stream.use { Files.copy(it, path) }
            }
            require(Files.size(path) <= 1024 * 1024) { "$path exceeds 1 MiB" }
            val root = Files.newBufferedReader(path).use { JsonParser.parseReader(it) }
            require(root.isJsonObject) { "region_weather.json must contain an object" }
            RegionWeatherFormat.parse(root.asJsonObject)
        } catch (e: Exception) {
            Wagyumon.LOGGER.error("region_weather.json 로드 실패: 기존 날씨 설정 유지", e)
            return e.message ?: e.javaClass.simpleName
        }
        val rules = parsed.rules.associateBy { it.regionId }
        snapshot = Snapshot(parsed.enabled, rules)
        nextFlash.clear()
        nextChange.clear()
        current = rules.mapValues { (_, rule) -> roll(rule, server.tickCount) }
        val unknown = rules.keys - RegionModule.definitions().map { it.id }.toSet()
        if (unknown.isNotEmpty()) Wagyumon.LOGGER.warn("region_weather.json: region.json 에 없는(또는 비활성) 영역 {}", unknown)
        Wagyumon.LOGGER.info("영역 날씨 {}개 영역 로드 (활성: {})", rules.size, parsed.enabled)
        server.playerList.players.forEach { sync(it) }
        return null
    }

    /** 새 날씨를 뽑고 다음 변경 시각을 잡는다. 고정 날씨는 다시 뽑지 않는다. */
    private fun roll(rule: RegionWeatherFormat.Rule, now: Int): WeatherType {
        rule.fixed?.let { return it }
        nextChange[rule.regionId] = now + (rule.cycleMinutes * 60 * 20).toInt()
        return RegionWeatherFormat.pick(rule.weights, Random.nextDouble())
    }

    override fun onServerTick(server: MinecraftServer) {
        val now = server.tickCount
        if (now % 20 == 0 && nextChange.isNotEmpty()) {
            val rules = snapshot.rules
            val due = nextChange.filterValues { now >= it }.keys
            if (due.isNotEmpty()) {
                val next = current.toMutableMap()
                due.forEach { id -> rules[id]?.let { next[id] = roll(it, now) } ?: nextChange.remove(id) }
                current = next
            }
        }
        if (now % 10 == 0) {
            val storms = if (snapshot.enabled && WeatherType.THUNDER in current.values)
                mutableMapOf<String, MutableList<ServerPlayer>>() else null
            for (player in server.playerList.players) sync(player, storms)
            if (storms != null) thunderstorms(storms, now) else nextFlash.clear()
        }
        BattleWeatherSync.flush(server)
    }

    /** One strike per occupied storm region. Only the clients simulate the bolt:
     * no fire, entity damage, lightning-rod updates or chunk generation. */
    private fun thunderstorms(storms: Map<String, List<ServerPlayer>>, now: Int) {
        nextFlash.keys.retainAll(storms.keys)
        for ((id, players) in storms) {
            if (now < nextFlash.getOrPut(id) { now + Random.nextInt(60, 141) }) continue
            val center = players.random()
            val level = center.serverLevel()
            nextFlash[id] = now + 40
            for (attempt in 1..16) {
                val dx = Random.nextInt(-48, 49)
                val dz = Random.nextInt(-48, 49)
                if (dx * dx + dz * dz !in 144..2304) continue
                val x = center.blockX + dx
                val z = center.blockZ + dz
                val chunk = level.chunkSource.getChunkNow(x shr 4, z shr 4) ?: continue
                val y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x and 15, z and 15) + 1
                if (y <= level.minBuildHeight) continue
                val hit = RegionModule.firstAt(level.dimension().location().toString(), x.toDouble(), y.toDouble(), z.toDouble()) {
                    it.id.takeIf { key -> key in current }
                }
                if (hit != id) continue
                val bolt = LightningBolt(EntityType.LIGHTNING_BOLT, level)
                val packet = ClientboundAddEntityPacket(bolt, 0, BlockPos(x, y, z))
                players.filter { it.serverLevel() === level && it.distanceToSqr(x.toDouble(), y.toDouble(), z.toDouble()) <= 128.0 * 128 }
                    .forEach { it.connection.send(packet) }
                nextFlash[id] = now + Random.nextInt(240, 501)
                break
            }
        }
    }

    internal fun mapWeather(): Map<String, WeatherType> =
        if (snapshot.enabled) current else emptyMap()

    /** 플레이어가 있는 영역의 날씨 (설정이 있는 영역 중 우선순위가 가장 높은 것). */
    fun weatherFor(player: ServerPlayer): Pair<String, WeatherType>? {
        if (!snapshot.enabled) return null
        val weather = current
        return RegionModule.current(player).firstNotNullOfOrNull { region -> weather[region.id]?.let { region.name to it } }
    }

    /** 위치의 영역 날씨. 영역 날씨가 없으면 null (월드 날씨를 따름). 스폰 스레드에서도 호출된다. */
    fun weatherAt(dimension: String, x: Double, y: Double, z: Double): WeatherType? {
        if (!snapshot.enabled) return null
        val weather = current
        if (weather.isEmpty()) return null
        return RegionModule.firstAt(dimension, x, y, z) { weather[it.id] }
    }

    @JvmStatic
    fun weatherAt(position: SpawnablePosition): WeatherType? {
        val pos = position.position
        return weatherAt(position.world.dimension().location().toString(), pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5)
    }

    private fun sync(player: ServerPlayer, storms: MutableMap<String, MutableList<ServerPlayer>>? = null) {
        val weather = current
        val region = if (snapshot.enabled) RegionModule.current(player).firstOrNull { it.id in weather } else null
        val type = region?.let { weather[it.id] }
        if (region != null && type == WeatherType.THUNDER) storms?.getOrPut(region.id) { mutableListOf() }?.add(player)
        val id = type?.id ?: ""
        if (sent[player.uuid] == id) return
        // Remember only what was delivered; clients without the channel are simply re-checked (cheap canSend).
        if (WagyumonNetwork.send(player, RegionWeatherPayload(id))) sent[player.uuid] = id
    }

    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("weather")
            .then(Commands.literal("here").executes { ctx ->
                val player = ctx.source.playerOrException
                val here = weatherFor(player)
                Messages.success(ctx.source, if (here == null) "이곳은 영역 날씨가 없습니다 (월드 날씨를 따름)"
                    else "${here.first}: ${here.second.label}")
                1
            })
            .then(Commands.literal("list").requires(Permissions::isAdmin).executes { ctx ->
                val now = ctx.source.server.tickCount
                val state = snapshot
                Messages.success(ctx.source, "영역 날씨 ${state.rules.size}개 영역 / 활성: ${state.enabled}")
                state.rules.values.forEach { rule ->
                    val weather = current[rule.regionId]?.label ?: "-"
                    val detail = if (rule.fixed != null) "고정" else
                        "순환, 다음 변경까지 ${((nextChange[rule.regionId] ?: now) - now).coerceAtLeast(0) / 1200}분"
                    Messages.success(ctx.source, "${rule.regionId}: $weather ($detail)")
                }
                1
            })
            .then(Commands.literal("reroll").requires(Permissions::isAdmin)
                .then(Commands.argument("region", StringArgumentType.string())
                    .suggests { _, builder -> snapshot.rules.keys.filter { it.startsWith(builder.remaining) }.forEach(builder::suggest); builder.buildFuture() }
                    .executes { ctx ->
                        val id = StringArgumentType.getString(ctx, "region")
                        val rule = snapshot.rules[id]
                        if (rule == null) {
                            Messages.error(ctx.source, "날씨 설정이 없는 영역입니다: $id")
                            0
                        } else {
                            val weather = roll(rule, ctx.source.server.tickCount)
                            current = current + (id to weather)
                            Messages.success(ctx.source, "$id 날씨를 다시 뽑았습니다: ${weather.label}${if (rule.fixed != null) " (고정)" else ""}")
                            1
                        }
                    }))
            .then(Commands.literal("reload").requires(Permissions::isAdmin).executes { ctx ->
                val error = reload(ctx.source.server)
                if (error == null) {
                    Messages.success(ctx.source, "영역 날씨를 다시 불러왔습니다.")
                    1
                } else {
                    Messages.error(ctx.source, "로드 실패, 기존 설정 유지: $error")
                    0
                }
            }))
    }
}
