package com.wagyumon.feature.townmap

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.Messages
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.data.PlayerDataStore
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionEvents
import com.wagyumon.feature.region.RegionDefinition
import com.wagyumon.feature.region.RegionModule
import net.minecraft.ChatFormatting
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.core.Registry
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import java.nio.ByteBuffer
import java.nio.file.Files
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID

object TownMapModule : WagyumonModule {
    override val id = "town_map"
    private var config = TownMapConfig()
    private var checkpoints = emptyList<RegionDefinition>()
    /** The townMap section as written in region.json, before regions are merged in (change detection). */
    private var source = TownMapConfig()
    private var regionRevision = -1L
    private var imageInputs: TownMapArtwork.ImageInputs? = null
    private var image = byteArrayOf()
    private var imageWidth = 0
    private var imageHeight = 0
    private var hash = ""
    private var satellite: TownMapSatellite? = null
    private var rendering = false
    private var nextScan = 0
    internal fun satelliteEnabled() = satellite != null
    internal fun railwayReloadStatus(previousRevision: Long): String? {
        if (regionRevision == previousRevision || regionRevision != RegionModule.revision) return null
        return railwayStatus()
    }

    private fun railwayStatus(): String {
        if (railwayError) return "역명판 반영 실패 · 서버 로그 확인"
        if (StationSignIndex.busy || StationSignIndex.failed) return StationSignIndex.status()
        return "노선도 갱신 완료 · 역 ${config.railStations.size}곳 · 노선 ${config.railLines.size}개"
    }
    private fun modeFile(server: MinecraftServer) =
        server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
            .resolve(Wagyumon.MOD_ID).resolve("townmap-mode.txt")
    private data class Transfer(val token: UUID, val bytes: ByteArray, var offset: Int = 0)
    private val pending = linkedMapOf<UUID, Transfer>()
    private val opened = mutableMapOf<UUID, Int>()

