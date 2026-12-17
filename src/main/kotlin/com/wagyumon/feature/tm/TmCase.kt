package com.wagyumon.feature.tm

import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.CobblemonBridge
import com.wagyumon.core.data.UserDatabase
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.mixin.PlayerListSaveInvoker
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.level.Level
import java.util.UUID

/** Personal DB-backed case. The item is an access key, never a copy of the balance. */
object TmCase {
    val ITEM = object : Item(Item.Properties().stacksTo(1)) {
        override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
            if (player is ServerPlayer) {
                try {
                    require(!player.isSpectator && player.isAlive) { "지금은 케이스를 열 수 없습니다." }
                    sessions[player.uuid] = Session(UUID.randomUUID().toString(), hand, player.server.tickCount + 6000)
                    show(player, message = "CD를 보관하거나 선택한 기술을 바로 배우세요.", opening = true)
                } catch (e: Exception) { player.sendSystemMessage(Component.literal(e.message ?: "케이스 열기 실패")) }
            }
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide)
        }
        override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, lines: MutableList<Component>, flag: TooltipFlag) {
            lines += Component.literal("우클릭: 개인 기술머신 보관함")
            lines += Component.literal("여러 케이스가 같은 개인 보관함을 엽니다.")
            lines += Component.literal("습득 성공 시 보관한 CD 1개 소모")
        }
    }
    private data class Session(var token: String, val hand: InteractionHand?, var expires: Int,
        var selected: Int = 0, var revision: String = "")
    private val sessions = mutableMapOf<UUID, Session>()
    fun register() {
        Registry.register(BuiltInRegistries.ITEM, Wagyumon.id("tm_case"), ITEM)
        ServerPlayConnectionEvents.DISCONNECT.register { handler, _ -> sessions.remove(handler.player.uuid) }
        ServerLifecycleEvents.SERVER_STOPPED.register { sessions.clear() }
    }
    internal val slots = (0 until 36).toList() + 40 // Main inventory + offhand, never armor.
    internal fun canonical(stack: ItemStack): Boolean {
        if (stack.isEmpty || !stack.`is`(TechnicalMachines.ITEM)) return false
        val n = TechnicalMachines.number(stack)
        return n in 1..9999 && ItemStack.isSameItemSameComponents(stack, TechnicalMachines.stack(n))
    }
    internal fun inventoryCounts(player: ServerPlayer): Map<Int, Int> = buildMap {
        slots.forEach { slot ->
            val stack = player.inventory.getItem(slot)
            if (canonical(stack)) {
                val number = TechnicalMachines.number(stack)
                put(number, (get(number) ?: 0) + stack.count)
            }
        }
    }
    private fun show(player: ServerPlayer, selected: Int = 0, message: String = "", success: Boolean = true, party: Boolean = false, opening: Boolean = false) {
        val session = requireNotNull(sessions[player.uuid])
        val d = TmCatalog.entries.firstOrNull { it.number == selected }
        session.selected = if (party) selected else 0
        session.revision = TmCatalog.revision
        val members = if (party && d != null) CobblemonBridge.party(player).map {
            TmPartyEntry(it.uuid.toString(), "${it.getDisplayName().string} Lv.${it.level}", TechnicalMachines.reason(player, it, d))
        } else emptyList()
        val view = TmView(if (opening) "case_open" else if (party) "case_party" else "case", TmCatalog.entries, TmCatalog.revision, selected,
            message, success, session.token, members, UserDatabase.tmCaseCounts(player.uuid), inventoryCounts(player))
        WagyumonNetwork.send(player, TmViewPayload(TmCatalog.gson.toJson(view)))
    }
    private fun hasCase(player: ServerPlayer, hand: InteractionHand?): Boolean =
        if (hand == null) slots.any { player.inventory.getItem(it).`is`(ITEM) }
        else player.getItemInHand(hand).`is`(ITEM)

    fun handle(player: ServerPlayer, r: TmRequest) {
        if (r.action == "case_open") {
            if (!player.isAlive || player.isSpectator || !hasCase(player, null)) {
                player.sendSystemMessage(Component.literal("기술머신 케이스를 소지한 상태에서 열 수 있습니다."))
                return
            }
            sessions[player.uuid] = Session(UUID.randomUUID().toString(), null, player.server.tickCount + 6000)
            show(player, message = "CD를 보관하거나 선택한 기술을 바로 배우세요.", opening = true)
            return
        }
        try {
            val session = requireNotNull(sessions[player.uuid]) { "케이스를 다시 여세요." }
            require(!player.isSpectator && player.isAlive && hasCase(player, session.hand)) { "기술머신 케이스를 확인하고 다시 여세요." }
            require(session.token == r.token && player.server.tickCount <= session.expires) { "오래된 요청입니다. 케이스를 다시 여세요." }
            // Consume the request token before any mutation: replayed clicks cannot debit/credit twice.
            session.token = UUID.randomUUID().toString(); session.expires = player.server.tickCount + 6000
            when (r.action) {
                "case_refresh" -> show(player, r.number)
                "case_deposit", "case_withdraw", "case_deposit_all" -> {
                    require(r.amount in 1..64) { "한 번에 1~64개만 옮길 수 있습니다." }
                    val message = transfer(player, r)
                    show(player, r.number, message)
                }
                "case_use" -> {
                    require(TmCatalog.entries.any { it.number == r.number }) { "현재 등록되지 않은 기술머신입니다." }
                    require((UserDatabase.tmCaseCounts(player.uuid)[r.number] ?: 0) > 0) { "보관한 CD가 없습니다." }
                    show(player, r.number, "배울 포켓몬을 선택하세요. 성공 시 케이스에서 1개 소모합니다.", party = true)
                }
                "case_learn" -> {
                    require(session.selected == r.number && session.revision == TmCatalog.revision) { "기술 설정이 바뀌었습니다. 다시 선택하세요." }
                    val d = requireNotNull(TmCatalog.entries.firstOrNull { it.number == r.number }) { "미등록 기술머신입니다." }
                    val p = requireNotNull(CobblemonBridge.party(player)[UUID.fromString(r.pokemon)]) { "현재 파티에 없는 포켓몬입니다." }
                    val reason = TechnicalMachines.reason(player, p, d)
                    require(reason.isEmpty()) { reason }
                    var undo: (() -> Unit)? = null
                    try {
                        UserDatabase.transaction {
                            val counts = UserDatabase.tmCaseCounts(player.uuid).toMutableMap()
                            val count = counts[r.number] ?: 0
                            require(count > 0) { "보관한 CD가 없습니다." }
                            if (count == 1) counts.remove(r.number) else counts[r.number] = count - 1
                            UserDatabase.saveTmCase(player.uuid, counts)
                            undo = TechnicalMachines.teach(p, d)
                        }
                    } catch (e: Exception) { undo?.invoke(); throw e }
                    show(player, r.number, "${p.getDisplayName().string}: ${d.name} 습득! 빈 기술 칸이 없으면 기술 변경 화면에서 선택하세요.")
                }
                else -> error("지원하지 않는 케이스 요청입니다.")
            }
        } catch (e: Exception) {
            if (sessions.containsKey(player.uuid)) show(player, r.number, e.message ?: "케이스 처리 실패", false)
            else player.sendSystemMessage(Component.literal(e.message ?: "케이스를 다시 여세요."))
        }
    }
    private fun transfer(player: ServerPlayer, r: TmRequest): String {
        val inventory = player.inventory
        val before = (0 until inventory.containerSize).map { inventory.getItem(it).copy() }
        var moved = 0
        try {
            UserDatabase.transaction {
                val counts = UserDatabase.tmCaseCounts(player.uuid).toMutableMap()
                if (r.action == "case_withdraw") {
                    val number = r.number
                    val count = counts[number] ?: 0
                    require(count >= r.amount) { "보관 수량이 부족합니다." }
                    val template = TechnicalMachines.stack(number)
                    val room = (0 until 36).sumOf { slot ->
                        val stack = inventory.getItem(slot)
                        when {
                            stack.isEmpty -> template.maxStackSize
                            ItemStack.isSameItemSameComponents(stack, template) -> (stack.maxStackSize - stack.count).coerceAtLeast(0)
                            else -> 0
                        }
                    }
                    require(room >= r.amount) { "인벤토리 공간이 부족합니다. CD는 차감하지 않았습니다." }
                    var remaining = r.amount
                    // Fill existing stacks first, then empty main-inventory slots.
                    for (empty in listOf(false, true)) for (slot in 0 until 36) {
                        if (remaining == 0) break
                        val stack = inventory.getItem(slot)
                        if (empty && stack.isEmpty) {
                            val n = minOf(remaining, template.maxStackSize)
                            inventory.setItem(slot, template.copyWithCount(n)); remaining -= n
                        } else if (!empty && ItemStack.isSameItemSameComponents(stack, template)) {
                            val n = minOf(remaining, (stack.maxStackSize - stack.count).coerceAtLeast(0))
                            stack.grow(n); remaining -= n
                        }
                    }
                    check(remaining == 0)
                    if (count == r.amount) counts.remove(number) else counts[number] = count - r.amount
                    moved = r.amount
                } else {
                    val all = r.action == "case_deposit_all"
                    if (!all) require(TmCatalog.entries.any { it.number == r.number }) { "미등록 CD는 보관할 수 없습니다." }
                    val available = inventoryCounts(player)
                    if (!all) require((available[r.number] ?: 0) >= r.amount) { "인벤토리에 보관 가능한 CD가 부족합니다." }
                    var remaining = r.amount
                    for (slot in slots) {
                        val stack = inventory.getItem(slot)
                        if (!canonical(stack)) continue
                        val number = TechnicalMachines.number(stack)
                        if ((!all && number != r.number) || TmCatalog.entries.none { it.number == number }) continue
                        val count = counts[number] ?: 0
                        if (count == 0 && counts.size >= 512) continue
                        val n = minOf(stack.count, 9999 - count, if (all) Int.MAX_VALUE else remaining)
                        if (n <= 0) continue
                        counts[number] = count + n; stack.shrink(n); moved += n
                        if (!all) remaining -= n
                    }
                    require(moved > 0) { "옮길 CD가 없거나 케이스 보관 한도에 도달했습니다." }
                    if (!all) require(remaining == 0) { "케이스 보관 한도가 부족합니다." }
                }
                UserDatabase.saveTmCase(player.uuid, counts)
            }
        } catch (e: Exception) {
            before.forEachIndexed { slot, stack -> inventory.setItem(slot, stack) }
            inventory.setChanged(); player.inventoryMenu.broadcastChanges()
            throw e
        }
        inventory.setChanged(); player.inventoryMenu.broadcastChanges()
        // Persist the vanilla side promptly as well; the case itself is committed by SQLite above.
        (player.server.playerList as PlayerListSaveInvoker).`wagyumon$savePlayer`(player)
        return if (r.action == "case_withdraw") "CD ${moved}개를 꺼냈습니다." else "CD ${moved}개를 보관했습니다."
    }
}
