package com.wagyumon.feature.polesign

import com.wagyumon.Wagyumon
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import javax.imageio.stream.FileImageInputStream

/** Folder-backed playlist, bounded image decoding and fair, chunked server-to-client delivery. */
object PoleImageLibrary : WagyumonModule {
    override val id = "pole_images"
    private data class Source(val path: Path, val size: Long, val modified: Long)
    private data class Image(val info: PoleImageInfo, val bytes: ByteArray)
    private data class Transfer(var image: Int = 0, var offset: Int = 0)
    private var library = emptyList<Image>()
    private var sources = emptyList<Source>()
    private var generation = 0
    private val pending = linkedMapOf<UUID, Transfer>()
    private val directory get() = ConfigManager.configDir.resolve("polesign/images")
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "wagyumon-pole-images").apply { isDaemon = true } }
    private var loading: CompletableFuture<List<Image>>? = null
    private var reloadRequested = false

    override fun onInitialize() {
        WagyumonNetwork.s2c(PoleImageListPayload.TYPE, PoleImageListPayload.CODEC)
        WagyumonNetwork.s2c(PoleImageChunkPayload.TYPE, PoleImageChunkPayload.CODEC)
    }
    override fun onServerStarted(server: MinecraftServer) { reloadLibrary(server, true) }
    override fun onReload() { Wagyumon.server?.let { reloadLibrary(it, true) } }
    override fun onPlayerJoin(player: ServerPlayer) { send(player) }
    override fun onPlayerLeave(player: ServerPlayer) { pending.remove(player.uuid) }
    override fun onServerStopping(server: MinecraftServer) { clear() }
    override fun onDisabled() {
        clear()
        generation++
        Wagyumon.server?.let { WagyumonNetwork.broadcast(it, PoleImageListPayload(generation, emptyList())) }
    }
    private fun clear() {
        pending.clear(); library = emptyList(); sources = emptyList()
        loading?.cancel(true); loading = null; reloadRequested = false
    }

    private fun scan(): List<Source> {
        Files.createDirectories(directory)
        val root = directory.toRealPath()
        return Files.list(root).use { paths ->
            paths.filter { it.fileName.toString().substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg") }
                .sorted().limit(256).map { path ->
                    runCatching {
                        val real = path.toRealPath()
                        require(real.parent == root && Files.isRegularFile(real))
                        Source(real, Files.size(real), Files.getLastModifiedTime(real).toMillis())
                    }.getOrNull()
                }.filter { it != null }.toList().filterNotNull()
        }
    }
    private fun reloadLibrary(server: MinecraftServer, force: Boolean) {
        if (loading != null) { reloadRequested = reloadRequested || force; return }
        val found = try { scan() } catch (e: Exception) {
            Wagyumon.LOGGER.warn("폴사인 이미지 폴더를 읽지 못했습니다: {}", e.message)
            return
        }
        if (!force && found == sources) return
        sources = found
        loading = CompletableFuture.supplyAsync({ readImages(found) }, worker)
    }
    private fun readImages(found: List<Source>): List<Image> {
        val loaded = mutableListOf<Image>()
        var pixels = 0L
        var bytes = 0L
        for (source in found) {
            if (loaded.size == 32) break
            try {
                require(source.size in 1..(8 * 1024 * 1024).toLong()) { "원본 파일은 최대 8 MiB" }
                FileImageInputStream(source.path.toFile()).use { input ->
                    val readers = ImageIO.getImageReaders(input)
                    require(readers.hasNext()) { "PNG/JPEG 이미지가 아닙니다" }
                    val reader = readers.next()
                    try {
                        reader.input = input
                        val width = reader.getWidth(0)
                        val height = reader.getHeight(0)
                        val area = width.toLong() * height
                        require(width in 1..4096 && height in 1..4096 && area <= 4 * 1024 * 1024) { "최대 변 4096px, 최대 4메가픽셀" }
                        require(pixels + area <= MAX_POLE_LIBRARY_PIXELS) { "전체 이미지 최대 16메가픽셀" }
                        val bitmap = reader.read(0)
                        val encoded = try {
                            ByteArrayOutputStream().use { output ->
                                check(ImageIO.write(bitmap, "PNG", output))
                                output.toByteArray()
                            }
                        } finally { bitmap.flush() }
                        require(encoded.size <= MAX_POLE_IMAGE_BYTES && bytes + encoded.size <= MAX_POLE_LIBRARY_BYTES) { "PNG 변환 후 이미지당 4 MiB, 전체 32 MiB 제한" }
                        val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(encoded))
                        if (loaded.none { it.info.hash == hash }) {
                            loaded += Image(PoleImageInfo(hash, encoded.size, width, height), encoded)
                            pixels += area; bytes += encoded.size
                        }
                    } finally { reader.dispose() }
                }
            } catch (e: Exception) {
                Wagyumon.LOGGER.warn("폴사인 이미지 {} 제외: {}", source.path.fileName, e.message)
            }
        }
        return loaded
    }
    private fun send(player: ServerPlayer) {
        if (WagyumonNetwork.send(player, PoleImageListPayload(generation, library.map { it.info })) && library.isNotEmpty()) {
            pending[player.uuid] = Transfer()
        }
    }
    override fun onServerTick(server: MinecraftServer) {
        loading?.takeIf { it.isDone }?.let { future ->
            loading = null
            runCatching { future.join() }.onSuccess { loaded ->
                library = loaded; generation++; pending.clear()
                server.playerList.players.forEach(::send)
                Wagyumon.LOGGER.info("폴사인 광고 {}장 로드: {}", loaded.size, directory)
            }.onFailure { Wagyumon.LOGGER.warn("폴사인 이미지 로드 실패", it) }
        }
        if (reloadRequested && loading == null) { reloadRequested = false; reloadLibrary(server, true) }
        if (server.tickCount % 100 == 0) reloadLibrary(server, false)
        // 128 KiB/tick globally, 16 KiB/player; rotate so large servers do not starve later joins.
        for (uuid in pending.keys.take(8)) {
            val transfer = pending.remove(uuid) ?: continue
            val player = server.playerList.getPlayer(uuid) ?: continue
            val image = library.getOrNull(transfer.image) ?: continue
            val end = minOf(transfer.offset + POLE_CHUNK_BYTES, image.bytes.size)
            if (!WagyumonNetwork.send(player, PoleImageChunkPayload(generation, image.info.hash, transfer.offset,
                    image.bytes.copyOfRange(transfer.offset, end)))) continue
            transfer.offset = end
            if (end == image.bytes.size) { transfer.image++; transfer.offset = 0 }
            if (transfer.image < library.size) pending[uuid] = transfer
        }
    }
}
