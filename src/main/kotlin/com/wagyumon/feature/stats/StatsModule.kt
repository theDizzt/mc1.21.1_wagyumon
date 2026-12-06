package com.wagyumon.feature.stats

import com.cobblemon.mod.common.api.battles.model.actor.ActorType
import com.cobblemon.mod.common.api.events.battles.BattleVictoryEvent
import com.cobblemon.mod.common.api.events.pokemon.PokemonCapturedEvent
import com.cobblemon.mod.common.api.events.pokemon.evolution.EvolutionCompleteEvent
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor
import com.cobblemon.mod.common.battles.actor.NPCBattleActor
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
import net.minecraft.server.MinecraftServer
import com.wagyumon.core.network.WagyumonNetwork

/** 플레이어별 포획/승리/진화 통계 기록 + /wagyumon stats */
object StatsModule : WagyumonModule {
    override val id = "stats"
    private val playTicks = mutableMapOf<java.util.UUID, Int>()
    override fun onInitialize() { WagyumonNetwork.s2c(StatsPayload.TYPE, StatsPayload.CODEC) }

    override fun onServerTick(server: MinecraftServer) {
        server.playerList.players.forEach { player ->
            val ticks = (playTicks[player.uuid] ?: 0) + 1
            if (ticks >= 20) {
                PlayerDataStore.edit(player) { it.increment(StatKeys.PLAY_SECONDS) }
                playTicks[player.uuid] = 0
            } else playTicks[player.uuid] = ticks
        }
    }
    override fun onPlayerLeave(player: ServerPlayer) { playTicks.remove(player.uuid) }
    override fun onDisabled() { playTicks.clear() }
    override fun onServerStopping(server: MinecraftServer) { playTicks.clear() }

    override fun onPokemonCaptured(event: PokemonCapturedEvent) {
        PlayerDataStore.edit(event.player) {
            it.increment(StatKeys.CAPTURES)
            if (event.pokemon.shiny) it.increment(StatKeys.SHINY_CAPTURES)
            it.flags["stats.captured.${event.pokemon.species.resourceIdentifier}"] = "true"
        }
    }

    override fun onBattleVictory(event: BattleVictoryEvent) {
        val wild = event.losers.any { it.type == ActorType.WILD }
        val pvp = event.losers.any { it.type == ActorType.PLAYER }
        val trainer = event.losers.any { it is NPCBattleActor }
        event.winners.filterIsInstance<PlayerBattleActor>().distinctBy { it.entity?.uuid }.forEach { actor ->
            val player = actor.entity ?: return@forEach
            PlayerDataStore.edit(player) {
                it.increment(StatKeys.BATTLES_WON)
                if (wild) it.increment(StatKeys.WILD_BATTLES_WON)
                if (pvp) it.increment(StatKeys.PVP_BATTLES_WON)
                if (trainer) it.increment(StatKeys.TRAINER_BATTLES_WON)
            }
        }
        val winners = event.winners.filterIsInstance<PlayerBattleActor>().mapNotNull { it.entity?.uuid }.toSet()
        event.losers.filterIsInstance<PlayerBattleActor>().mapNotNull { it.entity }.distinctBy { it.uuid }
            .filter { it.uuid !in winners }.forEach { player ->
                PlayerDataStore.edit(player) { it.increment(StatKeys.BATTLES_LOST) }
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
        val rows = listOf(
            "포획" to StatKeys.CAPTURES,
            "이로치 포획" to StatKeys.SHINY_CAPTURES,
            "배틀 승리" to StatKeys.BATTLES_WON,
            " - 야생" to StatKeys.WILD_BATTLES_WON,
            " - 플레이어" to StatKeys.PVP_BATTLES_WON,
            " - 트레이너" to StatKeys.TRAINER_BATTLES_WON,
            "배틀 패배" to StatKeys.BATTLES_LOST,
            "진화" to StatKeys.EVOLUTIONS,
        ).map { (label, key) -> "$label: ${data.stat(key)}" }.toMutableList()
        val seconds = data.stat(StatKeys.PLAY_SECONDS)
        rows.add(0, "플레이 시간: ${seconds / 3600}시간 ${seconds % 3600 / 60}분 ${seconds % 60}초")
        rows += "포획한 종류: ${data.flags.count { it.key.startsWith("stats.captured.") && it.value == "true" }}종"
        rows += "시간·패배·트레이너전·종류 수는 기능 추가 후부터 집계"
        rows += "종류 수는 포획 기준이며 과거 도감·교환·진화는 제외"
        val viewer = source.player
        if (viewer != null && WagyumonNetwork.send(viewer, StatsPayload(target.gameProfile.name, rows))) return 1
        Messages.success(source, "${target.gameProfile.name} 님의 기록")
        rows.forEach { Messages.success(source, it) }
        return 1
    }
}
