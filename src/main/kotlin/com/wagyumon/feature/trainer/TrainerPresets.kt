package com.wagyumon.feature.trainer

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.Messages
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import java.nio.file.Files

/** action: list, load, save, delete. revision "" on save = create only. json = trainer draft (save only). */
data class TrainerPresetRequest(val sequence: Int, val action: String, val id: String = "", val revision: String = "",
    val name: String = "", val json: String = "") : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerPresetRequest>("trainer_preset_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerPresetRequest> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TrainerPresetRequest(buf.readVarInt(), buf.readUtf(16), buf.readUtf(48),
                buf.readUtf(64), buf.readUtf(64), buf.readUtf(28000))
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerPresetRequest) {
                require(value.json.toByteArray(Charsets.UTF_8).size <= 28000) { "편집 내용이 전송 한도 28 KB를 넘었습니다." }
                buf.writeVarInt(value.sequence); buf.writeUtf(value.action, 16); buf.writeUtf(value.id, 48)
                buf.writeUtf(value.revision, 64); buf.writeUtf(value.name, 64); buf.writeUtf(value.json, 28000)
            }
        }
    }
}
data class TrainerPresetPayload(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerPresetPayload>("trainer_preset_view")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerPresetPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TrainerPresetPayload(buf.readUtf(524288))
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerPresetPayload) { buf.writeUtf(value.json, 524288) }
        }
    }
}
/** missing: referenced samples/skins/music that do not exist on this server (shown as warnings, not errors). */
data class TrainerPresetSummary(val id: String, val name: String, val revision: String, val trainerName: String,
    val partySize: Int, val skin: String, val missing: List<String>)
data class TrainerPresetView(val sequence: Int, val result: String, val message: String,
    val presets: List<TrainerPresetSummary> = emptyList(), val trainer: JsonObject? = null, val revision: String = "")

object TrainerPresets {
    private val gson = TrainerEditorUi.gson
    private val store by lazy { TrainerPresetStore(ConfigManager.configDir.resolve("trainer_presets"), ::validate) }

    /** [15] NPC type presets bundled in `data/wagyumon/defaults/trainer_presets/`. */
    val DEFAULT_IDS = listOf("type_route_trainer", "type_elite_trainer", "type_rival", "type_gym_trainer", "type_gym_leader",
        "type_team_grunt", "type_team_admin", "type_team_boss", "type_elite_four", "type_champion", "type_hidden_boss",
        // 비전투 NPC (대화 전용 talkOnly + 말 걸기 이벤트)
        "type_story_npc", "type_quest_npc", "type_shop_npc", "type_heal_npc", "type_center_nurse",
        "type_trade_npc", "type_move_tutor")

    private fun bundled(): Map<String, ByteArray> = DEFAULT_IDS.associateWith { id ->
        checkNotNull(javaClass.getResourceAsStream("/data/wagyumon/defaults/trainer_presets/$id.json")) { "기본 프리셋 리소스 없음: $id" }
            .use { it.readAllBytes() }
    }

    /** Server start: add bundled type presets that were never installed. Existing files are never touched. */
    fun installDefaults(restore: Boolean = false): Pair<List<String>, List<String>> = try {
        store.installDefaults(bundled(), restore).also { (installed, problems) ->
            if ("type_center_nurse" in installed || restore) {
                val skin = java.nio.file.Files.createDirectories(TrainerSkins.dir).resolve("center_daon.png")
                if (java.nio.file.Files.notExists(skin)) {
                    checkNotNull(javaClass.getResourceAsStream("/data/wagyumon/defaults/trainer_skins/center_daon.png"))
                        .use { java.nio.file.Files.copy(it, skin) }
                    TrainerSkins.reload()
                }
            }
            if (installed.isNotEmpty()) Wagyumon.LOGGER.info("[트레이너 프리셋] 기본 유형 프리셋 {}개 설치: {}", installed.size, installed.joinToString())
            problems.forEach { Wagyumon.LOGGER.warn("[트레이너 프리셋] 기본 프리셋 건너뜀 {}", it) }
        }
    } catch (e: Exception) {
        Wagyumon.LOGGER.error("[트레이너 프리셋] 기본 프리셋 설치 실패", e)
        emptyList<String>() to listOf(e.message ?: "설치 실패")
    }

    /** Same rules as trainers.json, with a placeholder ID. Missing sample files are allowed (reported as warnings). */
    private fun validate(trainer: JsonObject) {
        val copy = trainer.deepCopy().apply { addProperty("id", "preset") }
        val definition = requireNotNull(gson.fromJson(copy, TrainerDefinition::class.java)) { "트레이너 정의가 비었습니다." }
        TrainerConfig.validate(TrainerSettings(listOf(definition)), resolveSamples = false)
    }

    fun missing(t: TrainerDefinition): List<String> = buildList {
        val samples = ConfigManager.configDir.resolve("pokemon_samples")
        t.partySources().mapNotNull { runCatching { TrainerParty.sampleId(it) }.getOrNull() }.distinct()
            .filterNot { Files.isRegularFile(samples.resolve("$it.json")) }.forEach { add("샘플 $it") }
        if (t.skinFile.isNotEmpty() && TrainerSkins[t.skinFile] == null) add("스킨 ${t.skinFile}")
        if (t.battleMusic.isNotEmpty() && com.wagyumon.feature.region.RegionModule.musicTracks().none { it.id == t.battleMusic })
            add("음악 ${t.battleMusic}")
    }

