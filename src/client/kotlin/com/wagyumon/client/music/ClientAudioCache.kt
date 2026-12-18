package com.wagyumon.client.music

import com.wagyumon.Wagyumon
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.feature.music.AudioCatalog
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback
import net.minecraft.network.chat.Component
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
        val hash: String, val background: Boolean, val data: ByteArrayOutputStream = ByteArrayOutputStream(),
        var total: Int = -1, var lastTick: Int = 0,
    )
    private var pending: Download? = null
    var pinned: Set<String> = emptySet()

    private val bundled = mutableSetOf<String>()
    private var offered = emptyMap<String, Int>()
    private fun plan() {
        catalog = com.wagyumon.feature.music.preloadPlan(offered, budget, bundled)
    }
    private var catalog = emptyMap<String, Int>()
    private var budget = 512L * 1024 * 1024
    private var show = true
    private var verify = false
    private var requestTick = -1
    private var partial: Pair<String, ByteArray>? = null
    private val partialPath get() = root.resolve("preload.part")

    fun register() {
        WagyumonClientNetwork.receive(AudioCatalog.TYPE) { data, _ ->
            when (data.action) {
                "cache" -> report()
                else -> {
                    if (data.action == "reset" || data.action == "verify") {
                        if (data.action == "verify") {
                            ready.clear(); checked.clear(); retryAt.clear(); bundled.clear()
                        } else {
                            savePartial()
                            pending = null
                        }
                        verify = data.action == "verify"
                    }
                    budget = data.budget * 1024L * 1024
                    show = data.show
                    offered = data.files
                    plan()
                    if (data.action == "preload" || data.action == "verify") report()
                }
            }
        }
        HudRenderCallback.EVENT.register { g, _ ->
            val mc = Minecraft.getInstance()
            if (!show || mc.options.hideGui || catalog.isEmpty() || mc.screen != null) return@register
            val count = catalog.keys.count { it in ready }
            if (count == catalog.size) return@register
            val total = catalog.values.sumOf { it.toLong() }
            val done = completed()
            val percent = (done * 100 / total).coerceIn(0, 99)
            val x = 6
            val y = g.guiHeight() - 81
            g.fill(x, y, x + 158, y + 33, 0xD0111C2A.toInt())
            g.drawString(mc.font, "음원 준비   $count / ${catalog.size}   $percent%", x + 6, y + 4, 0xFFFFFF, false)
            g.fill(x + 6, y + 16, x + 152, y + 19, 0xFF39485C.toInt())
            g.fill(x + 6, y + 16, x + 6 + (146 * done / total).toInt().coerceIn(0, 146), y + 19, 0xFF52E1B8.toInt())
            val state = if (pending == null && checking.isEmpty() && catalog.keys.any { clock < (retryAt[it] ?: 0) })
                "재시도 대기" else if (pending != null) "다운로드" else "파일 확인"
            g.drawString(mc.font, "$state   ${done / 1048576} / ${total / 1048576} MiB", x + 6, y + 22, 0xADC8DC, false)
        }
    }

    private fun completed() = catalog.entries.sumOf { (hash, size) ->
        if (hash in ready) size.toLong() else pending?.takeIf { it.hash == hash }?.data?.size()?.toLong() ?: 0L
    }

    private fun report() {
        val total = catalog.values.sumOf { it.toLong() }
        val count = catalog.keys.count { it in ready }
        val text = if (catalog.isEmpty()) "사전 로딩 대상 없음" else
            "음원 준비 $count / ${catalog.size}개 · ${completed() / 1048576} / ${total / 1048576} MiB · 캐시 한도 ${budget / 1048576} MiB"
        val target = if (offered.size > catalog.size) " · 용량 제한으로 ${offered.size - catalog.size}개 제외" else ""
        Minecraft.getInstance().player?.displayClientMessage(Component.literal(text + target), false)
    }

    fun background() {
        if (catalog.isEmpty() || pending != null || checking.isNotEmpty()) return
        val next = catalog.keys.firstOrNull { it !in ready && clock >= (retryAt[it] ?: 0) }
        if (next != null) ensure(next, true)
        else if (verify && catalog.keys.all { it in ready }) { verify = false; report() }
    }

    // Retain only one incomplete file. Its bytes must pass the full SHA-256 check before playback.
    private fun savePartial() {
        val d = pending ?: return
        if (d.data.size() == 0) return
        checked.remove(d.hash)
        io.execute {
            runCatching {
                Files.createDirectories(root)
                Files.newOutputStream(partialPath).use { out ->
                    out.write(d.hash.toByteArray(Charsets.US_ASCII))
                    d.data.writeTo(out)
                }
            }.onFailure { Wagyumon.LOGGER.warn("음원 이어받기 저장 실패", it) }
        }
    }

    fun tick() {
        clock++
        pending?.let { if (clock - it.lastTick > 600) fail(it.hash, "전송 시간 초과") }
    }

    fun progress(hash: String): String {
        if (clock < (retryAt[hash] ?: 0)) return "다운로드 실패 · 재시도 대기"
        val d = pending?.takeIf { it.hash == hash && it.total > 0 } ?: return "음원 준비 중…"
        return "음원 받는 중  ${100L * d.data.size() / d.total}%"
    }

    fun prefetch(hash: String) { ensure(hash, true) }
    fun ensure(hash: String): Path? = ensure(hash, false)

    private fun ensure(hash: String, background: Boolean): Path? {
        require(isAudioHash(hash))
        ready[hash]?.let {
            if (Files.isRegularFile(it)) return it
            ready.remove(hash); checked.remove(hash)
            if (bundled.remove(hash)) plan()
        }
        if (clock < (retryAt[hash] ?: 0) || hash in checking) return null
        if (hash !in checked) {
            checking.add(hash)
            val session = generation
            val bundle = ConfigManager.configDir.resolve("preload/music/$hash.ogg")
            val cache = root.resolve("$hash.ogg")
            io.execute {
                val valid = com.wagyumon.feature.music.AudioFiles.verified(hash, bundle, cache)
                val prefix = if (valid != null) null else runCatching {
                    if (!Files.isRegularFile(partialPath) || Files.size(partialPath) !in 65L until MAX_AUDIO_BYTES + 64L)
                        return@runCatching null
                    Files.newInputStream(partialPath).use { input ->
                        if (String(input.readNBytes(64), Charsets.US_ASCII) == hash) input.readNBytes(MAX_AUDIO_BYTES) else null
                    }
                }.getOrNull()
                Minecraft.getInstance().execute {
                    if (generation == session) {
                        checking.remove(hash); checked.add(hash)
                        if (valid != null) {
                            ready[hash] = valid
                            if (valid == bundle && bundled.add(hash) && offered.size > catalog.size) plan()
                        }
                        else if (prefix != null) partial = hash to prefix
                    }
                }
            }
        } else if (requestTick != clock && (pending == null || !background && pending?.background == true && pending?.hash != hash)) {
            savePartial()
            val download = Download(hash, background, lastTick = clock)
            partial?.takeIf { it.first == hash }?.let {
                download.data.write(it.second)
                partial = null
                io.execute { runCatching { Files.deleteIfExists(partialPath) } }
            }
            pending = download
            requestTick = clock
            if (!WagyumonClientNetwork.send(AudioRequestPayload(hash, download.data.size()))) fail(hash, "음원 전송을 지원하지 않는 서버")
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
        val limit = budget
        val pins = pinned + chunk.hash + catalog.keys
        io.execute {
            val evicted = mutableSetOf<String>()
            val result = runCatching {
                val data = download.data.toByteArray()
                require(data.size >= 4 && data.take(4) == listOf<Byte>(79, 103, 103, 83)) { "Not an OGG stream" }
                require(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)) == chunk.hash) { "SHA-256 mismatch" }
                Files.createDirectories(root)
                // Keep the current playlist and playing files while pruning old server versions.
                Files.list(root).use { stream ->
                    val files = stream.filter { it.fileName.toString().matches(Regex("[a-f0-9]{64}\\.ogg")) }
                        .sorted(compareBy { Files.getLastModifiedTime(it).toMillis() }).toList()
                    var size = files.sumOf { Files.size(it) }
                    for (file in files) {
                        if (size + data.size <= limit) break
                        if (file.fileName.toString().removeSuffix(".ogg") !in pins) {
                            val length = Files.size(file)
                            if (runCatching { Files.deleteIfExists(file) }.getOrDefault(false)) {
                                size -= length
                                evicted += file.fileName.toString().removeSuffix(".ogg")
                            }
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
                    for (key in evicted) if (key !in bundled) { ready.remove(key); checked.remove(key) }
                    checking.remove(chunk.hash)
                    result.onSuccess { ready[chunk.hash] = it }
                        .onFailure { fail(chunk.hash, it.message ?: "캐시 저장 실패") }
                }
            }
        }
    }

    private fun fail(hash: String, reason: String) {
        if (pending?.hash == hash) pending = null
        retryAt[hash] = clock + 200
        Wagyumon.LOGGER.warn("음원 {}: {}", hash.take(12), reason)
    }

    fun clear() {
        savePartial()
        generation++; pending = null; clock = 0; requestTick = -1
        catalog = emptyMap(); offered = emptyMap(); bundled.clear(); partial = null; verify = false
        ready.clear(); checked.clear(); checking.clear(); retryAt.clear(); pinned = emptySet()
    }
}
