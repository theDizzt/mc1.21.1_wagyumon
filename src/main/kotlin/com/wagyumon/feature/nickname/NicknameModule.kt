package com.wagyumon.feature.nickname

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.Messages
import com.wagyumon.core.data.PlayerDataStore
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.network.WagyumonNetwork
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import java.util.UUID

object NicknameModule : WagyumonModule {
    override val id = "nicknames"
    const val MARKER = "wagyumon:nickname"
    private val TAG_FONT: ResourceLocation = ResourceLocation.fromNamespaceAndPath("wagyumon", "tag")
    private val pending = mutableMapOf<UUID, Int>()
    private val submitted = mutableMapOf<UUID, Int>()

    override fun onInitialize() {
        WagyumonNetwork.s2c(NicknameScreenPayload.TYPE, NicknameScreenPayload.CODEC)
        WagyumonNetwork.c2s(NicknameSubmitPayload.TYPE, NicknameSubmitPayload.CODEC) { payload, player ->
            val tick = player.serverLevel().server.tickCount
            if (submitted[player.uuid]?.let { tick - it < 20 } != true) {
                submitted[player.uuid] = tick
                change(player, payload.name, true)
            }
        }
        ServerPlayConnectionEvents.JOIN.register { handler, _, _ ->
            runCatching { initialize(handler.player) }.onFailure { failure(handler.player, it) }
        }
        ServerPlayConnectionEvents.DISCONNECT.register { handler, _ -> pending.remove(handler.player.uuid); submitted.remove(handler.player.uuid) }
        ServerLifecycleEvents.SERVER_STOPPED.register { NicknameRegistry.reset(); pending.clear(); submitted.clear() }
    }

    private fun initialize(player: ServerPlayer) {
        if (!ModuleManager.isEnabled(this)) { refresh(player); return }
        NicknameRegistry.load(player.serverLevel().server)
        if (NicknameRegistry.get(player.uuid) == null) {
            val legacy = PlayerDataStore[player].flags["nickname"]
            if (legacy != null && NicknameRegistry.valid(NicknameRegistry.normalize(legacy))) NicknameRegistry.assign(player.uuid, legacy)
        }
        // 기능 도입 전에 이미 닉네임을 정한 유저: 정확한 시각을 모르므로 첫 접속 시각으로 채운다.
        if (!NicknameRegistry.get(player.uuid)?.name.isNullOrEmpty() && PlayerDataStore[player].journeyStart <= 0L &&
            !PlayerDataStore.isReadOnly(player.uuid)) PlayerDataStore.edit(player) { it.journeyStart = it.firstJoin }
        refresh(player)
        if (NicknameRegistry.get(player.uuid)?.name.isNullOrEmpty()) pending[player.uuid] = player.serverLevel().server.tickCount + 40
    }

    override fun onServerTick(server: net.minecraft.server.MinecraftServer) {
        if (pending.isEmpty()) return
        pending.toMap().forEach { (uuid, due) ->
            if (server.tickCount >= due) {
                pending.remove(uuid)
                server.playerList.getPlayer(uuid)?.let { open(it) }
            }
        }
    }
    override fun onReload() { Wagyumon.server?.playerList?.players?.forEach { player -> runCatching { initialize(player) }.onFailure { failure(player, it) } } }
    override fun onDisabled() { pending.clear(); Wagyumon.server?.playerList?.players?.forEach(::refresh) }

    /**
     * 화면·메시지에 보일 플레이어 이름: `닉네임#태그`. 닉네임이 없거나 모듈이 꺼져 있으면 계정 이름.
     * 명령어 인자·서버 명령의 {player}·로그에는 계정 이름(gameProfile.name)을 그대로 쓴다.
     */
    fun label(player: ServerPlayer): String = entry(player)?.display() ?: player.gameProfile.name

    /** NPC 대사의 {player}: 태그 없는 닉네임 (없으면 계정 이름). */
    fun shortName(player: ServerPlayer): String = entry(player)?.name ?: player.gameProfile.name

    private fun entry(player: ServerPlayer) =
        if (ModuleManager.isEnabled(this)) NicknameRegistry.get(player.uuid)?.takeIf { it.name.isNotEmpty() } else null

    /** 저장된 닉네임을 플레이어 이름표에 반영한다 (관리자 편집 후에도 호출). */
    fun refresh(player: ServerPlayer) {
        val current = player.customName
        if (current != null && current.style.insertion != MARKER) return
        val entry = if (ModuleManager.isEnabled(this)) NicknameRegistry.get(player.uuid) else null
        player.customName = entry?.takeIf { it.name.isNotEmpty() }?.let(::nameComponent)
        player.serverLevel().server.playerList.broadcastAll(ClientboundPlayerInfoUpdatePacket(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME, player))
    }

    /** 닉네임은 그대로, #태그는 폭 좁은 작은 글꼴(wagyumon:tag, 체력바 숫자와 같은 K리그 베이직)과 흐린 색으로 표시한다. */
    fun nameComponent(entry: NicknameRegistry.Entry): Component =
        Component.literal(entry.name).append(
            Component.literal("#" + entry.tag.toString().padStart(4, '0'))
                .withStyle { it.withColor(0x8A94A3).withFont(TAG_FONT) }
        ).withStyle { style -> style.withInsertion(MARKER) }

