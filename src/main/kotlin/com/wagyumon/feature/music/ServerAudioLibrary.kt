package com.wagyumon.feature.music

import com.wagyumon.Wagyumon
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.network.WagyumonNetwork
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.server.level.ServerPlayer
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID

/** Configured songs plus one administrator audition per player, with bounded tick bandwidth. */
object ServerAudioLibrary {
    private data class Audio(val path: Path, val size: Int, val modified: Long, val hash: String)
    private data class Transfer(val audio: Audio, val stream: InputStream, var offset: Int = 0)
    private var byName = emptyMap<String, Audio>()
    private var byHash = emptyMap<String, Audio>()
    private val offered = mutableMapOf<UUID, MutableSet<String>>()
    private val auditions = mutableMapOf<UUID, Audio>()
    private val indexing = mutableMapOf<UUID, java.util.concurrent.CompletableFuture<Audio?>>()
    private val transfers = linkedMapOf<UUID, Transfer>()
    private val requestedAt = mutableMapOf<UUID, Int>()

    var preload = MusicPreload()
        private set

    fun catalog(player: ServerPlayer, tracks: List<MusicTrack>, action: String) {
        val files = linkedMapOf<String, Int>()
        if (preload.enabled) for (track in tracks) {
            for (name in listOf(track.introFile, track.file)) {
                val audio = byName[name] ?: continue
                files[audio.hash] = audio.size
            }
        }
        offered.getOrPut(player.uuid) { mutableSetOf() }.addAll(files.keys)
        WagyumonNetwork.send(player, AudioCatalog(files, preload.cacheSizeMiB, preload.showProgress, action))
    }

    fun register() {
        WagyumonNetwork.s2c(AudioCatalog.TYPE, AudioCatalog.CODEC)
        WagyumonNetwork.s2c(AudioChunkPayload.TYPE, AudioChunkPayload.CODEC)
        WagyumonNetwork.c2s(AudioRequestPayload.TYPE, AudioRequestPayload.CODEC) { payload, player -> request(player, payload.hash, payload.offset) }
        ServerTickEvents.END_SERVER_TICK.register { server ->
            if (transfers.isEmpty()) return@register
            // Rotate after every chunk. Preserve the next player's turn when the global budget runs out.
            val perPlayer = preload.playerBytesPerTick
            var remaining = preload.globalBytesPerTick
            val spent = mutableMapOf<UUID, Int>()
            while (remaining > 0 && transfers.isNotEmpty()) {
                val uuid = transfers.keys.first()
                val allowance = perPlayer - (spent[uuid] ?: 0)
                if (allowance == 0) break
                val transfer = transfers.remove(uuid) ?: continue
                val player = server.playerList.getPlayer(uuid)
                if (player == null) { runCatching { transfer.stream.close() }; continue }
                try {
                    val bytes = transfer.stream.readNBytes(minOf(AUDIO_CHUNK_BYTES, remaining, allowance, transfer.audio.size - transfer.offset))
                    check(bytes.isNotEmpty()) { "Audio file changed while streaming" }
                    WagyumonNetwork.send(player, AudioChunkPayload(transfer.audio.hash, transfer.audio.size, transfer.offset, bytes))
                    remaining -= bytes.size
                    spent[uuid] = perPlayer - allowance + bytes.size
                    transfer.offset += bytes.size
                    if (transfer.offset == transfer.audio.size) transfer.stream.close() else transfers[uuid] = transfer
                } catch (e: Exception) {
                    runCatching { transfer.stream.close() }
                    unavailable(player, transfer.audio.hash)
                    Wagyumon.LOGGER.warn("음원 전송 실패: {}", transfer.audio.path.fileName, e)
                }
            }
        }
    }

    fun reload(tracks: List<MusicTrack>) {
        val settings = MusicPreload.load()
        val loaded = index(tracks.flatMap { listOf(it.file, it.introFile) }.filter(String::isNotEmpty).distinct())
        clear()
        preload = settings
        byName = loaded
        byHash = loaded.values.associateBy { it.hash }
    }

    /** Called only after the editor checks administrator access and validates the basename. */
    internal fun waveform(player: ServerPlayer, name: String) {
        val id = player.uuid
        val server = player.server
        val job = java.util.concurrent.CompletableFuture.supplyAsync { index(listOf(name))[name] }
        indexing.put(id, job)?.cancel(false)
        job.whenCompleteAsync({ audio, _ ->
            if (indexing.remove(id, job) && server.playerList.getPlayer(id) === player) {
                auditions.remove(id)
                val track = audio?.let {
                    auditions[id] = it
                    MusicTrack(id = "wave", title = name, file = it.hash)
                }
                WagyumonNetwork.send(player, MusicPayload("wave", track))
            }
        }, server)
    }

