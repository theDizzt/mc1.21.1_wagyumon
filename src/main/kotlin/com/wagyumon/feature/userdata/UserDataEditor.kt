package com.wagyumon.feature.userdata

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.Messages
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.data.PlayerDataStore
import com.wagyumon.core.data.UserDatabase
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.nickname.NicknameModule
import com.wagyumon.feature.nickname.NicknameRegistry
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import java.util.UUID

/**
 * /wm userdata [플레이어] : 유저 데이터(통계·플래그·닉네임#태그) 편집 화면 (OP, 오프라인 유저 포함).
 * 모든 요청은 서버 스레드에서 처리하고, 패킷마다 권한을 다시 확인한다.
 */
object UserDataEditor {
    private val KEY_PATTERN = Regex("[A-Za-z0-9_.:/-]+")

    fun register() {
        WagyumonNetwork.s2c(UserDataOpenPayload.TYPE, UserDataOpenPayload.CODEC)
        WagyumonNetwork.s2c(UserDataDetailPayload.TYPE, UserDataDetailPayload.CODEC)
        WagyumonNetwork.c2s(UserDataSelectPayload.TYPE, UserDataSelectPayload.CODEC) { payload, admin ->
            if (isAdmin(admin)) sendDetail(admin, payload.uuid, "", false)
        }
        WagyumonNetwork.c2s(UserDataApplyPayload.TYPE, UserDataApplyPayload.CODEC) { payload, admin ->
            if (isAdmin(admin)) apply(admin, payload)
        }
    }

    fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("userdata").requires(Permissions::isAdmin)
            .executes { open(it.source, null) }
            .then(Commands.argument("player", StringArgumentType.greedyString())
                .suggests { ctx, builder ->
                    ctx.source.server.playerList.players.forEach {
                        if (it.gameProfile.name.lowercase().startsWith(builder.remainingLowerCase)) builder.suggest(it.gameProfile.name)
                    }
                    builder.buildFuture()
                }
                .executes { open(it.source, StringArgumentType.getString(it, "player")) }))
    }

    private fun isAdmin(player: ServerPlayer): Boolean {
        if (Permissions.isAdmin(player.createCommandSourceStack())) return true
        Wagyumon.LOGGER.warn("[유저 데이터] 권한 없는 요청을 무시했습니다: {}", player.gameProfile.name)
        return false
    }

    private fun open(source: CommandSourceStack, query: String?): Int {
        val admin = source.player ?: run { Messages.error(source, "편집기는 게임 안에서만 열 수 있습니다."); return 0 }
        return try {
            val players = players(source.server)
            val select = query?.trim()?.takeIf { it.isNotEmpty() }?.let { q ->
                players.firstOrNull { it.name.equals(q, true) } ?: players.firstOrNull { it.nickname.equals(q, true) }
                    ?: players.firstOrNull { it.nickname.substringBefore('#').equals(q, true) }
                    ?: runCatching { UUID.fromString(q) }.getOrNull()?.let { id -> players.firstOrNull { it.uuid == id } }
                    ?: run { Messages.error(source, "'$q' 유저를 찾지 못했습니다."); return 0 }
            }
            if (!WagyumonNetwork.send(admin, UserDataOpenPayload(players, select?.uuid))) {
                Messages.error(source, "편집 화면을 열 수 없습니다. 클라이언트에 Wagyumon 이 설치되어 있는지 확인하세요.")
                return 0
            }
            1
        } catch (e: Exception) {
            Wagyumon.LOGGER.error("[유저 데이터] 목록을 읽지 못했습니다", e)
            Messages.error(source, "유저 목록을 읽지 못했습니다. 서버 로그를 확인하세요.")
            0
        }
    }

    /** DB 에 기록이 있는 유저 + 아직 저장 전인 접속자. 접속자 먼저, 그다음 최근 접속 순. */
    private fun players(server: MinecraftServer): List<UserDataPlayer> {
        runCatching { NicknameRegistry.load(server) }
        val online = server.playerList.players.associateBy { it.uuid }
        val rows = UserDatabase.playerRows().associateBy { it.uuid }
        return (rows.keys + online.keys).map { uuid ->
            val player = online[uuid]
            UserDataPlayer(
                uuid = uuid,
                name = (player?.gameProfile?.name ?: rows[uuid]?.name.orEmpty()).take(UserDataLimits.NAME),
                nickname = NicknameRegistry.get(uuid)?.takeIf { it.name.isNotEmpty() }?.display().orEmpty().take(UserDataLimits.NAME),
                online = player != null,
                lastSeen = rows[uuid]?.lastSeen ?: 0L,
            )
        }.sortedWith(compareByDescending<UserDataPlayer> { it.online }.thenByDescending { it.lastSeen })
            .take(UserDataLimits.MAX_PLAYERS)
    }

    private fun sendDetail(admin: ServerPlayer, uuid: UUID, message: String, error: Boolean) {
        val server = admin.serverLevel().server
        val online = server.playerList.getPlayer(uuid)
        if (online == null && !PlayerDataStore.exists(uuid)) {
            Messages.error(admin.createCommandSourceStack(), "기록이 없는 유저입니다.")
            return
        }
        try {
            val data = if (online != null) PlayerDataStore[online] else PlayerDataStore[uuid]
            runCatching { NicknameRegistry.load(server) }
            val nick = NicknameRegistry.get(uuid)
            var note = message
            val stats = data.stats.entries.map { it.key.take(UserDataLimits.KEY) to it.value }
            val flags = data.flags.entries.map { it.key.take(UserDataLimits.KEY) to it.value.take(UserDataLimits.VALUE) }
            if (stats.size > UserDataLimits.MAX_ENTRIES || flags.size > UserDataLimits.MAX_ENTRIES) {
                note = (note + " (항목이 너무 많아 앞의 ${UserDataLimits.MAX_ENTRIES}개만 표시)").trim()
            }
            val readOnly = PlayerDataStore.isReadOnly(uuid)
            if (readOnly && note.isEmpty()) note = "더 새로운 모드 버전으로 저장된 기록이라 수정할 수 없습니다."
            WagyumonNetwork.send(admin, UserDataDetailPayload(
                uuid = uuid,
                name = (online?.gameProfile?.name ?: data.lastKnownName).take(UserDataLimits.NAME),
                online = online != null,
                readOnly = readOnly,
                firstJoin = data.firstJoin,
                lastSeen = data.lastSeen,
                journeyStart = data.journeyStart,
                nickname = nick?.name.orEmpty(),
                tag = nick?.tag ?: 0,
                stats = stats.take(UserDataLimits.MAX_ENTRIES),
                flags = flags.take(UserDataLimits.MAX_ENTRIES),
                message = note.take(UserDataLimits.MESSAGE),
                error = error || readOnly,
                money = com.wagyumon.feature.economy.Money.balance(uuid),
            ))
        } finally {
            // 오프라인 유저는 열람만 해도 캐시에 올라오므로 바로 내린다.
            if (online == null) PlayerDataStore.flush(uuid, evict = true)
        }
    }

    private fun apply(admin: ServerPlayer, payload: UserDataApplyPayload) {
        val server = admin.serverLevel().server
        val uuid = payload.uuid
        val online = server.playerList.getPlayer(uuid)
        val fail = { text: String -> sendDetail(admin, uuid, text, true) }
        if (online == null && !PlayerDataStore.exists(uuid)) { Messages.error(admin.createCommandSourceStack(), "기록이 없는 유저입니다."); return }
        val data = if (online != null) PlayerDataStore[online] else PlayerDataStore[uuid]
        if (PlayerDataStore.isReadOnly(uuid)) { fail("더 새로운 모드 버전으로 저장된 기록이라 수정할 수 없습니다."); return }

        // 새로 만드는 키만 형식을 검사한다 (이미 있는 키는 그대로 고치거나 지울 수 있게).
        val badKey = payload.stats.filter { it.value != null && it.key !in data.stats }.map { it.key }
            .plus(payload.flags.filter { it.value != null && it.key !in data.flags }.map { it.key })
            .firstOrNull { !KEY_PATTERN.matches(it) }
        if (badKey != null) { fail("새 키 '$badKey' 는 영문·숫자·_ . : / - 만 쓸 수 있습니다."); return }

        val journey = payload.journeyStart
        if (journey != null && journey != 0L && journey !in JOURNEY_MIN..System.currentTimeMillis() + 86_400_000L) {
            fail("여행 시작 날짜가 올바르지 않습니다. (2020년 이후, 미래 불가)"); return
        }

        val money = payload.money
        if (money != null && money !in 0..com.wagyumon.feature.economy.MoneyRules.MAX) { fail("포켓달러는 0~999,999,999P 입니다."); return }
        // 포켓달러 먼저: 편집하는 동안 잔액이 바뀌었으면(보상·구매 등) 아무것도 바꾸지 않는다.
        var moneyNote = ""
        if (money != null) {
            if (!com.wagyumon.feature.economy.Money.set(uuid, money, "admin:${admin.gameProfile.name}:userdata", expected = payload.moneyBase)) {
                fail("편집하는 동안 포켓달러 잔액이 바뀌었습니다. 다시 불러온 값을 확인하고 저장하세요."); return
            }
            moneyNote = " 포켓달러: ${com.wagyumon.feature.economy.MoneyRules.format(money)}."
        }

        // 닉네임 먼저: 실패하면 통계·플래그도 바꾸지 않는다.
        var nicknameNote = ""
        if (payload.nickname != null) {
            try {
                NicknameRegistry.load(server)
                val current = NicknameRegistry.get(uuid)
                if (payload.nickname.isEmpty()) {
                    if (!current?.name.isNullOrEmpty()) { NicknameRegistry.clear(uuid); nicknameNote = " 닉네임 해제." }
                } else {
                    val entry = if (payload.tag == 0) NicknameRegistry.assign(uuid, payload.nickname)
                    else NicknameRegistry.set(uuid, payload.nickname, payload.tag)
                    if (entry != current) nicknameNote = " 닉네임: ${entry.display()}."
                    if (journey == null && data.journeyStart <= 0L) { data.journeyStart = System.currentTimeMillis(); PlayerDataStore.markDirty(uuid) }
                }
                online?.let(NicknameModule::refresh)
            } catch (e: IllegalArgumentException) {
                fail(e.message.orEmpty()); return
            } catch (e: Exception) {
                Wagyumon.LOGGER.error("[유저 데이터] 닉네임 저장 실패: {}", uuid, e)
                fail("닉네임을 저장하지 못했습니다. 서버 로그를 확인하세요."); return
            }
        }

        payload.stats.forEach { op -> if (op.value == null) data.stats.remove(op.key) else data.stats[op.key] = op.value }
        payload.flags.forEach { op -> if (op.value == null) data.flags.remove(op.key) else data.flags[op.key] = op.value }
        if (journey != null) data.journeyStart = journey
        val changed = payload.stats.size + payload.flags.size + (if (journey != null) 1 else 0) + (if (money != null) 1 else 0)
        if (changed > 0) PlayerDataStore.markDirty(uuid)
        // 오프라인이면 저장 후 캐시에서 내린다. 실패하면 캐시에 남아 주기 저장 때 다시 시도된다.
        val saved = PlayerDataStore.flush(uuid, evict = online == null)

        Wagyumon.LOGGER.info("[유저 데이터] {} 가 {}({}) 의 기록을 수정: 통계 [{}] 플래그 [{}]{}", admin.gameProfile.name,
            data.lastKnownName, uuid, payload.stats.joinToString { "${it.key}=${it.value ?: "삭제"}" },
            payload.flags.joinToString { "${it.key}=${it.value ?: "삭제"}" }, nicknameNote + moneyNote + (journey?.let { " 여행 시작=$it" } ?: ""))
        // 목록(닉네임 표시)을 먼저 갱신하고, 그다음 상세를 보낸다.
        if (nicknameNote.isNotEmpty()) WagyumonNetwork.send(admin, UserDataOpenPayload(players(server), uuid))
        if (saved) sendDetail(admin, uuid, "저장했습니다. (항목 ${changed}개)$nicknameNote$moneyNote", false)
        else fail("DB 저장에 실패했습니다. 잠시 후 자동으로 다시 저장합니다.")
    }

    /** 2020-01-01T00:00Z */
    private const val JOURNEY_MIN = 1_577_836_800_000L
}
