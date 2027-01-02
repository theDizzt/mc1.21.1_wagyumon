package com.wagyumon.feature.region

import com.wagyumon.feature.clock.ClockTime

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.Messages
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.music.MusicPayload
import com.wagyumon.feature.music.MusicTrack
import com.wagyumon.feature.music.ServerAudioLibrary
import com.wagyumon.feature.music.BattleVictoryPayload
import net.minecraft.ChatFormatting
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.phys.AABB
import java.util.UUID

object RegionModule : WagyumonModule {
    override val id = "regions"
    @Volatile private var config = RegionConfig()
    @Volatile private var ordered = emptyList<RegionDefinition>()
    /** [ordered] with precomputed outer boxes for point lookups. */
    @Volatile private var index = RegionIndex.EMPTY
    /** Cached so spawn lookups (possibly off the main tick) never touch the mutable module config. */
    @Volatile private var lookupActive = false
    private var tracks = emptyMap<String, MusicTrack>()
    internal class State(val dimension: String, val regions: List<RegionDefinition>,
                         var position: net.minecraft.world.phys.Vec3, var bounds: AABB) {
        val titleRegion = titleArea(regions)
        // null means normal movement. An empty list means a flight from outside any region.
        var flightOrigin: List<RegionDefinition>? = null
        var track: MusicTrack? = null
        var centerNight: Boolean? = null
        var delivered = false

        fun unchanged(world: String, point: net.minecraft.world.phys.Vec3, box: AABB) =
            dimension == world && position == point && bounds == box

        fun canReuseMusic(world: String, target: MusicTrack?) =
            delivered && dimension == world && track == target
    }
    private val arrivals = mutableSetOf<UUID>()

    @JvmStatic fun afterTeleport(player: ServerPlayer) {
        if (player.uuid in states) arrivals.add(player.uuid)
    }

    internal fun afterFlight(player: ServerPlayer, origin: List<RegionDefinition>) {
        val state = states[player.uuid] ?: return
        if (state.flightOrigin == null) state.flightOrigin = origin
        afterTeleport(player)
    }

    private fun titleArea(regions: List<RegionDefinition>) = regions.firstOrNull { region ->
        region.properties.get("flightPad")?.takeIf { it.isJsonPrimitive }?.asBoolean != true
    }
    private val states = mutableMapOf<UUID, State>()

    override fun onInitialize() {
        RegionBiomeFill.register()
        WagyumonNetwork.s2c(MusicPayload.TYPE, MusicPayload.CODEC)
        WagyumonNetwork.s2c(BattleVictoryPayload.TYPE, BattleVictoryPayload.CODEC)
        WagyumonNetwork.s2c(RegionTitlePayload.TYPE, RegionTitlePayload.CODEC)
        ServerAudioLibrary.register()
        MusicEditor.register()
    }

    /** 지금 불러와 있는 곡 (편집기 미리듣기용). */
    fun track(id: String): MusicTrack? = tracks[id]
    fun battleMusicEnabled(): Boolean = ModuleManager.isEnabled(this) && config.enabled && config.musicEnabled
    fun battleTrack(id: String): MusicTrack? = if (battleMusicEnabled()) tracks[id] else null
    fun defaultTrainerMusic(): String = config.battleMusic.trainer
    fun musicTracks(): List<MusicTrack> = tracks.values.toList()

    override fun onServerStarted(server: MinecraftServer) { reloadDefinitions() }
    override fun onReload() { reloadDefinitions() }
    override fun onServerStopping(server: MinecraftServer) { RegionBiomeFill.clear(); states.clear(); arrivals.clear(); ServerAudioLibrary.clear(); RegionEditor.clear(); CenterRegistration.clear(); lookupActive = false; revision++ }

