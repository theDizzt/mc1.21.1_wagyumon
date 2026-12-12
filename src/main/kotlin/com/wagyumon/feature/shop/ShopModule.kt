package com.wagyumon.feature.shop

import com.cobblemon.mod.common.entity.npc.NPCEntity
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.TrainerNpcAccess
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.economy.Money
import com.wagyumon.feature.economy.MoneyRules
import net.fabricmc.fabric.api.event.player.UseEntityCallback
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import java.util.UUID

/**
 * [경제 4단계] 와규몬 상점: 포켓달러 잔액으로 사고판다.
 *
 * - 상점 정의: `config/wagyumon/shops.json` (ShopConfig), 관리자 편집기 `/wm shop edit`.
 * - 여는 방법: 상점 NPC(`/wm shop spawn <id>`)를 우클릭, 트레이너 이벤트 결과 "상점 열기"(`shop`), `/wm shop open <id> [플레이어]`.
 * - 서버가 연 상점 세션(토큰)으로만 거래를 받는다. 연 자리에서 8블록 넘게 벗어나거나 10분이 지나면 닫힌다.
 */
object ShopModule : WagyumonModule {
    override val id = "shop"
    private const val TAG = "wagyumon.shop."
    private const val REACH = 8.0
    private const val SESSION_MILLIS = 10 * 60_000L

    private var definitions: Map<String, ShopDefinition> = emptyMap()
    private data class Session(val token: UUID, val shopId: String, val level: ResourceKey<Level>, val pos: Vec3, val expires: Long)
    private val sessions = HashMap<UUID, Session>()

