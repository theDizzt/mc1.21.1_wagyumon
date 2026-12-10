package com.wagyumon.feature.economy

import com.mojang.brigadier.arguments.LongArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import com.wagyumon.Wagyumon
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.data.UserDatabase
import net.minecraft.ChatFormatting
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.GameProfileArgument
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import java.util.UUID

/**
 * 포켓달러 (가상 화폐, 단위 P). 잔액은 `players.db` 의 money 테이블, 모든 변동은 money_log 에 남는다.
 * 트레이너·이벤트·상점·퀘스트 등 모든 지급·차감은 이 객체만 거친다 (서버 스레드에서 호출).
 */
object Money {
    /** 부적금화: 지닌 포켓몬이 배틀에 나오면 그 배틀의 포켓달러 2배 (BattleMoney). */
    val AMULET_COIN: net.minecraft.world.item.Item = object : net.minecraft.world.item.Item(net.minecraft.world.item.Item.Properties()) {
        override fun appendHoverText(stack: net.minecraft.world.item.ItemStack, context: net.minecraft.world.item.Item.TooltipContext,
                                     lines: MutableList<Component>, flag: net.minecraft.world.item.TooltipFlag) {
            lines.add(Component.translatable("item.wagyumon.amulet_coin.help").withStyle(ChatFormatting.GRAY))
        }
    }

    fun register() {
        net.minecraft.core.Registry.register(net.minecraft.core.registries.BuiltInRegistries.ITEM, BattleMoney.AMULET_COIN_ID, AMULET_COIN)
        com.wagyumon.core.network.WagyumonNetwork.s2c(MoneySyncPayload.TYPE, MoneySyncPayload.CODEC)
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register { handler, _, _ -> sync(handler.player) }
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register { BattleMoney.clear() }
        BattleMoney.register()
        TrainerLevel.register()
        LevelRewards.register()
    }

    /** 접속 중이면 클라이언트 표시(인벤토리)를 갱신한다. */
    fun sync(player: ServerPlayer) {
        runCatching { com.wagyumon.core.network.WagyumonNetwork.send(player, MoneySyncPayload(balance(player))) }
            .onFailure { Wagyumon.LOGGER.warn("[포켓달러] 잔액 동기화 실패: {}", player.gameProfile.name, it) }
    }
    private fun sync(uuid: UUID) { Wagyumon.server?.playerList?.getPlayer(uuid)?.let(::sync) }

    fun balance(uuid: UUID): Long = UserDatabase.money(uuid)
    fun balance(player: ServerPlayer): Long = balance(player.uuid)

    /** 지급. 최대치를 넘는 부분은 버린다. 실제로 늘어난 금액을 돌려준다. [notify] 면 온라인 플레이어에게 알린다. */
    fun give(uuid: UUID, amount: Long, reason: String, notify: Boolean = true): Long {
        if (amount <= 0) return 0
        val (old, new) = UserDatabase.changeMoney(uuid, reason) { MoneyRules.added(it, amount) }!!
        log(uuid, new - old, new, reason)
        sync(uuid)
        if (notify && new > old) tell(uuid, "§e+${MoneyRules.format(new - old)}§r (보유 ${MoneyRules.format(new)})")
        return new - old
    }

    /** 차감. 잔액이 모자라면 아무것도 바꾸지 않고 false. */
    fun take(uuid: UUID, amount: Long, reason: String, notify: Boolean = true): Boolean {
        if (amount <= 0) return true
        val (_, new) = UserDatabase.changeMoney(uuid, reason) { MoneyRules.taken(it, amount) } ?: return false
        log(uuid, -amount, new, reason)
        sync(uuid)
        if (notify) tell(uuid, "§c-${MoneyRules.format(amount)}§r (보유 ${MoneyRules.format(new)})")
        return true
    }

    /** 관리자 설정. [expected] 가 있으면 현재 잔액이 그 값일 때만 바꾼다 (편집 중 변동 보호). 성공하면 true. */
    fun set(uuid: UUID, amount: Long, reason: String, expected: Long? = null): Boolean {
        require(amount in 0..MoneyRules.MAX) { "금액은 0~${MoneyRules.format(MoneyRules.MAX)}" }
        val result = UserDatabase.changeMoney(uuid, reason) { if (expected != null && it != expected) null else amount } ?: return false
        log(uuid, result.second - result.first, result.second, reason)
        sync(uuid)
        return true
    }

    private fun log(uuid: UUID, delta: Long, balance: Long, reason: String) {
        if (delta != 0L) Wagyumon.LOGGER.info("[포켓달러] {} {} -> {} ({})", uuid, if (delta > 0) "+$delta" else "$delta", balance, reason)
    }
    private fun tell(uuid: UUID, text: String) {
        Wagyumon.server?.playerList?.getPlayer(uuid)?.sendSystemMessage(Component.literal("[포켓달러] $text"))
    }

