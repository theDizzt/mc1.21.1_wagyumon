package com.wagyumon.feature.trainer

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.phys.Vec3
import java.util.UUID

/** 서버 → 클라: NPC 대화 선택지 (결과 `choice`). */
data class TrainerChoicePayload(val token: UUID, val name: String, val question: String, val options: List<String>) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerChoicePayload>("trainer_choice")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerChoicePayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): TrainerChoicePayload {
                val token = buf.readUUID(); val name = buf.readUtf(64); val question = buf.readUtf(512)
                val count = buf.readVarInt()
                require(count in TrainerChoices.MIN_OPTIONS..TrainerChoices.MAX_OPTIONS)
                return TrainerChoicePayload(token, name, question, List(count) { buf.readUtf(TrainerChoices.MAX_OPTION_LENGTH) })
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerChoicePayload) {
                buf.writeUUID(value.token); buf.writeUtf(value.name, 64); buf.writeUtf(value.question, 512)
                buf.writeVarInt(value.options.size); value.options.forEach { buf.writeUtf(it, TrainerChoices.MAX_OPTION_LENGTH) }
            }
        }
    }
}

/** 클라 → 서버: 고른 보기 (0부터), -1 이면 닫음(취소). */
data class TrainerChoiceAnswerPayload(val token: UUID, val index: Int) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerChoiceAnswerPayload>("trainer_choice_answer")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerChoiceAnswerPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TrainerChoiceAnswerPayload(buf.readUUID(), buf.readVarInt())
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerChoiceAnswerPayload) {
                buf.writeUUID(value.token); buf.writeVarInt(value.index)
            }
        }
    }
}

/**
 * [17] 대화 선택지: 결과 `choice` 가 질문과 보기를 띄우고, 고른 번호를 받으면 [onPick] (0부터) 을 부른다.
 * 플레이어당 하나만 열려 있고, 토큰은 한 번만 쓰며, 10분이 지나거나 NPC 에게서 8블록 넘게 떨어지면 무시한다.
 */
object TrainerChoices {
    const val MIN_OPTIONS = 2
    const val MAX_OPTIONS = 4
    const val MAX_OPTION_LENGTH = 48
    private const val REACH = 8.0
    private const val TIMEOUT_MILLIS = 600_000L

    private class Pending(val token: UUID, val dimension: ResourceLocation, val at: Vec3, val expires: Long,
                          val count: Int, val onPick: (Int) -> Unit)
    private val pending = HashMap<UUID, Pending>()

    fun register() {
        WagyumonNetwork.s2c(TrainerChoicePayload.TYPE, TrainerChoicePayload.CODEC)
        WagyumonNetwork.c2s(TrainerChoiceAnswerPayload.TYPE, TrainerChoiceAnswerPayload.CODEC, ::answer)
    }

    /** 선택 화면을 연다. 클라이언트에 모드가 없으면 false. [at] = NPC 위치 (거리 검사). */
    fun open(player: ServerPlayer, speaker: String, question: String, options: List<String>, at: Vec3, onPick: (Int) -> Unit): Boolean {
        val token = UUID.randomUUID()
        val text = question.replace("{player}", com.wagyumon.feature.nickname.NicknameModule.shortName(player))
        pending[player.uuid] = Pending(token, player.level().dimension().location(), at, System.currentTimeMillis() + TIMEOUT_MILLIS, options.size, onPick)
        if (!WagyumonNetwork.send(player, TrainerChoicePayload(token, speaker.take(64), text.take(512), options))) {
            pending.remove(player.uuid); return false
        }
        return true
    }

    private fun answer(payload: TrainerChoiceAnswerPayload, player: ServerPlayer) {
        val p = pending[player.uuid] ?: return
        if (p.token != payload.token) return
        pending.remove(player.uuid) // single use, also when cancelled or rejected
        if (payload.index !in 0 until p.count) return // closed: the event stops here
        if (p.expires < System.currentTimeMillis() || p.dimension != player.level().dimension().location() ||
            player.position().distanceToSqr(p.at) > REACH * REACH) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("[트레이너] 대화가 끝났습니다. 다시 말을 걸어 주세요."))
            return
        }
        p.onPick(payload.index)
    }

    fun leave(player: ServerPlayer) { pending.remove(player.uuid) }
    fun clear() { pending.clear() }
}
