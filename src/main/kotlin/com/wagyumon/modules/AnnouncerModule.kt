package com.wagyumon.modules

import com.cobblemon.mod.common.api.events.pokemon.PokemonCapturedEvent
import com.wagyumon.Messages
import com.wagyumon.cobblemon.CobblemonBridge
import com.wagyumon.config.ConfigManager
import com.wagyumon.module.WagyumonModule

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
            "player" to player.gameProfile.name,
            "pokemon" to CobblemonBridge.displayName(pokemon),
            "level" to pokemon.level,
        )
        Messages.broadcast(player.server, message)
    }
}
