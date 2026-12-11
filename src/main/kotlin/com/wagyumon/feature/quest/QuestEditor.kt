package com.wagyumon.feature.quest

import com.wagyumon.Wagyumon
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer

/** 퀘스트 편집기 서버 처리 (OP 전용). 저장하면 quests.json 을 고쳐 쓰고 바로 다시 읽는다. */
object QuestEditor {
    private val gson = QuestConfig.gson
    private fun admin(player: ServerPlayer) = Permissions.isAdmin(player.createCommandSourceStack())

    fun handle(request: QuestEditorRequest, player: ServerPlayer) {
        if (!admin(player)) return
        when (request.action) {
            "open" -> open(player, request.id)
            "next" -> next(player, request.id)
            "save" -> save(player, request)
            "delete" -> delete(player, request.id)
        }
    }

    fun open(player: ServerPlayer, id: String, message: String = "", result: String = "open") {
        if (!admin(player)) return
        try {
            val settings = QuestConfig.read()
            val draft = if (id.isEmpty()) QuestDefinition(id = "", name = "새 퀘스트")
                else requireNotNull(settings.quests.firstOrNull { it.id == id }) { "퀘스트가 없습니다: $id" }
            send(player, QuestEditorView(summaries(settings), id, draft, message, result))
        } catch (e: Exception) {
            error(player, id, "퀘스트 편집기 열기 실패: ${e.message}")
        }
    }

    /** New draft for the step after [id]: same line, requires [id], given by the NPC that took the report. */
    private fun next(player: ServerPlayer, id: String) {
        try {
            val settings = QuestConfig.read()
            val previous = requireNotNull(settings.quests.firstOrNull { it.id == id }) { "퀘스트가 없습니다: $id" }
            val draft = QuestDefinition(id = "", name = "새 퀘스트", line = previous.line, main = previous.main,
                requires = mutableListOf(previous.id), giver = previous.reportNpc())
            send(player, QuestEditorView(summaries(settings), "", draft,
                "'${previous.name}' 다음 단계 초안입니다. ID·이름·목표를 정해 저장하세요.", "open"))
        } catch (e: Exception) {
            error(player, id, "다음 단계 만들기 실패: ${e.message}")
        }
    }

    private fun summaries(settings: QuestSettings) = settings.quests.map { QuestSummary(it.id, it.name, it.line, it.requires, it.main, it.giver) }

    private fun send(player: ServerPlayer, view: QuestEditorView) {
        val full = if (view.result == "error") view else view.copy(trainers = runCatching { com.wagyumon.feature.trainer.TrainerModule.trainerNames() }.getOrDefault(emptyMap()))
        if (!WagyumonNetwork.send(player, QuestEditorViewPayload(gson.toJson(full))))
            player.sendSystemMessage(Component.literal("[퀘스트] 클라이언트를 업데이트해야 편집 화면을 열 수 있습니다."))
    }

    private fun error(player: ServerPlayer, id: String, message: String) =
        send(player, QuestEditorView(emptyList(), id, QuestDefinition(), message.take(500), "error"))

    private fun save(player: ServerPlayer, request: QuestEditorRequest) {
        try {
            val draft = requireNotNull(gson.fromJson(request.json, QuestDefinition::class.java)) { "내용이 비었습니다." }
            draft.name = draft.name.trim()
            draft.requires = draft.requires.map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
            draft.unlockRegions = draft.unlockRegions.map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
            QuestRules.validate(draft, QuestModule::itemExistsFor)
            val settings = QuestConfig.read()
            val existing = settings.quests.indexOfFirst { it.id == draft.id }
            if (request.id.isEmpty()) require(existing < 0) { "이미 사용 중인 ID입니다." }
            else {
                require(draft.id == request.id) { "기존 퀘스트 ID는 바꿀 수 없습니다." }
                require(existing >= 0) { "퀘스트가 삭제되었습니다. 다시 불러오세요." }
            }
            if (existing >= 0) settings.quests[existing] = draft else settings.quests.add(draft)
            QuestRules.validate(settings, QuestModule::itemExistsFor)
            QuestConfig.save(settings)
            val problem = QuestModule.reload()
            Wagyumon.LOGGER.info("[퀘스트] {} 이(가) 퀘스트 {} 저장", player.gameProfile.name, draft.id)
            val unknownRegions = draft.unlockRegions.filter { id -> com.wagyumon.feature.region.RegionModule.allRegions().none { it.id == id } }
            val trainers = com.wagyumon.feature.trainer.TrainerModule.trainerNames()
            val unknownNpcs = listOf(draft.giver, draft.reporter).filter { it.isNotEmpty() && it !in trainers }.distinct()
            val note = (if (unknownRegions.isEmpty()) "" else " (region.json 에 없는 영역: ${unknownRegions.joinToString()})") +
                (if (unknownNpcs.isEmpty()) "" else " (없는 NPC: ${unknownNpcs.joinToString()})")
            send(player, QuestEditorView(summaries(settings), draft.id, draft, (problem?.let { "저장했지만 다시 읽기 실패: $it" } ?: "저장했습니다.") + note, "saved"))
        } catch (e: Exception) {
            if (e !is IllegalArgumentException && e !is com.google.gson.JsonParseException) Wagyumon.LOGGER.error("[퀘스트] 저장 실패", e)
            error(player, request.id, "저장 실패: ${e.message}")
        }
    }

    private fun delete(player: ServerPlayer, id: String) {
        try {
            val settings = QuestConfig.read()
            settings.quests.firstOrNull { id in it.requires }?.let { throw IllegalArgumentException("'${it.name}'의 선행 퀘스트라 삭제할 수 없습니다.") }
            require(settings.quests.removeIf { it.id == id }) { "퀘스트가 없습니다: $id" }
            QuestConfig.save(settings)
            QuestModule.reload()
            Wagyumon.LOGGER.info("[퀘스트] {} 이(가) 퀘스트 {} 삭제", player.gameProfile.name, id)
            open(player, settings.quests.firstOrNull()?.id ?: "", "삭제했습니다. 플레이어 기록은 남아 있지만 표시되지 않습니다.", "saved")
        } catch (e: Exception) {
            error(player, id, "삭제 실패: ${e.message}")
        }
    }
}
