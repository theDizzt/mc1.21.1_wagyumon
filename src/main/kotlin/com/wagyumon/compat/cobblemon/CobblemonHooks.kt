package com.wagyumon.compat.cobblemon

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.api.reactive.Observable
import com.wagyumon.Wagyumon
import com.wagyumon.core.module.ModuleManager

/**
 * Cobblemon 이벤트를 한 곳에서 구독하고, 활성화된 모듈에 전달한다.
 */
object CobblemonHooks {
    private var registered = false

    fun register() {
        if (registered) return
        registered = true
        CaptureRecord.register()

        relay(CobblemonEvents.POKEMON_CAPTURED, "POKEMON_CAPTURED") { m, e -> m.onPokemonCaptured(e) }
        relay(CobblemonEvents.BATTLE_VICTORY, "BATTLE_VICTORY") { m, e -> m.onBattleVictory(e) }
        relay(CobblemonEvents.STARTER_CHOSEN, "STARTER_CHOSEN") { m, e -> m.onStarterChosen(e) }
        relay(CobblemonEvents.EVOLUTION_COMPLETE, "EVOLUTION_COMPLETE") { m, e -> m.onEvolutionComplete(e) }
        relay(CobblemonEvents.LEVEL_UP_EVENT, "LEVEL_UP") { m, e -> m.onLevelUp(e) }
        relay(CobblemonEvents.POKEMON_FAINTED, "POKEMON_FAINTED") { m, e -> m.onPokemonFainted(e) }
        relay(CobblemonEvents.TRADE_EVENT_POST, "TRADE_EVENT_POST") { m, e -> m.onTradeCompleted(e) }

        Wagyumon.LOGGER.info("Cobblemon 이벤트 훅 등록 완료")
    }

    private inline fun <T> relay(
        observable: Observable<T>,
        name: String,
        crossinline dispatch: (CobblemonListener, T) -> Unit,
    ) {
        observable.subscribe(Priority.NORMAL) { event ->
            Wagyumon.debug { "Cobblemon 이벤트: $name" }
            ModuleManager.forEachEnabled(name) { dispatch(it, event) }
        }
    }
}
