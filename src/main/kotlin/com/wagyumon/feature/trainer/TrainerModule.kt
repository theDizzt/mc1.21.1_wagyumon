package com.wagyumon.feature.trainer

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.api.events.battles.BattleVictoryEvent
import com.cobblemon.mod.common.api.storage.party.NPCPartyStore
import com.cobblemon.mod.common.api.storage.party.PlayerPartyStore
import com.cobblemon.mod.common.battles.BattleBuilder
import com.cobblemon.mod.common.battles.BattleFormat
import com.cobblemon.mod.common.battles.BattleRegistry
import com.cobblemon.mod.common.battles.ErroredBattleStart
import com.cobblemon.mod.common.battles.SuccessfulBattleStart
import com.cobblemon.mod.common.entity.npc.NPCBattleActor
import com.cobblemon.mod.common.entity.npc.NPCEntity
import com.cobblemon.mod.common.entity.npc.NPCPlayerModelType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.CobblemonBridge
import com.wagyumon.compat.cobblemon.TrainerNpcAccess
import com.wagyumon.core.data.PlayerDataStore
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.network.WagyumonNetwork
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents
import net.fabricmc.fabric.api.event.player.UseEntityCallback
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.ItemStack
import java.util.UUID
import kotlin.math.ceil

object TrainerModule : WagyumonModule {
    override val id = "trainers"
    private const val TAG = "wagyumon.trainer."
    /** reach: max talking distance; larger for dialogues a trainer opened by spotting the player from afar. */
    private data class Dialogue(val token: UUID, val npc: UUID, val dimension: ResourceLocation, val expires: Long, val pausesRoute: Boolean,
        val reach: Double = 6.0)
    /** A trainer walking toward a player it spotted; expires after [until] (server tick). */
    private data class Approach(val player: UUID, val until: Int)
    private val approaching = mutableMapOf<UUID, Approach>()
    /** (npc, player) → last time this trainer engaged this player, for the re-engage delay. */
    private val engaged = mutableMapOf<Pair<UUID, UUID>, Long>()
    private data class Match(val player: UUID, val npc: UUID, val trainer: TrainerDefinition,
        val badges: List<com.wagyumon.feature.badges.BadgeDefinition>)
    private var definitions = emptyMap<String, TrainerDefinition>()
    /** Display name of trainer [id] (its ID when unknown). */
    fun trainerName(id: String): String = definitions[id]?.let(::display) ?: id
    /** id → shown name of every trainer/NPC definition (quest editor pickers). */
    fun trainerNames(): Map<String, String> = definitions.mapValues { display(it.value) }
    fun sampleUsers(id: String): List<String> = definitions.values
        .filter { t -> t.party.any { TrainerParty.sampleId(it) == id } }.map { it.id }
    private val npcs = mutableMapOf<UUID, NPCEntity>()
    private val appliedSkins = mutableMapOf<UUID, String>()
    private val dialogues = mutableMapOf<UUID, Dialogue>()
    private val lastOpen = mutableMapOf<UUID, Int>()
    private val matches = mutableMapOf<UUID, Match>()
    private val refreshAfterBattle = mutableSetOf<UUID>()
    private var authorizedStart: Pair<UUID, UUID>? = null
    private fun trainerId(npc: NPCEntity): String? = npc.tags.firstOrNull { it.startsWith(TAG) }?.removePrefix(TAG)
    private fun active() = ModuleManager.isEnabled(this)
    /** 트레이너도 유저처럼 이름#태그 (nicknames 모듈이 꺼져 있으면 이름만). */
    private fun identity(t: TrainerDefinition) = com.wagyumon.feature.nickname.NicknameModule.npcIdentity("trainer", t.id, t.name)
    private fun label(t: TrainerDefinition): Component =
        identity(t)?.let(com.wagyumon.feature.nickname.NicknameModule::nameComponent) ?: Component.literal(t.name)
    private fun display(t: TrainerDefinition): String = identity(t)?.display() ?: t.name