    /** Also called after the module is disabled so existing client music is released. */
    override fun onDisabled() {
        RegionBiomeFill.clear()
        CenterRegistration.clear()
        RegionEditor.clear()
        Wagyumon.server?.playerList?.players?.forEach { player ->
            ServerAudioLibrary.catalog(player, emptyList(), "reset")
            leave(player)
            WagyumonNetwork.send(player, MusicPayload("region", null))
            WagyumonNetwork.send(player, MusicPayload("preview", null))
            WagyumonNetwork.send(player, MusicPayload("wild", null))
            WagyumonNetwork.send(player, MusicPayload("victory_theme", null))
        }
        states.clear(); arrivals.clear()
        ServerAudioLibrary.clear()
        lookupActive = false
        Wagyumon.server?.let(com.wagyumon.feature.spawn.DexHabitats::refreshRegions)
        Wagyumon.server?.let(com.wagyumon.feature.music.TrainerBattleMusic::refresh)
    }

    fun reloadDefinitions(): Boolean {
        val next = try {
            RegionConfigFile.read().also {
                ServerAudioLibrary.reload(if (it.enabled && it.musicEnabled && ModuleManager.isEnabled(this)) it.tracks else emptyList())
            }
        } catch (e: Exception) {
            Wagyumon.LOGGER.error("region.json 로드 실패: 기존 영역/음악 설정 유지", e)
            return false
        }
        config = next
        revision++
        // Explicit priorities reproduce the last-matching-command-wins legacy order.
        // The id tie-breaker makes equal priorities independent of JSON ordering.
        ordered = next.regions.sortedWith(compareByDescending<RegionDefinition> { it.facilityTrack() != null }
            .thenByDescending { it.priority }.thenBy { it.id })
        index = RegionIndex(ordered)
        tracks = next.tracks.associateBy { it.id }
        lookupActive = next.enabled && ModuleManager.isEnabled(this)
        RegionBiomeFill.reload(definitions())
        Wagyumon.server?.let(com.wagyumon.feature.spawn.DexHabitats::refreshRegions)
        Wagyumon.server?.playerList?.players?.forEach {
            WagyumonNetwork.send(it, MusicPayload("preview", null))
            update(it, force = true)
            syncBattleMusic(it)
        }
        Wagyumon.LOGGER.info("영역 {}개 / 음악 {}개 로드 (활성: {})", ordered.size, tracks.size, next.enabled)
        Wagyumon.server?.let(com.wagyumon.feature.music.TrainerBattleMusic::refresh)
        return true
    }

    override fun onServerTick(server: MinecraftServer) {
        RegionBiomeFill.tick(server)
        CenterRegistration.tick(server)
        // Resolve the final position after the teleport, including cross-dimension transfers.
        if (server.tickCount % config.checkIntervalTicks == 0) {
            arrivals.clear()
            server.playerList.players.forEach { update(it) }
        } else if (arrivals.isNotEmpty()) {
            val pending = arrivals.toList()
            arrivals.clear()
            for (id in pending) server.playerList.getPlayer(id)?.let { update(it) }
        }
    }

    override fun onPlayerJoin(player: ServerPlayer) {
        update(player, force = true)
        syncBattleMusic(player)
    }
    override fun onPlayerLeave(player: ServerPlayer) { leave(player); RegionEditor.leave(player.uuid); CenterRegistration.leave(player.uuid) }

    private fun sendCatalog(player: ServerPlayer, action: String) {
        val options = ServerAudioLibrary.preload
        val list = mutableListOf<MusicTrack>()
        if (options.enabled && battleMusicEnabled()) {
            states[player.uuid]?.track?.let(list::add)
            tracks[config.battleMusic.wild]?.let(list::add)
            tracks[config.battleMusic.victory]?.let(list::add)
            if (options.prioritizeNearbyRegions) {
                val dimension = player.level().dimension().location().toString()
                ordered.asSequence().filter { it.dimension == dimension && it.music in tracks }
                    .map { region -> region to region.shapes.minOfOrNull { shape ->
                        val minX = if (shape.type == "cuboid") shape.min[0] else shape.points.minOf { it[0] }
                        val maxX = if (shape.type == "cuboid") shape.max[0] else shape.points.maxOf { it[0] }
                        val minZ = if (shape.type == "cuboid") shape.min[2] else shape.points.minOf { it[1] }
                        val maxZ = if (shape.type == "cuboid") shape.max[2] else shape.points.maxOf { it[1] }
                        val dx = maxOf(0.0, minX - player.x, player.x - maxX)
                        val dz = maxOf(0.0, minZ - player.z, player.z - maxZ)
                        dx * dx + dz * dz
                    } }.sortedBy { it.second }.mapNotNull { tracks[it.first.music] }
                    .distinctBy { it.id }.take(4).forEach(list::add)
            }
            tracks[config.battleMusic.trainer]?.let(list::add)
            if (options.preloadAll || action == "preload") list.addAll(tracks.values)
        }
        ServerAudioLibrary.catalog(player, list, action)
    }

