package com.wagyumon.feature.tower

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.api.events.battles.BattleEndedEvent
import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.storage.party.NPCPartyStore
import com.cobblemon.mod.common.api.storage.party.PartyStore
import com.cobblemon.mod.common.battles.*
import com.cobblemon.mod.common.entity.npc.NPCBattleActor
import com.cobblemon.mod.common.entity.npc.NPCEntity
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.CobblemonBridge
import com.wagyumon.compat.cobblemon.TrainerNpcAccess
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.data.PlayerDataStore
import com.wagyumon.core.data.UserDatabase
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionModule
import com.wagyumon.feature.tm.TmCatalog
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import java.util.UUID

object TowerModule : WagyumonModule {
    override val id = "battle_tower"
    private const val NPC_TAG = "wagyumon.tower_opponent"
    private const val RENTAL_TAG = "wagyumon.tower_rental"
    private data class Run(val id: UUID, val owner: UUID, val config: TowerConfig, val party: PartyStore,
        var wins: Int = 0, var npc: NPCEntity? = null, var battle: UUID? = null, var startedTick: Int = 0,
        var outcome: Int = 0, var ending: String? = null, var offline: Boolean = false)
    private data class Menu(val token: UUID, val expires: Int)
    private val runs = mutableMapOf<UUID, Run>()
    private val menus = mutableMapOf<UUID, Menu>()
    private val opened = mutableMapOf<UUID, Int>()
    private var authorized: Run? = null
    private var ready = false

    override fun onInitialize() {
        // Storage and cleanup must also run when this module is disabled by reload.
        ServerLifecycleEvents.SERVER_STOPPING.register(::stopServer)
        ServerTickEvents.END_SERVER_TICK.register(::tickServer)
        WagyumonNetwork.s2c(TowerView.TYPE, TowerView.CODEC)
        WagyumonNetwork.c2s(TowerRequest.TYPE, TowerRequest.CODEC) { request, player ->
            val menu = menus.remove(player.uuid)
            if (menu == null || menu.token != request.token || menu.expires < player.server.tickCount) {
                player.sendSystemMessage(Component.literal("타워 메뉴를 다시 여세요: /wm tower")); return@c2s
            }
            perform(player) {
                when (request.action) {
                    "start" -> start(player)
                    "next" -> next(player)
                    "quit" -> quit(player)
                    "claim" -> {
                        require(!PlayerDataStore.isReadOnly(player.uuid)) { "플레이어 데이터가 읽기 전용입니다." }
                        val amount = UserDatabase.claimTowerRewards(player.uuid, TmCatalog.entries.map { it.number }.toSet())
                        show(player, "기술머신 $amount 개를 개인 기술머신 케이스에 보관했습니다. 미등록/가득 찬 보상은 보상함에 남습니다.")
                    }
                    "refresh" -> show(player)
                    else -> error("잘못된 타워 요청입니다.")
                }
            }
        }
        CobblemonEvents.BATTLE_STARTED_PRE.subscribe(Priority.HIGHEST) { event ->
            val towerActors = event.battle.actors.filterIsInstance<NPCBattleActor>().filter { NPC_TAG in it.npc.tags }
            val involved = event.battle.playerUUIDs.any { it in runs }
            if (towerActors.isNotEmpty() || involved) {
                val run = authorized
                if (run == null || run.npc?.uuid != towerActors.singleOrNull()?.npc?.uuid ||
                    event.battle.playerUUIDs.toSet() != setOf(run.owner)) {
                    event.reason = Component.literal("배틀 타워 도전을 종료하거나 타워 메뉴에서 다음 라운드를 시작하세요.")
                    event.cancel()
                }
            }
        }
        CobblemonEvents.BATTLE_ENDED.subscribe(Priority.NORMAL) { event ->
            val run = runs.values.firstOrNull { it.battle == event.battle.battleId } ?: return@subscribe
            try { onEnded(run, event) } catch (e: Exception) { Wagyumon.LOGGER.error("타워 종료 처리 실패: {}", run.id, e) }
        }
        // Crash leftovers are disposable opponents, never a player's stored Pokémon.
        ServerEntityEvents.ENTITY_LOAD.register { entity, _ ->
            if (entity is NPCEntity && NPC_TAG in entity.tags && runs.values.none { it.npc?.uuid == entity.uuid }) entity.discard()
            if (entity is com.cobblemon.mod.common.entity.pokemon.PokemonEntity) {
                val rental = runs.values.any { run -> run.party.any { it.uuid == entity.pokemon.uuid } ||
                    run.npc?.party?.any { it.uuid == entity.pokemon.uuid } == true }
                if (rental) entity.addTag(RENTAL_TAG)
                else if (RENTAL_TAG in entity.tags) entity.discard()
            }
        }
    }
    override fun onServerStarted(server: MinecraftServer) {
        UserDatabase.interruptTowerRuns()
        ready = true
        TowerSettings.reload()
    }
    override fun onReload() {
        if (!ready) {
            Wagyumon.server?.let { onServerStarted(it) }
            return
        }
        if (TowerSettings.reload() && TowerSettings.current?.enabled == false) endAll("interrupted")
    }
    override fun onDisabled() { endAll("interrupted"); menus.clear() }
    private fun stopServer(server: MinecraftServer) {
        endAll("interrupted")
        runs.clear(); menus.clear(); opened.clear(); authorized = null; ready = false; TowerSettings.clear()
    }
    override fun onPlayerLeave(player: ServerPlayer) {
        menus.remove(player.uuid); opened.remove(player.uuid)
        runs[player.uuid]?.let { it.offline = true; requestEnd(it, "interrupted") }
    }
    override fun onPlayerJoin(player: ServerPlayer) {
        // Normal Cobblemon login sync already contains the untouched original party.
        runs[player.uuid]?.let { it.offline = true; requestEnd(it, "interrupted") }
    }

