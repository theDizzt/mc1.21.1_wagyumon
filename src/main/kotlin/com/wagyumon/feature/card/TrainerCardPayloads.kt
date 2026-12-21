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
    /** (분류, 이름). 번호 = 저장값이므로 새 디자인은 뒤에만 붙인다. 그리는 방법은 클라이언트 CardArt. */
    val DESIGN_LIST: List<Pair<String, String>> =
        listOf("스카이", "선셋", "포레스트", "미드나잇", "체리", "볼트", "모노").map { "패턴" to it } +
        listOf("포켓몬센터", "프렌들리숍", "체육관", "배틀타워", "연구소", "스타디움").map { "시설물" to it } +
        listOf("숲", "바다", "구름 하늘", "노을", "설원", "사막", "별밤", "동굴", "벚꽃").map { "자연" to it } +
        listOf("그린", "블루", "마젠타").map { "크로마키" to it } +
        listOf("흰색", "검정").map { "단색" to it } +
        TYPES.map { "타입" to it } +
        listOf("황금 들판", "달빛 항구", "오로라 호수", "프리즘 야경").map { "회화 여행" to it }
    val DESIGNS: List<String> get() = DESIGN_LIST.map { it.second }
    val DESIGN_GROUPS: List<String> get() = DESIGN_LIST.map { it.first }.distinct()
    /** 타입 배경 순서 (클라이언트 색 목록과 같은 순서). */
    val TYPES get() = listOf("노말", "불꽃", "물", "풀", "전기", "얼음", "격투", "독", "땅", "비행", "에스퍼", "벌레", "바위", "고스트", "드래곤", "악", "강철", "페어리")

    val FRAMES = listOf("없음", "골드", "실버", "홀로그램", "네온", "별 장식", "몬스터볼", "클래식 블랙", "로즈 골드", "비취", "필름", "별빛 유리")
    val SIGN_POSITIONS = listOf("오른쪽 가운데", "오른쪽 위", "왼쪽 위", "왼쪽 가운데", "가운데", "가운데 위")
    /** 서명 잉크 (이름, RGB) */
    val SIGN_COLORS = listOf("짙은 보라" to 0x2A0B3D, "검정" to 0x141414, "흰색" to 0xFFFFFF, "금색" to 0xE8B83A,
        "빨강" to 0xD23A3A, "파랑" to 0x2D5BD8, "은색" to 0xC9CED6, "분홍" to 0xF06AA8,
        "민트" to 0x52EDBE, "라벤더" to 0xC4A2FF, "살구" to 0xFFAB73, "청록" to 0x008C99)
    const val FRAME_KEY = "card.frame"
    const val SIGN_POS_KEY = "card.sign_pos"
    const val SIGN_COLOR_KEY = "card.sign_color"
    /** 드래그로 직접 옮긴 서명 자리 "x,y" (없으면 [SIGN_POSITIONS] 프리셋). */
    const val SIGN_XY_KEY = "card.sign_xy"
    /** 드래그로 옮긴 파트너 자리·크기 "x,발y,크기%" (없으면 기본 자리, 100%). */
    const val PARTNER_XY_KEY = "card.partner_xy"
    /** 등번호·이름 뒤 아래 띠를 숨겼으면 "off" (없으면 보임). */
    const val BAND_KEY = "card.band"
    /** 좌표를 직접 정하지 않음 (프리셋/기본 자리 사용). */
    const val AUTO = Int.MIN_VALUE
    /** 카드 좌표(160×200) 기준 허용 범위. 서명은 96×36 왼쪽 위 모서리, 파트너는 발 위치. */
    val SIGN_X_RANGE = 0..64
    val SIGN_Y_RANGE = 0..164
    val PARTNER_X_RANGE = -60..220
    val PARTNER_Y_RANGE = 20..340
    val PARTNER_SCALE_RANGE = 10..300

    fun validSign(x: Int, y: Int) = (x == AUTO && y == AUTO) || (x in SIGN_X_RANGE && y in SIGN_Y_RANGE)
    fun validPartner(x: Int, y: Int, scale: Int) =
        ((x == AUTO && y == AUTO) || (x in PARTNER_X_RANGE && y in PARTNER_Y_RANGE)) && scale in PARTNER_SCALE_RANGE
    // 뒤에 붙일 것: 저장값이 번호라 순서를 바꾸면 기존 카드의 포즈가 바뀐다.
    val POSES = listOf("기본", "손 흔들기", "만세", "볼 던지기", "가리키기", "허리에 손", "갸웃", "볼 내밀기", "도감 보기", "볼 들고 만세")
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
    /** 마인크래프트 계정 이름 (뒷면 "MCID" 칸). */
    val account: String = "",
    /** [CardStyle.FRAMES] / [CardStyle.SIGN_POSITIONS] / [CardStyle.SIGN_COLORS] 번호 */
    val frame: Int = 0,
    val signPos: Int = 0,
    val signColor: Int = 0,
    /** 직접 옮긴 서명·파트너 자리 ([CardStyle.AUTO] = 프리셋/기본), 파트너 크기 % */
    val signX: Int = CardStyle.AUTO,
    val signY: Int = CardStyle.AUTO,
    val partnerX: Int = CardStyle.AUTO,
    val partnerY: Int = CardStyle.AUTO,
    val partnerScale: Int = 100,
    /** 등번호·이름 뒤 아래 띠를 그릴지 */
    val band: Boolean = true,
    val trainerExp: Long = 0L,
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
                b.writeUtf(v.account, 64)
                b.writeVarInt(v.frame); b.writeVarInt(v.signPos); b.writeVarInt(v.signColor)
                b.writeInt(v.signX); b.writeInt(v.signY); b.writeInt(v.partnerX); b.writeInt(v.partnerY); b.writeVarInt(v.partnerScale)
                b.writeBoolean(v.band)
                b.writeVarLong(v.trainerExp)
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
                    b.readVarInt().coerceIn(CardRole.NONE, CardRole.CONTRIBUTOR), b.readUtf(64),
                    b.readVarInt(), b.readVarInt(), b.readVarInt(),
                    b.readInt(), b.readInt(), b.readInt(), b.readInt(), b.readVarInt(), b.readBoolean(), b.readVarLong())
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
data class CardCustomizePayload(val jersey: Int, val design: Int, val pose: Int, val partnerSlot: Int,
    val frame: Int = 0, val signPos: Int = 0, val signColor: Int = 0,
    val signX: Int = CardStyle.AUTO, val signY: Int = CardStyle.AUTO,
    val partnerX: Int = CardStyle.AUTO, val partnerY: Int = CardStyle.AUTO, val partnerScale: Int = 100,
    val band: Boolean = true) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        const val PARTNER_NONE = -1
        const val PARTNER_KEEP = -2
        val TYPE = WagyumonNetwork.type<CardCustomizePayload>("trainer_card_customize")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, CardCustomizePayload> {
            override fun encode(b: RegistryFriendlyByteBuf, v: CardCustomizePayload) {
                b.writeVarInt(v.jersey + 1); b.writeVarInt(v.design); b.writeVarInt(v.pose); b.writeVarInt(v.partnerSlot + 2)
                b.writeVarInt(v.frame); b.writeVarInt(v.signPos); b.writeVarInt(v.signColor)
                b.writeInt(v.signX); b.writeInt(v.signY); b.writeInt(v.partnerX); b.writeInt(v.partnerY); b.writeVarInt(v.partnerScale)
                b.writeBoolean(v.band)
            }
            override fun decode(b: RegistryFriendlyByteBuf) =
                CardCustomizePayload(b.readVarInt() - 1, b.readVarInt(), b.readVarInt(), b.readVarInt() - 2,
                    b.readVarInt(), b.readVarInt(), b.readVarInt(),
                    b.readInt(), b.readInt(), b.readInt(), b.readInt(), b.readVarInt(), b.readBoolean())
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

data class CardFriend(val uuid: UUID, val name: String, val tag: Int, val jersey: Int, val design: Int,
                      val online: Boolean, val since: Long, val skin: String = "")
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
                v.friends.forEach { b.writeUtf(it.skin, CardRelation.MAX_SKIN) }
            }
            override fun decode(b: RegistryFriendlyByteBuf): CardFriendListPayload {
                val count = b.readVarInt(); require(count in 0..CardRelation.MAX_FRIENDS)
                val friends = List(count) {
                    CardFriend(b.readUUID(), b.readUtf(64), b.readVarInt(), b.readVarInt() - 1, b.readVarInt(), b.readBoolean(), b.readLong())
                }
                val requests = b.readVarInt(); require(requests in 0..64)
                val incoming = List(requests) { CardFriendRequest(b.readUUID(), b.readUtf(64)) }
                val cards = if (b.isReadable) friends.map { it.copy(skin = b.readUtf(CardRelation.MAX_SKIN)) } else friends
                return CardFriendListPayload(cards, incoming)
            }
        }
    }
}