    private fun syncBattleMusic(player: ServerPlayer) {
        val enabled = ModuleManager.isEnabled(this) && config.enabled && config.musicEnabled
        ServerAudioLibrary.send(player, "wild", if (enabled) tracks[config.battleMusic.wild] else null)
        ServerAudioLibrary.send(player, "victory_theme", if (enabled) tracks[config.battleMusic.victory] else null)
    }

    fun sendVictoryMusic(battleId: java.util.UUID, winners: List<com.cobblemon.mod.common.api.battles.model.actor.BattleActor>, capture: Boolean) {
        if (!battleMusicEnabled() || config.battleMusic.victory.isEmpty()) return
        if (capture && !config.battleMusic.victoryOnCapture) return
        // Actual winning players only: no spectators, defeated players, or flee events.
        val server = Wagyumon.server ?: return
        winners.flatMap { it.getPlayerUUIDs() }.distinct().forEach { uuid ->
            server.playerList.getPlayer(uuid)?.let { WagyumonNetwork.send(it, BattleVictoryPayload(battleId, capture)) }
        }
    }

    private fun leave(player: ServerPlayer) {
        ServerAudioLibrary.leave(player.uuid)
        arrivals.remove(player.uuid)
        val previous = states.remove(player.uuid)?.regions.orEmpty()
        if (previous.isNotEmpty()) RegionEvents.CHANGE.invoker().changed(player, previous, emptyList())
    }

    /** Active definitions, highest priority first. Empty while the region system is off. */
    fun definitions(): List<RegionDefinition> = if (lookupActive) ordered else emptyList()
    var revision: Long = 0; private set
    fun townMapConfig() = config.townMap
    /** All configured regions in file order (independent of the module being active). */
    fun allRegions(): List<RegionDefinition> = config.regions

