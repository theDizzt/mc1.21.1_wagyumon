package com.wagyumon.feature.editor

import com.wagyumon.compat.cobblemon.CaptureRecord
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.util.UUID

/*
 * 포켓몬 개체 편집기 패킷 (관리자 전용).
 *
 *  서버 → 클라  EditorOpenPayload    : 편집 화면 열기 / 목록 갱신 (대상 플레이어의 파티 + PC 요약)
 *  클라 → 서버  EditorSelectPayload  : 포켓몬 하나의 상세 정보 요청
 *  서버 → 클라  EditorDetailPayload  : 상세 정보 + 고를 수 있는 값 + 처리 결과 메시지
 *  클라 → 서버  EditorApplyPayload   : 수정 요청 (서버가 권한과 모든 값을 검사한 뒤에만 반영)
 *
 * 클라→서버 패킷은 요청일 뿐이다. 서버는 매번 관리자 권한을 다시 확인한다.
 */

private const val ID_MAX = 256
private const val TEXT_MAX = 64

private fun RegistryFriendlyByteBuf.writeStrings(list: List<String>) {
    writeVarInt(list.size)
    list.forEach { writeUtf(it, ID_MAX) }
}

private fun RegistryFriendlyByteBuf.readStrings(max: Int = 4096): List<String> {
    val size = readVarInt().coerceIn(0, max)
    return List(size) { readUtf(ID_MAX) }
}

private fun RegistryFriendlyByteBuf.writeInts(list: List<Int>) {
    writeVarInt(list.size)
    list.forEach { writeVarInt(it) }
}

private fun RegistryFriendlyByteBuf.readInts(max: Int = 16): List<Int> {
    val size = readVarInt().coerceIn(0, max)
    return List(size) { readVarInt() }
}

/** 목록에 보일 포켓몬 요약. box = -1 이면 파티, 아니면 PC 박스 번호(0부터). */
data class EditorEntry(
    val uuid: UUID,
    val box: Int,
    val slot: Int,
    val species: String,
    val label: String,
    val level: Int,
    val shiny: Boolean,
) {
    val inParty get() = box < 0

    fun write(buf: RegistryFriendlyByteBuf) {
        buf.writeUUID(uuid)
        buf.writeVarInt(box + 1)
        buf.writeVarInt(slot)
        buf.writeUtf(species, ID_MAX)
        buf.writeUtf(label, TEXT_MAX * 2)
        buf.writeVarInt(level)
        buf.writeBoolean(shiny)
    }

    companion object {
        fun read(buf: RegistryFriendlyByteBuf) = EditorEntry(
            uuid = buf.readUUID(),
            box = buf.readVarInt() - 1,
            slot = buf.readVarInt(),
            species = buf.readUtf(ID_MAX),
            label = buf.readUtf(TEXT_MAX * 2),
            level = buf.readVarInt(),
            shiny = buf.readBoolean(),
        )
    }
}

/**
 * 편집할 수 있는 값 전체. 식별자는 모두 문자열(예: "cobblemon:adamant", "minecraft:apple")로 주고받고,
 * 빈 문자열은 '없음'(별명 없음, 민트 성격 없음, 지닌 물건 없음, 빈 기술 칸)을 뜻한다.
 * IV/EV 순서: HP, 공격, 방어, 특수공격, 특수방어, 스피드.
 */
data class PokemonSpec(
    val species: String,
    val form: String,
    val level: Int,
    val ivs: List<Int>,
    val evs: List<Int>,
    val nature: String,
    val mintedNature: String,
    val ability: String,
    val moves: List<String>,
    val shiny: Boolean,
    val gender: String,
    val nickname: String,
    val ball: String,
    val heldItem: String,
    val friendship: Int,
    val teraType: String,
    val originalTrainer: String,
) {
    fun write(buf: RegistryFriendlyByteBuf) {
        buf.writeUtf(species, ID_MAX)
        buf.writeUtf(form, ID_MAX)
        buf.writeVarInt(level)
        buf.writeInts(ivs)
        buf.writeInts(evs)
        buf.writeUtf(nature, ID_MAX)
        buf.writeUtf(mintedNature, ID_MAX)
        buf.writeUtf(ability, ID_MAX)
        buf.writeStrings(moves)
        buf.writeBoolean(shiny)
        buf.writeUtf(gender, ID_MAX)
        buf.writeUtf(nickname, TEXT_MAX)
        buf.writeUtf(ball, ID_MAX)
        buf.writeUtf(heldItem, ID_MAX)
        buf.writeVarInt(friendship)
        buf.writeUtf(teraType, ID_MAX)
        buf.writeUtf(originalTrainer, TEXT_MAX)
    }

    companion object {
        fun read(buf: RegistryFriendlyByteBuf) = PokemonSpec(
            species = buf.readUtf(ID_MAX),
            form = buf.readUtf(ID_MAX),
            level = buf.readVarInt(),
            ivs = buf.readInts(),
            evs = buf.readInts(),
            nature = buf.readUtf(ID_MAX),
            mintedNature = buf.readUtf(ID_MAX),
            ability = buf.readUtf(ID_MAX),
            moves = buf.readStrings(8),
            shiny = buf.readBoolean(),
            gender = buf.readUtf(ID_MAX),
            nickname = buf.readUtf(TEXT_MAX),
            ball = buf.readUtf(ID_MAX),
            heldItem = buf.readUtf(ID_MAX),
            friendship = buf.readVarInt(),
            teraType = buf.readUtf(ID_MAX),
            originalTrainer = buf.readUtf(TEXT_MAX),
        )
    }
}

