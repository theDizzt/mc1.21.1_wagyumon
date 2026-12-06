package com.wagyumon.feature.evpoints

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.util.UUID

/*
 * 노력치 포인트 패킷.
 *
 *  클라 → 서버  EvPointRequestPayload : 포켓몬 하나의 포인트 요청 (요약 화면 노력치 탭을 볼 때)
 *  클라 → 서버  EvPointActionPayload  : 투자 / 회수 / 포인트 전환 요청 (서버가 규칙을 검사한 뒤에만 반영)
 *  서버 → 클라  EvPointStatePayload   : 포인트 + 처리 결과 메시지 (빈 문자열이면 메시지 없음)
 *
 * 능력치 순서: HP, 공격, 방어, 특수공격, 특수방어, 스피드 (EvPoints.STATS).
 */

data class EvPointRequestPayload(val pokemon: UUID) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<EvPointRequestPayload> = WagyumonNetwork.type("ev_point_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, EvPointRequestPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = EvPointRequestPayload(buf.readUUID())
            override fun encode(buf: RegistryFriendlyByteBuf, value: EvPointRequestPayload) { buf.writeUUID(value.pokemon) }
        }
    }
}

enum class EvPointAction { INVEST, WITHDRAW, TRANSFER }

/** [stat]: 대상 능력치. TRANSFER 이면 [stat] 포인트를 [target] 포인트로 옮긴다. [all]: Shift (가능한 만큼 전부). */
data class EvPointActionPayload(
    val pokemon: UUID,
    val action: EvPointAction,
    val stat: Int,
    val target: Int,
    val all: Boolean,
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<EvPointActionPayload> = WagyumonNetwork.type("ev_point_action")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, EvPointActionPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = EvPointActionPayload(
                buf.readUUID(),
                EvPointAction.entries.getOrElse(buf.readVarInt()) { EvPointAction.INVEST },
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readBoolean(),
            )

            override fun encode(buf: RegistryFriendlyByteBuf, value: EvPointActionPayload) {
                buf.writeUUID(value.pokemon)
                buf.writeVarInt(value.action.ordinal)
                buf.writeVarInt(value.stat)
                buf.writeVarInt(value.target)
                buf.writeBoolean(value.all)
            }
        }
    }
}

data class EvPointStatePayload(val pokemon: UUID, val points: List<Int>, val message: String) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<EvPointStatePayload> = WagyumonNetwork.type("ev_point_state")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, EvPointStatePayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): EvPointStatePayload {
                val pokemon = buf.readUUID()
                val size = buf.readVarInt().coerceIn(0, 16)
                val points = List(size) { buf.readVarInt() }
                return EvPointStatePayload(pokemon, points, buf.readUtf(256))
            }

            override fun encode(buf: RegistryFriendlyByteBuf, value: EvPointStatePayload) {
                buf.writeUUID(value.pokemon)
                buf.writeVarInt(value.points.size)
                value.points.forEach { buf.writeVarInt(it) }
                buf.writeUtf(value.message, 256)
            }
        }
    }
}
