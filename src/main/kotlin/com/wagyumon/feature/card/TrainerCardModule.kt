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
        WagyumonNetwork.c2s(CardCustomizePayload.TYPE, CardCustomizePayload.CODEC) { payload, player -> customize(player, payload) }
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
        val partner = data.flags[CardStyle.PARTNER_KEY].orEmpty()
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
            jersey = data.flags[CardStyle.JERSEY_KEY]?.toIntOrNull()?.takeIf { it in 0..CardStyle.MAX_JERSEY } ?: CardStyle.NO_JERSEY,
            design = data.flags[CardStyle.DESIGN_KEY]?.toIntOrNull()?.takeIf { it in CardStyle.DESIGNS.indices } ?: 0,
            pose = data.flags[CardStyle.POSE_KEY]?.toIntOrNull()?.takeIf { it in CardStyle.POSES.indices } ?: 0,
            partnerSpecies = partner.substringBefore('|').take(128),
            partnerAspects = partner.substringAfter('|', "").split(',').filter { it.isNotBlank() && it.length <= 64 }.take(32),
        ))
    }

    private fun customize(player: ServerPlayer, request: CardCustomizePayload) {
        if (!ModuleManager.isEnabled(this)) return
        if (throttled(player)) { Messages.send(player, "§c잠시 후 다시 저장하세요."); return }
        if (request.jersey !in CardStyle.NO_JERSEY..CardStyle.MAX_JERSEY || request.design !in CardStyle.DESIGNS.indices ||
            request.pose !in CardStyle.POSES.indices || request.partnerSlot !in CardCustomizePayload.PARTNER_KEEP..5) return
        if (PlayerDataStore.isReadOnly(player.uuid)) { Messages.send(player, "§c플레이어 데이터가 읽기 전용입니다."); return }
        // 사진은 찍은 순간의 모습으로 남긴다: 나중에 그 포켓몬을 보내거나 진화해도 카드는 그대로.
        val partner = when (request.partnerSlot) {
            CardCustomizePayload.PARTNER_KEEP -> null
            CardCustomizePayload.PARTNER_NONE -> ""
            else -> {
                val pokemon = com.cobblemon.mod.common.Cobblemon.storage.getParty(player).get(request.partnerSlot)
                if (pokemon == null) { Messages.send(player, "§c그 칸에 포켓몬이 없습니다."); return }
                (pokemon.species.resourceIdentifier.toString() + "|" + pokemon.aspects.filter { it.length <= 64 && ',' !in it && '|' !in it }
                    .take(32).joinToString(",")).take(1000)
            }
        }
        PlayerDataStore.edit(player) {
            if (request.jersey == CardStyle.NO_JERSEY) it.flags.remove(CardStyle.JERSEY_KEY) else it.flags[CardStyle.JERSEY_KEY] = request.jersey.toString()
            it.flags[CardStyle.DESIGN_KEY] = request.design.toString()
            it.flags[CardStyle.POSE_KEY] = request.pose.toString()
            when (partner) {
                null -> {}
                "" -> it.flags.remove(CardStyle.PARTNER_KEY)
                else -> it.flags[CardStyle.PARTNER_KEY] = partner
            }
        }
        Messages.send(player, "트레이너 카드를 꾸몄습니다.")
        open(player, player)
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