    // ------------------------------------------------------------------ 명령어

    private fun safely(source: CommandSourceStack, action: () -> Unit): Int = try { action(); 1 }
        catch (e: Exception) {
            if (e !is IllegalArgumentException && e !is com.mojang.brigadier.exceptions.CommandSyntaxException) Wagyumon.LOGGER.error("[포켓달러] 명령 실패", e)
            source.sendFailure(Component.literal(e.message ?: "포켓달러 처리에 실패했습니다.")); 0
        }
    private fun target(ctx: CommandContext<CommandSourceStack>): Pair<UUID, String> {
        val profiles = GameProfileArgument.getGameProfiles(ctx, "player")
        require(profiles.size == 1) { "플레이어 한 명을 지정하세요." }
        val profile = profiles.first()
        return profile.id to profile.name
    }

    /**
     * /wm money                          내 잔액
     * /wm money log                      내 최근 변동 10건
     * /wm money get|log <플레이어>         (OP) 조회 (오프라인 포함)
     * /wm money give|take|set <플레이어> <금액>  (OP)
     */
    fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        val node = Commands.literal("money")
            .executes { ctx -> safely(ctx.source) {
                val player = ctx.source.playerOrException
                ctx.source.sendSuccess({ Component.literal("보유 포켓달러: ${MoneyRules.format(balance(player))}").withStyle(ChatFormatting.YELLOW) }, false)
            } }
            // Other players' log: the admin check sits on the argument node, so the plain "log" stays open to everyone.
            .then(Commands.literal("log").executes { ctx -> safely(ctx.source) { showLog(ctx.source, ctx.source.playerOrException.uuid, "내") } }
                .then(Commands.argument("player", GameProfileArgument.gameProfile()).requires(Permissions::isAdmin).executes { ctx ->
                    safely(ctx.source) { val (uuid, name) = target(ctx); showLog(ctx.source, uuid, name) }
                }))
            .then(Commands.literal("get").requires(Permissions::isAdmin).then(Commands.argument("player", GameProfileArgument.gameProfile()).executes { ctx ->
                safely(ctx.source) {
                    val (uuid, name) = target(ctx)
                    ctx.source.sendSuccess({ Component.literal("$name 의 포켓달러: ${MoneyRules.format(balance(uuid))}") }, false)
                }
            }))
        for (action in listOf("give", "take", "set")) {
            node.then(Commands.literal(action).requires(Permissions::isAdmin)
                .then(Commands.argument("player", GameProfileArgument.gameProfile())
                    .then(Commands.argument("amount", LongArgumentType.longArg(0, MoneyRules.MAX)).executes { ctx ->
                        safely(ctx.source) {
                            val (uuid, name) = target(ctx)
                            val amount = LongArgumentType.getLong(ctx, "amount")
                            val reason = "admin:${ctx.source.textName.take(64)}:$action"
                            val text = when (action) {
                                "give" -> "${name}에게 ${MoneyRules.format(give(uuid, amount, reason))} 지급"
                                "take" -> { require(take(uuid, amount, reason)) { "$name 의 잔액이 부족합니다 (보유 ${MoneyRules.format(balance(uuid))})." }; "${name}에게서 ${MoneyRules.format(amount)} 차감" }
                                else -> { set(uuid, amount, reason); tell(uuid, "관리자가 잔액을 ${MoneyRules.format(amount)}(으)로 설정했습니다."); "$name 의 잔액을 ${MoneyRules.format(amount)}(으)로 설정" }
                            }
                            ctx.source.sendSuccess({ Component.literal("$text. 현재 ${MoneyRules.format(balance(uuid))}") }, true)
                        }
                    })))
        }
        root.then(node)
    }

    private fun showLog(source: CommandSourceStack, uuid: UUID, who: String) {
        val rows = UserDatabase.moneyLog(uuid, 10)
        source.sendSuccess({ Component.literal("$who 포켓달러 ${MoneyRules.format(balance(uuid))} · 최근 변동 ${rows.size}건").withStyle(ChatFormatting.YELLOW) }, false)
        val format = java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(java.time.ZoneId.systemDefault())
        rows.forEach { r ->
            val sign = if (r.delta > 0) "§a+" else "§c-"
            source.sendSuccess({ Component.literal("§7${format.format(java.time.Instant.ofEpochMilli(r.at))} $sign${MoneyRules.format(kotlin.math.abs(r.delta))}§7 → ${MoneyRules.format(r.balance)} · ${r.reason}") }, false)
        }
    }
}