    override fun onInitialize() {
        TrainerEditorUi.register()
        TrainerSkins.register()
        TrainerPresets.register()
        TrainerPartyDraw.register()
        com.wagyumon.feature.music.TrainerBattleMusic.register()
        WagyumonNetwork.s2c(TrainerDialoguePayload.TYPE, TrainerDialoguePayload.CODEC)
        WagyumonNetwork.c2s(TrainerChallengePayload.TYPE, TrainerChallengePayload.CODEC, ::respond)
        TrainerChoices.register()
        // An already accepted battle keeps its result/reward even if the module is disabled mid-battle.
        CobblemonEvents.BATTLE_VICTORY.subscribe(Priority.NORMAL) { event ->
            runCatching { finish(event) }.onFailure { Wagyumon.LOGGER.error("트레이너 배틀 결과 처리 실패", it) }
        }
        ServerEntityEvents.ENTITY_LOAD.register { entity, _ ->
            if (entity is NPCEntity && trainerId(entity) != null) {
                npcs[entity.uuid] = entity
                if (active()) apply(entity) else TrainerPatrol.freeze(entity)
            }
        }
        ServerEntityEvents.ENTITY_UNLOAD.register { entity, _ ->
            npcs.remove(entity.uuid); appliedSkins.remove(entity.uuid); approaching.remove(entity.uuid)
            TrainerPatrol.forget(entity.uuid)
            dialogues.entries.removeIf { it.value.npc == entity.uuid }
        }
        UseEntityCallback.EVENT.register { player, world, hand, entity, _ ->
            if (world.isClientSide || entity !is NPCEntity || trainerId(entity) == null) InteractionResult.PASS
            else {
                if (hand == InteractionHand.MAIN_HAND && player is ServerPlayer && !player.isSpectator) open(player, entity)
                InteractionResult.SUCCESS
            }
        }
        // Also guard non-dialogue starts (commands/other integrations) to prevent bypassing cooldowns/rewards.
        CobblemonEvents.BATTLE_STARTED_PRE.subscribe(Priority.HIGHEST) { event ->
            val actors = event.battle.actors.filterIsInstance<NPCBattleActor>().filter { trainerId(it.npc) != null }
            if (actors.isNotEmpty()) {
                val allowed = authorizedStart
                if (!active() || allowed == null || actors.size != 1 || actors.single().npc.uuid != allowed.second ||
                    event.battle.playerUUIDs.toList() != listOf(allowed.first)) {
                    event.reason = Component.literal("트레이너를 우클릭하여 대화창에서 도전하세요.")
                    event.cancel()
                } else {
                    // [03] Swap the AI before Showdown sends the first request. Failure keeps Cobblemon's default AI.
                    val actor = actors.single()
                    val t = definitions[trainerId(actor.npc)]
                    if (t != null) try {
                        val access = actor as com.wagyumon.mixin.AIBattleActorAccessor
                        var ai = TrainerBattleAi.create(t.ai, t.skill)
                        if (t.healItems > 0) ai = TrainerBattleAi.withHealing(ai ?: access.`wagyumon$getBattleAI`(),
                            BuiltInRegistries.ITEM.get(ResourceLocation.parse(t.healItem)), t.healItems, "bag" in t.rules.clauses)
                        // [08] Outermost, so it can add a gimmick to whatever move the inner AI picked.
                        if (t.gimmicks.isNotEmpty()) ai = TrainerBattleAi.withGimmicks(ai ?: access.`wagyumon$getBattleAI`(), t.gimmicks)
                        ai?.let { access.`wagyumon$setBattleAI`(it) }
                    } catch (e: Exception) {
                        Wagyumon.LOGGER.error("트레이너 {} 배틀 AI({}) 적용 실패, 기본 AI 사용", t.id, t.ai, e)
                    }
                }
            }
        }
    }
    override fun onServerStarted(server: MinecraftServer) { reloadDefinitions(); TrainerPresets.installDefaults() }
    override fun onReload() { reloadDefinitions() }
    internal fun reloadDefinitions(): Boolean {
        val replacement = try { TrainerConfig.load() } catch (e: Exception) {
            Wagyumon.LOGGER.error("trainers.json 로드 실패. 기존 설정을 유지합니다: {}", e.message)
            return false
        }
        TrainerSkins.reload()
        definitions = replacement
        dialogues.clear()
        npcs.values.toList().forEach { if (busy(it)) refreshAfterBattle += it.uuid else apply(it) }
        Wagyumon.LOGGER.info("필드 트레이너 {}종 로드", definitions.size)
        return true
    }
    private fun apply(npc: NPCEntity) {
        val t = definitions[trainerId(npc)] ?: run { TrainerPatrol.freeze(npc); return }
        if (npc.isRemoved || busy(npc)) return
        try {
            TrainerNpcAccess.configure(npc, t.npcClass, label(t), t.skill)
            applyAppearance(npc, t)
            applySkin(npc, t)
            if (active()) TrainerPatrol.configure(npc, t.patrol, moves(t)) else TrainerPatrol.freeze(npc)
        } catch (e: Exception) { TrainerPatrol.freeze(npc); Wagyumon.LOGGER.error("트레이너 {} 적용 실패", t.id, e) }
    }
    private fun applyAppearance(npc: NPCEntity, t: TrainerDefinition) {
        val a = t.appearance
        TrainerNpcAccess.appearance(npc, a.nameTag, a.scale.toFloat(), a.hitboxWidth.toFloat(), a.hitboxHeight.toFloat())
    }
    /** [01] 밀림 방지: Entity.push 를 막을 트레이너 NPC인가 (EntityPushMixin). */
    @JvmStatic fun immovable(npc: NPCEntity): Boolean {
        val id = trainerId(npc) ?: return false
        return definitions[id]?.appearance?.pushable == false
    }
    /**
     * Skin priority: file skin (`skinFile`) > Minecraft player skin (`skinPlayer`) > NPC class default.
     * A missing/invalid file falls back to the next option. The key includes the file hash so edited files reapply.
     */
    private fun applySkin(npc: NPCEntity, t: TrainerDefinition) {
        val file = t.skinFile.takeIf { it.isNotEmpty() }?.let { id ->
            TrainerSkins[id] ?: null.also { Wagyumon.LOGGER.warn("트레이너 {}: 스킨 파일 '{}' 없음, 다음 스킨 사용", t.id, id) }
        }
        val key = when {
            file != null -> "file:${file.id}:${t.skinModel}:${file.hash}"
            t.skinPlayer.isNotEmpty() -> "player:${t.skinPlayer}"
            else -> ""
        }
        if (appliedSkins[npc.uuid] == key) return
        when {
            file != null -> try {
                npc.loadTexture(file.path.toUri(), if (t.skinModel == "slim") NPCPlayerModelType.SLIM else NPCPlayerModelType.DEFAULT)
            } catch (e: Exception) {
                // File removed/locked after the scan: never break patrol/config over a cosmetic.
                Wagyumon.LOGGER.warn("트레이너 {}: 스킨 파일 '{}' 읽기 실패 ({})", t.id, file.id, e.message)
                npc.unloadTexture(); appliedSkins.remove(npc.uuid); return
            }
            t.skinPlayer.isNotEmpty() -> npc.loadTextureFromGameProfileName(t.skinPlayer)
            else -> npc.unloadTexture()
        }
        appliedSkins[npc.uuid] = key
    }
    /** After a skin folder rescan: reapply idle NPCs now, battling ones once their battle ends. */
    internal fun refreshSkins() {
        npcs.values.toList().forEach { if (busy(it)) refreshAfterBattle += it.uuid else apply(it) }
    }
    /** Invoked only for NPCs from the mob AI mixin; other mobs and Cobblemon NPCs are untouched. */
    /** Needs the movement AI: a route, wandering, or spotting players (look/approach/return home). */
    private fun moves(t: TrainerDefinition) = t.patrol.enabled || t.behavior.wander || t.behavior.engage

