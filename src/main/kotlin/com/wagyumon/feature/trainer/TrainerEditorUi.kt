package com.wagyumon.feature.trainer

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject

import com.wagyumon.core.Messages
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import java.nio.file.Files
import java.security.MessageDigest
import java.util.HexFormat

data class TrainerSummary(val id: String, val name: String)
data class TrainerMusicChoice(val id: String, val title: String)
/** [01] The placed NPC an editor was opened from (wand right-click): shown in the 배치 tab. */
data class TrainerNpcInfo(val uuid: String, val trainerId: String, val x: Double, val y: Double, val z: Double,
    val yaw: Float?, val dimension: String, val sharing: Int, val tags: List<String> = emptyList(), val nameTag: String? = null)
data class TrainerEditorView(val trainers: List<TrainerSummary>, val originalId: String, val revision: String,
    val draft: TrainerDefinition, val message: String = "", val result: String = "open",
    val music: List<TrainerMusicChoice> = emptyList(), val defaultMusic: String = "",
    val npc: TrainerNpcInfo? = null, val nameTag: String? = null)

data class TrainerEditorViewPayload(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerEditorViewPayload>("trainer_editor_view")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerEditorViewPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TrainerEditorViewPayload(buf.readUtf(524288))
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerEditorViewPayload) { buf.writeUtf(value.json, 524288) }
        }
    }
}
data class TrainerEditorRequest(val id: String, val revision: String = "", val json: String = "") : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerEditorRequest>("trainer_editor_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerEditorRequest> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TrainerEditorRequest(buf.readUtf(48), buf.readUtf(64), buf.readUtf(28000))
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerEditorRequest) {
                require(value.json.toByteArray(Charsets.UTF_8).size <= 28000) { "편집 내용이 전송 한도 28 KB를 넘었습니다." }
                buf.writeUtf(value.id, 48); buf.writeUtf(value.revision, 64); buf.writeUtf(value.json, 28000)
            }
        }
    }
}

