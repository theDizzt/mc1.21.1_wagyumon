package com.wagyumon.feature.species

import com.wagyumon.Wagyumon
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.server.level.ServerPlayer

/**
 * 관리자용 종 데이터 편집기 (서버 쪽). 개체 편집기와 별개로, 그 종 전체(모든 플레이어의 모든 개체)에 적용된다.
 *
 * 흐름: [저장] → species_overrides.json 에 기록 → [반영] (= /reload) → [SpeciesOverrides] 가 종 데이터에 덮어씀.
 */
object SpeciesEditor {
    fun register() {
        SpeciesOverrides.register()
        DexPatchPayload.register()
        GenderlessGenders.register()
        WagyumonNetwork.s2c(SpeciesOpenPayload.TYPE, SpeciesOpenPayload.CODEC)
        WagyumonNetwork.s2c(SpeciesDetailPayload.TYPE, SpeciesDetailPayload.CODEC)
        WagyumonNetwork.c2s(SpeciesRequestPayload.TYPE, SpeciesRequestPayload.CODEC) { payload, admin ->
            if (!isAdmin(admin)) return@c2s
            sendDetail(admin, payload.species, "", true)
        }
        WagyumonNetwork.c2s(SpeciesSavePayload.TYPE, SpeciesSavePayload.CODEC) { payload, admin ->
            if (!isAdmin(admin)) return@c2s
            handleSave(admin, payload)
        }
        WagyumonNetwork.c2s(SpeciesDeletePayload.TYPE, SpeciesDeletePayload.CODEC) { payload, admin ->
            if (!isAdmin(admin)) return@c2s
            val removed = SpeciesOverrides.delete(payload.species)
            if (removed) Wagyumon.LOGGER.info("[종 편집] {} 이(가) {} 의 서버 전용 데이터를 지웠습니다", admin.gameProfile.name, payload.species)
            sendDetail(admin, payload.species, if (removed) "수정을 지웠습니다. [반영]을 누르면 원래 값으로 돌아갑니다." else "지울 수정이 없습니다.", removed)
        }
        WagyumonNetwork.c2s(SpeciesReloadPayload.TYPE, SpeciesReloadPayload.CODEC) { payload, admin ->
            if (!isAdmin(admin)) return@c2s
            reload(admin, payload.species)
        }
    }

    private fun isAdmin(player: ServerPlayer): Boolean {
        if (Permissions.isAdmin(player.createCommandSourceStack())) return true
        Wagyumon.LOGGER.warn("[종 편집] 권한 없는 요청을 무시했습니다: {}", player.gameProfile.name)
        return false
    }

    /** 편집 화면을 연다. [focus] 가 있으면 그 종을 바로 보여 준다. 클라이언트에 Wagyumon 이 없으면 false. */
    fun open(admin: ServerPlayer, focus: String): Boolean =
        WagyumonNetwork.send(admin, SpeciesOpenPayload(focus, SpeciesOverrides.status()))

    private fun sendDetail(admin: ServerPlayer, id: String, message: String, success: Boolean) {
        val live = SpeciesOverrides.live(id)?.takeIf { HoehwaDex.allows(id) }
        val payload = if (live == null) {
            SpeciesDetailPayload(id, null, null, null, SpeciesOverrides.status(), "없는 종이거나 회화 본토·비경 도감에 없는 종입니다: $id", false)
        } else {
            SpeciesDetailPayload(id, live, SpeciesOverrides.original(id), SpeciesOverrides.saved(id), SpeciesOverrides.status(), message, success)
        }
        WagyumonNetwork.send(admin, payload)
    }

    private fun handleSave(admin: ServerPlayer, payload: SpeciesSavePayload) {
        val id = payload.species
        val before = (SpeciesOverrides.saved(id) ?: SpeciesOverrides.original(id))?.takeIf { HoehwaDex.allows(id) }
        if (before == null) {
            sendDetail(admin, id, "없는 종입니다: $id", false)
            return
        }
        val errors = SpeciesOverrides.validate(payload.data)
        if (errors.isNotEmpty()) {
            sendDetail(admin, id, errors.joinToString(" / "), false)
            return
        }
        val override = SpeciesOverrides.save(id, payload.data)
        Wagyumon.LOGGER.info("[종 편집] {} 이(가) {} 을(를) 저장했습니다: {}", admin.gameProfile.name, id, describe(before, payload.data))
        val message = if (override.isEmpty()) "원래 값과 같아서 수정을 지웠습니다. [반영]을 눌러 적용하세요."
        else "저장했습니다. [반영]을 눌러야 서버에 적용됩니다."
        sendDetail(admin, id, message, true)
    }

    /** /reload 와 같다. 끝나면 결과를 보낸다. */
    private fun reload(admin: ServerPlayer, focus: String) {
        val server = admin.server
        Wagyumon.LOGGER.info("[종 편집] {} 이(가) 서버 전용 종 데이터를 반영합니다 (데이터 리로드)", admin.gameProfile.name)
        server.reloadResources(server.packRepository.selectedIds).whenComplete { _, error ->
            server.execute {
                val player = server.playerList.getPlayer(admin.uuid) ?: return@execute
                val ok = error == null
                val message = if (ok) "반영했습니다. 모든 플레이어에게 적용됩니다." else "반영하지 못했습니다: ${error?.message}"
                if (focus.isNotEmpty()) sendDetail(player, focus, message, ok) else open(player, "")
            }
        }
    }

    /** 로그용 요약: 바뀐 묶음과 값. */
    private fun describe(before: SpeciesData, after: SpeciesData): String {
        val parts = ArrayList<String>()
        if (!after.sameTypes(before)) parts += "타입 ${before.primaryType}/${before.secondaryType} → ${after.primaryType}/${after.secondaryType}"
        if (!after.sameStats(before)) parts += "종족값 ${before.baseStats} → ${after.baseStats}"
        if (!after.sameAbilities(before)) parts += "특성 ${before.abilities}+${before.hiddenAbilities} → ${after.abilities}+${after.hiddenAbilities}"
        if (!after.sameMoves(before)) {
            fun all(d: SpeciesData) = (d.levelUp.map { "${it.level}:${it.move}" } + d.tm.map { "tm:$it" } + d.egg.map { "egg:$it" } +
                d.tutor.map { "tutor:$it" } + d.legacy.map { "legacy:$it" } + d.other).toSet()
            val added = all(after) - all(before)
            val removed = all(before) - all(after)
            parts += "기술 +$added -$removed"
        }
        return parts.ifEmpty { listOf("변경 없음") }.joinToString(", ")
    }
}
