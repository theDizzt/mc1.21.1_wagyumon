package com.wagyumon.feature.card

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.Messages
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.data.PlayerDataStore
import com.wagyumon.core.data.StatKeys
import com.wagyumon.core.data.UserDatabase
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.badges.BadgeCatalog
import com.wagyumon.feature.economy.Money
import com.wagyumon.feature.nickname.NicknameRegistry
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.server.level.ServerPlayer
import java.util.UUID

/**
 * 트레이너 카드: 앞면(이름·트레이너 ID·서명)과 뒷면(소지금·배지·도감·플레이 시간·모험 시작일·첫 전당 등록·통신 기록).
 * `/wm card [플레이어]`, 키 K. 서명은 카드 화면에서 직접 그린다 (card_signature 테이블).
 */
object TrainerCardModule : WagyumonModule {
    override val id = "trainer_card"
    private val lastAction = mutableMapOf<UUID, Int>()

    override fun onInitialize() {
        WagyumonNetwork.s2c(TrainerCardPayload.TYPE, TrainerCardPayload.CODEC)
        WagyumonNetwork.c2s(CardSignaturePayload.TYPE, CardSignaturePayload.CODEC) { payload, player -> saveSignature(player, payload.signature) }
    }

    override fun onPlayerLeave(player: ServerPlayer) { lastAction.remove(player.uuid) }

    /** 너무 잦은 요청(열기·서명 저장)을 막는다. */
    private fun throttled(player: ServerPlayer): Boolean {
        val tick = player.server.tickCount
        if (lastAction[player.uuid]?.let { tick - it < 10 } == true) return true
        lastAction[player.uuid] = tick
        return false
    }

    fun open(viewer: ServerPlayer, owner: ServerPlayer): Boolean {
        val data = PlayerDataStore[owner]
        val nick = NicknameRegistry.get(owner.uuid)
        val records = UserDatabase.badges(owner.uuid)
        val owned = records.map { it.id }.toSet()
        val badges = BadgeCatalog.entries.take(TrainerCardPayload.MAX_BADGES).map {
            CardBadge(it.icon, it.color.removePrefix("#").toInt(16), it.id in owned)
        }
        var dexOwned = -1
        var dexSeen = -1
        try {
            val dex = Cobblemon.playerDataManager.getPokedexData(owner).speciesRecords.values
            dexOwned = dex.count { it.hasAtLeast(PokedexEntryProgress.OWNED) }
            dexSeen = dex.count { it.hasAtLeast(PokedexEntryProgress.SEEN) }
        } catch (e: Exception) {
            Wagyumon.LOGGER.warn("트레이너 카드 도감 조회 실패: {}", owner.uuid, e)
        }
        val signature = UserDatabase.signature(owner.uuid)?.takeIf { it.size == CardSignature.BYTES } ?: ByteArray(0)
        return WagyumonNetwork.send(viewer, TrainerCardPayload(
            owner = owner.uuid,
            name = (nick?.name?.takeIf { it.isNotEmpty() } ?: owner.gameProfile.name).take(64),
            tag = nick?.tag ?: 0,
            money = Money.balance(owner),
            badgesEarned = records.size,
            badges = badges,
            dexOwned = dexOwned,
            dexSeen = dexSeen,
            playSeconds = data.stat(StatKeys.PLAY_SECONDS),
            journeyStart = data.journeyStart,
            hallOfFame = data.stat(StatKeys.HALL_OF_FAME_FIRST),
            linkWins = data.stat(StatKeys.PVP_BATTLES_WON),
            linkLosses = data.stat(StatKeys.PVP_BATTLES_LOST),
            trades = data.stat(StatKeys.TRADES),
            signature = signature,
            editable = viewer.uuid == owner.uuid,
        ))
    }

    private fun saveSignature(player: ServerPlayer, bits: ByteArray) {
        if (!ModuleManager.isEnabled(this)) return
        if (throttled(player)) { Messages.send(player, "§c잠시 후 다시 저장하세요."); return }
        if (bits.isNotEmpty() && bits.size != CardSignature.BYTES) return
        try {
            UserDatabase.saveSignature(player.uuid, bits.takeUnless { it.isEmpty() || CardSignature.blank(it) })
            Messages.send(player, if (bits.isEmpty() || CardSignature.blank(bits)) "서명을 지웠습니다." else "서명을 저장했습니다.")
            Wagyumon.LOGGER.info("트레이너 카드 서명 저장: {}", player.uuid)
        } catch (e: Exception) {
            Wagyumon.LOGGER.error("트레이너 카드 서명 저장 실패: {}", player.uuid, e)
            Messages.send(player, "§c서명을 저장하지 못했습니다. 관리자에게 문의하세요.")
            return
        }
        open(player, player)
    }

    /**
     * 전당 등록: 처음이면 날짜를 남기고, 횟수를 1 늘린다. 이벤트 결과 "전당 등록"과 관리자 명령어가 쓴다.
     * @return 처음 등록이면 true
     */
    fun enterHallOfFame(player: ServerPlayer): Boolean {
        var first = false
        PlayerDataStore.edit(player) {
            if (it.stat(StatKeys.HALL_OF_FAME_FIRST) <= 0L) { it.stats[StatKeys.HALL_OF_FAME_FIRST] = System.currentTimeMillis(); first = true }
            it.increment(StatKeys.HALL_OF_FAME_COUNT)
        }
        Wagyumon.LOGGER.info("전당 등록: {} (처음={})", player.uuid, first)
        return first
    }

    private fun show(source: CommandSourceStack, owner: ServerPlayer): Int {
        val viewer = source.playerOrException
        if (!ModuleManager.isEnabled(this)) { Messages.error(source, "trainer_card 모듈이 비활성화되어 있습니다."); return 0 }
        if (throttled(viewer)) return 0
        if (!open(viewer, owner)) { Messages.error(source, "트레이너 카드를 보려면 클라이언트를 업데이트하세요."); return 0 }
        return 1
    }

    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("card")
            .executes { ctx -> show(ctx.source, ctx.source.playerOrException) }
            .then(Commands.argument("player", EntityArgument.player())
                .executes { ctx -> show(ctx.source, EntityArgument.getPlayer(ctx, "player")) })
            .then(Commands.literal("halloffame").requires(Permissions::isAdmin)
                .then(Commands.argument("target", EntityArgument.player())
                    .executes { ctx ->
                        val target = EntityArgument.getPlayer(ctx, "target")
                        val first = enterHallOfFame(target)
                        Messages.success(ctx.source, "${target.gameProfile.name} 님을 전당에 등록했습니다." + if (first) " (첫 등록)" else "")
                        1
                    }
                    .then(Commands.literal("clear").executes { ctx ->
                        val target = EntityArgument.getPlayer(ctx, "target")
                        PlayerDataStore.edit(target) { it.stats.remove(StatKeys.HALL_OF_FAME_FIRST); it.stats.remove(StatKeys.HALL_OF_FAME_COUNT) }
                        Messages.success(ctx.source, "${target.gameProfile.name} 님의 전당 기록을 지웠습니다.")
                        1
                    }))))
    }
}
