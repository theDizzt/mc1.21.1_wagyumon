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
        WagyumonNetwork.s2c(CardFriendListPayload.TYPE, CardFriendListPayload.CODEC)
        WagyumonNetwork.c2s(CardFriendActionPayload.TYPE, CardFriendActionPayload.CODEC) { payload, player -> friendAction(player, payload) }
        // 웅크린 채 빈손으로 다른 플레이어를 우클릭하면 그 사람의 카드를 본다 (거기서 교환 신청).
        net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.register { player, world, hand, entity, _ ->
            if (world.isClientSide || player !is ServerPlayer || entity !is ServerPlayer || !player.isShiftKeyDown ||
                hand != net.minecraft.world.InteractionHand.MAIN_HAND || !player.mainHandItem.isEmpty || !ModuleManager.isEnabled(this) ||
                player.isSpectator) return@register net.minecraft.world.InteractionResult.PASS
            if (!throttled(player)) open(player, entity)
            net.minecraft.world.InteractionResult.SUCCESS
        }
    }

    override fun onPlayerLeave(player: ServerPlayer) {
        lastAction.remove(player.uuid)
        pending.remove(player.uuid)
        pending.values.forEach { it.remove(player.uuid) }
    }

    /** 너무 잦은 요청(열기·서명 저장)을 막는다. */
    private fun throttled(player: ServerPlayer): Boolean {
        val tick = player.server.tickCount
        if (lastAction[player.uuid]?.let { tick - it < 10 } == true) return true
        lastAction[player.uuid] = tick
        return false
    }

    fun open(viewer: ServerPlayer, owner: ServerPlayer): Boolean = open(viewer, owner.uuid)

    /** 카드 보내기. 주인이 오프라인이면 저장된 기록으로 (친구·관리자만 [show]에서 허용). */
    fun open(viewer: ServerPlayer, ownerId: UUID): Boolean {
        val online = viewer.server.playerList.getPlayer(ownerId)
        if (online == null && !PlayerDataStore.exists(ownerId)) return false
        try {
            val data = if (online != null) PlayerDataStore[online] else PlayerDataStore[ownerId]
            val nick = NicknameRegistry.get(ownerId)
            val records = UserDatabase.badges(ownerId)
            val owned = records.map { it.id }.toSet()
            val badges = BadgeCatalog.entries.take(TrainerCardPayload.MAX_BADGES).map {
                CardBadge(it.icon, it.color.removePrefix("#").toInt(16), it.id in owned)
            }
            var dexOwned = -1
            var dexSeen = -1
            try {
                val manager = if (online != null) Cobblemon.playerDataManager.getPokedexData(online) else Cobblemon.playerDataManager.getPokedexData(ownerId)
                // 회화도감 A/B 수록 종만 센다.
                val hoehwa = com.wagyumon.feature.species.HoehwaDex.speciesIds()
                val dex = manager.speciesRecords.filterKeys { it in hoehwa }.values
                dexOwned = dex.count { it.hasAtLeast(PokedexEntryProgress.OWNED) }
                dexSeen = dex.count { it.hasAtLeast(PokedexEntryProgress.SEEN) }
            } catch (e: Exception) {
                Wagyumon.LOGGER.warn("트레이너 카드 도감 조회 실패: {}", ownerId, e)
            }
            val signature = UserDatabase.signature(ownerId)?.takeIf { it.size == CardSignature.BYTES } ?: ByteArray(0)
            val partner = data.flags[CardStyle.PARTNER_KEY].orEmpty()
            val signXY = data.flags[CardStyle.SIGN_XY_KEY]?.split(',')?.mapNotNull { it.toIntOrNull() }
                ?.takeIf { it.size == 2 && CardStyle.validSign(it[0], it[1]) }?.let { it[0] to it[1] } ?: (CardStyle.AUTO to CardStyle.AUTO)
            val partnerXY = data.flags[CardStyle.PARTNER_XY_KEY]?.split(',')?.mapNotNull { it.toIntOrNull() }
                ?.takeIf { it.size == 3 && CardStyle.validPartner(it[0], it[1], it[2]) } ?: listOf(CardStyle.AUTO, CardStyle.AUTO, 100)
            val since = if (viewer.uuid == ownerId) null else UserDatabase.friendSince(viewer.uuid, ownerId)
            val relation = when {
                viewer.uuid == ownerId -> CardRelation.SELF
                since != null -> CardRelation.FRIEND
                pending[ownerId]?.containsKey(viewer.uuid) == true -> CardRelation.SENT
                pending[viewer.uuid]?.containsKey(ownerId) == true -> CardRelation.RECEIVED
                else -> CardRelation.STRANGER
            }
            return WagyumonNetwork.send(viewer, TrainerCardPayload(
                owner = ownerId,
                trainerExp = UserDatabase.trainerExp(ownerId),
                name = (nick?.name?.takeIf { it.isNotEmpty() } ?: online?.gameProfile?.name ?: data.lastKnownName).take(64),
                tag = nick?.tag ?: 0,
                money = Money.balance(ownerId),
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
                editable = viewer.uuid == ownerId,
                jersey = jersey(data),
                design = design(data),
                pose = data.flags[CardStyle.POSE_KEY]?.toIntOrNull()?.takeIf { it in CardStyle.POSES.indices } ?: 0,
                partnerSpecies = partner.substringBefore('|').take(128),
                partnerAspects = partner.substringAfter('|', "").split(',').filter { it.isNotBlank() && it.length <= 64 }.take(32),
                relation = relation,
                friendSince = since ?: 0L,
                skin = (online?.let(::skinOf) ?: data.flags[SKIN_KEY]).orEmpty().takeIf { it.length <= CardRelation.MAX_SKIN }.orEmpty(),
                role = CardRole.of(data.flags[CardRole.KEY]),
                account = (online?.gameProfile?.name ?: data.lastKnownName).take(64),
                frame = index(data, CardStyle.FRAME_KEY, CardStyle.FRAMES.size),
                signPos = index(data, CardStyle.SIGN_POS_KEY, CardStyle.SIGN_POSITIONS.size),
                signColor = index(data, CardStyle.SIGN_COLOR_KEY, CardStyle.SIGN_COLORS.size),
                signX = signXY.first, signY = signXY.second,
                partnerX = partnerXY[0], partnerY = partnerXY[1], partnerScale = partnerXY[2],
                band = data.flags[CardStyle.BAND_KEY] != "off",
            ))
        } finally {
            // 오프라인 플레이어는 열람만 해도 캐시에 올라오므로 바로 내린다.
            if (online == null) PlayerDataStore.flush(ownerId, evict = true)
        }
    }

    /** 플래그에 저장된 선택지 번호 (없거나 범위 밖이면 0). */
    private fun index(data: com.wagyumon.core.data.PlayerData, key: String, size: Int) =
        data.flags[key]?.toIntOrNull()?.takeIf { it in 0 until size } ?: 0

    private fun jersey(data: com.wagyumon.core.data.PlayerData) =
        data.flags[CardStyle.JERSEY_KEY]?.toIntOrNull()?.takeIf { it in 0..CardStyle.MAX_JERSEY } ?: CardStyle.NO_JERSEY
    private fun design(data: com.wagyumon.core.data.PlayerData) =
        data.flags[CardStyle.DESIGN_KEY]?.toIntOrNull()?.takeIf { it in CardStyle.DESIGNS.indices } ?: 0

    /** 접속 중인 플레이어의 스킨 textures 값 (서명 없이 저장해 오프라인 카드에 쓴다). */
    private fun skinOf(player: ServerPlayer): String? = player.gameProfile.properties.get("textures").firstOrNull()?.value

    // ---------- 카드 교환 = 친구 ----------

    /** 받는 사람 → (보낸 사람 → 만료 틱). 둘 중 하나가 나가면 사라진다. */
    private val pending = mutableMapOf<UUID, MutableMap<UUID, Int>>()
    private const val REQUEST_TICKS = 20 * 120
    private const val SKIN_KEY = "card.skin"

    override fun onPlayerJoin(player: ServerPlayer) {
        val skin = skinOf(player)?.takeIf { it.length <= CardRelation.MAX_SKIN } ?: return
        if (PlayerDataStore[player].flags[SKIN_KEY] != skin && !PlayerDataStore.isReadOnly(player.uuid)) PlayerDataStore.edit(player) { it.flags[SKIN_KEY] = skin }
    }

    override fun onDisabled() { pending.clear() }

    private fun name(server: net.minecraft.server.MinecraftServer, uuid: UUID): String =
        NicknameRegistry.get(uuid)?.takeIf { it.name.isNotEmpty() }?.display()
            ?: server.playerList.getPlayer(uuid)?.gameProfile?.name
            ?: runCatching { PlayerDataStore[uuid].lastKnownName.also { if (server.playerList.getPlayer(uuid) == null) PlayerDataStore.flush(uuid, evict = true) } }.getOrDefault("?")

    private fun incoming(player: ServerPlayer): MutableMap<UUID, Int> {
        val map = pending.getOrPut(player.uuid) { mutableMapOf() }
        val now = player.server.tickCount
        map.entries.removeIf { it.value < now || player.server.playerList.getPlayer(it.key) == null }
        return map
    }

    private fun clickable(label: String, command: String, color: net.minecraft.ChatFormatting): net.minecraft.network.chat.MutableComponent =
        net.minecraft.network.chat.Component.literal("[$label]").withStyle { it.withColor(color).withBold(true)
            .withClickEvent(net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, command)) }

    /** 카드 교환 신청. 상대가 이미 나에게 신청했으면 바로 교환한다. @return 오류 문구 또는 null */
    fun request(from: ServerPlayer, to: ServerPlayer): String? {
        if (from.uuid == to.uuid) return "자기 자신과는 카드를 교환할 수 없습니다."
        if (UserDatabase.friendSince(from.uuid, to.uuid) != null) return "이미 카드를 교환한 친구입니다."
        if (incoming(from).containsKey(to.uuid)) return accept(from, to.uuid)
        if (UserDatabase.friends(from.uuid).size >= CardRelation.MAX_FRIENDS) return "카드첩이 가득 찼습니다 (최대 ${CardRelation.MAX_FRIENDS}명)."
        if (UserDatabase.friends(to.uuid).size >= CardRelation.MAX_FRIENDS) return "상대의 카드첩이 가득 찼습니다."
        val box = incoming(to)
        if (box.containsKey(from.uuid)) return "이미 교환을 신청했습니다. 상대의 답을 기다려 주세요."
        if (box.size >= 64) return "상대가 받은 신청이 너무 많습니다. 잠시 후 다시 시도하세요."
        box[from.uuid] = from.server.tickCount + REQUEST_TICKS
        val who = name(from.server, from.uuid)
        to.sendSystemMessage(Messages.prefixed("$who 님이 트레이너 카드 교환(친구 신청)을 보냈습니다. ").copy()
            .append(clickable("수락", "/wagyumon card accept ${from.gameProfile.name}", net.minecraft.ChatFormatting.GREEN)).append(" ")
            .append(clickable("거절", "/wagyumon card decline ${from.gameProfile.name}", net.minecraft.ChatFormatting.RED)).append(" ")
            .append(clickable("카드 보기", "/wagyumon card ${from.gameProfile.name}", net.minecraft.ChatFormatting.AQUA)))
        Messages.send(from, "${name(from.server, to.uuid)} 님에게 카드 교환을 신청했습니다. (2분 동안 유효)")
        return null
    }

    /** [player] 가 [fromId] 의 신청을 받아들인다: 양쪽 카드첩에 기록하고 서로의 카드를 보여 준다. */
    fun accept(player: ServerPlayer, fromId: UUID): String? {
        if (incoming(player).remove(fromId) == null) return "받은 교환 신청이 없거나 만료되었습니다."
        val from = player.server.playerList.getPlayer(fromId) ?: return "신청한 플레이어가 접속 중이 아닙니다."
        if (UserDatabase.friends(player.uuid).size >= CardRelation.MAX_FRIENDS || UserDatabase.friends(fromId).size >= CardRelation.MAX_FRIENDS) {
            return "카드첩이 가득 차서 교환할 수 없습니다 (최대 ${CardRelation.MAX_FRIENDS}명)."
        }
        pending[fromId]?.remove(player.uuid)
        UserDatabase.addFriend(player.uuid, fromId, System.currentTimeMillis())
        Messages.send(player, "${name(player.server, fromId)} 님과 트레이너 카드를 교환했습니다! 이제 친구입니다.")
        Messages.send(from, "${name(player.server, player.uuid)} 님과 트레이너 카드를 교환했습니다! 이제 친구입니다.")
        Wagyumon.LOGGER.info("트레이너 카드 교환: {} <-> {}", player.uuid, fromId)
        open(player, fromId)
        open(from, player.uuid)
        return null
    }

    fun decline(player: ServerPlayer, fromId: UUID): String? {
        if (incoming(player).remove(fromId) == null) return "받은 교환 신청이 없거나 만료되었습니다."
        player.server.playerList.getPlayer(fromId)?.let { Messages.send(it, "${name(player.server, player.uuid)} 님이 카드 교환을 거절했습니다.") }
        Messages.send(player, "카드 교환 신청을 거절했습니다.")
        return null
    }

    fun openFriends(player: ServerPlayer): Boolean {
        val server = player.server
        val friends = UserDatabase.friends(player.uuid).mapNotNull { (uuid, since) ->
            val online = server.playerList.getPlayer(uuid)
            if (online == null && !PlayerDataStore.exists(uuid)) return@mapNotNull null
            try {
                val data = if (online != null) PlayerDataStore[online] else PlayerDataStore[uuid]
                val nick = NicknameRegistry.get(uuid)
                CardFriend(uuid, (nick?.name?.takeIf { it.isNotEmpty() } ?: online?.gameProfile?.name ?: data.lastKnownName).take(64),
                    nick?.tag ?: 0, jersey(data), design(data), online != null, since,
                    (online?.let(::skinOf) ?: data.flags[SKIN_KEY]).orEmpty().takeIf { it.length <= CardRelation.MAX_SKIN }.orEmpty())
            } finally {
                if (online == null) PlayerDataStore.flush(uuid, evict = true)
            }
        }
        val requests = incoming(player).keys.map { CardFriendRequest(it, name(server, it).take(64)) }.take(64)
        return WagyumonNetwork.send(player, CardFriendListPayload(friends, requests))
    }

    private fun friendAction(player: ServerPlayer, request: CardFriendActionPayload) {
        if (!ModuleManager.isEnabled(this)) return
        if (throttled(player)) return
        val target = request.target
        val problem = when (request.action) {
            CardFriendActionPayload.REQUEST -> {
                val other = player.server.playerList.getPlayer(target)
                if (other == null) "상대가 접속 중이 아닙니다." else request(player, other)
            }
            CardFriendActionPayload.ACCEPT -> accept(player, target)
            CardFriendActionPayload.DECLINE -> decline(player, target).also { if (it == null) openFriends(player) }
            CardFriendActionPayload.REMOVE -> {
                if (UserDatabase.removeFriend(player.uuid, target)) {
                    Messages.send(player, "${name(player.server, target)} 님의 카드를 카드첩에서 뺐습니다. (상대 카드첩에서도 빠집니다)")
                    openFriends(player); null
                } else "카드첩에 없는 플레이어입니다."
            }
            CardFriendActionPayload.VIEW -> if (target == player.uuid || UserDatabase.friendSince(player.uuid, target) != null ||
                player.server.playerList.getPlayer(target) != null) { if (!open(player, target)) "카드를 불러오지 못했습니다." else null }
                else "카드첩에 있는 친구의 카드만 볼 수 있습니다."
            CardFriendActionPayload.LIST -> { openFriends(player); null }
            else -> null
        }
        if (problem != null) Messages.send(player, "§c$problem")
        else if (request.action == CardFriendActionPayload.REQUEST) open(player, target) // 버튼을 "신청 보냄"으로 바꾼다
    }

    private fun customize(player: ServerPlayer, request: CardCustomizePayload) {
        if (!ModuleManager.isEnabled(this)) return
        if (throttled(player)) { Messages.send(player, "§c잠시 후 다시 저장하세요."); return }
        if (request.jersey !in CardStyle.NO_JERSEY..CardStyle.MAX_JERSEY || request.design !in CardStyle.DESIGNS.indices ||
            request.pose !in CardStyle.POSES.indices || request.partnerSlot !in CardCustomizePayload.PARTNER_KEEP..5 ||
            request.frame !in CardStyle.FRAMES.indices || request.signPos !in CardStyle.SIGN_POSITIONS.indices ||
            request.signColor !in CardStyle.SIGN_COLORS.indices || !CardStyle.validSign(request.signX, request.signY) ||
            !CardStyle.validPartner(request.partnerX, request.partnerY, request.partnerScale)) return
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
            it.flags[CardStyle.FRAME_KEY] = request.frame.toString()
            it.flags[CardStyle.SIGN_POS_KEY] = request.signPos.toString()
            it.flags[CardStyle.SIGN_COLOR_KEY] = request.signColor.toString()
            if (request.signX == CardStyle.AUTO) it.flags.remove(CardStyle.SIGN_XY_KEY)
            else it.flags[CardStyle.SIGN_XY_KEY] = "${request.signX},${request.signY}"
            if (request.partnerX == CardStyle.AUTO && request.partnerScale == 100) it.flags.remove(CardStyle.PARTNER_XY_KEY)
            else it.flags[CardStyle.PARTNER_XY_KEY] = "${request.partnerX},${request.partnerY},${request.partnerScale}"
            if (request.band) it.flags.remove(CardStyle.BAND_KEY) else it.flags[CardStyle.BAND_KEY] = "off"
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

    private fun friendCommand(name: String, action: (ServerPlayer, ServerPlayer) -> String?) = Commands.literal(name)
        .then(Commands.argument("target", EntityArgument.player()).executes { ctx ->
            val player = ctx.source.playerOrException
            if (!ModuleManager.isEnabled(this)) { Messages.error(ctx.source, "trainer_card 모듈이 비활성화되어 있습니다."); return@executes 0 }
            val problem = action(player, EntityArgument.getPlayer(ctx, "target"))
            if (problem != null) { Messages.error(ctx.source, problem); 0 } else 1
        })

    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("card")
            .executes { ctx -> show(ctx.source, ctx.source.playerOrException) }
            .then(Commands.argument("player", EntityArgument.player())
                .executes { ctx -> show(ctx.source, EntityArgument.getPlayer(ctx, "player")) })
            .then(Commands.literal("friends").executes { ctx ->
                val player = ctx.source.playerOrException
                if (!ModuleManager.isEnabled(this)) { Messages.error(ctx.source, "trainer_card 모듈이 비활성화되어 있습니다."); 0 }
                else if (openFriends(player)) 1 else { Messages.error(ctx.source, "카드첩을 보려면 클라이언트를 업데이트하세요."); 0 }
            })
            .then(friendCommand("exchange") { player, target -> request(player, target) })
            .then(friendCommand("accept") { player, target -> accept(player, target.uuid) })
            .then(friendCommand("decline") { player, target -> decline(player, target.uuid) })
            .then(Commands.literal("halloffame").requires(Permissions::isAdmin)
                .then(Commands.argument("target", EntityArgument.player())
                    .executes { ctx ->
                        val target = EntityArgument.getPlayer(ctx, "target")
                        val first = enterHallOfFame(target)
                        Messages.success(ctx.source, "${com.wagyumon.feature.nickname.NicknameModule.label(target)} 님을 전당에 등록했습니다." + if (first) " (첫 등록)" else "")
                        1
                    }
                    .then(Commands.literal("clear").executes { ctx ->
                        val target = EntityArgument.getPlayer(ctx, "target")
                        PlayerDataStore.edit(target) { it.stats.remove(StatKeys.HALL_OF_FAME_FIRST); it.stats.remove(StatKeys.HALL_OF_FAME_COUNT) }
                        Messages.success(ctx.source, "${com.wagyumon.feature.nickname.NicknameModule.label(target)} 님의 전당 기록을 지웠습니다.")
                        1
                    }))))
    }
}
