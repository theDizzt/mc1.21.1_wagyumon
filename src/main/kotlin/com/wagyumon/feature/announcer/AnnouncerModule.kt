package com.wagyumon.feature.announcer

import com.cobblemon.mod.common.api.events.pokemon.PokemonCapturedEvent
import com.wagyumon.compat.cobblemon.CobblemonBridge
import com.wagyumon.core.Messages
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.module.WagyumonModule

/** 이로치/전설 포획 시 서버 전체 공지 */
object AnnouncerModule : WagyumonModule {
    override val id = "announcer"

    override fun onPokemonCaptured(event: PokemonCapturedEvent) {
        val cfg = ConfigManager.config.announcer
        val pokemon = event.pokemon
        val player = event.player

        val template = when {
            cfg.announceShinyCapture && pokemon.shiny -> cfg.shinyMessage
            cfg.announceLegendaryCapture && CobblemonBridge.isLegendaryLike(pokemon) -> cfg.legendaryMessage
            else -> return
        }
        val message = Messages.format(
            template,
            "player" to com.wagyumon.feature.nickname.NicknameModule.label(player),
            "pokemon" to CobblemonBridge.displayName(pokemon),
            "level" to pokemon.level,
        )
        Messages.broadcast(player.server, message)
    }
}