object TrainerEditorUi {
    private fun musicChoices() = com.wagyumon.feature.region.RegionModule.musicTracks()
        .sortedBy { it.id }.map { TrainerMusicChoice(it.id, it.title.ifEmpty { it.id }.take(48)) }
    val gson = GsonBuilder().disableHtmlEscaping().create()
    private fun revision(bytes: ByteArray) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun register() {
        WagyumonNetwork.s2c(TrainerEditorViewPayload.TYPE, TrainerEditorViewPayload.CODEC)
        WagyumonNetwork.c2s(TrainerEditorRequest.TYPE, TrainerEditorRequest.CODEC) { request, admin ->
            if (!admin.createCommandSourceStack().hasPermission(2)) return@c2s
            if (request.revision == "name_tag") {
                val result = runCatching { TrainerModule.changeNameTag(request.id, request.json) }
                val reply = TrainerEditorView(emptyList(), request.id, "", TrainerDefinition(),
                    result.exceptionOrNull()?.message ?: "네 자리 태그를 변경했습니다.",
                    if (result.isSuccess) "tag_changed" else "error", nameTag = TrainerModule.nameTag(request.id))
                WagyumonNetwork.send(admin, TrainerEditorViewPayload(gson.toJson(reply)))
            } else if (request.json.isEmpty()) open(admin, request.id) else save(admin, request)
        }
    }
    @JvmStatic @JvmOverloads fun open(admin: ServerPlayer, id: String, npc: TrainerNpcInfo? = null, note: String = "") {
        if (!admin.createCommandSourceStack().hasPermission(2)) return
        try {
            val definitions = TrainerConfig.load(resolveSamples = false)
            val draft = if (id.isEmpty()) TrainerDefinition(id = "", name = "새 트레이너") else requireNotNull(definitions[id]) { "트레이너가 없습니다: $id" }
            val view = TrainerEditorView(definitions.values.map { TrainerSummary(it.id, it.name) }, id,
                revision(Files.readAllBytes(TrainerConfig.file)), draft,
                music = musicChoices(), defaultMusic = com.wagyumon.feature.region.RegionModule.defaultTrainerMusic(),
                npc = npc, message = note, nameTag = TrainerModule.nameTag(id))
            if (!WagyumonNetwork.send(admin, TrainerEditorViewPayload(gson.toJson(view)))) Messages.error(admin.createCommandSourceStack(), "클라이언트를 업데이트해야 편집 화면을 열 수 있습니다.")
        } catch (e: Exception) {
            val message = "트레이너 편집기 열기 실패: ${e.message}"
            Messages.error(admin.createCommandSourceStack(), message)
            WagyumonNetwork.send(admin, TrainerEditorViewPayload(gson.toJson(
                TrainerEditorView(emptyList(), id, "", TrainerDefinition(), message.take(500), "error"))))
        }
    }
    private fun save(admin: ServerPlayer, request: TrainerEditorRequest) {
        var problem = ""
        var edited: TrainerDefinition? = null
        val result = TrainerEditor.save(admin.createCommandSourceStack(), { problem = it }) { root ->
            require(request.json.toByteArray(Charsets.UTF_8).size <= 28000)
            require(revision(Files.readAllBytes(TrainerConfig.file)) == request.revision) { "다른 편집으로 파일이 변경되었습니다. 입력 내용을 확인한 뒤 다시 불러오세요." }
            val draft = gson.fromJson(request.json, TrainerDefinition::class.java)
            require(request.id.isEmpty() || draft.id == request.id) { "기존 트레이너 ID는 변경할 수 없습니다." }
            val list = root.getAsJsonArray("trainers")
            val existing = list.firstOrNull { it.asJsonObject.get("id")?.asString == draft.id }?.asJsonObject
            if (request.id.isEmpty()) require(existing == null) { "이미 사용 중인 ID입니다." }
            else require(existing != null) { "트레이너가 삭제되었습니다. 다시 불러오세요." }
            if (draft.battleMusic.isNotEmpty() && draft.battleMusic != existing?.get("battleMusic")?.asString) {
                require(com.wagyumon.feature.region.RegionModule.musicTracks().any { it.id == draft.battleMusic }) {
                    "등록되지 않은 배틀 음악입니다. 음악 설정을 리로드하고 다시 선택하세요."
                }
            }
            if (draft.skinFile.isNotEmpty() && draft.skinFile != existing?.get("skinFile")?.asString) {
                require(TrainerSkins[draft.skinFile] != null) { "스킨 파일이 없습니다: ${draft.skinFile}. 스킨 목록을 새로고침하고 다시 선택하세요." }
            }
            val look = draft.appearance
            if (look.modelKind != "player") {
                require(TrainerModels.exists(look)) {
                    if (look.modelKind == "pokemon") "등록되지 않은 포켓몬입니다: ${look.modelId()}" else "등록되지 않은 몹입니다: ${look.modelId()}"
                }
            }
            val updated = gson.toJsonTree(draft).asJsonObject
            if (existing == null) list.add(updated) else merge(existing, updated)
            edited = draft
        }
        // Error replies preserve the client's draft and revision. Success supplies a fresh snapshot.
        if (result == 1) {
            val draft = checkNotNull(edited)
            val definitions = TrainerConfig.load()
            val view = TrainerEditorView(definitions.values.map { TrainerSummary(it.id, it.name) }, draft.id,
                revision(Files.readAllBytes(TrainerConfig.file)), draft,
                "저장했습니다. 같은 ID의 모든 NPC에 반영됩니다." + com.wagyumon.feature.species.HoehwaDexAudit.warning(
                    com.wagyumon.feature.species.HoehwaDexAudit.partyIssues(draft.partySources())), "saved",
                musicChoices(), com.wagyumon.feature.region.RegionModule.defaultTrainerMusic(), nameTag = TrainerModule.nameTag(draft.id))
            WagyumonNetwork.send(admin, TrainerEditorViewPayload(gson.toJson(view)))
        } else {
            val view = TrainerEditorView(emptyList(), request.id, request.revision, TrainerDefinition(), problem.take(500), "error")
            WagyumonNetwork.send(admin, TrainerEditorViewPayload(gson.toJson(view)))
        }
    }
    private fun merge(target: JsonObject, edited: JsonObject) {
        edited.entrySet().forEach { (key, value) ->
            val old = target.get(key)
            if (old?.isJsonObject == true && value.isJsonObject) merge(old.asJsonObject, value.asJsonObject)
            else target.add(key, value)
        }
    }
}