    override fun onInitialize() {
        StationSignIndex.register()
        TownMapFlight.register()
        FlightMonuments.register()
        TownWeatherLayer.register()
        Registry.register(BuiltInRegistries.ITEM, Wagyumon.id("town_map"), object : Item(Item.Properties().stacksTo(1)) {
            override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
                if (player is ServerPlayer) open(player)
                return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide)
            }
        })
        WagyumonNetwork.s2c(TownMapPayload.TYPE, TownMapPayload.CODEC)
        WagyumonNetwork.s2c(RailwayUpdate.TYPE, RailwayUpdate.CODEC)
        WagyumonNetwork.s2c(TownMapChunk.TYPE, TownMapChunk.CODEC)
        WagyumonNetwork.c2s(TownMapEditRequest.TYPE, TownMapEditRequest.CODEC) { request, player -> edit(player, request) }
        RegionEvents.CHANGE.register { player, _, current ->
            if (ModuleManager.isEnabled(this)) record(player, current.map { it.id })
        }
    }
    private fun record(player: ServerPlayer, regions: List<String>) {
        if (!ModuleManager.isEnabled(this)) return
        if (player.level().dimension().location().toString() != config.dimension) return
        val configured = config.places.map { it.region }.toSet()
        val flags = PlayerDataStore[player].flags
        val added = regions.filter { it in configured && flags["townmap.visited.$it"] != "true" }
        if (added.isEmpty()) return
        PlayerDataStore.edit(player) { data ->
            added.forEach { data.flags["townmap.visited.$it"] = "true" }
        }
        PlayerDataStore.flush(player.uuid, evict = false)
    }

    private fun checkFooting(player: ServerPlayer) {
        if (!player.isAlive || player.isSpectator || player.isPassenger || player.abilities.flying ||
            !player.onGround() || player.level().dimension().location().toString() != config.dimension) return

        val spots = checkpoints.filter { region ->
            val fly = requireNotNull(region.fly)
            val dx = player.x - fly.x
            val dz = player.z - fly.z
            // Match the outer edge of the blue floor ring, including its center.
            kotlin.math.abs(player.y - fly.y) <= 0.1 && dx * dx + dz * dz <= 0.8 * 0.8 &&
                !TownMapFlight.activated(player, region.id)
        }
        if (spots.isEmpty()) return
        PlayerDataStore.edit(player) { data ->
            for (spot in spots) {
                data.flags["townmap.checkpoint.${spot.id}"] = "true"
                data.flags["townmap.visited.${spot.id}"] = "true"
            }
        }
        PlayerDataStore.flush(player.uuid, evict = false)

        player.serverLevel().sendParticles(player, ParticleTypes.END_ROD, true,
            player.x, player.y + 0.8, player.z, 32, 0.65, 0.45, 0.65, 0.04)
        player.playNotifySound(SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.65f, 1.35f)
        for (spot in spots) {
            val name = spot.fly?.name.orEmpty().trim().ifBlank { placeOf(spot.id)?.name.orEmpty() }
                .ifBlank { spot.name.ifBlank { spot.id } }
            player.sendSystemMessage(Component.literal("공중날기 스팟 활성화! ").withStyle(ChatFormatting.AQUA)
                .append(Component.literal(name).withStyle(ChatFormatting.YELLOW)))
        }
    }
    override fun onServerStarted(server: MinecraftServer) { reload() }
    override fun onReload() { reload() }
    override fun onDisabled() {
        FlightMonuments.clear()
        TownWeatherLayer.clear()
        satellite = null
        imageInputs = null
        rendering = false
        TownMapFlight.clear()
        StationSignIndex.clear()
        railwayError = false
        pending.clear(); opened.clear(); image = byteArrayOf(); config = TownMapConfig()
        checkpoints = emptyList()
        imageWidth = 0; imageHeight = 0; hash = ""
    }
    override fun onServerStopping(server: MinecraftServer) { onDisabled(); image = byteArrayOf(); config = TownMapConfig() }
    override fun onPlayerLeave(player: ServerPlayer) {
        pending.remove(player.uuid)
        opened.remove(player.uuid)
        FlightMonuments.leave(player)
        TownMapFlight.leave(player)
        TownWeatherLayer.leave(player.uuid)
    }

    private var railwayError = false

    private fun publishRailways(base: TownMapConfig) {
        val previous = config
        val next = if (StationSignIndex.busy || StationSignIndex.failed || railwayError) null else
            runCatching { StationSignIndex.apply(base) }.onFailure {
                railwayError = true
                Wagyumon.LOGGER.error("역명판 반영 실패 · 이전 노선도 유지", it)
            }.getOrNull()
        config = next ?: if (previous.dimension == base.dimension && previous.railStations.isNotEmpty())
            base.copy(railStations = previous.railStations, railLines = previous.railLines) else base
        val server = Wagyumon.server
        val railChanged = previous.railStations != config.railStations || previous.railLines != config.railLines
        if (railChanged && server != null && opened.isNotEmpty()) {
            val update = RailwayUpdate(config.railStations, config.railLines)
            server.playerList.players.filter { it.uuid in opened }.forEach { WagyumonNetwork.send(it, update) }
        }
    }

    private fun reload(mode: Boolean? = null, forceImage: Boolean = false): Boolean = try {
        val directory = ConfigManager.configDir.resolve("townmap")
        Files.createDirectories(directory)
        val written = RegionModule.townMapConfig().also { it.validate() }
        val imageFile = directory.resolve("map.png")
        val background = if (Files.exists(imageFile)) {
            require(imageFile.toRealPath().parent == directory.toRealPath()) { "map.png는 townmap 폴더 안에 있어야 합니다." }
            require(Files.size(imageFile) in 33..MAP_IMAGE_LIMIT.toLong()) { "map.png 최대 4 MiB" }
            Files.readAllBytes(imageFile)
        } else byteArrayOf()
        val regions = RegionModule.allRegions()
        val framed = if (background.isEmpty()) TownMapArtwork.fit(written, regions) else written
        val next = withKinds(withRegionPlaces(framed)).also { it.validate() }
        val server = Wagyumon.server
        val useSatellite = server != null && (mode ?: modeFile(server).let { file ->
            if (Files.isRegularFile(file)) Files.readString(file).trim() == "satellite" else background.isEmpty()
        })
        val inputs = TownMapArtwork.imageInputs(next, regions, useSatellite, background)
        val rebuild = forceImage || !inputs.matches(imageInputs)
        if (rebuild) {
            if (background.isNotEmpty()) validateBackground(background)
            val scan = if (useSatellite) TownMapSatellite(next, regions, requireNotNull(server)) else null
            val bytes = scan?.render() ?: TownMapArtwork.render(next, regions, background)
            val header = ByteBuffer.wrap(bytes)
            val width = header.getInt(16)
            val height = header.getInt(20)
            val nextHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
            if (mode != null && server != null) saveMode(server, mode)
            // Publish only after rendering succeeds. An older asynchronous scan cannot replace this image.
            satellite = scan
            rendering = false
            nextScan = 0
            image = bytes; imageWidth = width; imageHeight = height; hash = nextHash
            imageInputs = inputs
        } else if (mode != null && server != null) saveMode(server, mode)
        // In-flight transfers own immutable PNG snapshots, including during a metadata-only refresh.
        source = written
        val level = server?.allLevels?.firstOrNull { it.dimension().location().toString() == next.dimension }
        railwayError = level == null
        if (level != null) StationSignIndex.start(level, next)
        publishRailways(next)
        val mapped = config.places.map { it.region }.toSet()
        checkpoints = RegionModule.definitions().filter {
            it.dimension == config.dimension && it.fly?.enabled == true && it.id in mapped
        }
        regionRevision = RegionModule.revision
        TownWeatherLayer.invalidate()
        TownMapFlight.clear()
        Wagyumon.server?.playerList?.players?.forEach { player ->
            runCatching { record(player, RegionModule.current(player).map { region -> region.id }) }
                .onFailure { Wagyumon.LOGGER.warn("타운맵 방문 기록 갱신 실패: {}", player.uuid, it) }
        }
        Wagyumon.LOGGER.info("타운맵 로드: {} / 장소 {}개 / 배경 {}", config.title, config.places.size, if (rebuild) "생성" else "재사용")
        true
    } catch (e: Exception) { Wagyumon.LOGGER.error("타운맵 로드 실패: 이전 설정 유지", e); false }

    /**
     * Places written in region.json come first and keep their names/positions. Every other region in the
     * map's dimension that is a real place (not a placeholder, and announced on entry - this leaves out the
     * scattered road-gate pieces) is appended at the centre of its area. Shared names get the description.
     */
    private fun withRegionPlaces(map: TownMapConfig): TownMapConfig {
        val listed = map.places.map { it.region }.toSet()
        val candidates = RegionModule.allRegions().filter { region ->
            region.id !in listed && region.dimension == map.dimension &&
                (region.announce || region.fly?.let { it.enabled && it.name.isNotBlank() } == true) &&
                region.properties.get("placeholder")?.takeIf { it.isJsonPrimitive }?.asBoolean != true &&
                region.id.matches(Regex("[a-z0-9_./-]{1,64}")) && region.shapes.isNotEmpty()
        }
        val nameCount = candidates.groupingBy { it.name }.eachCount()
        val added = candidates.sortedByDescending { it.fly?.let { f -> f.enabled && f.name.isNotBlank() } == true }.mapNotNull { region ->
            var minX = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE; var minZ = Double.MAX_VALUE; var maxZ = -Double.MAX_VALUE
            region.shapes.forEach { shape ->
                val xs = if (shape.type == "cuboid") listOf(shape.min[0], shape.max[0]) else shape.points.map { it[0] }
                val zs = if (shape.type == "cuboid") listOf(shape.min[2], shape.max[2]) else shape.points.map { it[1] }
                minX = minOf(minX, xs.min()); maxX = maxOf(maxX, xs.max()); minZ = minOf(minZ, zs.min()); maxZ = maxOf(maxZ, zs.max())
            }
            if (!minX.isFinite() || !minZ.isFinite()) return@mapNotNull null
            val x = (((minX + maxX) / 2 - map.minX) / (map.maxX - map.minX)).coerceIn(0.0, 1.0)
            val y = (((minZ + maxZ) / 2 - map.minZ) / (map.maxZ - map.minZ)).coerceIn(0.0, 1.0)
            val label = region.name.ifBlank { region.id }.let { name ->
                if ((nameCount[region.name] ?: 0) > 1 && region.description.isNotBlank()) "$name · ${region.description}" else name
            }.take(80)
            val spot = region.fly?.takeIf { it.enabled && it.name.isNotBlank() }
            MapPlace(region.id, spot?.name?.trim() ?: label, x, y)
        }
        return map.copy(places = (map.places + added).take(256))
    }

    /** Marker style on the client follows the region's map category. */
    private fun withKinds(map: TownMapConfig): TownMapConfig {
        val regions = RegionModule.allRegions().associateBy { it.id }
        val mapped = map.places.map { it.region }.toSet()
        val places = map.places.map { place ->
            val region = regions[place.region]
            val kind = region?.let { TownMapArtwork.kind(it) } ?: MapKind.guess(place.name)
            val color = if (kind == MapKind.TOWN && region != null) "%06X".format(TownMapArtwork.townColor(region)) else ""
            val pin = region?.fly?.takeIf { it.enabled && region.dimension == map.dimension &&
                it.x in map.minX..map.maxX && it.z in map.minZ..map.maxZ }?.let {
                FlightPin((it.x - map.minX) / (map.maxX - map.minX), (it.z - map.minZ) / (map.maxZ - map.minZ))
            }
            val facilities = region?.properties?.get("mapFacilities")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                ?.asString.orEmpty().trim().take(96)
            // Use the landing point, independent of manually moved map labels.
            val parent = region?.fly?.takeIf { it.enabled && region.dimension == map.dimension }?.let { fly ->
                RegionModule.regionsAt(map.dimension, fly.x, fly.y, fly.z).firstOrNull {
                    it.id in mapped && it.fly?.enabled != true
                }?.id
            }
            place.copy(kind = kind.id, color = color, flightPin = pin, facilities = facilities, parentRegion = parent,
                flightName = region?.fly?.name.orEmpty().trim(), center = region?.isCenter() == true)
        }
        val children = places.groupBy { it.parentRegion }
        return map.copy(places = buildList {
            for (place in children[null].orEmpty()) {
                add(place)
                addAll(children[place.region].orEmpty())
            }
        })
    }

    private fun edit(player: ServerPlayer, request: TownMapEditRequest) {
        if (player.isSpectator || !player.createCommandSourceStack().hasPermission(2)) return
        val forms = com.wagyumon.feature.editor.MapForms
        when (request.action) {
            "move", "paint" -> {
                val message = try { forms.saveMapEdits(player, request.moves, request.terrain) } catch (e: Exception) {
                    player.displayClientMessage(net.minecraft.network.chat.Component.literal("지도 저장 실패: ${e.message}"), false)
                    return
                }
                player.displayClientMessage(net.minecraft.network.chat.Component.literal(message), false)
                open(player, force = true, editing = true)
            }
            "region" -> forms.openRegion(player, request.region)
            "settings" -> forms.openTownMap(player)
        }
    }

    /** Editor: the marker as the map currently shows it (written or automatic). */
    internal fun placeOf(region: String): MapPlace? = config.places.firstOrNull { it.region == region }
    /** Editor: re-read region.json and redraw the map now. */
    internal fun redraw(forceImage: Boolean = false): Boolean = reload(forceImage = forceImage)

    private fun saveMode(server: MinecraftServer, satelliteMode: Boolean) {
        val file = modeFile(server)
        Files.createDirectories(file.parent)
        Files.writeString(file, if (satelliteMode) "satellite" else "normal")
    }

    private fun validateBackground(bytes: ByteArray) {
        val header = ByteBuffer.wrap(bytes)
        require(header.getLong(0) == -8552249625308161526L && header.getInt(8) == 13 && header.getInt(12) == 0x49484452) { "PNG 이미지만 지원합니다." }
        val width = header.getInt(16); val height = header.getInt(20)
        require(width in 1..2048 && height in 1..2048) { "지도 최대 2048×2048" }
        val decoded = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(bytes))
            ?: error("지도 PNG를 읽을 수 없습니다.")
        try { require(decoded.width == width && decoded.height == height) { "지도 이미지 크기 불일치" } }
        finally { decoded.flush() }
    }
    /** Editor: whether an admin-made config/wagyumon/townmap/map.png is used as the background. */
    internal fun hasBackground(): Boolean = Files.exists(ConfigManager.configDir.resolve("townmap").resolve("map.png"))
    /** Editor: writes the drawn map to townmap/map_generated.png (rename to map.png to paint over it). */
    internal fun exportImage(): java.nio.file.Path {
        require(image.isNotEmpty()) { "그려진 지도가 없습니다. 먼저 지도를 다시 그리세요." }
        val file = ConfigManager.configDir.resolve("townmap").resolve("map_generated.png")
        Files.write(file, image)
        return file
    }
    /**
     * Editor: a marker position on the shown map (0~1 of the drawn bounds, which may be auto-fitted) to the
     * 0~1 position stored in region.json (relative to the written townMap bounds).
     */
    internal fun toWritten(x: Double, y: Double): Pair<Double, Double> {
        val shown = config; val written = source
        val wx = shown.minX + x * (shown.maxX - shown.minX); val wz = shown.minZ + y * (shown.maxZ - shown.minZ)
        val rx = (wx - written.minX) / (written.maxX - written.minX); val rz = (wz - written.minZ) / (written.maxZ - written.minZ)
        require(rx in 0.0..1.0 && rz in 0.0..1.0) { "region.json 지도 범위(townMap minX~maxZ) 밖입니다. 지도 범위를 넓히세요." }
        return rx to rz
    }

    internal fun open(player: ServerPlayer, force: Boolean = false, editing: Boolean = false): Int {
        if (!ModuleManager.isEnabled(this)) { Messages.error(player.createCommandSourceStack(), "타운맵이 꺼져 있습니다."); return 0 }
        if ((source != RegionModule.townMapConfig() || regionRevision != RegionModule.revision) && !reload()) return 0
        val tick = player.serverLevel().server.tickCount
        if (!force && opened[player.uuid]?.let { tick - it < 20 } == true) return 0
        opened[player.uuid] = tick
        record(player, RegionModule.current(player).map { it.id })
        val flags = PlayerDataStore[player].flags
        // A checkpoint proves a visit, but a region visit alone never unlocks flight.
        val visited = config.places.map { it.region }.filter {
            flags["townmap.visited.$it"] == "true" || TownMapFlight.activated(player, it)
        }.toSet()
        val token = UUID.randomUUID()
        val flyTargets = TownMapFlight.open(player, token, config)
        if (!WagyumonNetwork.send(player, TownMapPayload(token, config, visited, image.size, imageWidth, imageHeight, hash, flyTargets, TownMapFlight.unavailable(player), TownMapFlight.badgeLocks(player, config), editing))) {
            Messages.error(player.createCommandSourceStack(), "타운맵을 표시하려면 클라이언트도 업데이트하세요."); return 0
        }
        TownWeatherLayer.open(player.uuid, token, config)
        if (image.isNotEmpty()) pending[player.uuid] = Transfer(token, image)
        return 1
    }
    private fun updateSatellite(server: MinecraftServer) {
        val scan = satellite ?: return
        if (rendering || server.tickCount < nextScan || (scan.idle && server.playerList.playerCount == 0)) return
        if (regionRevision != RegionModule.revision) return
        val level = server.allLevels.firstOrNull { it.dimension().location().toString() == config.dimension } ?: return
        if (!scan.step(level)) {
            if (scan.sweepComplete && scan.idle) nextScan = server.tickCount + 100
            return
        }
        rendering = true
        java.util.concurrent.CompletableFuture.supplyAsync {
            val png = scan.render()
            val temp = runCatching { scan.stageCache() }
                .onFailure { Wagyumon.LOGGER.warn("위성 지도 캐시 저장 실패", it) }.getOrNull()
            png to temp
        }.whenComplete { result, error ->
            server.execute {
                val temp = result?.second
                if (temp != null) runCatching {
                    if (satellite === scan) scan.commitCache(temp)
                }.also { runCatching { Files.deleteIfExists(temp) } }
                    .onFailure { Wagyumon.LOGGER.warn("위성 지도 캐시 교체 실패", it) }
                if (satellite !== scan) return@execute
                rendering = false
                nextScan = server.tickCount + if (scan.idle) 100 else 1
                if (error != null) {
                    Wagyumon.LOGGER.warn("위성 지도 합성 실패", error)
                    return@execute
                }
                // Existing transfers keep their own snapshot until the last packet.
                image = result.first
                hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(image))
            }
        }
    }

    override fun onServerTick(server: MinecraftServer) {
        FlightMonuments.tick(server)
        if (StationSignIndex.busy) {
            val world = server.allLevels.firstOrNull { it.dimension().location().toString() == config.dimension }
            if (world != null && StationSignIndex.step(world)) {
                publishRailways(config.copy(railStations = source.railStations, railLines = source.railLines))
                Wagyumon.LOGGER.info(railwayStatus())
            }
        }
        if (server.tickCount % 20 == 0 && regionRevision != RegionModule.revision) reload()
        if (checkpoints.isNotEmpty() && regionRevision == RegionModule.revision) {
            server.playerList.players.forEach(::checkFooting)
        }
        updateSatellite(server)
        // At most four 16 KiB chunks per tick, rotating recipients to avoid starving later players.
        pending.keys.take(4).forEach { uuid ->
            val transfer = pending.remove(uuid) ?: return@forEach
            val player = server.playerList.getPlayer(uuid) ?: return@forEach
            val bytes = transfer.bytes
            val end = minOf(transfer.offset + MAP_CHUNK, bytes.size)
            if (end <= transfer.offset) return@forEach
            if (WagyumonNetwork.send(player, TownMapChunk(transfer.token, transfer.offset, bytes.copyOfRange(transfer.offset, end))) && end < bytes.size) {
                transfer.offset = end; pending[uuid] = transfer
            }
        }
    }
    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        fun mode(name: String, enabled: Boolean) = Commands.literal(name).requires { it.hasPermission(2) }.executes {
            if (reload(enabled)) {
                Messages.success(it.source, if (enabled) "위성 지도 사용 중. 지형 수집 후 지도를 다시 열어 주세요." else "일반 지도로 전환했습니다.")
                1
            } else { Messages.error(it.source, "지도 전환 실패. 서버 로그를 확인하세요."); 0 }
        }
        root.then(Commands.literal("townmap").executes { open(it.source.playerOrException) }
            .then(mode("satellite", true))
            .then(mode("normal", false))
            .then(Commands.literal("edit").requires { it.hasPermission(2) }.executes {
                open(it.source.playerOrException, force = true, editing = true)
            })
            .then(Commands.literal("settings").requires { it.hasPermission(2) }.executes {
                if (com.wagyumon.feature.editor.MapForms.openTownMap(it.source.playerOrException)) 1 else 0
            })
            .then(Commands.literal("reload").requires { it.hasPermission(2) }.executes {
                if (RegionModule.reloadDefinitions() && reload()) { Messages.success(it.source, railwayStatus()); 1 }
                else { Messages.error(it.source, "타운맵 설정 오류. 서버 로그를 확인하세요."); 0 }
            }))
    }
}
