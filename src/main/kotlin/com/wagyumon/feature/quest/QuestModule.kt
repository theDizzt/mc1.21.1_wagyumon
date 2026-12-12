package com.wagyumon.feature.quest

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.data.PlayerData
import com.wagyumon.core.data.PlayerDataStore
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.economy.Money
import com.wagyumon.feature.economy.MoneyRules
import com.wagyumon.feature.economy.TrainerLevel
import com.wagyumon.feature.region.RegionEvents
import com.wagyumon.feature.region.RegionModule
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.Vec3
import java.util.UUID

/**
 * [17] 퀘스트: `config/wagyumon/quests.json` 정의, 플레이어 기록은 PlayerData (`quest.<id>.state` = active,
 * `quest.<id>.p<목표>` 진행도, `quest.<id>.completions` 완료 횟수).
 *
 * - 받기·완료: 트레이너 NPC 이벤트 결과 `quest_start` / `quest_complete`, 조건 `quest`(상태). 관리자 명령도 있음.
 * - 목표: trainer(승리) · capture(포획) · deliver(완료 때 아이템 건넴) · talk(NPC 에게 말 걸기) · visit(영역 진입).
 * - 지역 개방: unlockRegions 의 영역은 그 퀘스트를 완료하기 전에는 들어갈 수 없고(되돌려 보냄) 공중날기 목적지로도 쓸 수 없다.
 *   크리에이티브·관전 모드는 막지 않는다.
 */
object QuestModule : WagyumonModule {
    override val id = "quests"
    private var quests: Map<String, QuestDefinition> = linkedMapOf()
    /** 영역 → 그 영역을 여는 퀘스트들. */
    private var regionLocks: Map<String, List<String>> = emptyMap()
    private data class Safe(val level: net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>, val pos: Vec3, val yaw: Float, val pitch: Float)
    private val lastSafe = HashMap<UUID, Safe>()

