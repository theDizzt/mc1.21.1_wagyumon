package com.wagyumon.feature.townmap

import com.google.gson.GsonBuilder
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.Messages
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.data.PlayerDataStore
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionEvents
import com.wagyumon.feature.region.RegionModule
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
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
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private var config = TownMapConfig()
    private var image = byteArrayOf()
    private var imageWidth = 0
    private var imageHeight = 0
    private var hash = ""
    private data class Transfer(val token: UUID, var offset: Int = 0)
    private val pending = linkedMapOf<UUID, Transfer>()
    private val opened = mutableMapOf<UUID, Int>()

    override fun onInitialize() {
        Registry.register(BuiltInRegistries.ITEM, Wagyumon.id("town_map"), object : Item(Item.Properties().stacksTo(1)) {
            override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
                if (player is ServerPlayer) open(player)
                return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide)
            }
        })
        WagyumonNetwork.s2c(TownMapPayload.TYPE, TownMapPayload.CODEC)
        WagyumonNetwork.s2c(TownMapChunk.TYPE, TownMapChunk.CODEC)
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
        if (added.isNotEmpty()) PlayerDataStore.edit(player) { data -> added.forEach { data.flags["townmap.visited.$it"] = "true" } }
    }
    override fun onServerStarted(server: MinecraftServer) { reload() }
    override fun onReload() { reload() }
    override fun onDisabled() {
        pending.clear(); opened.clear(); image = byteArrayOf(); config = TownMapConfig()
        imageWidth = 0; imageHeight = 0; hash = ""
    }
    override fun onServerStopping(server: MinecraftServer) { onDisabled(); image = byteArrayOf(); config = TownMapConfig() }
    override fun onPlayerLeave(player: ServerPlayer) { pending.remove(player.uuid); opened.remove(player.uuid) }

    private fun reload(): Boolean = try {
        val directory = ConfigManager.configDir.resolve("townmap")
        Files.createDirectories(directory)
        val file = directory.resolve("map.json")
        if (!Files.exists(file)) Files.newBufferedWriter(file).use { gson.toJson(TownMapConfig(), it) }
        require(Files.size(file) <= 256 * 1024) { "map.json 최대 256 KiB" }
        val next = Files.newBufferedReader(file).use { gson.fromJson(it, TownMapConfig::class.java) }.also { it.validate() }
        val imageFile = directory.resolve("map.png")
        val bytes = if (Files.exists(imageFile)) {
            require(imageFile.toRealPath().parent == directory.toRealPath()) { "map.png는 townmap 폴더 안에 있어야 합니다." }
            require(Files.size(imageFile) in 33..MAP_IMAGE_LIMIT.toLong()) { "map.png 최대 4 MiB" }
            Files.readAllBytes(imageFile)
        } else byteArrayOf()
        var width = 0; var height = 0
        if (bytes.isNotEmpty()) {
            val header = ByteBuffer.wrap(bytes)
            require(header.getLong(0) == -8552249625308161526L && header.getInt(8) == 13 && header.getInt(12) == 0x49484452) { "PNG 이미지만 지원합니다." }
            width = header.getInt(16); height = header.getInt(20)
            require(width in 1..2048 && height in 1..2048) { "지도 최대 2048×2048" }
            val decoded = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(bytes))
                ?: error("지도 PNG를 읽을 수 없습니다.")
            try { require(decoded.width == width && decoded.height == height) { "지도 이미지 크기 불일치" } }
            finally { decoded.flush() }
        }
        val nextHash = if (bytes.isEmpty()) "" else HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
        config = next; image = bytes; imageWidth = width; imageHeight = height; hash = nextHash
        pending.clear()
        Wagyumon.server?.playerList?.players?.forEach { player ->
            runCatching { record(player, RegionModule.current(player).map { region -> region.id }) }
                .onFailure { Wagyumon.LOGGER.warn("타운맵 방문 기록 갱신 실패: {}", player.uuid, it) }
        }
        Wagyumon.LOGGER.info("타운맵 로드: {} / 장소 {}개", config.title, config.places.size)
        true
    } catch (e: Exception) { Wagyumon.LOGGER.error("타운맵 로드 실패: 이전 설정 유지", e); false }

    private fun open(player: ServerPlayer): Int {
        if (!ModuleManager.isEnabled(this)) { Messages.error(player.createCommandSourceStack(), "타운맵이 꺼져 있습니다."); return 0 }
        val tick = player.serverLevel().server.tickCount
        if (opened[player.uuid]?.let { tick - it < 20 } == true) return 0
        opened[player.uuid] = tick
        record(player, RegionModule.current(player).map { it.id })
        val visited = config.places.map { it.region }.filter { PlayerDataStore[player].flags["townmap.visited.$it"] == "true" }.toSet()
        val token = UUID.randomUUID()
        if (!WagyumonNetwork.send(player, TownMapPayload(token, config, visited, image.size, imageWidth, imageHeight, hash))) {
            Messages.error(player.createCommandSourceStack(), "타운맵을 표시하려면 클라이언트도 업데이트하세요."); return 0
        }
        if (image.isNotEmpty()) pending[player.uuid] = Transfer(token)
        return 1
    }
    override fun onServerTick(server: MinecraftServer) {
        // At most four 16 KiB chunks per tick, rotating recipients to avoid starving later players.
        pending.keys.take(4).forEach { uuid ->
            val transfer = pending.remove(uuid) ?: return@forEach
            val player = server.playerList.getPlayer(uuid) ?: return@forEach
            val end = minOf(transfer.offset + MAP_CHUNK, image.size)
            if (end <= transfer.offset) return@forEach
            if (WagyumonNetwork.send(player, TownMapChunk(transfer.token, transfer.offset, image.copyOfRange(transfer.offset, end))) && end < image.size) {
                transfer.offset = end; pending[uuid] = transfer
            }
        }
    }
    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("townmap").executes { open(it.source.playerOrException) }
            .then(Commands.literal("reload").requires { it.hasPermission(2) }.executes {
                if (reload()) { Messages.success(it.source, "타운맵을 다시 읽었습니다. 지도를 다시 열어 확인하세요."); 1 }
                else { Messages.error(it.source, "타운맵 설정 오류. 서버 로그를 확인하세요."); 0 }
            }))
    }
}
