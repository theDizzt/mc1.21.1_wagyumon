package com.wagyumon.feature.species

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

/*
 * 종 데이터 편집기 패킷 (관리자 전용). 개체 편집기(feature.editor)와 완전히 별개다.
 *
 *  서버 → 클라  SpeciesOpenPayload    : 편집 화면 열기 (+ 서버에서 바뀐 종 / 반영 대기 중인 종 목록)
 *  클라 → 서버  SpeciesRequestPayload : 종 하나의 데이터 요청
 *  서버 → 클라  SpeciesDetailPayload  : 지금 적용된 값 / 원본 / 저장된 값 + 처리 결과
 *  클라 → 서버  SpeciesSavePayload    : 수정 저장 (파일만 씀. 반영은 SpeciesReloadPayload)
 *  클라 → 서버  SpeciesDeletePayload  : 이 종의 수정을 지움 (원본으로)
 *  클라 → 서버  SpeciesReloadPayload  : 저장한 수정을 서버에 반영 (/reload)
 */

private const val ID_MAX = 256

private fun RegistryFriendlyByteBuf.writeStrings(list: List<String>) {
    writeVarInt(list.size)
    list.forEach { writeUtf(it, ID_MAX) }
}

private fun RegistryFriendlyByteBuf.readStrings(max: Int = 4096): List<String> {
    val size = readVarInt().coerceIn(0, max)
    return List(size) { readUtf(ID_MAX) }
}

data class LevelMove(val level: Int, val move: String)

/**
 * 편집할 수 있는 종 데이터. 서버 전용 밸런스로 바꾸는 단위(그룹): 타입 / 종족값 / 특성 / 배우는 기술.
 *
 * @param baseStats HP, 공격, 방어, 특수공격, 특수방어, 스피드 순
 * @param other 편집기에서 다루지 않지만 기술 목록을 통째로 바꿀 때 지워지면 안 되는 항목 (special:, form_change: 원문)
 */
data class SpeciesData(
    val primaryType: String,
    val secondaryType: String,
    val baseStats: List<Int>,
    val abilities: List<String>,
    val hiddenAbilities: List<String>,
    val levelUp: List<LevelMove>,
    val tm: List<String>,
    val egg: List<String>,
    val tutor: List<String>,
    val legacy: List<String>,
    val other: List<String>,
) {
    fun sameTypes(o: SpeciesData) = primaryType == o.primaryType && secondaryType == o.secondaryType
    fun sameStats(o: SpeciesData) = baseStats == o.baseStats
    fun sameAbilities(o: SpeciesData) = abilities == o.abilities && hiddenAbilities == o.hiddenAbilities
    fun sameMoves(o: SpeciesData) =
        levelUp.sortedWith(compareBy({ it.level }, { it.move })) == o.levelUp.sortedWith(compareBy({ it.level }, { it.move })) &&
            tm.toSet() == o.tm.toSet() && egg.toSet() == o.egg.toSet() && tutor.toSet() == o.tutor.toSet() &&
            legacy.toSet() == o.legacy.toSet() && other.toSet() == o.other.toSet()

    fun sameAs(o: SpeciesData) = sameTypes(o) && sameStats(o) && sameAbilities(o) && sameMoves(o)

    fun write(buf: RegistryFriendlyByteBuf) {
        buf.writeUtf(primaryType, ID_MAX)
        buf.writeUtf(secondaryType, ID_MAX)
        buf.writeVarInt(baseStats.size)
        baseStats.forEach { buf.writeVarInt(it) }
        buf.writeStrings(abilities)
        buf.writeStrings(hiddenAbilities)
        buf.writeVarInt(levelUp.size)
        levelUp.forEach {
            buf.writeVarInt(it.level)
            buf.writeUtf(it.move, ID_MAX)
        }
        buf.writeStrings(tm)
        buf.writeStrings(egg)
        buf.writeStrings(tutor)
        buf.writeStrings(legacy)
        buf.writeStrings(other)
    }

    companion object {
        fun read(buf: RegistryFriendlyByteBuf): SpeciesData {
            val primary = buf.readUtf(ID_MAX)
            val secondary = buf.readUtf(ID_MAX)
            val stats = List(buf.readVarInt().coerceIn(0, 16)) { buf.readVarInt() }
            val abilities = buf.readStrings(16)
            val hidden = buf.readStrings(16)
            val levelUp = List(buf.readVarInt().coerceIn(0, 4096)) { LevelMove(buf.readVarInt(), buf.readUtf(ID_MAX)) }
            return SpeciesData(primary, secondary, stats, abilities, hidden, levelUp, buf.readStrings(), buf.readStrings(), buf.readStrings(), buf.readStrings(), buf.readStrings())
        }

        fun readNullable(buf: RegistryFriendlyByteBuf): SpeciesData? = if (buf.readBoolean()) read(buf) else null

        fun writeNullable(buf: RegistryFriendlyByteBuf, value: SpeciesData?) {
            buf.writeBoolean(value != null)
            value?.write(buf)
        }
    }
}