/** 이 포켓몬(종·폼)에 맞는 선택지. 서버의 현재 종 데이터 기준이라 서버 전용 밸런스가 반영된다. */
data class SpecOptions(
    val forms: List<String>,
    val genders: List<String>,
    val abilities: List<String>,
    val hiddenAbilities: List<String>,
    val legalMoves: List<String>,
    /** Base stats per entry of [forms] (HP, Atk, Def, SpA, SpD, Spe) for the editor's stat preview. */
    val formStats: List<List<Int>> = emptyList(),
) {
    fun write(buf: RegistryFriendlyByteBuf) {
        buf.writeStrings(forms)
        buf.writeStrings(genders)
        buf.writeStrings(abilities)
        buf.writeStrings(hiddenAbilities)
        buf.writeStrings(legalMoves)
        buf.writeVarInt(formStats.size)
        formStats.forEach { stats -> stats.forEach(buf::writeVarInt) }
    }

    companion object {
        fun read(buf: RegistryFriendlyByteBuf) = SpecOptions(
            forms = buf.readStrings(),
            genders = buf.readStrings(),
            abilities = buf.readStrings(),
            hiddenAbilities = buf.readStrings(),
            legalMoves = buf.readStrings(),
            formStats = buf.readVarInt().also { require(it in 0..256) { "폼 수가 너무 많습니다." } }
                .let { count -> List(count) { List(6) { buf.readVarInt() } } },
        )
    }
}

data class EditorOpenPayload(
    val target: UUID,
    val targetName: String,
    val boxCount: Int,
    val entries: List<EditorEntry>,
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<EditorOpenPayload> = WagyumonNetwork.type("editor_open")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, EditorOpenPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): EditorOpenPayload {
                val target = buf.readUUID()
                val name = buf.readUtf(TEXT_MAX)
                val boxes = buf.readVarInt()
                val size = buf.readVarInt().coerceIn(0, 10_000)
                return EditorOpenPayload(target, name, boxes, List(size) { EditorEntry.read(buf) })
            }

            override fun encode(buf: RegistryFriendlyByteBuf, value: EditorOpenPayload) {
                buf.writeUUID(value.target)
                buf.writeUtf(value.targetName, TEXT_MAX)
                buf.writeVarInt(value.boxCount)
                buf.writeVarInt(value.entries.size)
                value.entries.forEach { it.write(buf) }
            }
        }
    }
}

data class EditorSelectPayload(val target: UUID, val pokemon: UUID) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<EditorSelectPayload> = WagyumonNetwork.type("editor_select")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, EditorSelectPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = EditorSelectPayload(buf.readUUID(), buf.readUUID())
            override fun encode(buf: RegistryFriendlyByteBuf, value: EditorSelectPayload) {
                buf.writeUUID(value.target)
                buf.writeUUID(value.pokemon)
            }
        }
    }
}

/**
 * 빈 자리에 새 포켓몬 추가 요청. box = -1 이면 파티, 아니면 PC 박스 번호(0부터). 종은 회화도감 A/B 수록 종만.
 * 결과: 성공하면 목록 갱신 + 새 포켓몬 상세, 실패하면 pokemon = [PokemonEditor.ADD_RESULT] 인 상세(메시지만).
 */
