package com.wagyumon.feature.shop

import com.cobblemon.mod.common.api.npc.NPCClasses
import com.wagyumon.Wagyumon
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer

/** 상점 편집기 서버 처리 (OP 전용). 저장하면 shops.json 을 고쳐 쓰고 바로 다시 읽는다. */
object ShopEditor {
    private val gson = ShopConfig.gson
    private fun admin(player: ServerPlayer) = Permissions.isAdmin(player.createCommandSourceStack())

    fun handle(request: ShopEditorRequest, player: ServerPlayer) {
        if (!admin(player)) return
        when (request.action) {
            "open" -> open(player, request.id)
            "save" -> save(player, request)
            "delete" -> delete(player, request.id)
        }
    }

    fun open(player: ServerPlayer, id: String, message: String = "", result: String = "open") {
        if (!admin(player)) return
        try {
            val settings = ShopConfig.read()
            val draft = if (id.isEmpty()) ShopDefinition(id = "", name = "새 상점")
                else requireNotNull(settings.shops.firstOrNull { it.id == id }) { "상점이 없습니다: $id" }
            send(player, ShopEditorView(summaries(settings), id, draft, message, result))
        } catch (e: Exception) {
            error(player, id, "상점 편집기 열기 실패: ${e.message}")
        }
    }

    private fun summaries(settings: ShopSettings) = settings.shops.map { ShopSummary(it.id, it.name) }

    private fun send(player: ServerPlayer, view: ShopEditorView) {
        if (!WagyumonNetwork.send(player, ShopEditorViewPayload(gson.toJson(view))))
            player.sendSystemMessage(Component.literal("[상점] 클라이언트를 업데이트해야 편집 화면을 열 수 있습니다."))
    }

    /** 오류: 클라이언트의 입력 내용은 그대로 두고 메시지만 보낸다. */
    private fun error(player: ServerPlayer, id: String, message: String) =
        send(player, ShopEditorView(emptyList(), id, ShopDefinition(), message.take(500), "error"))

    private fun save(player: ServerPlayer, request: ShopEditorRequest) {
        try {
            val draft = requireNotNull(gson.fromJson(request.json, ShopDefinition::class.java)) { "내용이 비었습니다." }
            draft.name = draft.name.trim()
            ShopConfig.validate(draft, ShopModule::itemExistsFor)
            require(NPCClasses.getByIdentifier(ResourceLocation.parse(draft.npcClass)) != null) { "알 수 없는 NPC 클래스: ${draft.npcClass}" }
            val settings = ShopConfig.read()
            val existing = settings.shops.indexOfFirst { it.id == draft.id }
            if (request.id.isEmpty()) require(existing < 0) { "이미 사용 중인 ID입니다." }
            else {
                require(draft.id == request.id) { "기존 상점 ID는 바꿀 수 없습니다." }
                require(existing >= 0) { "상점이 삭제되었습니다. 다시 불러오세요." }
            }
            if (existing >= 0) settings.shops[existing] = draft else settings.shops.add(draft)
            ShopConfig.validate(settings, ShopModule::itemExistsFor)
            ShopConfig.save(settings)
            ShopModule.reload()
            Wagyumon.LOGGER.info("[상점] {} 이(가) 상점 {} 저장", player.gameProfile.name, draft.id)
            send(player, ShopEditorView(summaries(settings), draft.id, draft, "저장했습니다. 열려 있는 상점 화면은 다시 열면 반영됩니다.", "saved"))
        } catch (e: Exception) {
            if (e !is IllegalArgumentException && e !is com.google.gson.JsonParseException) Wagyumon.LOGGER.error("[상점] 저장 실패", e)
            error(player, request.id, "저장 실패: ${e.message}")
        }
    }

    private fun delete(player: ServerPlayer, id: String) {
        try {
            val settings = ShopConfig.read()
            require(settings.shops.removeIf { it.id == id }) { "상점이 없습니다: $id" }
            ShopConfig.save(settings)
            ShopModule.reload()
            Wagyumon.LOGGER.info("[상점] {} 이(가) 상점 {} 삭제", player.gameProfile.name, id)
            open(player, settings.shops.firstOrNull()?.id ?: "", "삭제했습니다. 배치된 상점 NPC는 /wm shop remove 로 치우세요.", "saved")
        } catch (e: Exception) {
            error(player, id, "삭제 실패: ${e.message}")
        }
    }
}