    /**
     * Regions containing a position, highest priority first, tested as if a player stood there
     * (so imported `intersectPlayer` shapes behave the same as for title/music).
     */
    fun regionsAt(dimension: String, x: Double, y: Double, z: Double): List<RegionDefinition> {
        if (!lookupActive) return emptyList()
        return index.all(dimension, x, y, z, AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3))
    }

    /** First non-null [pick] over [regionsAt] (highest priority first) without building the list. */
    inline fun <T> firstAt(dimension: String, x: Double, y: Double, z: Double, pick: (RegionDefinition) -> T?): T? {
        val lookup = activeIndex() ?: return null
        return lookup.firstNotNull(dimension, x, y, z, AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3), pick)
    }
    /** The lookup index while the region system is on, else null. */
    fun activeIndex(): RegionIndex? = if (lookupActive) index else null

    /** All memberships, highest priority first, for future spawn/weather/map features. */
    fun current(player: ServerPlayer): List<RegionDefinition> = states[player.uuid]?.regions.orEmpty()

    private fun update(player: ServerPlayer, force: Boolean = false) {
        val dimension = player.serverLevel().dimension().location().toString()
        val previous = states[player.uuid]
        val origin = previous?.flightOrigin
        previous?.flightOrigin = null
        val night = ClockTime.isNight(player.serverLevel().dayTime)
        val phaseChanged = previous?.centerNight?.let { it != night } == true
        if (!force && !phaseChanged && origin == null && previous?.unchanged(dimension, player.position(), player.boundingBox) == true) return
        val active = ModuleManager.isEnabled(this) && config.enabled
        val regions = if (!active) emptyList() else index.all(dimension, player.x, player.y, player.z, player.boundingBox)
        if (!force && !phaseChanged && origin == null && previous != null && previous.dimension == dimension && previous.regions == regions) {
            previous.position = player.position()
            previous.bounds = player.boundingBox
            return
        }
        val next = State(dimension, regions, player.position(), player.boundingBox)
        states[player.uuid] = next
        if (previous?.dimension != dimension) WagyumonNetwork.send(player, MusicPayload("preview", null))
        if (previous?.regions.orEmpty() != regions) {
            RegionEvents.CHANGE.invoker().changed(player, previous?.regions.orEmpty(), regions)
        }

        // An empty music id inherits the enclosing area's music. A silent track (volume 0)
        // can intentionally suppress it. This lets facilities override only what they define.
        val base = if (active && config.musicEnabled) regions.firstNotNullOfOrNull { tracks[it.music] } else null
        val track = if (base?.id == "bgm_a23") {
            next.centerNight = night
            if (night) tracks["bgm_a24"] ?: base else base
        } else base
        next.track = track
        next.delivered = (!force && previous?.canReuseMusic(dimension, track) == true) ||
            ServerAudioLibrary.send(player, "region", track)
        sendCatalog(player, if (force) "reset" else "order")
        val top = next.titleRegion
        val from = if (origin != null) titleArea(origin) else previous?.titleRegion
        if (config.showTitles && top != null && top.announce && top.id != from?.id) {
            announce(player, top, track)
        }
    }

    /** Modded clients draw the animated banner; others fall back to the vanilla title. */
    private fun announce(player: ServerPlayer, region: RegionDefinition, track: MusicTrack?) {
        val song = if (config.showMusicInSubtitle && track != null) {
            listOf(track.title, track.gameTitle).filter(String::isNotBlank).joinToString(" — ")
        } else ""
        val choice = region.properties.get("titleTheme")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        val theme = RegionTitleTheme.resolve(choice, region.name + "_" + region.id, region.isCenter())
        val accent = region.titleColor.takeIf { it.isNotBlank() }?.let(RegionTitlePayload::parseColor) ?: theme.accent
        if (WagyumonNetwork.send(player, RegionTitlePayload(region.name, region.description, song, accent, config.titleSound, theme))) return
        player.connection.send(ClientboundSetTitlesAnimationPacket(10, 50, 20))
        val subtitle = listOf(region.description, song).filter(String::isNotBlank).joinToString(" · ")
        player.connection.send(ClientboundSetSubtitleTextPacket(Component.literal(subtitle)))
        player.connection.send(ClientboundSetTitleTextPacket(
            Component.literal(region.name).withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD),
        ))
    }

    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("center").requires(Permissions::isAdmin)
            .executes { CenterRegistration.open(it.source.playerOrException, false) }
            .then(Commands.literal("create").executes { CenterRegistration.open(it.source.playerOrException, true) }))
        root.then(Commands.literal("region")
            .then(RegionEditor.commands())
            .then(Commands.literal("gui").requires(Permissions::isAdmin)
                .executes { ctx -> if (com.wagyumon.feature.editor.MapForms.openRegion(ctx.source.playerOrException)) 1 else 0 }
                .then(Commands.argument("id", StringArgumentType.word())
                    .suggests { _, builder -> config.regions.map { it.id }.filter { it.startsWith(builder.remaining) }.forEach(builder::suggest); builder.buildFuture() }
                    .executes { ctx -> if (com.wagyumon.feature.editor.MapForms.openRegion(ctx.source.playerOrException, StringArgumentType.getString(ctx, "id"))) 1 else 0 }))
            .then(Commands.literal("here").executes { ctx ->
                val player = ctx.source.playerOrException
                val regions = current(player)
                Messages.success(ctx.source, if (regions.isEmpty()) "현재 영역 없음" else
                    regions.joinToString(" / ") { "${it.name} (${it.id}, 우선순위 ${it.priority})" })
                1
            })
            .then(Commands.literal("list").requires(Permissions::isAdmin).executes { ctx ->
                Messages.success(ctx.source, "영역 ${ordered.size}개 / 활성: ${ModuleManager.isEnabled(this) && config.enabled}")
                ordered.forEach { Messages.success(ctx.source, "${it.id}: ${it.name} [${it.music.ifEmpty { "상위 영역 음악" }}]") }
                1
            })
            .then(Commands.literal("title").requires(Permissions::isAdmin)
                .then(Commands.argument("region", StringArgumentType.string())
                    .suggests { _, builder -> ordered.map { it.id }.filter { it.startsWith(builder.remaining) }.forEach(builder::suggest); builder.buildFuture() }
                    .executes { ctx ->
                        val id = StringArgumentType.getString(ctx, "region")
                        val region = ordered.firstOrNull { it.id == id }
                        if (region == null) {
                            Messages.error(ctx.source, "존재하지 않는 영역입니다: $id")
                            0
                        } else {
                            announce(ctx.source.playerOrException, region, tracks[region.music])
                            Messages.success(ctx.source, "진입 연출 미리보기: ${region.name}")
                            1
                        }
                    }))
            .then(Commands.literal("reload").requires(Permissions::isAdmin).executes { ctx ->
                if (reloadDefinitions()) {
                    Messages.success(ctx.source, "영역/음악 설정을 다시 불러왔습니다.")
                    1
                } else {
                    Messages.error(ctx.source, "로드 실패. 기존 설정 유지. 서버 로그를 확인하세요.")
                    0
                }
            }))
        root.then(Commands.literal("music")
            .then(Commands.literal("preload").executes { sendCatalog(it.source.playerOrException, "preload"); 1 })
            .then(Commands.literal("cache").executes { sendCatalog(it.source.playerOrException, "cache"); 1 })
            .then(Commands.literal("verify").executes { sendCatalog(it.source.playerOrException, "verify"); 1 })
            .then(Commands.literal("edit").requires(Permissions::isAdmin).executes { ctx ->
                val admin = ctx.source.player
                if (admin == null) {
                    Messages.error(ctx.source, "편집기는 게임 안에서만 열 수 있습니다.")
                    0
                } else if (!MusicEditor.open(admin)) {
                    Messages.error(ctx.source, "편집 화면을 열 수 없습니다. 클라이언트에 Wagyumon 이 설치되어 있는지 확인하세요.")
                    0
                } else 1
            })
            .then(Commands.literal("list").requires(Permissions::isAdmin).executes { ctx ->
                tracks.values.forEach {
                    Messages.success(ctx.source, "${it.id}: ${it.title.ifEmpty { "곡명 미입력" }} / ${it.gameTitle.ifEmpty { "게임명 미입력" }} (${it.file.ifEmpty { it.sound }})")
                }
                1
            })
            .then(Commands.literal("play").requires(Permissions::isAdmin).then(Commands.argument("track", StringArgumentType.word())
                .suggests { _, builder -> tracks.keys.filter { it.startsWith(builder.remaining) }.forEach(builder::suggest); builder.buildFuture() }
                .executes { ctx ->
                    val track = tracks[StringArgumentType.getString(ctx, "track")]
                    if (!ModuleManager.isEnabled(this) || !config.enabled || !config.musicEnabled || track == null) {
                        Messages.error(ctx.source, "영역/음악 시스템이 비활성 상태이거나 존재하지 않는 곡입니다.")
                        0
                    } else if (ServerAudioLibrary.send(ctx.source.playerOrException, "preview", track)) {
                        Messages.success(ctx.source, "내 클라이언트에서 미리듣기: ${track.title.ifEmpty { track.id }}. /wm music reset 으로 영역 음악 복귀")
                        1
                    } else {
                        Messages.error(ctx.source, "음원 파일이 없거나 클라이언트가 음악 패킷을 지원하지 않습니다. 서버 로그를 확인하세요.")
                        0
                    }
                }))
            .then(Commands.literal("reset").requires(Permissions::isAdmin).executes { ctx ->
                WagyumonNetwork.send(ctx.source.playerOrException, MusicPayload("preview", null))
                Messages.success(ctx.source, "미리듣기를 종료했습니다.")
                1
            }))
    }
}
