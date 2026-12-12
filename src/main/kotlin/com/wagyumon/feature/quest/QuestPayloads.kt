package com.wagyumon.feature.quest

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

/** [locked]: 순서 지정 퀘스트에서 앞 목표를 아직 채우지 않음. */
data class QuestObjectiveLine(val text: String, val now: Int, val need: Int, val locked: Boolean = false)
/** state: active(진행 중) · ready(보고 가능) · done(완료). */
data class QuestLogEntry(val id: String, val name: String, val description: String, val main: Boolean, val state: String,
    val objectives: List<QuestObjectiveLine>, val rewards: List<String>, val completions: Long)
/** [19] One read NPC conversation (newest first). first/last: epoch millis. */
data class QuestDialogueEntry(val trainer: String, val name: String, val lines: List<String>, val first: Long, val last: Long,
    val count: Int, val quests: List<String>)
data class QuestLogView(val quests: List<QuestLogEntry>, val dialogues: List<QuestDialogueEntry> = emptyList())

/** Editor list entry; [line]/[requires]/[main] let the client draw quest lines as indented chains. */
data class QuestSummary(val id: String, val name: String, val line: String = "", val requires: List<String> = emptyList(),
    val main: Boolean = false, val giver: String = "")
/** [trainers]: trainer/NPC id → name, for the giver/reporter pickers. */
data class QuestEditorView(val quests: List<QuestSummary>, val originalId: String, val draft: QuestDefinition,
    val message: String = "", val result: String = "open", val trainers: Map<String, String> = emptyMap())

/** 서버 → 클라: 퀘스트 로그 (JSON QuestLogView). */
data class QuestLogPayload(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<QuestLogPayload>("quest_log")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, QuestLogPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = QuestLogPayload(buf.readUtf(1048576))
            override fun encode(buf: RegistryFriendlyByteBuf, value: QuestLogPayload) { buf.writeUtf(value.json, 1048576) }
        }
    }
}

/** 서버 → 클라: 퀘스트 편집기 (JSON QuestEditorView). */
data class QuestEditorViewPayload(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<QuestEditorViewPayload>("quest_editor_view")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, QuestEditorViewPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = QuestEditorViewPayload(buf.readUtf(1048576))
            override fun encode(buf: RegistryFriendlyByteBuf, value: QuestEditorViewPayload) { buf.writeUtf(value.json, 1048576) }
        }
    }
}

/**
 * 클라 → 서버: 편집기 요청. action = open(id, 빈칸: 새 퀘스트) / next(id: 이 퀘스트 다음 단계 새 초안) /
 * save(originalId, json) / delete(id). OP 만 처리.
 */
data class QuestEditorRequest(val action: String, val id: String, val json: String = "") : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        const val MAX_JSON = 28000
        val TYPE = WagyumonNetwork.type<QuestEditorRequest>("quest_editor_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, QuestEditorRequest> {
            override fun decode(buf: RegistryFriendlyByteBuf) = QuestEditorRequest(buf.readUtf(16), buf.readUtf(48), buf.readUtf(MAX_JSON))
            override fun encode(buf: RegistryFriendlyByteBuf, value: QuestEditorRequest) {
                require(value.json.toByteArray(Charsets.UTF_8).size <= MAX_JSON) { "편집 내용이 전송 한도 28 KB를 넘었습니다." }
                buf.writeUtf(value.action, 16); buf.writeUtf(value.id, 48); buf.writeUtf(value.json, MAX_JSON)
            }
        }
    }
}
