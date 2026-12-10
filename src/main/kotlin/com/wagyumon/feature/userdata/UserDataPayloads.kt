package com.wagyumon.feature.userdata

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.util.UUID

/** 유저 데이터 편집기 패킷. 클라 → 서버 패킷은 요청일 뿐이고 서버가 권한·값을 다시 검사한다. */
object UserDataLimits {
    const val MAX_PLAYERS = 5000
    const val MAX_ENTRIES = 4096
    const val MAX_OPS = 512
    const val KEY = 128
    const val VALUE = 1024
    const val NAME = 64
    const val MESSAGE = 512
}

data class UserDataPlayer(val uuid: UUID, val name: String, val nickname: String, val online: Boolean, val lastSeen: Long)

/** 서버 → 클라: 편집기 열기 (유저 목록, 처음 선택할 유저). */
data class UserDataOpenPayload(val players: List<UserDataPlayer>, val select: UUID?) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<UserDataOpenPayload>("userdata_open")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, UserDataOpenPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): UserDataOpenPayload {
                val count = buf.readVarInt()
                require(count in 0..UserDataLimits.MAX_PLAYERS)
                val players = List(count) {
                    UserDataPlayer(buf.readUUID(), buf.readUtf(UserDataLimits.NAME), buf.readUtf(UserDataLimits.NAME), buf.readBoolean(), buf.readLong())
                }
                val select = if (buf.readBoolean()) buf.readUUID() else null
                return UserDataOpenPayload(players, select)
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: UserDataOpenPayload) {
                buf.writeVarInt(value.players.size)
                value.players.forEach {
                    buf.writeUUID(it.uuid); buf.writeUtf(it.name, UserDataLimits.NAME); buf.writeUtf(it.nickname, UserDataLimits.NAME)
                    buf.writeBoolean(it.online); buf.writeLong(it.lastSeen)
                }
                buf.writeBoolean(value.select != null)
                value.select?.let(buf::writeUUID)
            }
        }
    }
}

/** 클라 → 서버: 이 유저의 기록을 보여 달라. */
data class UserDataSelectPayload(val uuid: UUID) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<UserDataSelectPayload>("userdata_select")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, UserDataSelectPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = UserDataSelectPayload(buf.readUUID())
            override fun encode(buf: RegistryFriendlyByteBuf, value: UserDataSelectPayload) { buf.writeUUID(value.uuid) }
        }
    }
}

/** 서버 → 클라: 선택한 유저의 현재 기록. tag 0 = 태그 없음. */
data class UserDataDetailPayload(
    val uuid: UUID,
    val name: String,
    val online: Boolean,
    val readOnly: Boolean,
    val firstJoin: Long,
    val lastSeen: Long,
    val journeyStart: Long,
    val nickname: String,
    val tag: Int,
    val stats: List<Pair<String, Long>>,
    val flags: List<Pair<String, String>>,
    val message: String,
    val error: Boolean,
    /** 포켓달러 잔액 (money 테이블). */
    val money: Long = 0,
) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<UserDataDetailPayload>("userdata_detail")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, UserDataDetailPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): UserDataDetailPayload {
                val uuid = buf.readUUID(); val name = buf.readUtf(UserDataLimits.NAME)
                val online = buf.readBoolean(); val readOnly = buf.readBoolean()
                val firstJoin = buf.readLong(); val lastSeen = buf.readLong(); val journeyStart = buf.readLong()
                val nickname = buf.readUtf(UserDataLimits.NAME); val tag = buf.readVarInt()
                val statCount = buf.readVarInt(); require(statCount in 0..UserDataLimits.MAX_ENTRIES)
                val stats = List(statCount) { buf.readUtf(UserDataLimits.KEY) to buf.readLong() }
                val flagCount = buf.readVarInt(); require(flagCount in 0..UserDataLimits.MAX_ENTRIES)
                val flags = List(flagCount) { buf.readUtf(UserDataLimits.KEY) to buf.readUtf(UserDataLimits.VALUE) }
                return UserDataDetailPayload(uuid, name, online, readOnly, firstJoin, lastSeen, journeyStart, nickname, tag, stats, flags,
                    buf.readUtf(UserDataLimits.MESSAGE), buf.readBoolean(), buf.readVarLong())
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: UserDataDetailPayload) {
                buf.writeUUID(value.uuid); buf.writeUtf(value.name, UserDataLimits.NAME)
                buf.writeBoolean(value.online); buf.writeBoolean(value.readOnly)
                buf.writeLong(value.firstJoin); buf.writeLong(value.lastSeen); buf.writeLong(value.journeyStart)
                buf.writeUtf(value.nickname, UserDataLimits.NAME); buf.writeVarInt(value.tag)
                buf.writeVarInt(value.stats.size); value.stats.forEach { buf.writeUtf(it.first, UserDataLimits.KEY); buf.writeLong(it.second) }
                buf.writeVarInt(value.flags.size); value.flags.forEach { buf.writeUtf(it.first, UserDataLimits.KEY); buf.writeUtf(it.second, UserDataLimits.VALUE) }
                buf.writeUtf(value.message, UserDataLimits.MESSAGE); buf.writeBoolean(value.error)
                buf.writeVarLong(value.money)
            }
        }
    }
}