data class EditorAddPayload(val target: UUID, val box: Int, val slot: Int, val species: String, val level: Int) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<EditorAddPayload> = WagyumonNetwork.type("editor_add")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, EditorAddPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) =
                EditorAddPayload(buf.readUUID(), buf.readVarInt() - 1, buf.readVarInt(), buf.readUtf(ID_MAX), buf.readVarInt())
            override fun encode(buf: RegistryFriendlyByteBuf, value: EditorAddPayload) {
                buf.writeUUID(value.target)
                buf.writeVarInt(value.box + 1)
                buf.writeVarInt(value.slot)
                buf.writeUtf(value.species, ID_MAX)
                buf.writeVarInt(value.level)
            }
        }
    }
}

/** spec 이 null 이면 포켓몬을 찾지 못한 것 (목록에서 빠짐). message 는 상태 줄에 그대로 보인다. */
/** Server-owned choices. Only edited key/value pairs travel back to the server. */
data class ExtraField(val group: String, val key: String, val label: String, val value: String,
                      val hint: String = "", val choices: List<String> = emptyList())

private fun RegistryFriendlyByteBuf.extraCount() = readVarInt().also { require(it in 0..256) }

data class EditorDetailPayload(
    val target: UUID,
    val pokemon: UUID,
    val spec: PokemonSpec?,
    val options: SpecOptions?,
    val message: String,
    val success: Boolean,
    val capture: CaptureRecord = CaptureRecord(pokemon),
    val extras: List<ExtraField> = emptyList(),
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<EditorDetailPayload> = WagyumonNetwork.type("editor_detail")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, EditorDetailPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): EditorDetailPayload {
                val target = buf.readUUID()
                val pokemon = buf.readUUID()
                val found = buf.readBoolean()
                val spec = if (found) PokemonSpec.read(buf) else null
                val options = if (found) SpecOptions.read(buf) else null
                val message = buf.readUtf(1024)
                val success = buf.readBoolean()
                val capture = CaptureRecord.readFields(buf, pokemon)
                val extras = List(buf.extraCount()) {
                    ExtraField(buf.readUtf(ID_MAX), buf.readUtf(ID_MAX), buf.readUtf(ID_MAX),
                        buf.readUtf(ID_MAX), buf.readUtf(ID_MAX), buf.readStrings())
                }
                return EditorDetailPayload(target, pokemon, spec, options, message, success, capture, extras)
            }

            override fun encode(buf: RegistryFriendlyByteBuf, value: EditorDetailPayload) {
                buf.writeUUID(value.target)
                buf.writeUUID(value.pokemon)
                val found = value.spec != null && value.options != null
                buf.writeBoolean(found)
                if (found) {
                    value.spec!!.write(buf)
                    value.options!!.write(buf)
                }
                buf.writeUtf(value.message, 1024)
                buf.writeBoolean(value.success)
                value.capture.writeFields(buf)
                buf.writeVarInt(value.extras.size)
                value.extras.forEach {
                    buf.writeUtf(it.group, ID_MAX).writeUtf(it.key, ID_MAX).writeUtf(it.label, ID_MAX)
                    buf.writeUtf(it.value, ID_MAX).writeUtf(it.hint, ID_MAX)
                    buf.writeStrings(it.choices)
                }
            }
        }
    }
}

data class EditorApplyPayload(val target: UUID, val pokemon: UUID, val spec: PokemonSpec,
                              val capture: CaptureRecord? = null, val edits: Map<String, String> = emptyMap()) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<EditorApplyPayload> = WagyumonNetwork.type("editor_apply")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, EditorApplyPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): EditorApplyPayload {
                val target = buf.readUUID()
                val pokemon = buf.readUUID()
                val spec = PokemonSpec.read(buf)
                val capture = if (buf.readBoolean()) CaptureRecord.readFields(buf, pokemon) else null
                val edits = buildMap {
                    repeat(buf.extraCount()) { put(buf.readUtf(ID_MAX), buf.readUtf(ID_MAX)) }
                }
                return EditorApplyPayload(target, pokemon, spec, capture, edits)
            }

            override fun encode(buf: RegistryFriendlyByteBuf, value: EditorApplyPayload) {
                buf.writeUUID(value.target)
                buf.writeUUID(value.pokemon)
                value.spec.write(buf)
                buf.writeBoolean(value.capture != null)
                value.capture?.writeFields(buf)
                buf.writeVarInt(value.edits.size)
                value.edits.forEach { (key, value) -> buf.writeUtf(key, ID_MAX).writeUtf(value, ID_MAX) }
            }
        }
    }
}
