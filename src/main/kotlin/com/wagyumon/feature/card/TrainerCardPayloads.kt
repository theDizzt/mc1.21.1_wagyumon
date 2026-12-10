package com.wagyumon.feature.card

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.util.UUID

/** 서명 비트맵 크기. 한 줄씩 왼쪽부터, 1비트 = 1픽셀(1: 잉크). */
object CardSignature {
    const val WIDTH = 192
    const val HEIGHT = 72
    const val BYTES = WIDTH * HEIGHT / 8

    fun get(bits: ByteArray, x: Int, y: Int): Boolean {
        if (x !in 0 until WIDTH || y !in 0 until HEIGHT) return false
        val i = y * WIDTH + x
        return bits[i shr 3].toInt() and (1 shl (i and 7)) != 0
    }

    fun set(bits: ByteArray, x: Int, y: Int, ink: Boolean) {
        if (x !in 0 until WIDTH || y !in 0 until HEIGHT) return
        val i = y * WIDTH + x
        val mask = 1 shl (i and 7)
        bits[i shr 3] = (if (ink) bits[i shr 3].toInt() or mask else bits[i shr 3].toInt() and mask.inv()).toByte()
    }

    fun blank(bits: ByteArray) = bits.all { it.toInt() == 0 }
}

/**
 * 카드 심볼(개발자·기여자). 관리자가 유저 데이터 편집기에서 플래그 [KEY] 로 정한다.
 * 번호: 0 없음, 1 개발자, 2 기여자.
 */
object CardRole {
    const val KEY = "card.role"
    const val NONE = 0
    const val DEVELOPER = 1
    const val CONTRIBUTOR = 2
    /** 플래그 값, 번호 순서. */
    val VALUES = listOf("", "developer", "contributor")
    val LABELS = listOf("없음", "개발자", "기여자")

    fun of(flag: String?): Int = VALUES.indexOf(flag?.trim()?.lowercase().orEmpty()).coerceAtLeast(NONE)
    fun next(value: String): String = VALUES[(of(value) + 1) % VALUES.size]
    fun label(value: String): String = LABELS[of(value)]
}

/** 카드 꾸미기 선택지. 이름 순서 = 저장 번호. */
object CardStyle {
    val DESIGNS = listOf("스카이", "선셋", "포레스트", "미드나잇", "체리", "볼트", "모노")
    val POSES = listOf("기본", "손 흔들기", "만세", "볼 던지기", "가리키기", "허리에 손", "갸웃")
    const val MAX_JERSEY = 999
    const val NO_JERSEY = -1
    /** 저장된 파트너 사진: "종ID|aspect,aspect" */
    const val PARTNER_KEY = "card.partner"
    const val JERSEY_KEY = "card.jersey"
    const val DESIGN_KEY = "card.design"
    const val POSE_KEY = "card.pose"
}

/** 카드 뒷면 배지 칸 하나. */
data class CardBadge(val icon: String, val color: Int, val owned: Boolean)

/**
 * 서버 → 클라: 트레이너 카드 내용.
 * 값이 -1 이면 읽지 못한 기록(도감), 0 인 날짜는 아직 없음.
 */