    @JvmStatic fun tickPatrol(npc: NPCEntity): Boolean {
        val id = trainerId(npc) ?: return false
        val t = definitions[id]
        if (!active() || t == null || !moves(t)) { TrainerPatrol.freeze(npc); return true }
        try {
            val paused = busy(npc) || dialogues.values.any { it.npc == npc.uuid && it.pausesRoute && it.expires >= System.currentTimeMillis() }
            val approach = approaching[npc.uuid]
            if (approach != null && !paused) {
                val player = npc.server?.playerList?.getPlayer(approach.player)
                val reach = t.behavior.sightRange + 4.0
                when {
                    player == null || player.level() != npc.level() || player.distanceToSqr(npc) > reach * reach ||
                        npc.server!!.tickCount > approach.until -> { approaching.remove(npc.uuid); TrainerPatrol.stop(npc) }
                    TrainerPatrol.approach(npc, t.patrol, player) -> {
                        approaching.remove(npc.uuid)
                        open(player, npc, engagedReach(t))
                    }
                }
                return true
            }
            val look = if (t.behavior.lookAtPlayers) npc.level().getNearestPlayer(npc, minOf(t.behavior.sightRange, 8).toDouble())
                ?.takeIf { !it.isSpectator } else null
            when {
                t.patrol.enabled -> TrainerPatrol.tick(npc, t.patrol, paused)
                t.behavior.wander -> TrainerPatrol.wander(npc, t.patrol, t.behavior, paused, look)
                else -> TrainerPatrol.hold(npc, t.patrol, paused, look)
            }
        } catch (e: Exception) {
            TrainerPatrol.freeze(npc)
            Wagyumon.LOGGER.error("트레이너 {} 이동 중단. 설정/지형을 확인한 뒤 reload 하세요.", id, e)
        }
        return true
    }
    private fun busy(npc: NPCEntity) = npc.battleIds.any { BattleRegistry.getBattle(it) != null } ||
        matches.any { (battle, match) -> match.npc == npc.uuid && BattleRegistry.getBattle(battle) != null }
    private fun remaining(player: ServerPlayer, t: TrainerDefinition): Long {
        val until = PlayerDataStore[player].stats["trainer.${t.id}.ready_at"] ?: 0L
        return (until - System.currentTimeMillis()).coerceAtLeast(0)
    }
    private fun engagedReach(t: TrainerDefinition) = maxOf(6.0, t.behavior.sightRange + 2.0)
    private fun unavailable(player: ServerPlayer, npc: NPCEntity, t: TrainerDefinition, reach: Double = 6.0): String? {
        if (!active()) return "트레이너 기능이 비활성화되어 있습니다."
        if (!player.isAlive || player.isSpectator || npc.isRemoved || !npc.isAlive ||
            player.level() != npc.level() || player.distanceToSqr(npc) > reach * reach || !player.hasLineOfSight(npc)) return "트레이너 가까이에서 다시 대화하세요."
        if (BattleRegistry.getBattleByParticipatingPlayer(player) != null) return "이미 배틀 중입니다."
        if (busy(npc)) return "이 트레이너는 다른 배틀을 진행 중입니다."
        if (variant(player, t)?.bypassRematch != true) rematchBlock(player, t)?.let { return it }
        requirementBlock(player, t)?.let { return it }
        if (!t.rules.fullHeal && CobblemonBridge.party(player).none { it.currentHealth > 0 }) return "싸울 수 있는 포켓몬이 없습니다. 먼저 파티를 회복해 주세요."
        return clauseBlock(player, t.rules)
    }
    /** [07] team clauses on the Pokémon that would take part (same selection as the battle team). */
    private fun clauseBlock(player: ServerPlayer, rules: TrainerBattleRules): String? {
        if (rules.clauses.none { it !in TrainerBattleRules.FORMAT_RULES }) return null
        val party = CobblemonBridge.party(player).toList()
        val picks = TrainerBattleRules.participants(party.map { it.currentHealth > 0 }, rules.partySize, rules.fullHeal)
        val team = picks.map { index ->
            val p = party[index]
            val held = p.heldItem()
            TrainerBattleRules.Member(
                name = CobblemonBridge.displayName(p),
                dex = p.species.nationalPokedexNumber,
                types = p.types.map { it.showdownId },
                item = if (held.isEmpty) null else net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(held.item).toString(),
                legendary = p.hasLabels("legendary") || p.hasLabels("mythical"),
                moves = p.moveSet.getMoves().map { it.name },
            )
        }
        return TrainerBattleRules.clauseViolation(rules.clauses, team)?.let { "제한 규칙: $it" }
    }
    /** [13] Player facts for conditions. Badges are read once per check from the user database. */
    private fun facts(player: ServerPlayer): NpcFacts = object : NpcFacts {
        private val owned by lazy { runCatching { com.wagyumon.core.data.UserDatabase.badges(player.uuid).map { it.id }.toSet() }.getOrDefault(emptySet()) }
        override fun badges() = owned
        override fun trainerWins(id: String) = PlayerDataStore[player].stats["trainer.$id.wins"] ?: 0L
        override fun flag(key: String) = PlayerDataStore[player].flags[TrainerEvents.FLAG_PREFIX + key]
        override fun items(id: String): Int {
            val key = ResourceLocation.tryParse(id) ?: return 0
            if (!BuiltInRegistries.ITEM.containsKey(key)) return 0
            return player.inventory.countItem(BuiltInRegistries.ITEM.get(key))
        }
        override fun money() = com.wagyumon.feature.economy.Money.balance(player)
        override fun level() = com.wagyumon.feature.economy.TrainerLevel.level(player.uuid)
        override fun quest(id: String, state: String) = com.wagyumon.feature.quest.QuestModule.check(player, id, state)
        override fun pokemon(properties: String, partyOnly: Boolean) = TrainerInteractions.count(player, properties, partyOnly)
        override fun story() = (PlayerDataStore[player].stats[TrainerEvents.STORY_KEY] ?: 0L).toInt()
    }
    /** [10]·[11]·[09] The first variant whose conditions all pass for this player (null: none / no variants). */
    private fun variant(player: ServerPlayer, t: TrainerDefinition): TrainerVariant? =
        if (t.variants.isEmpty()) null else TrainerEvents.variant(t.variants, facts(player))
    private fun describe(c: NpcCondition) = TrainerEvents.describe(c,
        badgeName = { com.wagyumon.feature.badges.BadgeCatalog.name(it) },
        trainerName = { id -> definitions[id]?.let(::display) ?: id },
        itemName = { id -> ResourceLocation.tryParse(id)?.let { BuiltInRegistries.ITEM.get(it).description.string } ?: id },
        questName = { com.wagyumon.feature.quest.QuestModule.name(it) })
    /** [13] Challenge requirements: the custom message, or the unmet conditions. */
    private fun requirementBlock(player: ServerPlayer, t: TrainerDefinition): String? {
        if (t.requirements.isEmpty()) return null
        val unmet = TrainerEvents.unmet(t.requirements, facts(player))
        if (unmet.isEmpty()) return null
        return t.requirementMessage.ifEmpty { "도전 조건: " + unmet.joinToString(", ") { describe(it) } }.take(250)
    }
    /**
     * [12]·[14] Runs this trainer's events for [trigger] in order. Each event runs its actions when all its conditions
     * pass (checked just before it runs, so an earlier event's flag can enable a later one). One failing action is
     * logged and the rest continue. An interactive action (teach_move, trade) opens a Cobblemon selection screen;
     * the event's remaining actions run only after the player finishes it (cancelling stops them).
     *
     * Returns true when an action opened a screen (shop or selection): the interact dialogue is then skipped.
     * [eventsRan] counts events whose actions started (talk-only NPCs fall back to their dialogue when 0).
     */
    private var eventsRan = 0
    private enum class Step { NEXT, STOP, WAIT }
    private fun runEvents(player: ServerPlayer, t: TrainerDefinition, trigger: String, filter: (NpcEvent) -> Boolean = { true }): Boolean {
        var screenOpened = false
        eventsRan = 0
        t.events.forEachIndexed { index, event ->
            if (event.trigger != trigger || !filter(event)) return@forEachIndexed
            // Only one selection screen at a time: later events wait for the next conversation.
            if (screenOpened) return@forEachIndexed
            val onceKey = TrainerEvents.onceKey(t.id, index)
            if (event.once && PlayerDataStore[player].flags[onceKey] == "true") return@forEachIndexed
            if (TrainerEvents.unmet(event.conditions, facts(player)).isNotEmpty()) return@forEachIndexed
            // Pay first: an event that charges more than the player has runs none of its actions.
            val cost = event.actions.filter { it.type == "money" && it.count < 0 }.sumOf { -it.count.toLong() }
            if (cost > 0 && com.wagyumon.feature.economy.Money.balance(player) < cost) {
                tell(player, "포켓달러가 부족합니다. (필요 ${com.wagyumon.feature.economy.MoneyRules.format(cost)})")
                return@forEachIndexed
            }
            eventsRan++
            if (continueEvent(player, t, index, event, 0)) screenOpened = true
        }
        return screenOpened
    }
    /** Runs [event]'s actions from [from]. Returns true when a screen was opened (shop, or a selection that will resume). */
    private fun continueEvent(player: ServerPlayer, t: TrainerDefinition, index: Int, event: NpcEvent, from: Int): Boolean {
        var screen = false
        for (i in from until event.actions.size) {
            val action = event.actions[i]
            val step = try {
                runAction(player, t, action) {
                    if (!player.isRemoved) runCatching { continueEvent(player, t, index, event, i + 1) }
                        .onFailure { Wagyumon.LOGGER.error("트레이너 {} 이벤트 {} 이어서 실행 실패", t.id, index + 1, it) }
                }
            } catch (e: Exception) { Wagyumon.LOGGER.error("트레이너 {} 이벤트 {} 결과({}) 실패", t.id, index + 1, action.type, e); Step.NEXT }
            if (action.type == "shop" && step == Step.NEXT) screen = true
            when (step) {
                Step.NEXT -> {}
                Step.STOP -> return screen // A "once" event that stopped (e.g. could not pay) stays available.
                Step.WAIT -> return true
            }
        }
        if (event.once) PlayerDataStore.edit(player) { it.flags[TrainerEvents.onceKey(t.id, index)] = "true" }
        return screen
    }
    /** STOP: stop this event's remaining actions (e.g. not enough money). WAIT: a selection screen calls [resume] when done. */
    private fun runAction(player: ServerPlayer, t: TrainerDefinition, action: NpcAction, resume: () -> Unit): Step {
        fun fail(message: String): Step { tell(player, message); return Step.STOP }
        when (action.type) {
            "message" -> tell(player, "${display(t)}: ${speak(player, action.value)}")
            "item" -> giveItems(player, listOf(TrainerReward(action.id, action.count)))
            "command" -> runRewardCommands(player, t, listOf(action.value))
            "flag" -> PlayerDataStore.edit(player) { TrainerEvents.applyFlag(it.flags, action) }
            "heal" -> CobblemonBridge.healParty(player)
            "story" -> PlayerDataStore.edit(player) { it.stats[TrainerEvents.STORY_KEY] = action.count.toLong() }
            "hall_of_fame" -> if (com.wagyumon.feature.card.TrainerCardModule.enterHallOfFame(player)) tell(player, "전당에 등록되었습니다! 트레이너 카드에 오늘 날짜가 기록됩니다.")
            "pokemon" -> TrainerInteractions.give(player, action.value)?.let { return fail(it) }
            "teach_move" -> {
                TrainerInteractions.teach(player, action.id, action.value == "any", action.count.toLong(), resume)?.let { return fail(it) }
                return Step.WAIT
            }
            "trade" -> {
                TrainerInteractions.trade(player, action.id, action.value, resume)?.let { return fail(it) }
                return Step.WAIT
            }
            "choice" -> {
                // Store the answer, run this NPC's "choice" events for that key, then continue this event.
                // If one of those opens another screen (shop, another choice…), the rest of this event is dropped.
                val at = npcPosition[player.uuid] ?: player.position()
                val opened = TrainerChoices.open(player, display(t), action.value, action.options, at) { index ->
                    PlayerDataStore.edit(player) { it.flags[TrainerEvents.FLAG_PREFIX + action.id] = TrainerEvents.choiceValue(index) }
                    npcPosition[player.uuid] = at
                    val screen = try { runEvents(player, t, "choice") { TrainerEvents.answersChoice(it, action.id) } }
                        finally { npcPosition.remove(player.uuid) }
                    if (!screen) resume()
                }
                if (!opened) return fail("클라이언트에 같은 버전의 Wagyumon을 설치해야 선택지를 볼 수 있습니다.")
                return Step.WAIT
            }
            "quest_start", "quest_complete" -> {
                val problem = if (action.type == "quest_start") com.wagyumon.feature.quest.QuestModule.start(player, action.id)
                    else com.wagyumon.feature.quest.QuestModule.complete(player, action.id)
                if (problem != null) return fail(problem)
            }
            "shop" -> if (!com.wagyumon.feature.shop.ShopModule.open(player, action.id, npcPosition[player.uuid])) {
                return fail("상점을 열 수 없습니다: ${action.id}")
            }
            "money" -> {
                val reason = "trainer:${t.id}:event"
                if (action.count > 0) com.wagyumon.feature.economy.Money.give(player.uuid, action.count.toLong(), reason)
                else if (!com.wagyumon.feature.economy.Money.take(player.uuid, -action.count.toLong(), reason))
                    return fail("포켓달러가 부족합니다. (필요 ${com.wagyumon.feature.economy.MoneyRules.format(-action.count.toLong())})")
            }
        }
        return Step.NEXT
    }
    /** Beaten at least once (win counter, or the first-reward flag kept by older versions). */
    private fun cleared(player: ServerPlayer, t: TrainerDefinition): Boolean {
        val data = PlayerDataStore[player]
        return (data.stats["trainer.${t.id}.wins"] ?: 0L) > 0L || data.flags["trainer.${t.id}.rewarded"] == "true"
    }
    /** Rematch rule per [TrainerDefinition.rematch]. Only wins count; losses and fleeing never consume a chance. */
    private fun rematchBlock(player: ServerPlayer, t: TrainerDefinition): String? {
        val stats = PlayerDataStore[player].stats
        val done = t.doneMessage.takeIf { it.isNotEmpty() }
        return when (t.rematch) {
            "once", "once_per_player" -> if (cleared(player, t)) done ?: "이미 승리한 트레이너입니다. 더 이상 도전할 수 없습니다." else null
            "game_day" -> if (stats["trainer.${t.id}.win_game_day"] == com.wagyumon.feature.clock.ClockModule.gameDay(player.server))
                done ?: "오늘(게임 시간)은 이미 승리했습니다. 다음 날에 다시 도전하세요." else null
            "real_day" -> if (stats["trainer.${t.id}.win_real_day"] == com.wagyumon.feature.clock.ClockModule.realDay())
                done ?: "오늘은 이미 승리했습니다. 내일 다시 도전하세요." else null
            else -> {
                val wait = remaining(player, t)
                if (wait <= 0) null
                else t.waitMessage.ifEmpty { "다시 도전하려면 {time} 기다려 주세요." }.replace("{time}", duration(wait)).take(250)
            }
        }
    }
    private fun duration(millis: Long): String {
        val total = ceil(millis / 1000.0).toLong()
        val h = total / 3600; val m = total % 3600 / 60; val s = total % 60
        return listOfNotNull(if (h > 0) "${h}시간" else null, if (m > 0) "${m}분" else null, if (s > 0 || total == 0L) "${s}초" else null).joinToString(" ")
    }
    /** "once" trainers disappear for players who beat them. OPs keep seeing them (same as Cobblemon's hidden NPCs). */
    @JvmStatic fun hiddenFrom(npc: NPCEntity, player: ServerPlayer): Boolean {
        val t = definitions[trainerId(npc) ?: return false] ?: return false
        if (t.rematch != "once" || !active() || player.hasPermissions(2)) return false
        return try { cleared(player, t) } catch (e: Exception) { false }
    }
    /** Position of the NPC whose interact events are running (shop distance check). */
    private val npcPosition = HashMap<UUID, net.minecraft.world.phys.Vec3>()
    private fun open(player: ServerPlayer, npc: NPCEntity, reach: Double = 6.0) {
        val tick = player.server.tickCount
        if (tick - (lastOpen[player.uuid] ?: (tick - 10)) < 10) return
        lastOpen[player.uuid] = tick
        val t = definitions[trainerId(npc)]
        if (t == null || !active()) { tell(player, "이 트레이너는 현재 이용할 수 없습니다."); return }
        approaching.remove(npc.uuid)
        // Interact events run before the status check, so their flags/items can open the challenge right away.
        // [17] "talk" objectives count before this NPC's events, so the same conversation can report the quest.
        runCatching { com.wagyumon.feature.quest.QuestModule.onTalk(player, t.id) }
            .onFailure { Wagyumon.LOGGER.error("[퀘스트] 대화 목표 처리 실패", it) }
        // [17] Quest lines: this NPC as a quest's giver/reporter reports, offers or reminds without hand-written events.
        // A talk-only NPC stops there; a trainer still opens its challenge dialogue afterwards.
        val questHandled = runCatching { com.wagyumon.feature.quest.QuestModule.onNpcInteract(player, t.id, display(t)) }
            .onFailure { Wagyumon.LOGGER.error("[퀘스트] 의뢰·보고 NPC 처리 실패", it) }.getOrDefault(false)
        if (questHandled && t.talkOnly) return
        // A "상점 열기" (shop) result opens the shop instead of the challenge dialogue.
        if (t.events.isNotEmpty()) {
            npcPosition[player.uuid] = npc.position()
            val shop = try { runEvents(player, t, "interact") } finally { npcPosition.remove(player.uuid) }
            if (shop) return
        } else eventsRan = 0
        // [17] Talk-only NPC: no challenge dialogue. Without a matching event, say the dialogue lines in chat.
        if (t.talkOnly) {
            if (eventsRan == 0) {
                val lines = variant(player, t)?.dialogue?.takeIf { it.isNotEmpty() }
                    ?: if (t.clearedDialogue.isNotEmpty() && cleared(player, t)) t.clearedDialogue else t.dialogue
                lines.forEach { player.sendSystemMessage(Component.literal("${display(t)}: ${speak(player, it)}")) }
            }
            return
        }
        val status = unavailable(player, npc, t, reach)
        val session = Dialogue(UUID.randomUUID(), npc.uuid, player.level().dimension().location(), System.currentTimeMillis() + 120_000, status == null, reach)
        dialogues[player.uuid] = session
        if (session.pausesRoute) TrainerPatrol.stop(npc)
        if (status == null) com.wagyumon.feature.music.TrainerBattleMusic.prefetch(player, t.battleMusic)
        val rewarded = PlayerDataStore[player].flags["trainer.${t.id}.rewarded"] == "true"
        val hasRepeat = t.repeatRewards.isNotEmpty() || t.repeatExperience > 0 || t.repeatRewardCommands.isNotEmpty() ||
            t.repeatRewardMoney > 0 || t.repeatRewardTms.isNotEmpty() || t.repeatRewardPokemon.isNotEmpty()
        val rewardText = when {
            !t.rewardOnce -> "승리마다 보상 지급"
            !rewarded -> "첫 승리 보상 지급"
            hasRepeat -> "반복 승리 보상 지급"
            else -> "첫 승리 보상 수령 완료"
        } + TrainerRewards.multiplier(t).let { if (it != 1.0) " ×${TrainerRewards.format(it)}" else "" }
        val lines = variant(player, t)?.dialogue?.takeIf { it.isNotEmpty() }
            ?: if (t.clearedDialogue.isNotEmpty() && cleared(player, t)) t.clearedDialogue else t.dialogue
        if (!WagyumonNetwork.send(player, TrainerDialoguePayload(session.token, display(t), lines.map { speak(player, it).take(512) },
                status?.let { speak(player, it).take(256) } ?: (listOf("상대 파티 ${t.party.size}마리") + rulesText(t.rules) +
                    listOfNotNull(if (t.healItems > 0 && "bag" !in t.rules.clauses) "상대 회복 아이템 ${t.healItems}회" else null) + rewardText +
                    listOfNotNull(prizeText(t))).joinToString(" · "), status == null))) {
            dialogues.remove(player.uuid); tell(player, "클라이언트에 같은 버전의 Wagyumon을 설치해 주세요.")
        }
    }
    /** 대사·안내의 {player} 를 플레이어 닉네임(태그 없이, 없으면 계정 이름)으로 바꾼다. 명령어의 {player} 는 계정 이름 그대로. */
    private fun speak(player: ServerPlayer, text: String): String =
        text.replace("{player}", com.wagyumon.feature.nickname.NicknameModule.shortName(player))
    /** "상금 레벨×100P" / "상금 5,000P" (부적금화 2배는 배틀 결과에서). */
    private fun prizeText(t: TrainerDefinition): String? = when {
        t.prizeMoney > 0 -> "상금 ${com.wagyumon.feature.economy.MoneyRules.format(t.prizeMoney)}"
        t.prizeBase > 0 && TrainerRewards.multiplier(t) > 0 -> "상금 상대 레벨×${t.prizeBase}P"
        else -> null
    }
    /** Short rule notes for the challenge dialogue, so players know about copies and caps before accepting. */
    private fun rulesText(r: TrainerBattleRules): List<String> = listOfNotNull(
        when (r.format) { "doubles" -> "더블 배틀"; "triples" -> "트리플 배틀"; else -> null },
        if (TrainerBattleRules.LEVEL_OFFSETS[r.levelMode] != null) "레벨 보정" else null,
        if (r.partySize > 0) "참가 ${r.partySize}마리" else null,
        if (r.levelCap > 0) (if (r.raiseToCap) "모두 Lv.${r.levelCap}" else "Lv.${r.levelCap} 상한") else null,
        if (r.fullHeal) "시작 시 회복" else null,
        if (r.usesCopies()) "경험치 없음" else null,
        if (r.clauses.isEmpty()) null else "규칙: " + r.clauses.mapNotNull { TrainerBattleRules.CLAUSE_LABELS[it] }.joinToString(", "),
    )
    private fun respond(payload: TrainerChallengePayload, player: ServerPlayer) {
        val session = dialogues[player.uuid] ?: return
        if (session.token != payload.token) return
        dialogues.remove(player.uuid) // Tokens are single-use, even on rejected attempts.
        if (!payload.accept) {
            // [12] "dialogue_end": closed the challenge dialogue without battling.
            val t = npcs[session.npc]?.let { definitions[trainerId(it)] }
            if (t != null && t.events.any { it.trigger == "dialogue_end" }) runEvents(player, t, "dialogue_end")
            return
        }
        if (session.expires < System.currentTimeMillis() || session.dimension != player.level().dimension().location()) {
            tell(player, "대화가 만료되었습니다. 다시 우클릭해 주세요."); return
        }
        val npc = npcs[session.npc] ?: return
        val t = definitions[trainerId(npc)] ?: return
        unavailable(player, npc, t, session.reach)?.let { tell(player, it); return }
        try {
            TrainerPatrol.stop(npc)
            // A fresh NPC party for each challenge; it never replaces or heals the player's party.
            val party = NPCPartyStore(npc)
            val members = TrainerParty.create(t.party)
            val rules = t.rules
            if (TrainerBattleRules.LEVEL_OFFSETS[rules.levelMode] != null) {
                val playerTop = CobblemonBridge.party(player).maxOfOrNull { it.level } ?: 1
                val levels = TrainerBattleRules.scaledLevels(rules.levelMode, members.map { it.level }, playerTop)
                members.forEachIndexed { index, pokemon ->
                    if (pokemon.level == levels[index]) return@forEachIndexed
                    pokemon.level = levels[index]
                    if (TrainerParty.autoMoves(t.party[index])) pokemon.initializeMoveset(true)
                }
            }
            members.forEachIndexed { index, pokemon -> party.set(index, pokemon) }
            party.heal()
            npc.party = party
            val base = when (rules.format) {
                "doubles" -> BattleFormat.GEN_9_DOUBLES
                "triples" -> BattleFormat.GEN_9_TRIPLES
                else -> BattleFormat.GEN_9_SINGLES
            }
            // The GEN_9 formats are shared instances: add [07] battle-time rules to a copy only.
            val extra = rules.formatRules()
            val format = if (extra.isEmpty()) base else base.copy(ruleSet = (base.ruleSet + extra).toMutableSet())
            authorizedStart = player.uuid to npc.uuid
            val result = try {
                if (rules.usesCopies()) BattleBuilder.pvn(player, npc, null, format, true, false, battleCopies(player, rules))
                else BattleBuilder.pvn(player, npc, null, format, false, rules.fullHeal)
            } finally { authorizedStart = null }
            when (result) {
                is SuccessfulBattleStart -> {
                    matches[result.battle.battleId] = Match(player.uuid, npc.uuid, t, com.wagyumon.feature.badges.BadgeCatalog.forTrainer(t.id))
                    com.wagyumon.feature.music.TrainerBattleMusic.start(player, result.battle.battleId, t.battleMusic)
                    dialogues.entries.removeIf { it.value.npc == npc.uuid }
                    if (t.battleStartMessage.isNotEmpty()) tell(player, "${display(t)}: ${speak(player, t.battleStartMessage)}")
                    if (t.events.any { it.trigger == "battle_start" }) runEvents(player, t, "battle_start")
                }
                is ErroredBattleStart -> { result.sendTo(player); tell(player, "배틀을 시작하지 못했습니다.") }
            }
        } catch (e: Exception) {
            authorizedStart = null
            Wagyumon.LOGGER.error("트레이너 {} 배틀 시작 실패", t.id, e)
            tell(player, "배틀을 시작하지 못했습니다. 관리자에게 알려 주세요.")
        }
    }
    /**
     * Battle-facility team for party size / level cap rules: copies of the chosen party members in a detached store,
     * the same way Cobblemon applies its own adjustLevel. The real party is never changed by the battle.
     */
    private fun battleCopies(player: ServerPlayer, rules: TrainerBattleRules): PlayerPartyStore {
        val team = CobblemonBridge.party(player).toBattleTeam(true, rules.fullHeal, null)
        val picks = TrainerBattleRules.participants(team.map { it.effectedPokemon.currentHealth > 0 }, rules.partySize, rules.fullHeal)
        val store = PlayerPartyStore(player.uuid)
        picks.forEachIndexed { slot, index ->
            val pokemon = team[index].effectedPokemon
            val level = TrainerBattleRules.cappedLevel(pokemon.level, rules.levelCap, rules.raiseToCap)
            if (level != pokemon.level) {
                val ratio = if (pokemon.maxHealth > 0) pokemon.currentHealth.toDouble() / pokemon.maxHealth else 0.0
                pokemon.level = level
                pokemon.currentHealth = if (rules.fullHeal) pokemon.maxHealth
                    else if (ratio <= 0.0) 0 else ceil(ratio * pokemon.maxHealth).toInt().coerceIn(1, pokemon.maxHealth)
            }
            store.set(slot, pokemon)
        }
        return store
    }