    fun quest(id: String): QuestDefinition? = quests[id]
    fun ids(): Set<String> = quests.keys
    fun name(id: String) = quests[id]?.name ?: id
    private fun active() = ModuleManager.isEnabled(this)
    private fun itemExists(id: String) = ResourceLocation.tryParse(id)?.let { BuiltInRegistries.ITEM.containsKey(it) } == true
    private fun item(id: String) = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id))
    private fun tell(player: ServerPlayer, text: String) = player.sendSystemMessage(Component.literal("§b[퀘스트]§r $text"))

    private fun stateKey(id: String) = "quest.$id.state"
    private fun progressKey(id: String, index: Int) = "quest.$id.p$index"
    private fun completionsKey(id: String) = "quest.$id.completions"

    private fun record(player: ServerPlayer, data: PlayerData = PlayerDataStore[player]) = object : QuestRecord {
        override fun active(id: String) = data.flags[stateKey(id)] == "active"
        override fun completions(id: String) = data.stats[completionsKey(id)] ?: 0L
        override fun progress(id: String, index: Int) = data.stats[progressKey(id, index)] ?: 0L
        override fun held(item: String): Int {
            val key = ResourceLocation.tryParse(item) ?: return 0
            if (!BuiltInRegistries.ITEM.containsKey(key)) return 0
            val target = BuiltInRegistries.ITEM.get(key)
            return (0 until player.inventory.containerSize).sumOf { i ->
                player.inventory.getItem(i).let { if (it.`is`(target) && !it.isDamaged) it.count else 0 }
            }
        }
    }

    override fun onInitialize() {
        WagyumonNetwork.s2c(QuestLogPayload.TYPE, QuestLogPayload.CODEC)
        WagyumonNetwork.s2c(QuestEditorViewPayload.TYPE, QuestEditorViewPayload.CODEC)
        WagyumonNetwork.c2s(QuestEditorRequest.TYPE, QuestEditorRequest.CODEC, QuestEditor::handle)
        CobblemonEvents.POKEMON_CAPTURED.subscribe(Priority.NORMAL) { event ->
            runCatching {
                val id = event.pokemon.species.resourceIdentifier
                advance(event.player, "capture") { QuestRules.speciesMatches(it, id.namespace, id.path) }
            }.onFailure { Wagyumon.LOGGER.error("[퀘스트] 포획 처리 실패", it) }
        }
        RegionEvents.CHANGE.register { player, previous, current ->
            val entered = current.map { it.id }.toSet() - previous.map { it.id }.toSet()
            if (entered.isNotEmpty()) advance(player, "visit") { it in entered }
        }
    }

    override fun onServerStarted(server: MinecraftServer) { reload() }
    override fun onReload() { reload() }
    override fun onPlayerLeave(player: ServerPlayer) { lastSafe.remove(player.uuid) }
    override fun onDisabled() { lastSafe.clear() }

    /** quests.json 을 다시 읽는다. 오류면 기존 정의 유지, 오류 메시지 (성공: null). */
    fun reload(): String? = try {
        val settings = QuestConfig.load(::itemExists)
        quests = settings.quests.associateByTo(linkedMapOf()) { it.id }
        regionLocks = settings.quests.flatMap { q -> q.unlockRegions.map { it to q.id } }.groupBy({ it.first }, { it.second })
        val known = RegionModule.allRegions().map { it.id }.toSet()
        (regionLocks.keys - known).forEach { Wagyumon.LOGGER.warn("[퀘스트] 개방 영역이 region.json 에 없습니다: {}", it) }
        Wagyumon.LOGGER.info("[퀘스트] {}개 불러옴 (잠긴 영역 {}개)", quests.size, regionLocks.size)
        null
    } catch (e: Exception) {
        Wagyumon.LOGGER.error("[퀘스트] quests.json 오류, 기존 설정 유지: {}", e.message)
        e.message ?: "알 수 없는 오류"
    }

    // ------------------------------------------------------------------ 상태 (트레이너 조건·이벤트)

    /** 조건 `quest`: 퀘스트 [id] 가 [state] 인가 (QuestRules.STATES). 모르는 퀘스트는 false. */
    fun check(player: ServerPlayer, id: String, state: String): Boolean {
        val q = quests[id] ?: return false
        return active() && QuestRules.state(q, record(player), state)
    }

    /** 퀘스트를 시작한다. 실패하면 이유 (성공: null). */
    fun start(player: ServerPlayer, id: String, force: Boolean = false): String? {
        val q = quests[id] ?: return "퀘스트가 없습니다: $id"
        if (!active()) return "퀘스트 기능이 꺼져 있습니다."
        if (!force) QuestRules.startBlock(q, record(player), ::name)?.let { return it }
        PlayerDataStore.edit(player) { data ->
            data.flags[stateKey(id)] = "active"
            q.objectives.indices.forEach { data.stats.remove(progressKey(id, it)) }
        }
        tell(player, "§e퀘스트 시작: ${q.name}${if (q.ordered) " §7(목표를 순서대로)" else ""}")
        q.objectives.forEachIndexed { i, o -> tell(player, " §7· ${if (q.ordered) "${i + 1}. " else ""}${describe(o)}") }
        visitHere(player)
        return null
    }

    /** 퀘스트를 완료한다 (목표를 모두 채웠을 때, 전달 아이템을 가져가고 보상 지급). 실패하면 이유. */
    fun complete(player: ServerPlayer, id: String, force: Boolean = false): String? {
        val q = quests[id] ?: return "퀘스트가 없습니다: $id"
        if (!active()) return "퀘스트 기능이 꺼져 있습니다."
        val record = record(player)
        if (!force) {
            if (!record.active(id)) return "진행 중인 퀘스트가 아닙니다: ${q.name}"
            if (!QuestRules.ready(q, record)) return "아직 목표를 모두 채우지 못했습니다: " + q.objectives.indices
                .filter { QuestRules.progress(q, it, record) < q.objectives[it].count }
                .joinToString(", ") { "${describe(q.objectives[it])} (${QuestRules.progress(q, it, record)}/${q.objectives[it].count})" }
            // Take delivered items (checked above, single server thread).
            q.objectives.filter { it.type == "deliver" }.forEach { o ->
                val target = item(o.id)
                val removed = player.inventory.clearOrCountMatchingItems({ it.`is`(target) && !it.isDamaged }, o.count, player.inventoryMenu.craftSlots)
                if (removed < o.count) Wagyumon.LOGGER.error("[퀘스트] {} 전달 아이템 제거 불일치 {} {}/{}", player.gameProfile.name, o.id, removed, o.count)
            }
            player.inventoryMenu.broadcastChanges()
        }
        PlayerDataStore.edit(player) { data ->
            data.flags[stateKey(id)] = "done"
            data.stats[completionsKey(id)] = (data.stats[completionsKey(id)] ?: 0L) + 1
            q.objectives.indices.forEach { data.stats.remove(progressKey(id, it)) }
        }
        tell(player, "§a§l퀘스트 완료! §r§a${q.name}")
        reward(player, q)
        q.unlockRegions.forEach { region ->
            tell(player, "§d새 지역이 열렸습니다: ${RegionModule.allRegions().firstOrNull { it.id == region }?.name ?: region}")
        }
        return null
    }

    /** 관리자: 기록 지우기 (진행·완료 모두). */
    fun reset(player: ServerPlayer, id: String) {
        val q = quests[id]
        PlayerDataStore.edit(player) { data ->
            data.flags.remove(stateKey(id)); data.stats.remove(completionsKey(id))
            (0 until (q?.objectives?.size ?: QuestRules.MAX_OBJECTIVES)).forEach { data.stats.remove(progressKey(id, it)) }
        }
    }

    private fun reward(player: ServerPlayer, q: QuestDefinition) {
        val parts = mutableListOf<String>()
        if (q.rewardMoney > 0) Money.give(player.uuid, q.rewardMoney, "quest:${q.id}", notify = false).takeIf { it > 0 }?.let { parts += MoneyRules.format(it) }
        if (q.rewardExp > 0) TrainerLevel.give(player.uuid, q.rewardExp, "quest:${q.id}", notify = false).takeIf { it > 0 }?.let { parts += "트레이너 경험치 %,d".format(it) }
        q.rewardItems.forEach { r ->
            val item = item(r.item)
            var left = r.count
            while (left > 0) {
                val stack = ItemStack(item, minOf(left, item.defaultMaxStackSize))
                left -= stack.count
                player.inventory.add(stack)
                if (!stack.isEmpty) player.drop(stack, false)
            }
            parts += "${item.description.string} ${r.count}개"
        }
        val source = player.server.createCommandSourceStack().withSuppressedOutput()
        q.rewardCommands.forEach { raw ->
            val command = raw.removePrefix("/").replace("{player}", player.gameProfile.name).replace("{uuid}", player.stringUUID)
            runCatching { player.server.commands.performPrefixedCommand(source, command) }
                .onFailure { Wagyumon.LOGGER.error("[퀘스트] {} 보상 명령 실패: {}", q.id, command, it) }
        }
        if (parts.isNotEmpty()) tell(player, "보상: " + parts.joinToString(", "))
    }

    // ------------------------------------------------------------------ 진행

    /** 진행 중인 퀘스트 중 [type] 목표가 [matches] 에 맞으면 1 올린다. */
    private fun advance(player: ServerPlayer, type: String, matches: (String) -> Boolean) {
        if (!active() || quests.isEmpty()) return
        val data = PlayerDataStore[player]
        val before = record(player, data)
        val changed = mutableListOf<Pair<QuestDefinition, Int>>()
        for (q in quests.values) {
            if (data.flags[stateKey(q.id)] != "active") continue
            q.objectives.forEachIndexed { i, o ->
                if (o.type != type || !matches(o.id)) return@forEachIndexed
                // Ordered quests: a later objective waits until the ones before it are filled (state before this event).
                if (!QuestRules.unlocked(q, i, before)) return@forEachIndexed
                val now = data.stats[progressKey(q.id, i)] ?: 0L
                if (now < o.count) changed += q to i
            }
        }
        if (changed.isEmpty()) return
        PlayerDataStore.edit(player) { d -> changed.forEach { (q, i) -> d.stats[progressKey(q.id, i)] = (d.stats[progressKey(q.id, i)] ?: 0L) + 1 } }
        val record = record(player)
        changed.map { it.first }.distinct().forEach { q ->
            val i = changed.last { it.first == q }.second
            val o = q.objectives[i]
            player.displayClientMessage(Component.literal("§b${q.name}§r: ${describe(o)} (${QuestRules.progress(q, i, record)}/${o.count})"), true)
            if (QuestRules.ready(q, record)) tell(player, "§e'${q.name}' 목표를 모두 채웠습니다! 의뢰한 NPC에게 보고하세요.")
            else if (q.ordered && QuestRules.progress(q, i, record) >= o.count)
                q.objectives.indices.firstOrNull { QuestRules.progress(q, it, record) < q.objectives[it].count }
                    ?.let { tell(player, "§7다음 목표: ${describe(q.objectives[it])}") }
        }
        // A finished step may unlock a "visit" objective for the region the player is already in.
        if (changed.any { (q, i) -> q.ordered && QuestRules.progress(q, i, record) >= q.objectives[i].count }) visitHere(player)
    }

    /** Count "visit" objectives for the regions the player is standing in (quest start, ordered step unlocked). */
    private fun visitHere(player: ServerPlayer) {
        val here = RegionModule.current(player).map { it.id }.toSet()
        if (here.isNotEmpty()) advance(player, "visit") { it in here }
    }

    @JvmStatic fun onTrainerWin(player: ServerPlayer, trainerId: String) = advance(player, "trainer") { it == trainerId }
    /** 트레이너 NPC 에게 말 걸 때 (그 NPC 의 이벤트보다 먼저: 같은 대화에서 보고할 수 있게). */
    @JvmStatic fun onTalk(player: ServerPlayer, trainerId: String) = advance(player, "talk") { it == trainerId }

    /**
     * Quest-line NPCs ([QuestDefinition.giver] / [reporter]): talking to one reports a finished quest, else offers the
     * next quest it gives (main quests first), else reminds of a quest in progress. True when something was said.
     */
    fun onNpcInteract(player: ServerPlayer, npcId: String, speaker: String): Boolean {
        if (!active() || quests.isEmpty()) return false
        val record = record(player)
        fun say(text: String) = player.sendSystemMessage(Component.literal("$speaker: ${text.replace("{player}", com.wagyumon.feature.nickname.NicknameModule.shortName(player))}"))
        quests.values.firstOrNull { it.reportNpc() == npcId && QuestRules.ready(it, record) }?.let { q ->
            val problem = complete(player, q.id)
            if (problem != null) { tell(player, problem); return true }
            say(q.completeText.ifBlank { "고마워! 덕분에 살았어." })
            return true
        }
        quests.values.filter { it.giver == npcId && QuestRules.available(it, record) }.minByOrNull { if (it.main) 0 else 1 }?.let { q ->
            say(q.offerText.ifBlank { "부탁이 하나 있는데, 들어 줄래?" })
            start(player, q.id)?.let { tell(player, it) }
            return true
        }
        quests.values.firstOrNull { it.reportNpc() == npcId && record.active(it.id) }?.let { q ->
            say(q.progressText.ifBlank { "부탁한 일은 어떻게 되어 가?" })
            q.objectives.indices.filter { QuestRules.progress(q, it, record) < q.objectives[it].count }.forEach {
                tell(player, " §7· ${describe(q.objectives[it])} (${QuestRules.progress(q, it, record)}/${q.objectives[it].count})${lockNote(q, it, record)}")
            }
            return true
        }
        return false
    }

    private fun describe(o: QuestObjective) = QuestRules.describe(o,
        trainerName = { com.wagyumon.feature.trainer.TrainerModule.trainerName(it) },
        itemName = { id -> ResourceLocation.tryParse(id)?.let { BuiltInRegistries.ITEM.get(it).description.string } ?: id },
        regionName = { id -> RegionModule.allRegions().firstOrNull { it.id == id }?.name ?: id })

    // ------------------------------------------------------------------ 지역 개방

    /** 영역 [regionId] 이 이 플레이어에게 잠겨 있으면 안내 문구, 아니면 null. */
    fun regionLock(player: ServerPlayer, regionId: String): String? {
        if (!active()) return null
        val needed = regionLocks[regionId] ?: return null
        val record = record(player)
        if (needed.any { record.completions(it) > 0 }) return null
        return "퀘스트 '${needed.joinToString("' 또는 '") { name(it) }}'를 완료해야 갈 수 있습니다."
    }

    override fun onServerTick(server: MinecraftServer) {
        if (regionLocks.isEmpty() || server.tickCount % 5 != 0) return
        for (player in server.playerList.players) {
            if (player.gameMode.gameModeForPlayer == GameType.CREATIVE || player.isSpectator || !player.isAlive) continue
            val dimension = player.level().dimension().location().toString()
            val lock = RegionModule.firstAt(dimension, player.x, player.y, player.z) { regionLock(player, it.id) }
            if (lock == null) {
                if (player.onGround()) lastSafe[player.uuid] = Safe(player.level().dimension(), player.position(), player.yRot, player.xRot)
                continue
            }
            player.stopRiding()
            val safe = lastSafe[player.uuid]
            val level = safe?.let { server.getLevel(it.level) }
            if (safe != null && level != null) player.teleportTo(level, safe.pos.x, safe.pos.y, safe.pos.z, safe.yaw, safe.pitch)
            else {
                val overworld = server.overworld()
                val spawn = overworld.sharedSpawnPos
                player.teleportTo(overworld, spawn.x + 0.5, spawn.y.toDouble(), spawn.z + 0.5, player.yRot, player.xRot)
            }
            player.deltaMovement = Vec3.ZERO
            player.displayClientMessage(Component.literal("§c$lock"), true)
        }
    }

    // ------------------------------------------------------------------ 로그

    fun openLog(player: ServerPlayer): Boolean {
        val record = record(player)
        val data = PlayerDataStore[player]
        val entries = quests.values.filter { record.active(it.id) || record.completions(it.id) > 0 }.map { q ->
            val activeNow = record.active(q.id)
            QuestLogEntry(q.id, q.name, q.description, q.main,
                if (!activeNow) "done" else if (QuestRules.ready(q, record)) "ready" else "active",
                q.objectives.mapIndexed { i, o -> QuestObjectiveLine(describe(o), if (activeNow) QuestRules.progress(q, i, record) else o.count, o.count,
                    locked = activeNow && !QuestRules.unlocked(q, i, record)) },
                rewardText(q), data.stats[completionsKey(q.id)] ?: 0L)
        }.sortedWith(compareBy({ it.state == "done" }, { !it.main }))
        // [19] Dialogue history, newest first.
        val dialogues = data.dialogueLog.asReversed().map { r ->
            QuestDialogueEntry(r.trainer, r.name, r.lines, r.first, r.last, r.count, r.quests)
        }
        return WagyumonNetwork.send(player, QuestLogPayload(QuestConfig.gson.toJson(QuestLogView(entries, dialogues))))
    }
    /** [19] Quests in progress whose giver or reporter is NPC [trainerId] (a dialogue read now belongs to them). */
    fun relatedQuests(player: ServerPlayer, trainerId: String): List<String> {
        val record = record(player)
        return quests.values.filter { record.active(it.id) && (it.giver == trainerId || it.reporter == trainerId) }.map { it.id }
    }

    private fun rewardText(q: QuestDefinition) = buildList {
        if (q.rewardMoney > 0) add(MoneyRules.format(q.rewardMoney))
        if (q.rewardExp > 0) add("트레이너 경험치 %,d".format(q.rewardExp))
        q.rewardItems.forEach { add("${item(it.item).description.string} ${it.count}개") }
        q.unlockRegions.forEach { id -> add("지역 개방: ${RegionModule.allRegions().firstOrNull { it.id == id }?.name ?: id}") }
    }

    // ------------------------------------------------------------------ 명령어

    /**
     * /wm quest                                   퀘스트 로그 (클라이언트 없으면 채팅)
     * /wm quest list | reload                     (OP)
     * /wm quest edit [id]                         (OP) 편집기
     * /wm quest start|complete|reset <플레이어> <id>  (OP) 조건 무시하고 시작 / 목표 무시하고 완료 / 기록 삭제
     * /wm quest story <플레이어> [단계]             (OP) 스토리 진행 단계 보기·설정
     */
    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        fun questArg() = Commands.argument("id", StringArgumentType.word()).suggests { _, b -> SharedSuggestionProvider.suggest(quests.keys, b) }
        val node = Commands.literal("quest")
            .executes { ctx ->
                val player = ctx.source.playerOrException
                if (!active()) { ctx.source.sendFailure(Component.literal("퀘스트 기능이 꺼져 있습니다.")); return@executes 0 }
                if (!openLog(player)) chatLog(player)
                1
            }
            .then(Commands.literal("list").requires(Permissions::isAdmin).executes { ctx ->
                ctx.source.sendSuccess({ Component.literal("퀘스트 ${quests.size}개: " + quests.values.joinToString { "${it.id}(${it.name})" }.ifEmpty { "없음" }) }, false); 1
            })
            .then(Commands.literal("reload").requires(Permissions::isAdmin).executes { ctx ->
                val problem = reload()
                if (problem == null) { ctx.source.sendSuccess({ Component.literal("퀘스트를 다시 읽었습니다. (${quests.size}개)") }, true); 1 }
                else { ctx.source.sendFailure(Component.literal("quests.json 오류, 기존 설정 유지: $problem")); 0 }
            })
            .then(Commands.literal("edit").requires(Permissions::isAdmin)
                .executes { ctx -> QuestEditor.open(ctx.source.playerOrException, quests.keys.firstOrNull() ?: ""); 1 }
                .then(questArg().executes { ctx -> QuestEditor.open(ctx.source.playerOrException, StringArgumentType.getString(ctx, "id")); 1 }))
        // [13] Story stage (trainer condition/result "story"): /wm quest story <player> [stage]
        val storyKey = com.wagyumon.feature.trainer.TrainerEvents.STORY_KEY
        node.then(Commands.literal("story").requires(Permissions::isAdmin)
            .then(Commands.argument("player", EntityArgument.player())
                .executes { ctx ->
                    val target = EntityArgument.getPlayer(ctx, "player")
                    val stage = PlayerDataStore[target].stats[storyKey] ?: 0L
                    ctx.source.sendSuccess({ Component.literal("${com.wagyumon.feature.nickname.NicknameModule.label(target)}: 스토리 단계 $stage") }, false); 1
                }
                .then(Commands.argument("stage", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, com.wagyumon.feature.trainer.TrainerEvents.MAX_STORY))
                    .executes { ctx ->
                        val target = EntityArgument.getPlayer(ctx, "player")
                        val stage = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "stage")
                        PlayerDataStore.edit(target) { it.stats[storyKey] = stage.toLong() }
                        ctx.source.sendSuccess({ Component.literal("${com.wagyumon.feature.nickname.NicknameModule.label(target)}: 스토리 단계를 $stage(으)로 설정했습니다.") }, true); 1
                    })))
        for (action in listOf("start", "complete", "reset")) {
            node.then(Commands.literal(action).requires(Permissions::isAdmin)
                .then(Commands.argument("player", EntityArgument.player()).then(questArg().executes { ctx ->
                    val target = EntityArgument.getPlayer(ctx, "player")
                    val id = StringArgumentType.getString(ctx, "id")
                    val problem = when (action) {
                        "start" -> start(target, id, force = true)
                        "complete" -> complete(target, id, force = true)
                        else -> if (quests[id] == null) "퀘스트가 없습니다: $id" else { reset(target, id); null }
                    }
                    if (problem == null) { ctx.source.sendSuccess({ Component.literal("${com.wagyumon.feature.nickname.NicknameModule.label(target)}: 퀘스트 $id $action 완료") }, true); 1 }
                    else { ctx.source.sendFailure(Component.literal(problem)); 0 }
                })))
        }
        root.then(node)
    }

    private fun chatLog(player: ServerPlayer) {
        val record = record(player)
        val list = quests.values.filter { record.active(it.id) }
        if (list.isEmpty()) { tell(player, "진행 중인 퀘스트가 없습니다."); return }
        list.forEach { q ->
            tell(player, "§e${q.name}${if (QuestRules.ready(q, record)) " §a(보고 가능)" else ""}")
            q.objectives.forEachIndexed { i, o -> tell(player, " §7· ${describe(o)} (${QuestRules.progress(q, i, record)}/${o.count})${lockNote(q, i, record)}") }
        }
    }

    private fun lockNote(q: QuestDefinition, index: Int, record: QuestRecord) =
        if (QuestRules.unlocked(q, index, record)) "" else " §8(앞 목표 먼저)"

    internal fun itemExistsFor(id: String) = itemExists(id)
}