    private fun definition(trainer: JsonObject) =
        gson.fromJson(trainer.deepCopy().apply { addProperty("id", "preset") }, TrainerDefinition::class.java)

    private fun summaries() = store.list().sortedBy { it.id }.map { entry ->
        val t = definition(entry.trainer)
        TrainerPresetSummary(entry.id, entry.name, entry.revision, t.name, t.party.size,
            t.skinFile.ifEmpty { t.skinPlayer }, missing(t))
    }

    /** [01] Wand placement screen: (id, name) of every preset, re-read from disk. */
    internal fun choices(): List<Pair<String, String>> { store.reload(); return store.list().sortedBy { it.id }.map { it.id to it.name } }
    /** [01] Trainer body of preset [id] (no ID), for creating a new trainer from it. */
    internal fun trainerOf(id: String): JsonObject = store.readCurrent(id).trainer.deepCopy()

    private fun send(player: ServerPlayer, view: TrainerPresetView) = WagyumonNetwork.send(player, TrainerPresetPayload(gson.toJson(view)))

    fun register() {
        WagyumonNetwork.s2c(TrainerPresetPayload.TYPE, TrainerPresetPayload.CODEC)
        WagyumonNetwork.c2s(TrainerPresetRequest.TYPE, TrainerPresetRequest.CODEC) { request, player ->
            if (player.createCommandSourceStack().hasPermission(2)) handle(player, request)
        }
    }

    private fun handle(player: ServerPlayer, r: TrainerPresetRequest) {
        try {
            require(r.sequence > 0 && r.json.toByteArray(Charsets.UTF_8).size <= 28000)
            var trainer: JsonObject? = null
            var revision = ""
            val message = when (r.action) {
                "list" -> {
                    val problems = store.reload()
                    if (problems.isEmpty()) "프리셋 ${store.list().size}개를 읽었습니다."
                    else "프리셋 ${store.list().size}개 로드, ${problems.size}개 건너뜀: ${problems.first()}"
                }
                "load" -> {
                    val entry = store.readCurrent(r.id)
                    trainer = entry.trainer; revision = entry.revision
                    val missing = missing(definition(entry.trainer))
                    if (missing.isEmpty()) "프리셋 '${entry.name}'을(를) 편집기에 적용했습니다. 저장을 눌러 반영하세요."
                    else "프리셋을 적용했지만 이 서버에 없는 항목이 있습니다: ${missing.joinToString()}. 저장 전에 교체하세요."
                }
                "save" -> {
                    // Normalise through the data class so every field is present, then drop the trainer's own ID.
                    val draft = requireNotNull(gson.fromJson(r.json, TrainerDefinition::class.java)) { "초안이 비었습니다." }
                    val normalized = gson.toJsonTree(draft).asJsonObject.also { it.remove("id") }
                    val entry = store.save(r.id, r.name, normalized, r.revision)
                    revision = entry.revision
                    Wagyumon.LOGGER.info("[트레이너 프리셋] {} 저장: {}", player.gameProfile.name, r.id)
                    if (r.revision.isEmpty()) "프리셋 '${r.id}'을(를) 새로 저장했습니다."
                    else "프리셋 '${r.id}'을(를) 덮어썼습니다. 이전 내용은 .json.bak에 보존됩니다."
                }
                "delete" -> {
                    store.delete(r.id, r.revision)
                    Wagyumon.LOGGER.info("[트레이너 프리셋] {} 삭제: {}", player.gameProfile.name, r.id)
                    "프리셋을 삭제했습니다. 이전 내용은 .json.bak에 보존됩니다."
                }
                else -> error("알 수 없는 프리셋 작업입니다.")
            }
            send(player, TrainerPresetView(r.sequence, r.action, message.take(500), summaries(), trainer, revision))
        } catch (e: Exception) {
            send(player, TrainerPresetView(r.sequence, "error", (e.message ?: "프리셋 처리 실패").take(500), runCatching { summaries() }.getOrDefault(emptyList())))
        }
    }

    fun commands(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("presets")
        .executes { ctx ->
            val list = runCatching { store.reload(); summaries() }
            list.onSuccess { presets ->
                ctx.source.sendSuccess({ Component.literal("트레이너 프리셋 ${presets.size}개: " +
                    presets.joinToString { p -> p.id + if (p.missing.isEmpty()) "" else "(누락 ${p.missing.size})" }.ifEmpty { "없음" }) }, false)
            }.onFailure { Messages.error(ctx.source, "프리셋 목록 실패: ${it.message}") }
            if (list.isSuccess) 1 else 0
        }
        .then(Commands.literal("restore_defaults").executes { ctx ->
            val (installed, problems) = installDefaults(restore = true)
            ctx.source.sendSuccess({ Component.literal(
                (if (installed.isEmpty()) "복원할 기본 유형 프리셋이 없습니다 (기존 파일은 덮어쓰지 않습니다)."
                else "기본 유형 프리셋 ${installed.size}개를 복원했습니다: ${installed.joinToString()}") +
                    if (problems.isEmpty()) "" else " / 실패 ${problems.size}개: ${problems.first()}") }, true)
            1
        })
}
