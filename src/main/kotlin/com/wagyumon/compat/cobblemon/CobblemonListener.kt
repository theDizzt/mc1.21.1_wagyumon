package com.wagyumon.compat.cobblemon

import com.cobblemon.mod.common.api.events.battles.BattleVictoryEvent
import com.cobblemon.mod.common.api.events.pokemon.LevelUpEvent
import com.cobblemon.mod.common.api.events.pokemon.PokemonCapturedEvent
import com.cobblemon.mod.common.api.events.pokemon.PokemonFaintedEvent
import com.cobblemon.mod.common.api.events.pokemon.TradeEvent
import com.cobblemon.mod.common.api.events.pokemon.evolution.EvolutionCompleteEvent
import com.cobblemon.mod.common.api.events.starter.StarterChosenEvent

/**
 * 모듈이 받을 수 있는 Cobblemon 이벤트 목록.
 * 새 이벤트가 필요하면 여기에 메서드를 추가하고 [CobblemonHooks] 에서 구독하면 된다.
 * (전체 이벤트 목록: com.cobblemon.mod.common.api.events.CobblemonEvents)
 */
interface CobblemonListener {
    fun onPokemonCaptured(event: PokemonCapturedEvent) {}
    fun onBattleVictory(event: BattleVictoryEvent) {}
    fun onStarterChosen(event: StarterChosenEvent) {}
    fun onEvolutionComplete(event: EvolutionCompleteEvent) {}
    fun onLevelUp(event: LevelUpEvent) {}
    fun onPokemonFainted(event: PokemonFaintedEvent) {}
    /** 플레이어끼리 교환이 끝난 뒤 (Cobblemon 교환 화면). */
    fun onTradeCompleted(event: TradeEvent.Post) {}
}
