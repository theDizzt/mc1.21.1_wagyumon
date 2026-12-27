package com.wagyumon.feature.tm

import com.cobblemon.mod.common.api.moves.BenchedMove
import com.cobblemon.mod.common.api.moves.Moves
import com.cobblemon.mod.common.battles.BattleRegistry
import com.cobblemon.mod.common.pokemon.Pokemon
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.CobblemonBridge
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.data.UserDatabase
import com.wagyumon.core.network.WagyumonNetwork
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import com.mojang.brigadier.arguments.IntegerArgumentType
import net.minecraft.commands.Commands
import net.minecraft.core.Registry
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.level.Level
import java.util.UUID

object TechnicalMachines {
    val ITEM = object : Item(Item.Properties().stacksTo(64)) {
        override fun getName(stack: ItemStack): Component = Component.literal(display(number(stack))?.label() ?: "기술머신 (미등록)")
        override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
            if (player is ServerPlayer) openUse(player, hand)
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide)
        }
        override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, lines: MutableList<Component>, flag: TooltipFlag) {
            val d = display(number(stack)) ?: return
            lines += Component.translatable("cobblemon.type.${d.type}").append(" · ${d.category}")
            lines += Component.literal("참고 위력 ${d.power} / 명중 ${d.accuracy} / PP ${d.pp}")
            clientTraits[d.move]?.lines()?.forEach { lines += Component.literal(it).withStyle(net.minecraft.ChatFormatting.AQUA) }
            d.description.chunked(32).forEach { lines += Component.literal(it) }
            lines += Component.literal("우클릭: 파티 선택 · 성공 시 1개 소모")
            lines += Component.literal("실제 효과·수치는 연결된 기술 기준")
        }
    }
    val EDITOR = object : Item(Item.Properties().stacksTo(1)) {
        override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
            if (player is ServerPlayer) {
                if (admin(player)) send(player, editorView())
                else player.sendSystemMessage(Component.literal("관리자(OP 레벨 2 이상)만 편집할 수 있습니다."))
            }
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide)
        }
    }
    // Set only by the client entry point. Dedicated servers do not reference client classes.
    var clientEntries: List<TmDefinition>? = null
    var clientTraits: Map<String, String> = emptyMap()
    private fun display(number: Int) = (clientEntries ?: TmCatalog.entries.ifEmpty { TmCatalog.defaults }).firstOrNull { it.number == number }
    @JvmStatic fun creativeStacks(): List<ItemStack> = (clientEntries ?: TmCatalog.defaults).map { stack(it.number) }
    fun spriteType(stack: ItemStack) = display(number(stack))?.type ?: "normal"
    fun number(stack: ItemStack): Int = stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.getInt("tm") ?: 0
    fun stack(number: Int) = ItemStack(ITEM).also { stack ->
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(CompoundTag().also { it.putInt("tm", number) }))
    }
    private data class Session(val token: String, val hand: InteractionHand, val number: Int, val revision: String, val expires: Int)
    private val sessions = mutableMapOf<UUID, Session>()
    private fun admin(player: ServerPlayer) = !player.isSpectator && Permissions.isAdmin(player.createCommandSourceStack())
    private fun send(player: ServerPlayer, view: TmView) = WagyumonNetwork.send(player, TmViewPayload(TmCatalog.gson.toJson(view)))
    private fun editorView(message: String = "", success: Boolean = true, selected: Int = 0) =
        TmView("editor", TmCatalog.entries, TmCatalog.revision, selected, message, success)
    private fun sync(server: net.minecraft.server.MinecraftServer) {
        server.playerList.players.forEach { send(it, TmView(machines = TmCatalog.entries, revision = TmCatalog.revision)) }
    }
    fun register() {
        Registry.register(BuiltInRegistries.ITEM, Wagyumon.id("technical_machine"), ITEM)
        Registry.register(BuiltInRegistries.ITEM, Wagyumon.id("tm_editor"), EDITOR)
        TmCase.register()
        WagyumonNetwork.s2c(TmViewPayload.TYPE, TmViewPayload.CODEC)
        WagyumonNetwork.c2s(TmRequestPayload.TYPE, TmRequestPayload.CODEC) { packet, player ->
            try {
                val request = TmCatalog.gson.fromJson(packet.json, TmRequest::class.java)
                if (request.action.startsWith("case_")) TmCase.handle(player, request)
                else if (request.action == "learn") learn(player, request)
                else if (request.action == "owned") sendOwned(player)
                else if (request.action == "summary_learn") summaryLearn(player, request)
                else if (admin(player)) handleAdmin(player, request)
            } catch (e: Exception) {
                player.sendSystemMessage(Component.literal("기술머신 처리 실패: ${e.message}"))
            }
        }
        ServerLifecycleEvents.SERVER_STARTED.register { server ->
            try { TmCatalog.load(); sync(server) }
            catch (e: Exception) { Wagyumon.LOGGER.error("기술머신 설정을 불러오지 못했습니다", e) }
        }
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register { server, _, success ->
            if (success) server.execute { sync(server) }
        }
        ServerPlayConnectionEvents.JOIN.register { handler, _, _ ->
            send(handler.player, TmView(machines = TmCatalog.entries, revision = TmCatalog.revision))
        }
        ServerPlayConnectionEvents.DISCONNECT.register { handler, _ -> sessions.remove(handler.player.uuid) }
        ServerLifecycleEvents.SERVER_STOPPED.register { sessions.clear(); TmCatalog.clear() }
    }
    /**
     * `/wagyumon tm` (and `/wm tm`). Must hang off the shared root: registering a separate "wm" literal
     * merges with the alias node and drops its redirect, breaking every other `/wm` subcommand.
     */
    fun registerCommands(root: com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack>) {
        root.then(Commands.literal("tm").requires(Permissions::isAdmin)
                .executes { send(it.source.playerOrException, editorView()); 1 }
                .then(Commands.literal("reload").executes {
                    try { TmCatalog.load(); sync(it.source.server); it.source.sendSuccess({ Component.literal("기술머신 설정을 불러왔습니다.") }, false); 1 }
                    catch (e: Exception) { it.source.sendFailure(Component.literal(e.message ?: "불러오기 실패")); 0 }
                })
                .then(Commands.literal("give").then(Commands.argument("number", IntegerArgumentType.integer(1, 9999)).executes {
                    val number = IntegerArgumentType.getInteger(it, "number")
                    try { give(it.source.playerOrException, number); 1 }
                    catch (e: Exception) { it.source.sendFailure(Component.literal(e.message ?: "지급 실패")); 0 }
                })))
    }
    private fun give(player: ServerPlayer, number: Int) {
        require(TmCatalog.entries.any { it.number == number }) { "미등록 기술머신 번호입니다." }
        val stack = stack(number)
        if (!player.inventory.add(stack)) player.drop(stack, false)
    }
    private fun handleAdmin(player: ServerPlayer, r: TmRequest) {
        try {
            when (r.action) {
                "save" -> {
                    val d = requireNotNull(r.definition)
                    require(Moves.getByName(d.move) != null) { "존재하지 않는 기술 ID입니다." }
                    TmCatalog.save(r.number, r.revision, d)
                    Wagyumon.LOGGER.info("[기술머신] {} saved TM{} ({})", player.gameProfile.name, d.number, d.move)
                    sync(player.server)
                    send(player, editorView("서버 config/wagyumon/technical_machines.json에 저장하고 반영했습니다.", selected = d.number))
                }
                "reload" -> { TmCatalog.load(); sync(player.server); send(player, editorView("불러왔습니다.", selected = r.number)) }
                "give" -> { give(player, r.number); player.sendSystemMessage(Component.literal("기술머신을 지급했습니다.")) }
                "open" -> send(player, editorView(selected = r.number))
            }
        } catch (e: Exception) { send(player, editorView(e.message ?: "처리 실패", false, r.number)) }
    }
    internal fun reason(player: ServerPlayer, p: Pokemon, d: TmDefinition): String = when {
        player.isSpectator -> "관전 중"
        BattleRegistry.getBattleByParticipatingPlayer(player) != null -> "배틀 중"
        Moves.getByName(d.move) == null -> "현재 버전에서 지원하지 않는 기술"
        p.moveSet.getMoves().any { it.name == d.move } || p.allAccessibleMoves.any { it.name == d.move } -> "이미 배웠거나 기억 가능한 기술"
        p.form.moves.tmLearnableMoves().none { it.name == d.move } -> "이 기술머신을 배울 수 없음"
        else -> ""
    }
    private fun openUse(player: ServerPlayer, hand: InteractionHand) {
        try {
            require(!player.isSpectator) { "관전 중에는 사용할 수 없습니다." }
            val number = number(player.getItemInHand(hand))
            val d = requireNotNull(TmCatalog.entries.firstOrNull { it.number == number }) { "미등록 기술머신입니다." }
            val token = UUID.randomUUID().toString()
            sessions[player.uuid] = Session(token, hand, number, TmCatalog.revision, player.server.tickCount + 1200)
            send(player, TmView("use", listOf(d), token = token, party = CobblemonBridge.party(player).map {
                TmPartyEntry(it.uuid.toString(), "${it.getDisplayName().string} Lv.${it.level}", reason(player, it, d))
            }))
        } catch (e: Exception) { player.sendSystemMessage(Component.literal(e.message ?: "사용할 수 없습니다.")) }
    }
    private fun learn(player: ServerPlayer, r: TmRequest) {
        try {
            val session = requireNotNull(sessions[player.uuid]) { "기술머신을 다시 사용하세요." }
            require(session.token == r.token && player.server.tickCount <= session.expires && session.revision == TmCatalog.revision) { "선택 시간이 지났거나 설정이 바뀌었습니다. 다시 사용하세요." }
            val held = player.getItemInHand(session.hand)
            require(held.`is`(ITEM) && !held.isEmpty && number(held) == session.number) { "같은 기술머신을 손에 들어야 합니다." }
            val d = TmCatalog.entries.first { it.number == session.number }
            val p = requireNotNull(CobblemonBridge.party(player)[UUID.fromString(r.pokemon)]) { "현재 파티에 없는 포켓몬입니다." }
            val reason = reason(player, p, d)
            require(reason.isEmpty()) { reason }
            teach(p, d)
            held.shrink(1)
            sessions.remove(player.uuid)
            send(player, TmView("learned", token = r.token, message = "${p.getDisplayName().string}: ${d.name} 습득! 기술이 4개라면 기술 변경 화면에서 선택하세요."))
        } catch (e: Exception) { send(player, TmView("learned", token = r.token, message = e.message ?: "습득 실패", success = false)) }
    }

    private fun sendOwned(player: ServerPlayer, mode: String = "owned", message: String = "", success: Boolean = true) =
        send(player, TmView(mode, message = message, success = success,
            caseCounts = UserDatabase.tmCaseCounts(player.uuid), inventoryCounts = TmCase.inventoryCounts(player)))

    /**
     * Learn from the Pokémon summary's move swap list: uses one owned CD of that move, from the inventory first,
     * then the personal case. [TmRequest.replace] names the move to swap out (it goes to the bench, so it can be
     * relearned later); blank adds to a free slot, else to the bench.
     */
    private fun summaryLearn(player: ServerPlayer, r: TmRequest) {
        try {
            val d = requireNotNull(TmCatalog.entries.firstOrNull { it.number == r.number }) { "미등록 기술머신입니다." }
            val p = requireNotNull(CobblemonBridge.party(player)[UUID.fromString(r.pokemon)]) { "현재 파티의 포켓몬만 배울 수 있습니다." }
            val reason = reason(player, p, d)
            require(reason.isEmpty()) { reason }
            val slot = TmCase.slots.firstOrNull { val s = player.inventory.getItem(it); TmCase.canonical(s) && number(s) == d.number }
            val inCase = (UserDatabase.tmCaseCounts(player.uuid)[d.number] ?: 0) > 0
            require(slot != null || inCase) { "${d.label()}을(를) 가지고 있지 않습니다." }
            val undo = teach(p, d)
            try {
                if (r.replace.isNotBlank()) swapIn(p, d.move, r.replace)
                if (slot != null) {
                    player.inventory.getItem(slot).shrink(1)
                    player.inventory.setChanged(); player.inventoryMenu.broadcastChanges()
                } else UserDatabase.transaction {
                    val counts = UserDatabase.tmCaseCounts(player.uuid).toMutableMap()
                    val count = counts[d.number] ?: 0
                    require(count > 0) { "보관한 CD가 없습니다." }
                    if (count == 1) counts.remove(d.number) else counts[d.number] = count - 1
                    UserDatabase.saveTmCase(player.uuid, counts)
                }
            } catch (e: Exception) { undo(); throw e }
            Wagyumon.LOGGER.info("[기술머신] {} taught {} to {} from the summary ({})", player.gameProfile.name, d.move,
                p.species.name, if (slot != null) "inventory" else "case")
            sendOwned(player, "summary_learned", "${p.getDisplayName().string}: ${d.name} 습득! (${d.label().substringBefore(':')} 1개 사용" +
                (if (slot != null) "" else " · 케이스") + ")")
        } catch (e: Exception) { sendOwned(player, "summary_learned", e.message ?: "습득 실패", false) }
    }

    /** Puts [move] (just taught, so in the moveset or on the bench) in [replace]'s slot and benches the old move. */
    private fun swapIn(p: Pokemon, move: String, replace: String) {
        if (p.moveSet.getMoves().any { it.name == move }) return // Taught straight into a free slot.
        val index = p.moveSet.getMovesWithNulls().indexOfFirst { it?.name == replace }
        require(index >= 0) { "바꿀 기술을 찾지 못했습니다. 다시 열어 주세요." }
        val old = requireNotNull(p.moveSet.get(index))
        val template = requireNotNull(Moves.getByName(move))
        p.benchedMoves.remove(template)
        p.benchedMoves.add(BenchedMove(old.template, old.raisedPpStages))
        p.moveSet.setMove(index, template.create())
    }

    /** Returns a rollback action for callers that persist a case debit in the same operation. */
    internal fun teach(p: Pokemon, d: TmDefinition): () -> Unit {
        val move = requireNotNull(Moves.getByName(d.move))
        val active = p.moveSet.getMoves().toList()
        val benched = p.benchedMoves.toList()
        val undo: () -> Unit = {
            p.moveSet.doWithoutEmitting { p.moveSet.clear(); active.forEach { p.moveSet.add(it) } }
            p.moveSet.update()
            p.benchedMoves.doWithoutEmitting { p.benchedMoves.clear(); p.benchedMoves.addAll(benched) }
            p.benchedMoves.update()
        }
        try {
            if (p.moveSet.hasSpace()) check(p.moveSet.add(move.create()))
            else check(p.benchedMoves.add(BenchedMove(move, 0)))
        } catch (e: Exception) { undo(); throw e }
        return undo
    }
}
