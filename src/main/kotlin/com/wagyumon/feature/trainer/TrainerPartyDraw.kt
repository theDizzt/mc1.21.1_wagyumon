package com.wagyumon.feature.trainer

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.wagyumon.Wagyumon
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.samples.PokemonSamples
import com.wagyumon.feature.samples.SampleCategory
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer

/** type: Cobblemon type name ("fire"), or "" for any type. */
data class TrainerPartyDrawRequest(val sequence: Int, val count: Int, val type: String, val duplicates: Boolean,
                                   val category: String = "") : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerPartyDrawRequest>("trainer_party_draw_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerPartyDrawRequest> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TrainerPartyDrawRequest(buf.readVarInt(), buf.readVarInt(),
                buf.readUtf(32), buf.readBoolean(), if (buf.isReadable) buf.readUtf(48) else "")
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerPartyDrawRequest) {
                buf.writeVarInt(value.sequence); buf.writeVarInt(value.count); buf.writeUtf(value.type, 32); buf.writeBoolean(value.duplicates)
                if (value.category.isNotEmpty()) buf.writeUtf(value.category, 48)
            }
        }
    }
}
data class TrainerPartyDrawPayload(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerPartyDrawPayload>("trainer_party_draw_view")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerPartyDrawPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TrainerPartyDrawPayload(buf.readUtf(65536))
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerPartyDrawPayload) { buf.writeUtf(value.json, 65536) }
        }
    }
}
data class TrainerDrawnSample(val id: String, val name: String, val species: String, val level: Int, val types: List<String>)
data class TrainerPartyDrawView(val sequence: Int, val ok: Boolean, val message: String,
    val picks: List<TrainerDrawnSample> = emptyList(), val candidates: Int = 0)

/**
 * Editor-time random party from saved samples. The draw happens when the admin presses 추첨; the result is only a
 * preview until applied to the draft and saved, so every battle uses the same saved party.
 * Policy: without duplicates, a short candidate list yields fewer members (reported); with duplicates, draws with replacement.
 */
object TrainerPartyDraw {
    fun register() {
        WagyumonNetwork.s2c(TrainerPartyDrawPayload.TYPE, TrainerPartyDrawPayload.CODEC)
        WagyumonNetwork.c2s(TrainerPartyDrawRequest.TYPE, TrainerPartyDrawRequest.CODEC) { request, admin ->
            if (admin.createCommandSourceStack().hasPermission(2)) handle(admin, request)
        }
    }

    /** Types of the sample's species/form, lowercase Cobblemon names. Unknown species yields no types. */
    fun types(species: String, form: String): List<String> {
        val id = ResourceLocation.tryParse(if (':' in species) species else "cobblemon:$species") ?: return emptyList()
        val data = PokemonSpecies.getByIdentifier(id) ?: return emptyList()
        val formData = data.forms.firstOrNull { it.name == form } ?: data.standardForm
        return formData.types.map { it.name.lowercase() }
    }

    private fun handle(admin: ServerPlayer, r: TrainerPartyDrawRequest) {
        val view = try {
            require(r.count in 1..6) { "1~6마리만 뽑을 수 있습니다." }
            val type = r.type.lowercase()
            val candidates = PokemonSamples.infos().mapNotNull { info ->
                if (r.category.isNotEmpty() && SampleCategory.key(info.id) != r.category) return@mapNotNull null
                val types = types(info.spec.species, info.spec.form)
                if (type.isNotEmpty() && type !in types) null
                else TrainerDrawnSample(info.id, info.name, info.spec.species.substringAfter(':'), info.spec.level, types)
            }
            require(candidates.isNotEmpty()) {
                if (r.category.isNotEmpty()) "${SampleCategory.label(r.category)} 카테고리에 조건과 일치하는 샘플이 없습니다."
                else if (type.isEmpty()) "저장된 포켓몬 샘플이 없습니다. 샘플 관리에서 먼저 만드세요."
                else "'$type' 타입 샘플이 없습니다."
            }
            val picks = if (r.duplicates) List(r.count) { candidates.random() } else candidates.shuffled().take(r.count)
            val message = when {
                picks.size < r.count -> "후보 ${candidates.size}개뿐이라 ${picks.size}마리만 뽑았습니다. 중복 허용을 켜면 ${r.count}마리를 채웁니다."
                else -> "후보 ${candidates.size}개 중 ${picks.size}마리를 뽑았습니다. 적용 후 저장해야 반영됩니다."
            }
            TrainerPartyDrawView(r.sequence, true, message, picks, candidates.size)
        } catch (e: Exception) {
            if (e !is IllegalArgumentException) Wagyumon.LOGGER.error("트레이너 파티 무작위 구성 실패", e)
            TrainerPartyDrawView(r.sequence, false, (e.message ?: "무작위 구성 실패").take(300))
        }
        WagyumonNetwork.send(admin, TrainerPartyDrawPayload(TrainerEditorUi.gson.toJson(view)))
    }
}
