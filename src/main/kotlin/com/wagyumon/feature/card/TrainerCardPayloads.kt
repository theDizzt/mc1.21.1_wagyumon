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
                return TrainerCardPayload(owner, name, tag, money, earned, badges, dexOwned, dexSeen, play, journey, hall,
                    wins, losses, trades, signature, editable, jersey, design, pose, species, aspects)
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