/** 값이 null 이면 그 키를 지운다. */
data class UserDataStatOp(val key: String, val value: Long?)
data class UserDataFlagOp(val key: String, val value: String?)

/**
 * 클라 → 서버: 바뀐 항목만 보낸다. 통째로 덮어쓰지 않아야 편집 중에 오른 값(플레이 시간 등)이 지워지지 않는다.
 * nickname 이 null 이면 닉네임은 건드리지 않는다. 빈 문자열이면 해제, tag 0 이면 자동 배정.
 */
data class UserDataApplyPayload(
    val uuid: UUID,
    val stats: List<UserDataStatOp>,
    val flags: List<UserDataFlagOp>,
    val nickname: String?,
    val tag: Int,
    /** null = 그대로, 0 = 지움(시작 전), 그 외 = epoch 밀리초 */
    val journeyStart: Long? = null,
    /** null = 그대로. 바꿀 때는 [moneyBase](편집기가 받은 잔액)와 현재 잔액이 같을 때만 적용한다. */
    val money: Long? = null,
    val moneyBase: Long = 0,
) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<UserDataApplyPayload>("userdata_apply")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, UserDataApplyPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): UserDataApplyPayload {
                val uuid = buf.readUUID()
                val statCount = buf.readVarInt(); require(statCount in 0..UserDataLimits.MAX_OPS)
                val stats = List(statCount) { UserDataStatOp(buf.readUtf(UserDataLimits.KEY), if (buf.readBoolean()) buf.readLong() else null) }
                val flagCount = buf.readVarInt(); require(flagCount in 0..UserDataLimits.MAX_OPS)
                val flags = List(flagCount) { UserDataFlagOp(buf.readUtf(UserDataLimits.KEY), if (buf.readBoolean()) buf.readUtf(UserDataLimits.VALUE) else null) }
                val nickname = if (buf.readBoolean()) buf.readUtf(UserDataLimits.NAME) else null
                val tag = buf.readVarInt()
                val journey = if (buf.readBoolean()) buf.readLong() else null
                val money = if (buf.readBoolean()) buf.readVarLong() else null
                return UserDataApplyPayload(uuid, stats, flags, nickname, tag, journey, money, buf.readVarLong())
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: UserDataApplyPayload) {
                buf.writeUUID(value.uuid)
                buf.writeVarInt(value.stats.size)
                value.stats.forEach { buf.writeUtf(it.key, UserDataLimits.KEY); buf.writeBoolean(it.value != null); it.value?.let(buf::writeLong) }
                buf.writeVarInt(value.flags.size)
                value.flags.forEach { buf.writeUtf(it.key, UserDataLimits.KEY); buf.writeBoolean(it.value != null); it.value?.let { v -> buf.writeUtf(v, UserDataLimits.VALUE) } }
                buf.writeBoolean(value.nickname != null)
                value.nickname?.let { buf.writeUtf(it, UserDataLimits.NAME) }
                buf.writeVarInt(value.tag)
                buf.writeBoolean(value.journeyStart != null)
                value.journeyStart?.let(buf::writeLong)
                buf.writeBoolean(value.money != null)
                value.money?.let(buf::writeVarLong)
                buf.writeVarLong(value.moneyBase)
            }
        }
    }
}