    private fun finish(event: BattleVictoryEvent) {
        val match = matches.remove(event.battle.battleId) ?: return
        refreshAfterBattle += match.npc
        val npcActors = event.battle.actors.filterIsInstance<NPCBattleActor>()
        if (npcActors.none { it.npc.uuid == match.npc }) return
        val player = Wagyumon.server?.playerList?.getPlayer(match.player) ?: return
        val t = match.trainer // Snapshot: config changes during a battle do not change its reward.
        val won = event.winners.any { match.player in it.getPlayerUUIDs() } &&
            event.losers.filterIsInstance<NPCBattleActor>().any { it.npc.uuid == match.npc }
        // Variant is chosen from the player's state before this result is recorded (same as the dialogue they saw).
        val variant = variant(player, t)
        if (!won) {
            tell(player, "${display(t)}: ${speak(player, variant?.loseMessage?.takeIf { it.isNotEmpty() } ?: t.loseMessage)}")
            runEvents(player, t, "lose"); return
        }
        com.wagyumon.feature.badges.Badges.award(player, match.badges, "trainer:${t.id}")
        runCatching { com.wagyumon.feature.quest.QuestModule.onTrainerWin(player, t.id) }
            .onFailure { Wagyumon.LOGGER.error("[퀘스트] 트레이너 승리 목표 처리 실패", it) }
        val data = PlayerDataStore[player]
        val firstClear = !cleared(player, t)
        // First reward: every win without rewardOnce, otherwise only until the flag is set. Later wins: repeat reward.
        val giveReward = !t.rewardOnce || data.flags["trainer.${t.id}.rewarded"] != "true"
        PlayerDataStore.edit(player) {
            it.increment("trainer.${t.id}.wins")
            it.stats["trainer.${t.id}.ready_at"] = System.currentTimeMillis() + t.cooldownSeconds * 1000L
            it.stats["trainer.${t.id}.win_game_day"] = com.wagyumon.feature.clock.ClockModule.gameDay(player.server)
            it.stats["trainer.${t.id}.win_real_day"] = com.wagyumon.feature.clock.ClockModule.realDay()
            if (giveReward) it.flags["trainer.${t.id}.rewarded"] = "true"
        }
        val (baseItems, baseExperience, baseCommands) = if (giveReward) Triple(t.rewards, t.experience, t.rewardCommands)
            else Triple(t.repeatRewards, t.repeatExperience, t.repeatRewardCommands)
        val multiplier = TrainerRewards.multiplier(t)
        val items = (baseItems + variant?.rewards.orEmpty()).map { it.copy(count = TrainerRewards.count(it.count, multiplier)) }.filter { it.count > 0 }
        val npcActor = npcActors.first { it.npc.uuid == match.npc }
        // Extra trainer experience (Wagyumon level, not vanilla) on top of what the Pokémon earned in this battle (PokemonBattleExpMixin).
        val experience = TrainerRewards.experience(baseExperience, multiplier) + TrainerRewards.experience(variant?.experience ?: 0, multiplier)
        val commands = (baseCommands + variant?.rewardCommands.orEmpty()).map { TrainerRewards.command(it, multiplier) }
        // [11] Dedicated reward fields: money (× multiplier, separate from prize), TMs (count × multiplier), Pokémon (as listed).
        val bonusMoney = TrainerRewards.money(if (giveReward) t.rewardMoney else t.repeatRewardMoney, multiplier)
        val tms = (if (giveReward) t.rewardTms else t.repeatRewardTms)
            .map { it.copy(count = TrainerRewards.count(it.count, multiplier)) }.filter { it.count > 0 }
        val rewardPokemon = if (giveReward) t.rewardPokemon else t.repeatRewardPokemon
        // Prize money (every win): base × opponent's highest level in this battle (after level scaling).
        val topLevel = npcActor.pokemonList.maxOfOrNull { it.effectedPokemon.level } ?: 1
        val playerActor = event.battle.actors.firstOrNull { it.uuid == player.uuid }
        val amulet = playerActor != null && com.wagyumon.feature.economy.BattleMoney.amuletCoin(playerActor)
        val prize = TrainerRewards.prize(t.prizeMoney, t.prizeBase, topLevel, multiplier, amulet)
        val paid = if (prize > 0) com.wagyumon.feature.economy.Money.give(player.uuid, prize, "trainer:${t.id}:prize", notify = false) else 0L
        giveItems(player, items)
        val gainedExp = com.wagyumon.feature.economy.TrainerLevel.give(player.uuid, experience.toLong(), "trainer:${t.id}", notify = false)
        runRewardCommands(player, t, commands)
        val paidBonus = if (bonusMoney > 0) com.wagyumon.feature.economy.Money.give(player.uuid, bonusMoney, "trainer:${t.id}:reward", notify = false) else 0L
        val givenTms = giveTms(player, t, tms)
        val winMessage = variant?.winMessage?.takeIf { it.isNotEmpty() }
            ?: if (!firstClear && t.rematchWinMessage.isNotEmpty()) t.rematchWinMessage else t.winMessage
        tell(player, "${display(t)}: ${speak(player, winMessage)}")
        if (paid > 0) tell(player, "§e상금으로 ${com.wagyumon.feature.economy.MoneyRules.format(paid)}를 받았습니다.${if (amulet) " (부적금화 ×2)" else ""}")
        if (paidBonus > 0) tell(player, "§e보상으로 ${com.wagyumon.feature.economy.MoneyRules.format(paidBonus)}를 받았습니다.")
        if (gainedExp > 0) tell(player, "§b추가 트레이너 경험치 %,d를 얻었습니다.".format(gainedExp))
        if (givenTms.isNotEmpty()) tell(player, "§a기술머신을 받았습니다: ${givenTms.joinToString()}")
        // Pokémon after the win message so the "received" line reads in order; a full party/PC only skips that one.
        rewardPokemon.forEach { value -> TrainerInteractions.give(player, value)?.let { tell(player, "§c포켓몬 보상을 받지 못했습니다: $it") } }
        if (items.isNotEmpty() || commands.isNotEmpty()) {
            val note = if (multiplier != 1.0) " (보상 ×${TrainerRewards.format(multiplier)})" else ""
            tell(player, "${if (giveReward) "승리" else "반복 승리"} 보상을 지급했습니다$note. 인벤토리가 가득 차면 발밑에 떨어집니다.")
        }
        runEvents(player, t, "win")
        // "once": refresh entity tracking now so the trainer disappears without waiting for the player to move.
        if (t.rematch == "once" && !player.hasPermissions(2)) player.serverLevel().chunkSource.move(player)
    }
    /** [11] TM rewards. Numbers missing from technical_machines.json are skipped and logged. Returns labels given. */
    private fun giveTms(player: ServerPlayer, t: TrainerDefinition, rewards: List<TrainerTmReward>): List<String> = rewards.mapNotNull { reward ->
        val entry = com.wagyumon.feature.tm.TmCatalog.entries.firstOrNull { it.number == reward.number }
        if (entry == null) {
            Wagyumon.LOGGER.warn("[트레이너 보상] {}: 등록되지 않은 기술머신 TM{} — 건너뜀", t.id, reward.number)
            return@mapNotNull null
        }
        var count = reward.count
        while (count > 0) {
            val stack = com.wagyumon.feature.tm.TechnicalMachines.stack(reward.number)
            stack.count = minOf(count, stack.maxStackSize)
            count -= stack.count
            player.inventory.add(stack)
            if (!stack.isEmpty) player.drop(stack, false)
        }
        entry.label() + if (reward.count > 1) " ×${reward.count}" else ""
    }
    private fun giveItems(player: ServerPlayer, rewards: List<TrainerReward>) {
        for (reward in rewards) {
            val item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(reward.item))
            var count = reward.count
            while (count > 0) {
                val stack = ItemStack(item, minOf(count, item.defaultMaxStackSize))
                count -= stack.count
                player.inventory.add(stack)
                if (!stack.isEmpty) player.drop(stack, false)
            }
        }
    }
    /** Server-level (permission 4) commands, output suppressed; one failure never blocks the remaining rewards. */
    private fun runRewardCommands(player: ServerPlayer, t: TrainerDefinition, commands: List<String>) {
        val server = player.server
        val source = server.createCommandSourceStack().withSuppressedOutput()
        for (raw in commands) {
            val command = raw.removePrefix("/").replace("{player}", player.gameProfile.name).replace("{uuid}", player.stringUUID)
            try { server.commands.performPrefixedCommand(source, command) }
            catch (e: Exception) { Wagyumon.LOGGER.error("트레이너 {} 보상 명령 실패: {}", t.id, command, e) }
        }
        if (commands.isNotEmpty()) Wagyumon.LOGGER.info("[트레이너 보상] {} → {}: 명령 {}개 실행", t.id, player.gameProfile.name, commands.size)
    }
    override fun onServerTick(server: MinecraftServer) {
        if (server.tickCount % 10 == 0 && active()) runCatching { spot(server) }.onFailure { Wagyumon.LOGGER.error("트레이너 감지 처리 실패", it) }
        if (server.tickCount % 20 != 0) return
        dialogues.entries.removeIf { (uuid, session) ->
            val player = server.playerList.getPlayer(uuid)
            val npc = npcs[session.npc]
            session.expires < System.currentTimeMillis() || player == null || !player.isAlive || npc == null ||
                player.level() != npc.level() || player.distanceToSqr(npc) > session.reach * session.reach
        }
        val now = System.currentTimeMillis()
        engaged.entries.removeIf { now - it.value > 3_600_000L }
        val finished = matches.filterKeys { BattleRegistry.getBattle(it) == null }.keys
        finished.forEach { battle -> matches.remove(battle)?.let { npcs[it.npc]?.let(::apply) } }
        refreshAfterBattle.toList().forEach { uuid ->
            val npc = npcs[uuid]
            if (npc == null || !busy(npc)) { refreshAfterBattle.remove(uuid); if (npc != null) apply(npc) }
        }
    }
    /** Talk-only NPC "detect": a matching event would run for this player (so it does not call out for nothing). */
    private fun detectable(player: ServerPlayer, npc: NPCEntity, t: TrainerDefinition): Boolean {
        if (player.level() != npc.level() || BattleRegistry.getBattleByParticipatingPlayer(player) != null) return false
        val data = PlayerDataStore[player]
        return t.events.withIndex().any { (index, e) ->
            e.trigger == "detect" && !(e.once && data.flags[TrainerEvents.onceKey(t.id, index)] == "true") &&
                TrainerEvents.unmet(e.conditions, facts(player)).isEmpty()
        }
    }
    /**
     * Engaging trainers notice the nearest player who could battle them right now (same checks as the dialogue,
     * so cooldowns/limits never cause repeated calls). Approachers walk over first; others open the dialogue in place.
     */
    private fun spot(server: MinecraftServer) {
        val now = System.currentTimeMillis()
        for (npc in npcs.values.toList()) {
            val t = definitions[trainerId(npc) ?: continue] ?: continue
            val b = t.behavior
            // Talk-only NPCs spot players only when they have "detect" events (e.g. a story NPC calling out).
            if (!b.engage || npc.isRemoved || npc.uuid in approaching || busy(npc)) continue
            if (t.talkOnly && t.events.none { it.trigger == "detect" }) continue
            if (dialogues.values.any { it.npc == npc.uuid && it.expires >= now }) continue
            val range = b.sightRange.toDouble()
            val target = (npc.level() as? net.minecraft.server.level.ServerLevel ?: continue).players()
                .filter { p ->
                    !p.isSpectator && !p.isCreative && p.isAlive &&
                        p.distanceToSqr(npc) <= range * range && kotlin.math.abs(p.y - npc.y) <= 4.0 &&
                        p.uuid !in dialogues && now - (engaged[npc.uuid to p.uuid] ?: 0L) >= b.reengageSeconds * 1000L &&
                        npc.hasLineOfSight(p) && !hiddenFrom(npc, p) && (if (t.talkOnly) detectable(p, npc, t) else unavailable(p, npc, t, range + 2.0) == null)
                }
                .minByOrNull { it.distanceToSqr(npc) } ?: continue
            engaged[npc.uuid to target.uuid] = now
            // The classic "!" moment: a sound and an action-bar cue for the spotted player only.
            target.playNotifySound(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BELL.value(), net.minecraft.sounds.SoundSource.NEUTRAL, 1f, 1.6f)
            target.displayClientMessage(Component.literal("${display(t)}: !").withStyle(net.minecraft.ChatFormatting.YELLOW, net.minecraft.ChatFormatting.BOLD), true)
            npc.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, target.eyePosition)
            // [12] "detect": before walking over / opening the dialogue. A selection screen replaces the dialogue.
            if (t.events.any { it.trigger == "detect" }) {
                npcPosition[target.uuid] = npc.position()
                val screen = try { runEvents(target, t, "detect") } finally { npcPosition.remove(target.uuid) }
                if (screen || t.talkOnly) continue
            }
            if (b.approach && target.distanceToSqr(npc) > 2.5 * 2.5) {
                TrainerPatrol.stop(npc)
                approaching[npc.uuid] = Approach(target.uuid, server.tickCount + 200)
            } else open(target, npc, engagedReach(t))
        }
    }
    override fun onPlayerLeave(player: ServerPlayer) {
        approaching.entries.removeIf { it.value.player == player.uuid }
        engaged.keys.removeIf { it.second == player.uuid }
        com.wagyumon.feature.music.TrainerBattleMusic.leave(player)
        dialogues.remove(player.uuid); lastOpen.remove(player.uuid)
        matches.entries.removeIf { it.value.player == player.uuid }
        TrainerChoices.leave(player); selected.remove(player.uuid)
    }
    override fun onDisabled() {
        com.wagyumon.feature.music.TrainerBattleMusic.clear(Wagyumon.server)
        dialogues.clear(); lastOpen.clear(); approaching.clear(); engaged.clear(); npcs.values.toList().forEach(TrainerPatrol::freeze)
        TrainerChoices.clear()
    }
    override fun onServerStopping(server: MinecraftServer) {
        com.wagyumon.feature.music.TrainerBattleMusic.clear()
        npcs.values.toList().filterNot { it.isRemoved }.forEach(TrainerPatrol::freeze)
        TrainerPatrol.clear(); TrainerChoices.clear()
        dialogues.clear(); lastOpen.clear(); matches.clear(); npcs.clear(); approaching.clear(); engaged.clear(); appliedSkins.clear(); refreshAfterBattle.clear(); definitions = emptyMap(); authorizedStart = null
    }
    /** [01] Admin → selected trainer NPC (spawn or /wm trainer select). */
    private val selected = HashMap<UUID, UUID>()
    private fun lookedAt(player: ServerPlayer): NPCEntity? {
        val eye = player.eyePosition; val end = eye.add(player.lookAngle.scale(8.0))
        return npcs.values.filter { it.level() == player.level() && !it.isRemoved }
            .mapNotNull { candidate -> candidate.boundingBox.inflate(0.2).clip(eye, end).orElse(null)?.let { candidate to eye.distanceToSqr(it) } }
            .minByOrNull { it.second }?.first?.takeIf { player.hasLineOfSight(it) }
    }
    /** The NPC this admin works on: the one they look at, else the last selected one. */
    private fun target(source: CommandSourceStack, player: ServerPlayer): NPCEntity? {
        val npc = lookedAt(player) ?: selected[player.uuid]?.let { npcs[it] }?.takeIf { !it.isRemoved }
        when {
            npc == null -> source.sendFailure(Component.literal("트레이너를 바라보거나 /wm trainer select 로 먼저 선택하세요."))
            busy(npc) -> { source.sendFailure(Component.literal("배틀 중인 트레이너는 옮길 수 없습니다.")); return null }
        }
        if (npc != null) selected[player.uuid] = npc.uuid
        return npc
    }
    private fun placement(npc: NPCEntity): String {
        val name = definitions[trainerId(npc)]?.let(::display) ?: "?"
        val (home, yaw) = TrainerPatrol.home(npc) ?: (npc.position() to null)
        return "%s (%s) · 배치 %.1f %.1f %.1f · 방향 %s".format(java.util.Locale.ROOT, name, trainerId(npc),
            home.x, home.y, home.z, yaw?.let { "%.0f°".format(java.util.Locale.ROOT, it) } ?: "지정 안 함")
    }
    /** Move the selected NPC to [pos] (and its placement point); facing [yaw] or keep the current one. */
    private fun move(source: CommandSourceStack, player: ServerPlayer, pos: net.minecraft.world.phys.Vec3, yaw: Float?): Int {
        val npc = target(source, player) ?: return 0
        if (npc.level() != player.level()) { source.sendFailure(Component.literal("같은 차원에서만 옮길 수 있습니다.")); return 0 }
        val facing = yaw ?: TrainerPatrol.home(npc)?.second ?: npc.yRot
        TrainerPatrol.stop(npc)
        npc.teleportTo(pos.x, pos.y, pos.z)
        TrainerPatrol.face(npc, facing)
        TrainerPatrol.setHome(npc, pos, facing)
        dialogues.entries.removeIf { it.value.npc == npc.uuid }; approaching.remove(npc.uuid)
        apply(npc)
        source.sendSuccess({ Component.literal("옮겼습니다: ${placement(npc)}") }, true)
        return 1
    }
    /** Placement facing: [yaw], or toward the admin when omitted. */
    private fun face(source: CommandSourceStack, player: ServerPlayer, yaw: Float?): Int {
        val npc = target(source, player) ?: return 0
        val facing = yaw ?: run {
            val dx = player.x - npc.x; val dz = player.z - npc.z
            (Math.toDegrees(kotlin.math.atan2(dz, dx)) - 90.0).toFloat()
        }
        val home = TrainerPatrol.home(npc)?.first ?: npc.position()
        TrainerPatrol.face(npc, facing)
        TrainerPatrol.setHome(npc, home, net.minecraft.util.Mth.wrapDegrees(facing))
        apply(npc)
        source.sendSuccess({ Component.literal("방향을 정했습니다: ${placement(npc)}") }, true)
        return 1
    }
    private fun tell(player: ServerPlayer, message: String) { player.sendSystemMessage(Component.literal("[트레이너] $message")) }

    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("trainer").requires { it.hasPermission(2) }
            .then(TrainerEditor.commands())
            .then(TrainerPresets.commands())
            .then(Commands.literal("list").executes { ctx ->
                ctx.source.sendSuccess({ Component.literal("트레이너: " + definitions.keys.joinToString()) }, false); 1
            })
            .then(Commands.literal("skins").executes { ctx ->
                val ids = TrainerSkins.choices().map { it.id }
                ctx.source.sendSuccess({ Component.literal("트레이너 스킨 ${ids.size}개: " + ids.joinToString().ifEmpty { "없음 (config/wagyumon/trainer_skins/에 64×64 PNG 추가)" }) }, false); 1
            }.then(Commands.literal("reload").executes { ctx ->
                val problems = TrainerSkins.reload()
                refreshSkins()
                ctx.source.sendSuccess({ Component.literal("트레이너 스킨 ${TrainerSkins.choices().size}개를 다시 읽었습니다." +
                    if (problems.isEmpty()) "" else " 건너뜀 ${problems.size}개: ${problems.joinToString(" / ").take(400)}") }, true); 1
            }))
            .then(Commands.literal("reload").executes { ctx ->
                val ok = reloadDefinitions()
                if (ok) ctx.source.sendSuccess({ Component.literal("트레이너 설정을 다시 읽었습니다.") }, true)
                else ctx.source.sendFailure(Component.literal("설정 오류입니다. 서버 로그를 확인하세요. 기존 설정은 유지했습니다."))
                if (ok) 1 else 0
            })
            .then(Commands.literal("spawn").then(Commands.argument("id", StringArgumentType.word())
                .suggests { _, builder -> SharedSuggestionProvider.suggest(definitions.keys, builder) }
                .executes { ctx ->
                    val player = ctx.source.playerOrException
                    val t = definitions[StringArgumentType.getString(ctx, "id")]
                    if (t == null || !active()) { ctx.source.sendFailure(Component.literal("사용 가능한 트레이너 ID를 확인하세요.")); 0 }
                    else {
                        val npc = NPCEntity(player.serverLevel())
                        npc.addTag(TAG + t.id)
                        npc.moveTo(player.x, player.y, player.z, player.yRot + 180f, 0f)
                        TrainerNpcAccess.configure(npc, t.npcClass, label(t), t.skill)
                        applyAppearance(npc, t)
                        if (player.serverLevel().addFreshEntity(npc)) {
                            selected[player.uuid] = npc.uuid
                            ctx.source.sendSuccess({ Component.literal("${display(t)} 배치 완료. 현재 위치에 저장됩니다. (선택됨: /wm trainer move·face 로 조정)") }, true); 1
                        } else { ctx.source.sendFailure(Component.literal("NPC를 배치하지 못했습니다.")); 0 }
                    }
                }))
            // [01] Placement: select a placed NPC (look at it), then move it / set its facing.
            .then(Commands.literal("select").executes { ctx ->
                val player = ctx.source.playerOrException
                val npc = lookedAt(player)
                if (npc == null) { ctx.source.sendFailure(Component.literal("8블록 안의 트레이너를 바라보세요.")); 0 }
                else { selected[player.uuid] = npc.uuid; ctx.source.sendSuccess({ Component.literal("선택: ${placement(npc)}") }, false); 1 }
            })
            .then(Commands.literal("move")
                .executes { ctx -> val p = ctx.source.playerOrException; move(ctx.source, p, p.position(), p.yRot) }
                .then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.Vec3Argument.vec3())
                    .executes { ctx ->
                        val p = ctx.source.playerOrException
                        move(ctx.source, p, net.minecraft.commands.arguments.coordinates.Vec3Argument.getVec3(ctx, "pos"), null)
                    }
                    .then(Commands.argument("yaw", com.mojang.brigadier.arguments.FloatArgumentType.floatArg(-180f, 360f)).executes { ctx ->
                        val p = ctx.source.playerOrException
                        move(ctx.source, p, net.minecraft.commands.arguments.coordinates.Vec3Argument.getVec3(ctx, "pos"),
                            com.mojang.brigadier.arguments.FloatArgumentType.getFloat(ctx, "yaw"))
                    })))
            .then(Commands.literal("face")
                .executes { ctx -> face(ctx.source, ctx.source.playerOrException, null) }
                .then(Commands.argument("yaw", com.mojang.brigadier.arguments.FloatArgumentType.floatArg(-180f, 360f)).executes { ctx ->
                    face(ctx.source, ctx.source.playerOrException, com.mojang.brigadier.arguments.FloatArgumentType.getFloat(ctx, "yaw"))
                }))
            .then(Commands.literal("remove").executes { ctx ->
                val player = ctx.source.playerOrException
                val npc = lookedAt(player)
                if (npc == null) { ctx.source.sendFailure(Component.literal("8블록 안의 트레이너를 바라보세요.")); 0 }
                else if (busy(npc)) { ctx.source.sendFailure(Component.literal("배틀 중인 트레이너는 제거할 수 없습니다.")); 0 }
                else { npc.discard(); ctx.source.sendSuccess({ Component.literal("바라보던 트레이너를 제거했습니다.") }, true); 1 }
            }))
    }
}
