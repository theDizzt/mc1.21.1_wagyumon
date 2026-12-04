package com.wagyumon.feature.stats

import com.cobblemon.mod.common.api.battles.model.actor.ActorType
import com.cobblemon.mod.common.api.events.battles.BattleVictoryEvent
import com.cobblemon.mod.common.api.events.pokemon.PokemonCapturedEvent
import com.cobblemon.mod.common.api.events.pokemon.evolution.EvolutionCompleteEvent
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.core.Messages
import com.wagyumon.core.data.PlayerDataStore
import com.wagyumon.core.data.StatKeys
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.module.WagyumonModule
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.server.level.ServerPlayer

/** 플레이어별 포획/승리/진화 통계 기록 + /wagyumon stats */
object StatsModule : WagyumonModule {
    override val id = "stats"

    override fun onPokemonCaptured(event: PokemonCapturedEvent) {
        PlayerDataStore.edit(event.player) {
            it.increment(StatKeys.CAPTURES)
            if (event.pokemon.shiny) it.increment(StatKeys.SHINY_CAPTURES)
        }
    }

    override fun onBattleVictory(event: BattleVictoryEvent) {
        val wild = event.losers.any { it.type == ActorType.WILD }
        val pvp = event.losers.any { it.type == ActorType.PLAYER }
        event.winners.filterIsInstance<PlayerBattleActor>().forEach { actor ->
            val player = actor.entity ?: return@forEach
            PlayerDataStore.edit(player) {
                it.increment(StatKeys.BATTLES_WON)
                if (wild) it.increment(StatKeys.WILD_BATTLES_WON)
                if (pvp) it.increment(StatKeys.PVP_BATTLES_WON)
            }
        }
    }

    override fun onEvolutionComplete(event: EvolutionCompleteEvent) {
        val player = event.pokemon.getOwnerPlayer() ?: return
        PlayerDataStore.edit(player) { it.increment(StatKeys.EVOLUTIONS) }
    }

    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(
            Commands.literal("stats")
                .executes { ctx -> show(ctx.source, ctx.source.playerOrException) }
                .then(
                    Commands.argument("player", EntityArgument.player())
                        .requires { it.hasPermission(2) }
                        .executes { ctx -> show(ctx.source, EntityArgument.getPlayer(ctx, "player")) }
                )
        )
    }

    private fun show(source: CommandSourceStack, target: ServerPlayer): Int {
        if (!ModuleManager.isEnabled(this)) {
            Messages.error(source, "stats 모듈이 비활성화되어 있습니다.")
            return 0
        }
        val data = PlayerDataStore[target]
        Messages.success(source, "§e${target.gameProfile.name}§f 님의 기록")
        listOf(
            "포획" to StatKeys.CAPTURES,
            "이로치 포획" to StatKeys.SHINY_CAPTURES,
            "배틀 승리" to StatKeys.BATTLES_WON,
            " - 야생" to StatKeys.WILD_BATTLES_WON,
            " - 플레이어" to StatKeys.PVP_BATTLES_WON,
            "진화" to StatKeys.EVOLUTIONS,
        ).forEach { (label, key) -> Messages.success(source, "§7$label: §f${data.stat(key)}") }
        return 1
    }
}
