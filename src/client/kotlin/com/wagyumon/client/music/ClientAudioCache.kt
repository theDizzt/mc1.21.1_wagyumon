package com.wagyumon.client.music

import com.wagyumon.Wagyumon
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.feature.music.AudioChunkPayload
import com.wagyumon.feature.music.AudioRequestPayload
import com.wagyumon.feature.music.MAX_AUDIO_BYTES
import com.wagyumon.feature.music.isAudioHash
import net.minecraft.client.Minecraft
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.Executors

/** One bounded download at a time. Cache filenames are hashes, never server-supplied paths. */
object ClientAudioCache {
    private val root get() = ConfigManager.configDir.resolve("cache/music")
    private val io = Executors.newSingleThreadExecutor { task -> Thread(task, "Wagyumon audio cache").apply { isDaemon = true } }
    private val ready = mutableMapOf<String, Path>()
    private val checked = mutableSetOf<String>()
    private val checking = mutableSetOf<String>()
    private val retryAt = mutableMapOf<String, Int>()
    private var clock = 0
    private var generation = 0
    private data class Download(
        val hash: String, val data: ByteArrayOutputStream = ByteArrayOutputStream(),
        var total: Int = -1, var lastTick: Int = 0,
    )
    private var pending: Download? = null
    var pinned: Set<String> = emptySet()

    fun tick() {
        clock++
        pending?.let { if (clock - it.lastTick > 600) fail(it.hash, "전송 시간 초과") }
    }

    fun progress(hash: String): String {
        if (clock < (retryAt[hash] ?: 0)) return "다운로드 실패 · 재시도 대기"
        val d = pending?.takeIf { it.hash == hash && it.total > 0 } ?: return "음원 준비 중…"
        return "음원 받는 중  ${100L * d.data.size() / d.total}%"
    }

    fun ensure(hash: String): Path? {
        require(isAudioHash(hash))
        ready[hash]?.let {
            if (Files.isRegularFile(it)) return it
            ready.remove(hash); checked.remove(hash)
        }
        if (clock < (retryAt[hash] ?: 0) || hash in checking) return null
        if (hash !in checked) {
            checking.add(hash)
            val session = generation
            val path = root.resolve("$hash.ogg")
            io.execute {
                val valid = runCatching {
                    Files.isRegularFile(path) && Files.size(path) in 4..MAX_AUDIO_BYTES.toLong() && digest(path) == hash
                }.getOrDefault(false)
                Minecraft.getInstance().execute {
                    if (generation == session) {
                        checking.remove(hash); checked.add(hash)
                        if (valid) ready[hash] = path
                    }
                }
            }
        } else if (pending == null) {
            pending = Download(hash, lastTick = clock)
            if (!WagyumonClientNetwork.send(AudioRequestPayload(hash))) fail(hash, "음원 전송을 지원하지 않는 서버")
        }
        return null
    }

    fun receive(chunk: AudioChunkPayload) {
        val download = pending ?: return
        if (chunk.hash != download.hash) return
        if (chunk.total == 0) { fail(chunk.hash, "서버에서 음원을 제공할 수 없음"); return }
        if (chunk.offset != download.data.size() || (download.total != -1 && download.total != chunk.total)) {
            fail(chunk.hash, "잘못된 음원 청크 순서"); return
        }
        download.total = chunk.total
        download.lastTick = clock
        download.data.write(chunk.bytes)
        if (download.data.size() != download.total) return
        pending = null
        checking.add(chunk.hash)
        val session = generation
        val pins = pinned + chunk.hash
        io.execute {
            val result = runCatching {
                val data = download.data.toByteArray()
                require(data.size >= 4 && data.take(4) == listOf<Byte>(79, 103, 103, 83)) { "Not an OGG stream" }
                require(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)) == chunk.hash) { "SHA-256 mismatch" }
                Files.createDirectories(root)
                // 256 MiB soft disk budget; currently requested/playing files are pinned.
                Files.list(root).use { stream ->
                    val files = stream.filter { it.fileName.toString().matches(Regex("[a-f0-9]{64}\\.ogg")) }
                        .sorted(compareBy { Files.getLastModifiedTime(it).toMillis() }).toList()
                    var size = files.sumOf { Files.size(it) }
                    for (file in files) {
                        if (size + data.size <= 256L * 1024 * 1024) break
                        if (file.fileName.toString().removeSuffix(".ogg") !in pins) {
                            val length = Files.size(file)
                            if (runCatching { Files.deleteIfExists(file) }.getOrDefault(false)) size -= length
                        }
                    }
                }
                val path = root.resolve("${chunk.hash}.ogg")
                val temporary = Files.createTempFile(root, "download-", ".tmp")
                try {
                    Files.write(temporary, data)
                    Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
                } finally { Files.deleteIfExists(temporary) }
                path
            }
            Minecraft.getInstance().execute {
                if (generation == session) {
                    checking.remove(chunk.hash)
                    result.onSuccess { ready[chunk.hash] = it }
                        .onFailure { fail(chunk.hash, it.message ?: "캐시 저장 실패") }
                }
            }
        }
    }

    private fun digest(path: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(64 * 1024)
            var size = input.read(buffer)
            while (size >= 0) { digest.update(buffer, 0, size); size = input.read(buffer) }
        }
        return HexFormat.of().formatHex(digest.digest())
    }

    private fun fail(hash: String, reason: String) {
        if (pending?.hash == hash) pending = null
        retryAt[hash] = clock + 200
        Wagyumon.LOGGER.warn("음원 {}: {}", hash.take(12), reason)
    }

    fun clear() {
        generation++; pending = null; clock = 0
        ready.clear(); checked.clear(); checking.clear(); retryAt.clear(); pinned = emptySet()
    }
}
