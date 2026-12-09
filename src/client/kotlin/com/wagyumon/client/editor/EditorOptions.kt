package com.wagyumon.client.editor

import com.cobblemon.mod.common.api.abilities.Abilities
import com.cobblemon.mod.common.api.moves.Moves
import com.cobblemon.mod.common.api.pokeball.PokeBalls
import com.cobblemon.mod.common.api.pokemon.Natures
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.api.types.tera.TeraTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.Items

/** 선택 창의 한 줄. id 는 서버로 보내는 값, label 은 화면에 보이는 이름. */
data class Option(val id: String, val label: String)

/**
 * 선택지와 표시 이름. 성격·특성·기술·볼·테라 타입·아이템 목록은 클라이언트에 이미 동기화된 Cobblemon/마인크래프트
 * 레지스트리에서 만들고, 종에 따라 달라지는 목록(폼·성별·이 종의 특성·배울 수 있는 기술)은 서버가 보내 준다.
 */
object EditorOptions {
    val NONE = Option("", "없음")

    val natures: List<Option> by lazy {
        Natures.all().map { Option(it.name.toString(), Component.translatable(it.displayName).string) }.sortedBy { it.label }
    }

    fun abilities(): List<Option> =
        Abilities.all().map { Option(it.name, abilityName(it.name)) }.sortedBy { it.label }

    fun moves(): List<Option> = Moves.all().map { Option(it.name, it.displayName.string) }.sortedBy { it.label }

    fun balls(): List<Option> = PokeBalls.all().map { Option(it.name.toString(), it.item().description.string) }.sortedBy { it.label }

    /**
     * 고를 수 있는 포켓몬: 회화도감 A/B 수록 종만, A 도감 번호순 → B 도감 번호순 (번호 A 흰색, B 노란색).
     * 두 도감에 없는 종은 조회되지 않는다. [id] 는 선택 결과로 쓸 문자열.
     */
    fun species(id: (com.cobblemon.mod.common.pokemon.Species) -> String = { it.resourceIdentifier.toString() }): List<Option> =
        com.wagyumon.feature.species.HoehwaDex.entries().map { Option(id(it.species), it.label) }

    fun teraTypes(): List<Option> = TeraTypes.map { Option(it.id.toString(), it.displayName.string) }

    fun items(): List<Option> = BuiltInRegistries.ITEM.entrySet()
        .filter { it.value != Items.AIR }
        .map { Option(it.key.location().toString(), it.value.description.string) }
        .sortedBy { it.label }

    fun genderName(id: String): String = when (id) {
        "MALE" -> "수컷"
        "FEMALE" -> "암컷"
        "GENDERLESS" -> "무성"
        else -> id
    }

    fun abilityName(id: String): String =
        Abilities.get(id)?.let { Component.translatable(it.displayName).string } ?: id

    fun moveName(id: String): String =
        if (id.isEmpty()) "-" else Moves.getByName(id)?.displayName?.string ?: id

    fun natureName(id: String): String =
        if (id.isEmpty()) "없음" else natures.firstOrNull { it.id == id }?.label ?: id

    fun ballName(id: String): String =
        ResourceLocation.tryParse(id)?.let(PokeBalls::getPokeBall)?.item()?.description?.string ?: id

    fun teraName(id: String): String =
        ResourceLocation.tryParse(id)?.let(TeraTypes::get)?.displayName?.string ?: id

    fun itemName(id: String): String {
        if (id.isEmpty()) return "없음"
        val item = ResourceLocation.tryParse(id)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) }
        return item?.description?.string ?: id
    }

    /**
     * 이름 앞에 붙일 도감 번호. 회화도감 A 는 흰 숫자, B 는 노란 숫자. 끝에 §r 과 공백이 붙어 있어
     * 바로 이름을 이어 쓰면 된다. 두 도감에 없는 종이면 빈 문자열.
     */
    fun dexNumber(id: String): String =
        ResourceLocation.tryParse(id)?.let { com.wagyumon.feature.species.HoehwaDex.entry(it) }?.let { it.numberText + " " } ?: ""

    fun speciesName(id: String): String =
        ResourceLocation.tryParse(id)?.let(PokemonSpecies::getByIdentifier)?.translatedName?.string ?: id
}