    fun shop(id: String): ShopDefinition? = definitions[id]
    fun ids(): Set<String> = definitions.keys
    private fun active() = ModuleManager.isEnabled(this)
    private fun shopId(npc: NPCEntity): String? = npc.tags.firstOrNull { it.startsWith(TAG) }?.removePrefix(TAG)
    private fun itemExists(id: String) = ResourceLocation.tryParse(id)?.let { BuiltInRegistries.ITEM.containsKey(it) } == true
    private fun item(id: String): Item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id))
    private fun tell(player: ServerPlayer, text: String) = player.sendSystemMessage(Component.literal("[상점] $text"))

    override fun onInitialize() {
        WagyumonNetwork.s2c(ShopViewPayload.TYPE, ShopViewPayload.CODEC)
        WagyumonNetwork.s2c(ShopEditorViewPayload.TYPE, ShopEditorViewPayload.CODEC)
        WagyumonNetwork.c2s(ShopTradePayload.TYPE, ShopTradePayload.CODEC, ::trade)
        WagyumonNetwork.c2s(ShopEditorRequest.TYPE, ShopEditorRequest.CODEC, ShopEditor::handle)
        // Keep placed shop NPCs named after their shop (renamed in the editor).
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register { entity, _ ->
            if (entity is NPCEntity) shopId(entity)?.let { definitions[it] }?.let { shop ->
                if (entity.customName?.string != shop.name) entity.customName = Component.literal(shop.name)
            }
        }
        UseEntityCallback.EVENT.register { player, world, hand, entity, _ ->
            if (world.isClientSide || entity !is NPCEntity) return@register InteractionResult.PASS
            val id = shopId(entity) ?: return@register InteractionResult.PASS
            if (hand == InteractionHand.MAIN_HAND && player is ServerPlayer && !player.isSpectator) {
                if (!open(player, id, entity.position())) tell(player, "이 상점은 지금 이용할 수 없습니다.")
            }
            InteractionResult.SUCCESS
        }
    }

    override fun onServerStarted(server: MinecraftServer) { reload() }
    override fun onReload() { reload() }
    override fun onPlayerLeave(player: ServerPlayer) { sessions.remove(player.uuid) }
    override fun onDisabled() { sessions.clear() }

    /** shops.json 을 다시 읽는다. 오류가 있으면 기존 정의를 유지하고 false. */
    fun reload(): Boolean = try {
        definitions = ShopConfig.load(::itemExists)
        Wagyumon.LOGGER.info("[상점] {}개 불러옴", definitions.size)
        true
    } catch (e: Exception) {
        Wagyumon.LOGGER.error("[상점] shops.json 오류, 기존 설정 유지: {}", e.message)
        false
    }

    private fun badgeCount(player: ServerPlayer) =
        runCatching { com.wagyumon.core.data.UserDatabase.badges(player.uuid).size }.getOrDefault(0)

    /** 상점 화면을 연다 (서버 스레드). [at]: 거리 판정 기준 (NPC 위치, 없으면 플레이어 위치). */
    fun open(player: ServerPlayer, id: String, at: Vec3? = null, message: String = ""): Boolean {
        val shop = definitions[id] ?: return false
        if (!active()) return false
        val session = Session(UUID.randomUUID(), id, player.level().dimension(), at ?: player.position(), System.currentTimeMillis() + SESSION_MILLIS)
        sessions[player.uuid] = session
        if (!send(player, session, shop, message)) {
            sessions.remove(player.uuid)
            tell(player, "클라이언트에 같은 버전의 Wagyumon을 설치해야 상점을 이용할 수 있습니다.")
            return false
        }
        return true
    }

    private fun send(player: ServerPlayer, session: Session, shop: ShopDefinition, message: String): Boolean {
        val badges = badgeCount(player)
        fun lines(list: List<ShopEntry>, checkBadges: Boolean) = list.mapIndexedNotNull { i, e ->
            if (checkBadges && !ShopRules.visible(e, badges)) null else ShopLine(i, e.item, e.count, e.price)
        }
        val view = ShopView(session.token.toString(), shop.id, shop.name, Money.balance(player),
            lines(shop.buy, true), lines(shop.sell, true), message)
        return WagyumonNetwork.send(player, ShopViewPayload(ShopConfig.gson.toJson(view)))
    }

    private fun trade(request: ShopTradePayload, player: ServerPlayer) {
        val session = sessions[player.uuid]?.takeIf { it.token == request.token } ?: return
        val shop = definitions[session.shopId]
        if (shop == null || !active() || System.currentTimeMillis() > session.expires || player.level().dimension() != session.level ||
            player.position().distanceToSqr(session.pos) > REACH * REACH) {
            sessions.remove(player.uuid)
            tell(player, "상점에서 너무 멀어졌거나 상점이 닫혔습니다. 다시 말을 걸어 주세요.")
            return
        }
        val list = if (request.sell) shop.sell else shop.buy
        val entry = list.getOrNull(request.index)
        val message = when {
            entry == null || !ShopRules.visible(entry, badgeCount(player)) -> "§c목록이 바뀌었습니다. 다시 확인해 주세요."
            request.sell -> sell(player, shop, entry, request.quantity)
            else -> buy(player, shop, entry, request.quantity)
        }
        send(player, session.copy(expires = System.currentTimeMillis() + SESSION_MILLIS).also { sessions[player.uuid] = it }, shop, message)
    }

    private fun name(entry: ShopEntry, items: Int) = "${item(entry.item).description.string} ${items}개"

    private fun buy(player: ServerPlayer, shop: ShopDefinition, entry: ShopEntry, quantity: Int): String {
        val total = ShopRules.total(entry.price, quantity) ?: return "§c수량을 확인해 주세요."
        val items = ShopRules.items(entry.count, quantity) ?: return "§c한 번에 ${ShopRules.MAX_ITEMS}개까지 살 수 있습니다."
        if (!Money.take(player.uuid, total, "shop:${shop.id}:buy:${entry.item}x$items", notify = false))
            return "§c포켓달러가 부족합니다. (필요 ${MoneyRules.format(total)}, 보유 ${MoneyRules.format(Money.balance(player))})"
        val item = item(entry.item)
        var left = items
        var dropped = false
        while (left > 0) {
            val stack = ItemStack(item, minOf(left, item.defaultMaxStackSize))
            left -= stack.count
            player.inventory.add(stack)
            if (!stack.isEmpty) { player.drop(stack, false); dropped = true }
        }
        Wagyumon.LOGGER.info("[상점] {} {} 구매: {} x{} ({})", player.gameProfile.name, shop.id, entry.item, items, MoneyRules.format(total))
        return "§a${name(entry, items)}를 ${MoneyRules.format(total)}에 샀습니다.${if (dropped) " 인벤토리가 가득 차 일부는 발밑에 떨어졌습니다." else ""}"
    }

    private fun sell(player: ServerPlayer, shop: ShopDefinition, entry: ShopEntry, quantity: Int): String {
        val total = ShopRules.total(entry.price, quantity) ?: return "§c수량을 확인해 주세요."
        val items = ShopRules.items(entry.count, quantity) ?: return "§c한 번에 ${ShopRules.MAX_ITEMS}개까지 팔 수 있습니다."
        val item = item(entry.item)
        // Damaged tools are not bought (only whole items).
        val matches = java.util.function.Predicate<ItemStack> { stack -> stack.`is`(item) && !stack.isDamaged }
        val craft = player.inventoryMenu.craftSlots
        val held = player.inventory.clearOrCountMatchingItems(matches, 0, craft)
        if (held < items) return "§c${item.description.string}이(가) 부족합니다. (필요 ${items}개, 보유 ${held}개)"
        val removed = player.inventory.clearOrCountMatchingItems(matches, items, craft)
        player.inventoryMenu.broadcastChanges()
        if (removed < items) {
            Wagyumon.LOGGER.error("[상점] {} 판매 중 아이템 제거 불일치 {} / {}", player.gameProfile.name, removed, items)
        }
        val paid = if (removed == items) total else entry.price * (removed / entry.count)
        val given = Money.give(player.uuid, paid, "shop:${shop.id}:sell:${entry.item}x$removed", notify = false)
        Wagyumon.LOGGER.info("[상점] {} {} 판매: {} x{} ({})", player.gameProfile.name, shop.id, entry.item, removed, MoneyRules.format(given))
        val capped = if (given < paid) " (최대 잔액을 넘는 금액은 받지 못했습니다)" else ""
        return "§a${name(entry, removed)}를 ${MoneyRules.format(given)}에 팔았습니다.$capped"
    }

    // ------------------------------------------------------------------ 명령어

    /**
     * /wm shop open <id> [플레이어]   (OP) 상점 열기
     * /wm shop list | reload           (OP)
     * /wm shop edit [id]               (OP) 편집기
     * /wm shop spawn <id> | remove     (OP) 상점 NPC 배치 / 바라보는 상점 NPC 제거
     */
    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        fun shopArg() = Commands.argument("id", StringArgumentType.word()).suggests { _, b -> SharedSuggestionProvider.suggest(definitions.keys, b) }
        root.then(Commands.literal("shop").requires(Permissions::isAdmin)
            .then(Commands.literal("open").then(shopArg()
                .executes { ctx -> openCommand(ctx.source, StringArgumentType.getString(ctx, "id"), ctx.source.playerOrException) }
                .then(Commands.argument("player", EntityArgument.player()).executes { ctx ->
                    openCommand(ctx.source, StringArgumentType.getString(ctx, "id"), EntityArgument.getPlayer(ctx, "player"))
                })))
            .then(Commands.literal("list").executes { ctx ->
                ctx.source.sendSuccess({ Component.literal("상점 ${definitions.size}개: " + definitions.values.joinToString { "${it.id}(${it.name})" }.ifEmpty { "없음" }) }, false); 1
            })
            .then(Commands.literal("reload").executes { ctx ->
                if (reload()) { ctx.source.sendSuccess({ Component.literal("상점 설정을 다시 읽었습니다. (${definitions.size}개)") }, true); 1 }
                else { ctx.source.sendFailure(Component.literal("shops.json 오류입니다. 서버 로그를 확인하세요. 기존 설정을 유지했습니다.")); 0 }
            })
            .then(Commands.literal("edit")
                .executes { ctx -> ShopEditor.open(ctx.source.playerOrException, definitions.keys.firstOrNull() ?: ""); 1 }
                .then(shopArg().executes { ctx -> ShopEditor.open(ctx.source.playerOrException, StringArgumentType.getString(ctx, "id")); 1 }))
            .then(Commands.literal("spawn").then(shopArg().executes { ctx ->
                val player = ctx.source.playerOrException
                val shop = definitions[StringArgumentType.getString(ctx, "id")]
                if (shop == null) { ctx.source.sendFailure(Component.literal("상점 ID를 확인하세요.")); return@executes 0 }
                try {
                    val npc = NPCEntity(player.serverLevel())
                    npc.addTag(TAG + shop.id)
                    npc.moveTo(player.x, player.y, player.z, player.yRot + 180f, 0f)
                    TrainerNpcAccess.configure(npc, shop.npcClass, Component.literal(shop.name), 0)
                    if (!player.serverLevel().addFreshEntity(npc)) error("배치 실패")
                    ctx.source.sendSuccess({ Component.literal("${shop.name} 상점 NPC를 배치했습니다.") }, true); 1
                } catch (e: Exception) {
                    ctx.source.sendFailure(Component.literal("상점 NPC를 배치하지 못했습니다: ${e.message}")); 0
                }
            }))
            .then(Commands.literal("remove").executes { ctx ->
                val player = ctx.source.playerOrException
                val eye = player.eyePosition; val end = eye.add(player.lookAngle.scale(8.0))
                val npc = player.level().getEntitiesOfClass(NPCEntity::class.java, player.boundingBox.inflate(8.0)) { shopId(it) != null }
                    .mapNotNull { c -> c.boundingBox.inflate(0.2).clip(eye, end).orElse(null)?.let { c to eye.distanceToSqr(it) } }
                    .minByOrNull { it.second }?.first
                if (npc == null || !player.hasLineOfSight(npc)) { ctx.source.sendFailure(Component.literal("8블록 안의 상점 NPC를 바라보세요.")); 0 }
                else { npc.discard(); ctx.source.sendSuccess({ Component.literal("바라보던 상점 NPC를 제거했습니다.") }, true); 1 }
            }))
    }

    private fun openCommand(source: CommandSourceStack, id: String, target: ServerPlayer): Int =
        if (open(target, id)) { source.sendSuccess({ Component.literal("${com.wagyumon.feature.nickname.NicknameModule.label(target)}에게 상점 $id 를 열었습니다.") }, true); 1 }
        else { source.sendFailure(Component.literal("상점을 열 수 없습니다 (ID, 모듈 활성화, 클라이언트 버전을 확인하세요).")); 0 }

    internal fun replaceDefinitions(map: Map<String, ShopDefinition>) { definitions = map }
    internal fun itemExistsFor(id: String) = itemExists(id)
}
