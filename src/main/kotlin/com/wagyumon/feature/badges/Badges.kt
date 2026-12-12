package com.wagyumon.feature.badges

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.data.PlayerDataStore
import com.wagyumon.core.data.UserDatabase
import com.wagyumon.core.network.WagyumonNetwork
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.commands.arguments.EntityArgument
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

object Badges {
    private val lastOpen = mutableMapOf<UUID, Int>()
    val ITEM = object : Item(Item.Properties().stacksTo(1)) {
        override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
            if (player is ServerPlayer) safely(player.createCommandSourceStack()) { open(player, player) }
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide)
        }
        override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, lines: MutableList<Component>, flag: TooltipFlag) {
            lines += Component.literal("우클릭: 나의 배지 케이스")
            lines += Component.literal("배지는 플레이어에게 기록되며 케이스를 잃어도 유지됩니다.")
        }
    }
    fun register() {
        Registry.register(BuiltInRegistries.ITEM, Wagyumon.id("badge_case"), ITEM)
        WagyumonNetwork.s2c(BadgeView.TYPE, BadgeView.CODEC)
        WagyumonNetwork.c2s(BadgeViewRequest.TYPE, BadgeViewRequest.CODEC) { request, player ->
            safely(player.createCommandSourceStack()) {
                val owner = requireNotNull(player.server.playerList.getPlayer(request.owner)) { "접속 중인 플레이어의 케이스만 볼 수 있습니다." }
                open(player, owner)
            }
        }
        ServerLifecycleEvents.SERVER_STARTED.register { BadgeCatalog.reload() }
        ServerLifecycleEvents.SERVER_STOPPED.register { BadgeCatalog.clear(); lastOpen.clear() }
        ServerPlayConnectionEvents.DISCONNECT.register { handler, _ -> lastOpen.remove(handler.player.uuid) }
    }

    fun open(viewer: ServerPlayer, owner: ServerPlayer) {
        val tick = viewer.server.tickCount
        if (lastOpen[viewer.uuid]?.let { tick - it < 10 } == true) return
        lastOpen[viewer.uuid] = tick
        val records = UserDatabase.badges(owner.uuid).associateBy { it.id }
        val definitions = BadgeCatalog.entries
        val known = definitions.map { it.id }.toSet()
        val entries = definitions.map { d ->
            val record = records[d.id]
            BadgeEntry(d.id, d.name, d.description, d.icon, d.color.removePrefix("#").toInt(16), record?.earnedAt ?: 0, record?.source ?: "")
        }.toMutableList()
        // Removed definitions never delete ownership. Display up to 256 latest archived badges as well.
        records.values.filter { it.id !in known }.takeLast(256).forEach { r ->
            entries += BadgeEntry(r.id, r.id, "현재 배지 설정에서 제외된 획득 기록입니다.", "minecraft:gold_nugget", 0xB89B56, r.earnedAt, r.source)
        }
        check(WagyumonNetwork.send(viewer, BadgeView(owner.uuid, com.wagyumon.feature.nickname.NicknameModule.label(owner).take(64), records.size, entries))) {
            "배지 화면을 표시하려면 클라이언트를 업데이트하세요."
        }
    }

    /** Trainer calls this with a battle-start snapshot, independently of normal rewardOnce. */
    fun award(player: ServerPlayer, definitions: List<BadgeDefinition>, source: String) {
        if (definitions.isEmpty()) return
        try {
            require(!PlayerDataStore.isReadOnly(player.uuid)) { "플레이어 데이터가 읽기 전용입니다." }
            val added = UserDatabase.transaction {
                definitions.filter { UserDatabase.grantBadge(player.uuid, it.id, System.currentTimeMillis(), source) }
            }
            added.forEach {
                player.sendSystemMessage(Component.literal("[배지] ${it.name} 획득! /wm badges 로 케이스를 열 수 있습니다."))
                Wagyumon.LOGGER.info("배지 지급: {} {} ({})", player.uuid, it.id, source)
            }
        } catch (e: Exception) {
            Wagyumon.LOGGER.error("배지 기록 실패: {} / {}", player.uuid, definitions.map { it.id }, e)
            player.sendSystemMessage(Component.literal("배지 기록에 실패했습니다. 관리자에게 문의하세요. 일반 승리 보상은 별도로 처리됩니다."))
        }
    }

    fun missingMessage(player: ServerPlayer, required: List<String>): String {
        if (required.isEmpty()) return ""
        val owned = UserDatabase.badges(player.uuid).map { it.id }.toSet()
        return missingMessage(owned, required)
    }
    fun missingMessage(owned: Set<String>, required: List<String>): String {
        val missing = required.distinct().filter { it !in owned }
        return if (missing.isEmpty()) "" else ("필요한 배지: " + missing.joinToString(", ", limit = 6) { BadgeCatalog.name(it) }).take(512)
    }

    private fun safely(source: CommandSourceStack, action: () -> Unit): Int = try { action(); 1 }
        catch (e: Exception) { source.sendFailure(Component.literal(e.message ?: "배지 처리에 실패했습니다.")); 0 }

    fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        val node = Commands.literal("badges")
            .executes { ctx -> safely(ctx.source) { open(ctx.source.playerOrException, ctx.source.playerOrException) } }
            .then(Commands.literal("view").then(Commands.argument("player", EntityArgument.player()).executes { ctx ->
                safely(ctx.source) { open(ctx.source.playerOrException, EntityArgument.getPlayer(ctx, "player")) }
            }))
            .then(Commands.literal("reload").requires(Permissions::isAdmin).executes { ctx ->
                safely(ctx.source) {
                    check(BadgeCatalog.reload()) { "배지 설정 오류입니다. 서버 로그를 확인하세요. 기존 설정은 유지됩니다." }
                    ctx.source.sendSuccess({ Component.literal("배지 설정을 다시 읽었습니다. 케이스/타운맵을 다시 열어 확인하세요.") }, false)
                }
            })
        listOf("give", "revoke").forEach { action ->
            node.then(Commands.literal(action).requires(Permissions::isAdmin)
                .then(Commands.argument("player", EntityArgument.player())
                    .then(Commands.argument("badge", StringArgumentType.word())
                        .suggests { _, builder -> SharedSuggestionProvider.suggest(BadgeCatalog.entries.map { it.id }, builder) }
                        .executes { ctx -> safely(ctx.source) {
                            val player = EntityArgument.getPlayer(ctx, "player")
                            val id = StringArgumentType.getString(ctx, "badge")
                            require(id.matches(Regex("[a-z0-9_-]{1,48}"))) { "배지 ID가 올바르지 않습니다." }
                            require(!PlayerDataStore.isReadOnly(player.uuid)) { "플레이어 데이터가 읽기 전용입니다." }
                            val changed = if (action == "give") {
                                require(BadgeCatalog.entries.any { it.id == id }) { "등록되지 않은 배지입니다." }
                                UserDatabase.grantBadge(player.uuid, id, System.currentTimeMillis(), "admin:${ctx.source.textName.take(100)}")
                            } else UserDatabase.revokeBadge(player.uuid, id)
                            val message = if (!changed) "변경할 배지 기록이 없습니다." else if (action == "give") "${BadgeCatalog.name(id)} 배지를 지급했습니다." else "${BadgeCatalog.name(id)} 배지를 회수했습니다."
                            ctx.source.sendSuccess({ Component.literal(message) }, false)
                            if (changed) player.sendSystemMessage(Component.literal("[배지] $message"))
                            Wagyumon.LOGGER.info("관리자 배지 {}: {} -> {} / {} (changed={})", action, ctx.source.textName, player.uuid, id, changed)
                        } })))
        }
        root.then(node)
    }
}