data class TrainerCardPayload(
    val owner: UUID,
    val name: String,
    val tag: Int,
    val money: Long,
    val badgesEarned: Int,
    val badges: List<CardBadge>,
    val dexOwned: Int,
    val dexSeen: Int,
    val playSeconds: Long,
    val journeyStart: Long,
    val hallOfFame: Long,
    val linkWins: Long,
    val linkLosses: Long,
    val trades: Long,
    /** 빈 배열 = 서명 없음, 아니면 [CardSignature.BYTES] 바이트. */
    val signature: ByteArray,
    /** 보는 사람이 카드 주인이면 서명을 고칠 수 있다. */
    val editable: Boolean,
    /** 저지 넘버 0~999, [CardStyle.NO_JERSEY] = 아직 정하지 않음. */
    val jersey: Int = CardStyle.NO_JERSEY,
    val design: Int = 0,
    val pose: Int = 0,
    /** 파트너 포켓몬 종 ID (빈칸 = 혼자 찍은 사진). */
    val partnerSpecies: String = "",
    val partnerAspects: List<String> = emptyList(),
    /** 보는 사람과의 관계 ([CardRelation]). */
    val relation: Int = CardRelation.SELF,
    /** 친구가 된(카드를 교환한) 시각, 친구가 아니면 0. */
    val friendSince: Long = 0,
    /** 스킨 textures 속성 값 (오프라인 친구 카드용, 없으면 빈칸). */
    val skin: String = "",
    /** [CardRole] 번호 */
    val role: Int = CardRole.NONE,
) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        const val MAX_BADGES = 16
        val TYPE = WagyumonNetwork.type<TrainerCardPayload>("trainer_card")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerCardPayload> {
            override fun encode(b: RegistryFriendlyByteBuf, v: TrainerCardPayload) {
                require(v.badges.size <= MAX_BADGES && (v.signature.isEmpty() || v.signature.size == CardSignature.BYTES))
                b.writeUUID(v.owner); b.writeUtf(v.name, 64); b.writeVarInt(v.tag); b.writeVarLong(v.money)
                b.writeVarInt(v.badgesEarned); b.writeVarInt(v.badges.size)
                v.badges.forEach { b.writeUtf(it.icon, 128); b.writeInt(it.color); b.writeBoolean(it.owned) }
                b.writeInt(v.dexOwned); b.writeInt(v.dexSeen); b.writeVarLong(v.playSeconds)
                b.writeLong(v.journeyStart); b.writeLong(v.hallOfFame)
                b.writeVarLong(v.linkWins); b.writeVarLong(v.linkLosses); b.writeVarLong(v.trades)
                b.writeByteArray(v.signature); b.writeBoolean(v.editable)
                b.writeVarInt(v.jersey + 1); b.writeVarInt(v.design); b.writeVarInt(v.pose)
                b.writeUtf(v.partnerSpecies, 128); b.writeVarInt(v.partnerAspects.size); v.partnerAspects.forEach { b.writeUtf(it, 64) }
                b.writeVarInt(v.relation); b.writeLong(v.friendSince); b.writeUtf(v.skin, CardRelation.MAX_SKIN)
                b.writeVarInt(v.role)
            }
            override fun decode(b: RegistryFriendlyByteBuf): TrainerCardPayload {
                val owner = b.readUUID(); val name = b.readUtf(64); val tag = b.readVarInt(); val money = b.readVarLong()
                val earned = b.readVarInt(); val size = b.readVarInt()
                require(size in 0..MAX_BADGES)
                val badges = List(size) { CardBadge(b.readUtf(128), b.readInt(), b.readBoolean()) }
                val dexOwned = b.readInt(); val dexSeen = b.readInt(); val play = b.readVarLong()
                val journey = b.readLong(); val hall = b.readLong()
                val wins = b.readVarLong(); val losses = b.readVarLong(); val trades = b.readVarLong()
                val signature = b.readByteArray(CardSignature.BYTES)
                require(signature.isEmpty() || signature.size == CardSignature.BYTES)
                val editable = b.readBoolean()
                val jersey = b.readVarInt() - 1; val design = b.readVarInt(); val pose = b.readVarInt()
                val species = b.readUtf(128); val aspectCount = b.readVarInt()
                require(aspectCount in 0..32)
                val aspects = List(aspectCount) { b.readUtf(64) }
                val relation = b.readVarInt(); val since = b.readLong(); val skin = b.readUtf(CardRelation.MAX_SKIN)
                return TrainerCardPayload(owner, name, tag, money, earned, badges, dexOwned, dexSeen, play, journey, hall,
                    wins, losses, trades, signature, editable, jersey, design, pose, species, aspects, relation, since, skin,
                    b.readVarInt().coerceIn(CardRole.NONE, CardRole.CONTRIBUTOR))
            }
        }
    }
}

/** 클라 → 서버: 내 서명 저장. 빈 배열이면 지운다. */
data class CardSignaturePayload(val signature: ByteArray) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<CardSignaturePayload>("trainer_card_signature")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, CardSignaturePayload> {
            override fun encode(b: RegistryFriendlyByteBuf, v: CardSignaturePayload) { b.writeByteArray(v.signature) }
            override fun decode(b: RegistryFriendlyByteBuf) = CardSignaturePayload(b.readByteArray(CardSignature.BYTES))
        }
    }
}