    private fun perform(player: ServerPlayer, action: () -> Unit) {
        try { check(ready) { "타워 기록 저장소가 준비되지 않았습니다." }; action() }
        catch (e: Exception) {
            Wagyumon.LOGGER.warn("타워 요청 실패: {}: {}", player.uuid, e.message)
            try { show(player, e.message ?: "타워 요청 실패") }
            catch (_: Exception) { player.sendSystemMessage(Component.literal("타워 기록을 읽지 못했습니다. 관리자에게 문의하세요.")) }
        }
    }
    private fun available(player: ServerPlayer, c: TowerConfig) {
        require(ModuleManager.isEnabled(this) && c.enabled) { "배틀 타워가 꺼져 있습니다." }
        require(player.isAlive && !player.isSpectator && !player.isSleeping && !player.isPassenger && !player.isVehicle) { "현재 상태에서는 도전할 수 없습니다." }
        require(!PlayerDataStore.isReadOnly(player.uuid)) { "플레이어 데이터가 읽기 전용입니다." }
        require(BattleRegistry.getBattleByParticipatingPlayer(player) == null) { "진행 중인 배틀을 먼저 마치세요." }
        require(c.region.isEmpty() || RegionModule.current(player).any { it.id == c.region }) { "지정된 타워 영역에서 도전하세요: ${c.region}" }
    }
    private fun makeParty(c: TowerConfig): PartyStore = PartyStore(UUID.randomUUID()).also { party ->
        c.pool.shuffled().take(c.partySize).forEachIndexed { index, text ->
            val props = PokemonProperties.parse(text)
            props.level = c.level
            val pokemon = props.create()
            pokemon.heal()
            party.set(index, pokemon)
        }
    }
    private fun start(player: ServerPlayer) {
        require(player.uuid !in runs) { "이미 도전 중입니다." }
        val config = requireNotNull(TowerSettings.current) { "타워 설정을 확인하세요." }
        available(player, config)
        val run = Run(UUID.randomUUID(), player.uuid, config, makeParty(config))
        UserDatabase.startTowerRun(player.uuid, run.id)
        runs[player.uuid] = run
        next(player)
    }
    private fun next(player: ServerPlayer) {
        val run = requireNotNull(runs[player.uuid]) { "먼저 새 도전을 시작하세요." }
        require(run.battle == null && run.outcome == 0 && run.ending == null) { "배틀 종료 또는 결과 저장을 기다리세요." }
        available(player, run.config)
        require(run.wins < run.config.maxWins)
        // Level and healing are applied only to private rental objects, never storage.getParty(player).
        run.party.forEach { it.level = run.config.level; it.heal() }
        val npc = NPCEntity(player.serverLevel())
        npc.addTag(NPC_TAG)
        TrainerNpcAccess.configure(npc, run.config.npcClass, Component.literal("타워 도전자 ${run.wins + 1}"),
            (run.config.skill + run.wins / run.config.skillStep).coerceAtMost(5))
        val offsets = listOf(3 to 0, -3 to 0, 0 to 3, 0 to -3, 4 to 2, -4 to -2)
        val found = offsets.any { (dx, dz) ->
            npc.moveTo(player.x + dx, player.y, player.z + dz, player.yRot + 180f, 0f)
            val pos = npc.blockPosition()
            player.serverLevel().hasChunkAt(pos) && player.serverLevel().worldBorder.isWithinBounds(npc.boundingBox) &&
                player.serverLevel().noCollision(npc, npc.boundingBox) && player.serverLevel().getFluidState(pos).isEmpty &&
                player.serverLevel().getBlockState(pos.below()).isFaceSturdy(player.serverLevel(), pos.below(), Direction.UP)
        }
        require(found) { "주변에 상대가 설 공간이 없습니다. 넓고 평평한 곳에서 다시 시도하세요." }
        npc.party = NPCPartyStore(npc).also { enemy -> makeParty(run.config).forEachIndexed { index, pokemon -> enemy.set(index, pokemon) } }
        run.npc = npc
        try {
            check(player.serverLevel().addFreshEntity(npc)) { "타워 상대를 만들지 못했습니다." }
            val base = BattleFormat.GEN_9_SINGLES
            val format = base.copy(ruleSet = base.ruleSet + BattleRules.BAG_CLAUSE, adjustLevel = 0)
            authorized = run
            val result = try { BattleBuilder.pvn(player, npc, null, format, false, false, run.party) } finally { authorized = null }
            when (result) {
                is SuccessfulBattleStart -> {
                    run.battle = result.battle.battleId; run.startedTick = player.server.tickCount
                    show(player, "${run.wins + 1}라운드 시작")
                }
                is ErroredBattleStart -> { result.sendTo(player); error("배틀을 시작하지 못했습니다. 같은 엔트리로 다시 시도할 수 있습니다.") }
                else -> error("배틀 시작 결과를 확인할 수 없습니다.")
            }
        } catch (e: Exception) {
            if (run.battle == null) { npc.discard(); run.npc = null; run.party.forEach { it.recall() } }
            throw e
        }
    }
    private fun onEnded(run: Run, event: BattleEndedEvent) {
        run.battle = null
        val won = event.wasVictory && run.ending == null && !run.offline &&
            event.battle.winners.any { run.owner in it.getPlayerUUIDs() } &&
            event.battle.losers.filterIsInstance<NPCBattleActor>().any { it.npc.uuid == run.npc?.uuid }
        run.outcome = if (won) 1 else -1
        cleanEntities(run)
        settle(run)
    }
    private fun cleanEntities(run: Run) {
        run.npc?.party?.forEach { it.recall() }
        run.npc?.discard(); run.npc = null
        run.party.forEach { it.recall() }
    }
    private fun settle(run: Run) {
        if (runs[run.owner] !== run) return
        try {
            if (run.battle == null) cleanEntities(run)
            val player = Wagyumon.server?.playerList?.getPlayer(run.owner)
            if (run.outcome == 1) {
                val round = run.wins + 1
                val reward = run.config.rewards.firstOrNull { it.wins == round }
                UserDatabase.winTowerRound(run.owner, run.id, round, reward?.points ?: 0,
                    reward?.machines?.associate { it.number to it.count } ?: emptyMap())
                run.wins = round; run.outcome = 0
                player?.sendSystemMessage(Component.literal("[타워] $round 연승!" + if (reward != null) " 단계 보상을 기록했습니다. /wm tower 에서 수령하세요." else " /wm tower 에서 다음 라운드에 도전하세요."))
                if (round >= run.config.maxWins) run.ending = "complete"
                else if (run.offline) run.ending = "interrupted"
            } else if (run.outcome == -1) { run.outcome = 0; if (run.ending == null) run.ending = "lost" }
            val ending = run.ending
            if (ending != null && run.battle == null) {
                UserDatabase.finishTowerRun(run.id, ending)
                cleanEntities(run)
                runs.remove(run.owner)
                // Refresh the normal client sidebar after native battle cleanup.
                player?.let {
                    CobblemonBridge.party(it).sendTo(it)
                    it.sendSystemMessage(Component.literal("[타워] 도전 종료 · ${run.wins} 연승. 원래 파티가 유지됩니다."))
                }
            }
        } catch (e: Exception) {
            Wagyumon.LOGGER.error("타워 결과 저장/정리 실패. 다음 틱 주기에 다시 시도: {}", run.id, e)
        }
    }
    private fun requestEnd(run: Run, reason: String) {
        run.ending = reason
        val battle = run.battle?.let(BattleRegistry::getBattle)
        if (battle != null) battle.stop()
        if (run.battle != null && BattleRegistry.getBattle(run.battle!!) == null) { run.battle = null; cleanEntities(run) }
        if (run.battle == null) settle(run)
    }
    private fun quit(player: ServerPlayer) {
        val run = requireNotNull(runs[player.uuid]) { "진행 중인 도전이 없습니다." }
        requestEnd(run, "quit")
        show(player, "도전을 종료합니다. 이미 획득한 기록과 보상은 유지됩니다.")
    }
    private fun endAll(reason: String) { runs.values.toList().forEach { run ->
        try { requestEnd(run, reason) } catch (e: Exception) { Wagyumon.LOGGER.error("타워 종료 실패: {}", run.id, e) }
    } }
    private fun tickServer(server: MinecraftServer) {
        if (server.tickCount % 20 != 0) return
        menus.entries.removeIf { it.value.expires < server.tickCount }
        runs.values.toList().forEach { run ->
            try {
                if (run.ending != null && run.battle != null) requestEnd(run, run.ending!!)
                else if (run.outcome != 0 || run.ending != null) settle(run)
                else if (run.battle != null) {
                    if (BattleRegistry.getBattle(run.battle!!) == null) { run.battle = null; run.ending = "interrupted"; cleanEntities(run); settle(run) }
                    else if (run.npc?.isRemoved != false || server.tickCount - run.startedTick > run.config.roundTimeoutSeconds * 20)
                        requestEnd(run, "interrupted")
                }
            } catch (e: Exception) { Wagyumon.LOGGER.error("타워 도전 관리 실패: {}", run.id, e) }
        }
    }
    private fun show(player: ServerPlayer, message: String = "") {
        val run = runs[player.uuid]
        val profile = UserDatabase.towerProfile(player.uuid)
        val rewards = UserDatabase.towerRewards(player.uuid)
        val c = run?.config ?: TowerSettings.current
        val token = UUID.randomUUID()
        menus[player.uuid] = Menu(token, player.server.tickCount + 6000)
        val json = JsonObject().apply {
            addProperty("token", token.toString()); addProperty("active", run != null); addProperty("battle", run?.battle != null)
            addProperty("blocked", run != null && (run.outcome != 0 || run.ending != null))
            addProperty("enabled", ready && ModuleManager.isEnabled(TowerModule) && c?.enabled == true)
            addProperty("wins", run?.wins ?: 0); addProperty("best", profile.best); addProperty("total", profile.wins); addProperty("points", profile.points)
            addProperty("mail", rewards.values.sum()); addProperty("message", message.take(512))
            addProperty("rules", "${c?.partySize ?: 3}마리 · Lv.${c?.level ?: 50} · 매 라운드 회복 · 가방 사용 불가")
            add("party", JsonArray().apply { run?.party?.forEach { add(it.getDisplayName().string.take(80)) } })
            add("rewards", JsonArray().apply { c?.rewards?.filter { it.wins > (run?.wins ?: 0) }?.sortedBy { it.wins }?.take(3)?.forEach { r ->
                add("${r.wins}승: ${r.points} 포인트" + r.machines.joinToString("") { " · TM${it.number.toString().padStart(3, '0')} ×${it.count}" })
            } })
        }
        check(WagyumonNetwork.send(player, TowerView(json.toString()))) { "클라이언트를 업데이트하세요." }
    }
    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("tower").executes { ctx ->
            val player = ctx.source.playerOrException
            val tick = player.server.tickCount
            if (opened[player.uuid]?.let { tick - it < 10 } != true) {
                opened[player.uuid] = tick; perform(player) { show(player) }
            }
            1
        }.then(Commands.literal("quit").executes { ctx -> perform(ctx.source.playerOrException) { quit(ctx.source.playerOrException) }; 1 })
            .then(Commands.literal("reload").requires(Permissions::isAdmin).executes { ctx ->
                if (TowerSettings.reload()) { if (TowerSettings.current?.enabled == false) endAll("interrupted"); ctx.source.sendSuccess({ Component.literal("타워 설정을 읽었습니다. 진행 중인 도전은 시작 당시 설정을 사용합니다.") }, false); 1 }
                else { ctx.source.sendFailure(Component.literal("타워 설정 오류. 서버 로그를 확인하세요.")); 0 }
            }))
    }
}
