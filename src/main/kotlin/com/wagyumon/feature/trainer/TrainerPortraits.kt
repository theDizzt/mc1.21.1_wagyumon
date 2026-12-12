package com.wagyumon.feature.trainer

import com.wagyumon.Wagyumon
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import javax.imageio.ImageIO
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.nameWithoutExtension

/** C2S: send me portrait [id]. */
data class PortraitRequest(val id: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<PortraitRequest>("portrait_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, PortraitRequest> {
            override fun decode(buf: RegistryFriendlyByteBuf) = PortraitRequest(buf.readUtf(48))
            override fun encode(buf: RegistryFriendlyByteBuf, value: PortraitRequest) { buf.writeUtf(value.id, 48) }
        }
    }
}
/** S2C: PNG bytes of portrait [id] (empty: not found). */
data class PortraitPayload(val id: String, val hash: String, val png: ByteArray) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<PortraitPayload>("portrait")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, PortraitPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = PortraitPayload(buf.readUtf(48), buf.readUtf(32), buf.readByteArray(TrainerPortraits.MAX_BYTES))
            override fun encode(buf: RegistryFriendlyByteBuf, value: PortraitPayload) {
                buf.writeUtf(value.id, 48); buf.writeUtf(value.hash, 32); buf.writeByteArray(value.png)
            }
        }
    }
}

/**
 * [18] Dialogue portraits: `config/wagyumon/portraits/<id>.png` and expressions `<id>_<face>.png`
 * (PNG, up to 512×512 and 256 KiB). Clients download each one on first use and cache it by hash.
 */
object TrainerPortraits {
    const val MAX_BYTES = 256 * 1024
    const val MAX_FILES = 512
    const val MAX_SIZE = 512
    val ID = Regex("[a-z0-9_-]{1,48}")
    private class Portrait(val bytes: ByteArray, val hash: String)
    @Volatile private var portraits: Map<String, Portrait> = emptyMap()
    val dir: Path get() = ConfigManager.configDir.resolve("portraits")

    fun hash(id: String): String? = portraits[id]?.hash
    fun ids(): Set<String> = portraits.keys

    /** Portrait IDs to try for a line, best first: `<base>_<face>`, then `<base>`. */
    fun candidates(base: String, face: String): List<String> =
        if (base.isEmpty()) emptyList() else listOfNotNull(if (face.isNotEmpty()) "${base}_$face" else null, base)

    fun reload(): List<String> {
        val problems = mutableListOf<String>()
        val next = sortedMapOf<String, Portrait>()
        try {
            Files.createDirectories(dir)
            val files = Files.list(dir).use { s -> s.filter { it.isRegularFile() && it.extension.equals("png", true) }.sorted().toList() }
            for (file in files) {
                val id = file.nameWithoutExtension
                try {
                    require(id.matches(ID)) { "파일 이름은 소문자·숫자·_·- 1~48자여야 합니다" }
                    require(next.size < MAX_FILES) { "최대 ${MAX_FILES}개까지 읽습니다" }
                    require(Files.size(file) <= MAX_BYTES) { "최대 256 KiB" }
                    val bytes = Files.readAllBytes(file)
                    val image = requireNotNull(ImageIO.read(ByteArrayInputStream(bytes))) { "PNG 이미지를 읽을 수 없습니다" }
                    require(image.width in 1..MAX_SIZE && image.height in 1..MAX_SIZE) { "최대 ${MAX_SIZE}×${MAX_SIZE}" }
                    next[id] = Portrait(bytes, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).take(16))
                } catch (e: Exception) { problems += "${file.fileName}: ${e.message}" }
            }
        } catch (e: Exception) { problems += "portraits 폴더를 읽지 못했습니다: ${e.message}" }
        portraits = next
        problems.forEach { Wagyumon.LOGGER.warn("[초상화] 건너뜀 {}", it) }
        Wagyumon.LOGGER.info("대화 초상화 {}개 로드", next.size)
        return problems
    }

    private val requests = HashMap<java.util.UUID, Pair<Int, Int>>()
    fun leave(player: net.minecraft.server.level.ServerPlayer) { requests.remove(player.uuid) }

    fun register() {
        WagyumonNetwork.s2c(PortraitPayload.TYPE, PortraitPayload.CODEC)
        WagyumonNetwork.c2s(PortraitRequest.TYPE, PortraitRequest.CODEC) { request, player ->
            // At most 64 downloads per player per minute (each up to 256 KiB).
            val minute = player.server.tickCount / 1200
            val (at, used) = requests[player.uuid] ?: (minute to 0)
            val count = if (at == minute) used + 1 else 1
            requests[player.uuid] = minute to count
            if (count > 64) return@c2s
            val p = portraits[request.id]
            WagyumonNetwork.send(player, PortraitPayload(request.id.take(48), p?.hash.orEmpty(), p?.bytes ?: ByteArray(0)))
        }
    }
}
