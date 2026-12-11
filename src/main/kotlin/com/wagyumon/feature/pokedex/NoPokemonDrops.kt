package com.wagyumon.feature.pokedex

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.events.CobblemonEvents

/**
 * 포켓몬이 쓰러져도(배틀에서 이기거나 공격으로 쓰러뜨려도) 아이템을 떨어뜨리지 않는다.
 * Cobblemon 은 종의 드롭 표(`drops`)를 모두 DropTable 로 떨어뜨리고 그 직전에 LOOT_DROPPED 를 보내므로,
 * 그 이벤트를 취소하면 드롭이 생기지 않는다. 도감에서도 드롭 표는 보여 주지 않는다(서식지 탭으로 대체).
 * 경험치·배틀 보상 돈은 그대로.
 */
object NoPokemonDrops {
    private var registered = false

    fun register() {
        if (registered) return
        registered = true
        CobblemonEvents.LOOT_DROPPED.subscribe(Priority.HIGHEST) { event -> event.cancel() }
    }
}