/**
 * 클라 → 서버: 카드 꾸미기 저장.
 * partnerSlot: 파티 칸 0~5 = 그 포켓몬과 사진, [PARTNER_NONE] = 혼자, [PARTNER_KEEP] = 그대로.
 */
data class CardCustomizePayload(val jersey: Int, val design: Int, val pose: Int, val partnerSlot: Int) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        const val PARTNER_NONE = -1
        const val PARTNER_KEEP = -2
        val TYPE = WagyumonNetwork.type<CardCustomizePayload>("trainer_card_customize")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, CardCustomizePayload> {
            override fun encode(b: RegistryFriendlyByteBuf, v: CardCustomizePayload) {
                b.writeVarInt(v.jersey + 1); b.writeVarInt(v.design); b.writeVarInt(v.pose); b.writeVarInt(v.partnerSlot + 2)
            }
            override fun decode(b: RegistryFriendlyByteBuf) =
                CardCustomizePayload(b.readVarInt() - 1, b.readVarInt(), b.readVarInt(), b.readVarInt() - 2)
        }
    }
}

/** 카드 주인과 보는 사람의 관계. */
object CardRelation {
    const val SELF = 0
    const val STRANGER = 1
    const val FRIEND = 2
    /** 내가 교환을 신청해 두었다. */
    const val SENT = 3
    /** 상대가 나에게 교환을 신청했다. */
    const val RECEIVED = 4
    const val MAX_FRIENDS = 100
    const val MAX_SKIN = 1024
}

/** 클라 → 서버: 카드 교환(친구) 동작. [LIST] 는 target 을 쓰지 않는다. */
data class CardFriendActionPayload(val action: Int, val target: UUID) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        const val REQUEST = 0
        const val ACCEPT = 1
        const val DECLINE = 2
        const val REMOVE = 3
        const val VIEW = 4
        const val LIST = 5
        val TYPE = WagyumonNetwork.type<CardFriendActionPayload>("trainer_card_friend")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, CardFriendActionPayload> {
            override fun encode(b: RegistryFriendlyByteBuf, v: CardFriendActionPayload) { b.writeVarInt(v.action); b.writeUUID(v.target) }
            override fun decode(b: RegistryFriendlyByteBuf) = CardFriendActionPayload(b.readVarInt(), b.readUUID())
        }
    }
}

data class CardFriend(val uuid: UUID, val name: String, val tag: Int, val jersey: Int, val design: Int, val online: Boolean, val since: Long)
data class CardFriendRequest(val uuid: UUID, val name: String)

/** 서버 → 클라: 카드첩 (교환한 카드 = 친구 목록, 받은 교환 신청). */
data class CardFriendListPayload(val friends: List<CardFriend>, val incoming: List<CardFriendRequest>) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<CardFriendListPayload>("trainer_card_friends")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, CardFriendListPayload> {
            override fun encode(b: RegistryFriendlyByteBuf, v: CardFriendListPayload) {
                require(v.friends.size <= CardRelation.MAX_FRIENDS && v.incoming.size <= 64)
                b.writeVarInt(v.friends.size)
                v.friends.forEach {
                    b.writeUUID(it.uuid); b.writeUtf(it.name, 64); b.writeVarInt(it.tag); b.writeVarInt(it.jersey + 1)
                    b.writeVarInt(it.design); b.writeBoolean(it.online); b.writeLong(it.since)
                }
                b.writeVarInt(v.incoming.size)
                v.incoming.forEach { b.writeUUID(it.uuid); b.writeUtf(it.name, 64) }
            }
            override fun decode(b: RegistryFriendlyByteBuf): CardFriendListPayload {
                val count = b.readVarInt(); require(count in 0..CardRelation.MAX_FRIENDS)
                val friends = List(count) {
                    CardFriend(b.readUUID(), b.readUtf(64), b.readVarInt(), b.readVarInt() - 1, b.readVarInt(), b.readBoolean(), b.readLong())
                }
                val requests = b.readVarInt(); require(requests in 0..64)
                return CardFriendListPayload(friends, List(requests) { CardFriendRequest(b.readUUID(), b.readUtf(64)) })
            }
        }
    }
}