/** 서버에서 바뀐 종(overridden)과, 저장했지만 아직 반영하지 않은 종(pending) 목록. */
data class SpeciesStatus(val overridden: List<String>, val pending: List<String>) {
    fun write(buf: RegistryFriendlyByteBuf) {
        buf.writeStrings(overridden)
        buf.writeStrings(pending)
    }

    companion object {
        fun read(buf: RegistryFriendlyByteBuf) = SpeciesStatus(buf.readStrings(), buf.readStrings())
    }
}

data class SpeciesOpenPayload(val focus: String, val status: SpeciesStatus) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SpeciesOpenPayload> = WagyumonNetwork.type("species_open")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SpeciesOpenPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = SpeciesOpenPayload(buf.readUtf(ID_MAX), SpeciesStatus.read(buf))
            override fun encode(buf: RegistryFriendlyByteBuf, value: SpeciesOpenPayload) {
                buf.writeUtf(value.focus, ID_MAX)
                value.status.write(buf)
            }
        }
    }
}

data class SpeciesRequestPayload(val species: String) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SpeciesRequestPayload> = WagyumonNetwork.type("species_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SpeciesRequestPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = SpeciesRequestPayload(buf.readUtf(ID_MAX))
            override fun encode(buf: RegistryFriendlyByteBuf, value: SpeciesRequestPayload) = buf.writeUtf(value.species, ID_MAX).let { }
        }
    }
}

/**
 * @param live 지금 서버에 적용된 값
 * @param original 이 서버의 수정을 빼고 Cobblemon·다른 애드온이 정한 값 (빨간 표시의 기준)
 * @param saved 저장된 수정을 반영하면 될 값. 저장된 수정이 없으면 null
 */
data class SpeciesDetailPayload(
    val species: String,
    val live: SpeciesData?,
    val original: SpeciesData?,
    val saved: SpeciesData?,
    val status: SpeciesStatus,
    val message: String,
    val success: Boolean,
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SpeciesDetailPayload> = WagyumonNetwork.type("species_detail")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SpeciesDetailPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = SpeciesDetailPayload(
                buf.readUtf(ID_MAX),
                SpeciesData.readNullable(buf),
                SpeciesData.readNullable(buf),
                SpeciesData.readNullable(buf),
                SpeciesStatus.read(buf),
                buf.readUtf(2048),
                buf.readBoolean(),
            )

            override fun encode(buf: RegistryFriendlyByteBuf, value: SpeciesDetailPayload) {
                buf.writeUtf(value.species, ID_MAX)
                SpeciesData.writeNullable(buf, value.live)
                SpeciesData.writeNullable(buf, value.original)
                SpeciesData.writeNullable(buf, value.saved)
                value.status.write(buf)
                buf.writeUtf(value.message, 2048)
                buf.writeBoolean(value.success)
            }
        }
    }
}

data class SpeciesSavePayload(val species: String, val data: SpeciesData) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SpeciesSavePayload> = WagyumonNetwork.type("species_save")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SpeciesSavePayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = SpeciesSavePayload(buf.readUtf(ID_MAX), SpeciesData.read(buf))
            override fun encode(buf: RegistryFriendlyByteBuf, value: SpeciesSavePayload) {
                buf.writeUtf(value.species, ID_MAX)
                value.data.write(buf)
            }
        }
    }
}

data class SpeciesDeletePayload(val species: String) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SpeciesDeletePayload> = WagyumonNetwork.type("species_delete")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SpeciesDeletePayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = SpeciesDeletePayload(buf.readUtf(ID_MAX))
            override fun encode(buf: RegistryFriendlyByteBuf, value: SpeciesDeletePayload) = buf.writeUtf(value.species, ID_MAX).let { }
        }
    }
}

/** 반영 후 다시 보여 줄 종 (빈 문자열이면 없음). */
data class SpeciesReloadPayload(val species: String) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SpeciesReloadPayload> = WagyumonNetwork.type("species_reload")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SpeciesReloadPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = SpeciesReloadPayload(buf.readUtf(ID_MAX))
            override fun encode(buf: RegistryFriendlyByteBuf, value: SpeciesReloadPayload) = buf.writeUtf(value.species, ID_MAX).let { }
        }
    }
}
