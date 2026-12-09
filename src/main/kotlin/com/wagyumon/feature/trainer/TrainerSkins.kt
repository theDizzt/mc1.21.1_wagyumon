package com.wagyumon.feature.trainer

import com.wagyumon.Wagyumon
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import javax.imageio.ImageIO
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.nameWithoutExtension

/** One validated skin file from `config/wagyumon/trainer_skins/`. */
class TrainerSkin(val id: String, val path: Path, val bytes: ByteArray, val hash: String)
data class TrainerSkinChoice(val id: String, val hash: String, val size: Int)
/** Server → editor: current skin list, optional notice and optional preview PNG (base64). */
data class TrainerSkinView(val skins: List<TrainerSkinChoice>, val message: String = "",
    val previewId: String = "", val previewHash: String = "", val preview: String = "")

/** action: "list" (list only), "preview" (list + one PNG), "reload" (rescan folder, reapply NPCs). */
data class TrainerSkinRequest(val action: String, val id: String = "") : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerSkinRequest>("trainer_skin_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerSkinRequest> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TrainerSkinRequest(buf.readUtf(16), buf.readUtf(48))
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerSkinRequest) { buf.writeUtf(value.action, 16); buf.writeUtf(value.id, 48) }
        }
    }
}
data class TrainerSkinPayload(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerSkinPayload>("trainer_skin_view")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerSkinPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TrainerSkinPayload(buf.readUtf(262144))
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerSkinPayload) { buf.writeUtf(value.json, 262144) }
        }
    }
}

/**
 * Trainer skin PNG catalog. The files are the source of truth; this is only a validated in-memory index.
 * NPCs receive the image through Cobblemon's synced NPC texture data, so clients need no separate download.
 */
object TrainerSkins {
    const val MAX_BYTES = 64 * 1024
    const val MAX_FILES = 256
    val ID = Regex("[a-z0-9_-]{1,48}")
    val dir: Path get() = ConfigManager.configDir.resolve("trainer_skins")
    @Volatile private var skins: Map<String, TrainerSkin> = emptyMap()

    operator fun get(id: String): TrainerSkin? = skins[id]
    fun choices() = skins.values.map { TrainerSkinChoice(it.id, it.hash, it.bytes.size) }

    /** Rescans the folder. Invalid files are skipped with a reason; returns the problems found. */
    fun reload(): List<String> {
        val problems = mutableListOf<String>()
        val next = sortedMapOf<String, TrainerSkin>()
        try {
            Files.createDirectories(dir)
            val files = Files.list(dir).use { s -> s.filter { it.isRegularFile() && it.extension.equals("png", true) }.sorted().toList() }
            for (file in files) {
                val id = file.nameWithoutExtension
                try {
                    require(id.matches(ID)) { "파일 이름은 소문자·숫자·_·- 1~48자여야 합니다" }
                    require(next.size < MAX_FILES) { "최대 ${MAX_FILES}개까지 읽습니다" }
                    require(Files.size(file) <= MAX_BYTES) { "최대 64 KiB" }
                    val bytes = Files.readAllBytes(file)
                    check(bytes)
                    next[id] = TrainerSkin(id, file, bytes, hash(bytes))
                } catch (e: Exception) { problems += "${file.fileName}: ${e.message}" }
            }
        } catch (e: Exception) { problems += "trainer_skins 폴더를 읽지 못했습니다: ${e.message}" }
        skins = next
        problems.forEach { Wagyumon.LOGGER.warn("[트레이너 스킨] 건너뜀 {}", it) }
        Wagyumon.LOGGER.info("트레이너 스킨 {}개 로드", next.size)
        return problems
    }

    /** PNG signature plus 64×64 dimensions (modern player skin layout with overlay layers). */
    fun check(bytes: ByteArray) {
        require(bytes.size in 8..MAX_BYTES) { "최대 64 KiB" }
        val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        require(bytes.copyOfRange(0, 8).contentEquals(signature)) { "PNG 파일이 아닙니다" }
        val image = requireNotNull(ImageIO.read(ByteArrayInputStream(bytes))) { "이미지를 읽을 수 없습니다" }
        require(image.width == 64 && image.height == 64) { "64×64 스킨만 지원합니다 (현재 ${image.width}×${image.height})" }
    }

    private fun hash(bytes: ByteArray) =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).take(16)

    fun register() {
        WagyumonNetwork.s2c(TrainerSkinPayload.TYPE, TrainerSkinPayload.CODEC)
        WagyumonNetwork.c2s(TrainerSkinRequest.TYPE, TrainerSkinRequest.CODEC) { request, admin ->
            if (!admin.createCommandSourceStack().hasPermission(2)) return@c2s
            when (request.action) {
                "list" -> send(admin)
                "preview" -> {
                    val skin = skins[request.id]
                    if (skin == null) send(admin, "스킨 파일이 없습니다. 목록을 새로고침하세요.")
                    else send(admin, preview = skin)
                }
                "reload" -> {
                    val problems = reload()
                    TrainerModule.refreshSkins()
                    Wagyumon.LOGGER.info("[트레이너 스킨] {} 이(가) 스킨 목록을 새로고침했습니다.", admin.gameProfile.name)
                    send(admin, if (problems.isEmpty()) "스킨 ${skins.size}개를 다시 읽었습니다."
                        else "스킨 ${skins.size}개 로드, ${problems.size}개 건너뜀: ${problems.first()}")
                }
            }
        }
    }

    private fun send(admin: ServerPlayer, message: String = "", preview: TrainerSkin? = null) {
        val view = TrainerSkinView(choices(), message.take(300), preview?.id.orEmpty(), preview?.hash.orEmpty(),
            preview?.let { java.util.Base64.getEncoder().encodeToString(it.bytes) }.orEmpty())
        WagyumonNetwork.send(admin, TrainerSkinPayload(TrainerEditorUi.gson.toJson(view)))
    }
}
