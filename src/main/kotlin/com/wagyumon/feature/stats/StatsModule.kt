package com.wagyumon.feature.stats

import com.cobblemon.mod.common.api.battles.model.actor.ActorType
import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress
import com.wagyumon.Wagyumon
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
import net.minecraft.server.MinecraftServer
import com.wagyumon.core.network.WagyumonNetwork

/** 플레이어별 포획/승리/진화 통계 기록 + /wagyumon stats */
object StatsModule : WagyumonModule {
    override val id = "stats"
    private val playTime = PlayTimeSchedule()
    override fun onInitialize() { WagyumonNetwork.s2c(StatsPayload.TYPE, StatsPayload.CODEC) }

    override fun onPlayerJoin(player: ServerPlayer) = playTime.join(player.uuid)
    override fun onPlayerLeave(player: ServerPlayer) = playTime.leave(player.uuid)
    override fun onDisabled() = playTime.clear()
    override fun onServerStopping(server: MinecraftServer) = playTime.clear()
    override fun onReload() {
        Wagyumon.server?.playerList?.players?.forEach { playTime.join(it.uuid) }
    }

    override fun onServerTick(server: MinecraftServer) {
        for (id in playTime.tick()) {
            val player = server.playerList.getPlayer(id) ?: continue
            PlayerDataStore.edit(player) { it.increment(StatKeys.PLAY_SECONDS) }
        }
    }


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
        val trainer = event.losers.any { it.type == ActorType.NPC }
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
                PlayerDataStore.edit(player) {
                    it.increment(StatKeys.BATTLES_LOST)
                    if (winners.isNotEmpty()) it.increment(StatKeys.PVP_BATTLES_LOST)
                }
            }
    }

    override fun onTradeCompleted(event: com.cobblemon.mod.common.api.events.pokemon.TradeEvent.Post) {
        val server = Wagyumon.server ?: return
        listOf(event.tradeParticipant1, event.tradeParticipant2).map { it.uuid }.distinct().forEach { uuid ->
            val player = server.playerList.getPlayer(uuid) ?: return@forEach
            PlayerDataStore.edit(player) { it.increment(StatKeys.TRADES) }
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
            "통신 대전 패배" to StatKeys.PVP_BATTLES_LOST,
            "통신 교환" to StatKeys.TRADES,
            "배틀 패배" to StatKeys.BATTLES_LOST,
            "진화" to StatKeys.EVOLUTIONS,
        ).map { (label, key) -> "$label: ${data.stat(key)}" }.toMutableList()
        val seconds = data.stat(StatKeys.PLAY_SECONDS)
        rows.add(0, "여행 시작: " + if (data.journeyStart > 0L) java.time.format.DateTimeFormatter.ofPattern("yyyy.MM.dd")
            .format(java.time.Instant.ofEpochMilli(data.journeyStart).atZone(java.time.ZoneId.systemDefault())) else "아직 시작하지 않음")
        rows.add(1, "플레이 시간: ${seconds / 3600}시간 ${seconds % 3600 / 60}분 ${seconds % 60}초")
        try {
            val exp = com.wagyumon.feature.economy.TrainerLevel.exp(target.uuid)
            val (now, need) = com.wagyumon.feature.economy.LevelCurve.progress(exp)
            rows += "포켓달러: ${com.wagyumon.feature.economy.MoneyRules.format(com.wagyumon.feature.economy.Money.balance(target))}"
            rows += "트레이너 레벨: Lv.${com.wagyumon.feature.economy.LevelCurve.level(exp)}"
            rows += "경험치: " + if (need == 0L) "최대" else "%,d / %,d".format(now, need)
        } catch (e: Exception) {
            Wagyumon.LOGGER.warn("통계 포켓달러·레벨 조회 실패: {}", target.uuid, e)
        }
        try {
            // Read Cobblemon's persisted knowledge without adding records or reconstructing party/PC history.
            // Only species listed in 회화도감 A/B count (same rule as the trainer card).
            val hoehwa = com.wagyumon.feature.species.HoehwaDex.speciesIds()
            val records = Cobblemon.playerDataManager.getPokedexData(target).speciesRecords.filterKeys { it in hoehwa }.values
            val owned = records.count { it.hasAtLeast(PokedexEntryProgress.OWNED) }
            val seen = records.count { it.hasAtLeast(PokedexEntryProgress.SEEN) }
            val total = if (hoehwa.isEmpty()) "" else " / ${hoehwa.size}"
            rows += "도감 발견: ${seen}${total}종 (획득한 종 포함)"
            rows += "도감 획득: ${owned}${total}종"
        } catch (e: Exception) {
            Wagyumon.LOGGER.warn("통계 도감 조회 실패: {}", target.uuid, e)
            rows += "도감 기록을 읽지 못했습니다. 잠시 후 다시 열어 주세요."
        }
        rows += "직접 포획한 종류: ${data.flags.count { it.key.startsWith("stats.captured.") && it.value == "true" }}종"
        rows += "시간·패배·트레이너전·직접 포획 종류는 기능 추가 후부터 집계"
        rows += "직접 포획 종류는 과거 기록·교환·진화 제외"
        rows += "도감은 회화도감 A/B 수록 종만 집계 (두 도감에 모두 있는 종은 한 번) · 폼은 같은 종으로 집계"
        val viewer = source.player
        if (viewer != null && WagyumonNetwork.send(viewer, StatsPayload(com.wagyumon.feature.nickname.NicknameModule.label(target), rows))) return 1
        Messages.success(source, "${com.wagyumon.feature.nickname.NicknameModule.label(target)} 님의 기록")
        rows.forEach { Messages.success(source, it) }
        return 1
    }
}