    private fun index(names: List<String>): Map<String, Audio> {
        val root = ConfigManager.configDir.resolve("music")
        Files.createDirectories(root)
        val realRoot = root.toRealPath()
        val loaded = mutableMapOf<String, Audio>()
        for (name in names) {
            try {
                val path = realRoot.resolve(name).toRealPath()
                require(path.parent == realRoot && Files.isRegularFile(path)) { "음원 폴더 밖의 파일" }
                val size = Files.size(path)
                require(size in 4..MAX_AUDIO_BYTES.toLong()) { "음원은 최대 32 MiB" }
                val digest = MessageDigest.getInstance("SHA-256")
                Files.newInputStream(path).use { input ->
                    val header = input.readNBytes(4)
                    require(header.contentEquals(byteArrayOf(79, 103, 103, 83))) { "OGG 파일이 아닙니다" }
                    digest.update(header)
                    val buffer = ByteArray(64 * 1024)
                    var count = input.read(buffer)
                    while (count >= 0) { digest.update(buffer, 0, count); count = input.read(buffer) }
                }
                loaded[name] = Audio(path, size.toInt(), Files.getLastModifiedTime(path).toMillis(), HexFormat.of().formatHex(digest.digest()))
            } catch (e: Exception) {
                Wagyumon.LOGGER.warn("음원 {} 사용 불가: {}. config/wagyumon/music 에 OGG 파일을 넣고 /wm region reload", name, e.message)
            }
        }
        return loaded
    }

    fun send(player: ServerPlayer, layer: String, track: MusicTrack?): Boolean {
        val resolved = resolve(player, track)
        return WagyumonNetwork.send(player, MusicPayload(layer, resolved)) && (track == null || resolved != null)
    }

    /** Resolve server file names and authorize their hashes for a battle-scoped payload. */
    fun resolve(player: ServerPlayer, track: MusicTrack?): MusicTrack? {
        val resolved = track?.let {
            val file = if (it.file.isEmpty()) "" else byName[it.file]?.hash ?: return@let null
            val intro = if (it.introFile.isEmpty()) "" else byName[it.introFile]?.hash ?: return@let null
            it.copy(file = file, introFile = intro)
        }
        val allowed = offered.getOrPut(player.uuid) { mutableSetOf() }
        resolved?.let { allowed.addAll(listOf(it.file, it.introFile).filter(String::isNotEmpty)) }
        // Never accumulate more than the finite configured library.
        allowed.retainAll(byHash.keys)
        return resolved
    }

    private fun request(player: ServerPlayer, hash: String, offset: Int) {
        val tick = player.server.tickCount
        if (tick - (requestedAt[player.uuid] ?: (tick - 1)) < 1) { unavailable(player, hash); return }
        requestedAt[player.uuid] = tick
        val audio = auditions[player.uuid]?.takeIf { it.hash == hash }
            ?: byHash[hash]?.takeIf { hash in offered[player.uuid].orEmpty() }
        if (audio == null || offset >= audio.size) { unavailable(player, hash); return }
        transfers.remove(player.uuid)?.let { runCatching { it.stream.close() } }
        try {
            check(Files.size(audio.path) == audio.size.toLong() && Files.getLastModifiedTime(audio.path).toMillis() == audio.modified)
            val input = Files.newInputStream(audio.path)
            try {
                input.skipNBytes(offset.toLong())
                transfers[player.uuid] = Transfer(audio, input, offset)
            } catch (e: Exception) { input.close(); throw e }
        } catch (e: Exception) { unavailable(player, hash) }
    }

    private fun unavailable(player: ServerPlayer, hash: String) {
        WagyumonNetwork.send(player, AudioChunkPayload(hash, 0, 0, byteArrayOf()))
    }

    fun leave(uuid: UUID) {
        transfers.remove(uuid)?.let { runCatching { it.stream.close() } }
        indexing.remove(uuid)?.cancel(false)
        auditions.remove(uuid)
        offered.remove(uuid)
        requestedAt.remove(uuid)
    }

    fun clear() {
        transfers.values.forEach { runCatching { it.stream.close() } }
        indexing.values.toList().forEach { it.cancel(false) }
        indexing.clear(); auditions.clear()
        transfers.clear(); offered.clear(); requestedAt.clear()
    }
}