    /**
     * NPC 이름에 유저와 같은 닉네임#태그를 붙인다. 모듈이 꺼져 있거나 저장소 오류면 null (호출 측은 원래 이름을 쓴다).
     * 태그는 DB에 저장되어 재시작 후에도 같다.
     */
    fun npcIdentity(kind: String, id: String, name: String): NicknameRegistry.Entry? {
        if (!ModuleManager.isEnabled(this)) return null
        val server = Wagyumon.server ?: return null
        return try {
            NicknameRegistry.load(server)
            NicknameRegistry.assign(NicknameRegistry.npcOwner(kind, id), name)
        } catch (e: Exception) { Wagyumon.LOGGER.error("NPC 닉네임 처리 실패: {}:{}", kind, id, e); null }
    }

    private fun failure(player: ServerPlayer, error: Throwable) {
        Wagyumon.LOGGER.error("닉네임 처리 실패: {}", player.uuid, error)
        Messages.error(player.createCommandSourceStack(), "닉네임 처리에 실패했습니다. 서버 관리자에게 문의하세요.")
    }

    private fun open(player: ServerPlayer): Int {
        if (!ModuleManager.isEnabled(this)) { Messages.error(player.createCommandSourceStack(), "nicknames 모듈이 꺼져 있습니다."); return 0 }
        return try {
            NicknameRegistry.load(player.serverLevel().server)
            val entry = NicknameRegistry.get(player.uuid)
            if (!WagyumonNetwork.send(player, NicknameScreenPayload(entry?.name.orEmpty(),
                    entry?.takeIf { it.name.isNotEmpty() }?.display() ?: "처음 사용할 닉네임을 입력하세요."))) {
                Messages.success(player.createCommandSourceStack(), "/wm nickname choose <닉네임>으로 설정하세요. 최대 32바이트입니다.")
            }
            1
        } catch (e: Exception) { failure(player, e); 0 }
    }

    private fun change(player: ServerPlayer, name: String, screen: Boolean): Int {
        try {
            require(ModuleManager.isEnabled(this)) { "nicknames 모듈이 꺼져 있습니다." }
            require(player.customName == null || player.customName?.style?.insertion == MARKER) { "다른 기능이 지정한 이름이 있습니다." }
            NicknameRegistry.load(player.serverLevel().server)
            val entry = NicknameRegistry.assign(player.uuid, name)
            pending.remove(player.uuid)
            PlayerDataStore.edit(player) {
                it.flags.remove("nickname")
                if (it.journeyStart <= 0L) it.journeyStart = System.currentTimeMillis() // 처음 닉네임을 정한 때 = 여행 시작
            }
            refresh(player)
            Messages.success(player.createCommandSourceStack(), "닉네임: ${entry.display()}")
            if (screen) WagyumonNetwork.send(player, NicknameScreenPayload(entry.name, entry.display(), true))
            return 1
        } catch (e: Exception) {
            Wagyumon.LOGGER.warn("닉네임 변경 거부/실패: {}", player.uuid, e)
            val message = if (e is IllegalArgumentException) e.message.orEmpty().take(400) else "저장 실패. 서버 관리자에게 문의하세요."
            if (screen) WagyumonNetwork.send(player, NicknameScreenPayload(name.take(64), message))
            else Messages.error(player.createCommandSourceStack(), message)
            return 0
        }
    }

    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("nickname").executes { open(it.source.playerOrException) }
            .then(Commands.literal("choose").then(Commands.argument("name", StringArgumentType.greedyString()).executes {
                change(it.source.playerOrException, StringArgumentType.getString(it, "name"), false)
            }))
            .then(Commands.literal("set").requires { it.hasPermission(2) }.then(Commands.argument("player", EntityArgument.player())
                .then(Commands.argument("name", StringArgumentType.greedyString()).executes { ctx ->
                    val result = change(EntityArgument.getPlayer(ctx, "player"), StringArgumentType.getString(ctx, "name"), false)
                    if (result == 1) Messages.success(ctx.source, "닉네임을 변경했습니다.") else Messages.error(ctx.source, "변경 실패. 대상 플레이어의 안내 또는 서버 로그를 확인하세요.")
                    result
                })))
            .then(Commands.literal("clear").requires { it.hasPermission(2) }.then(Commands.argument("player", EntityArgument.player()).executes { ctx ->
                val target = EntityArgument.getPlayer(ctx, "player")
                try {
                    NicknameRegistry.load(target.serverLevel().server)
                    NicknameRegistry.clear(target.uuid)
                    PlayerDataStore.edit(target) { it.flags.remove("nickname") }
                    refresh(target)
                    Messages.success(ctx.source, "닉네임을 해제했습니다. 숫자 태그는 다음 설정 시 유지됩니다.")
                    if (ModuleManager.isEnabled(this)) open(target)
                    1
                } catch (e: Exception) { failure(target, e); 0 }
            })))
    }
}
