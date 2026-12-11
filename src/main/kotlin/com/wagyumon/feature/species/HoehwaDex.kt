package com.wagyumon.feature.species

import com.cobblemon.mod.common.api.pokedex.Dexes
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.pokemon.Species
import net.minecraft.resources.ResourceLocation

/**
 * 회화도감 A/B (`data/wagyumon/dexes/hoehwa_a.json`, `hoehwa_b.json`).
 *
 * 편집기에서 조회·선택할 수 있는 포켓몬은 이 두 도감에 실린 종뿐이다. 순서는 A 도감 번호순, 그다음 B 도감 번호순.
 * 번호는 A = 흰 숫자, B = 노란 숫자로 표시한다. Cobblemon 이 도감 정의를 클라이언트에도 동기화하므로
 * 서버·클라이언트 양쪽에서 같은 목록을 쓴다. 도감을 불러오지 못하면 아무 종도 조회되지 않는다.
 */
object HoehwaDex {
    val A: ResourceLocation = ResourceLocation.fromNamespaceAndPath("wagyumon", "hoehwa_a")
    val B: ResourceLocation = ResourceLocation.fromNamespaceAndPath("wagyumon", "hoehwa_b")

    /** 번호 앞에 붙이는 도감 마크: 회화 본토 도감 ◭, 회화 비경 도감 ❖ (도감 그리드 칸 번호에는 붙이지 않음). */
    const val MARK_A = "◭"
    const val MARK_B = "❖"

    /** 도감 id 의 마크 (회화 도감이 아니면 빈 문자열). */
    fun mark(dex: ResourceLocation?): String = when (dex) { A -> MARK_A; B -> MARK_B; else -> "" }

    /** [dex] = "A" 또는 "B", [number] = 그 도감의 번호(1부터). */
    data class Entry(val species: Species, val dex: String, val number: Int) {
        /** "§f◭001" (본토) / "§e❖001" (비경), 뒤에 §r. */
        val numberText get() = (if (dex == "A") "§f$MARK_A" else "§e$MARK_B") + "%03d".format(number) + "§r"
        val label get() = "$numberText ${species.translatedName.string}"
    }

    /** (도감 번호, 종). 번호는 도감 파일의 순서 그대로라 없는 종이 있어도 다른 번호가 밀리지 않는다. */
    private fun dexSpecies(id: ResourceLocation): List<Pair<Int, Species>> =
        Dexes.dexEntryMap[id]?.getEntries().orEmpty().mapIndexedNotNull { i, e -> PokemonSpecies.getByIdentifier(e.speciesId)?.let { i + 1 to it } }

    /** A 도감 순서, 이어서 B 도감 순서. 두 도감에 모두 있으면 A 번호만 쓴다. */
    fun entries(): List<Entry> {
        val list = ArrayList<Entry>()
        val seen = HashSet<ResourceLocation>()
        for ((id, name) in listOf(A to "A", B to "B")) {
            dexSpecies(id).forEach { (number, s) -> if (seen.add(s.resourceIdentifier)) list += Entry(s, name, number) }
        }
        return list
    }

    /** 두 도감에 실린 종 id (A ∪ B, 중복 제외). */
    fun speciesIds(): Set<ResourceLocation> = entries().mapTo(HashSet()) { it.species.resourceIdentifier }

    fun allows(species: ResourceLocation): Boolean = entries().any { it.species.resourceIdentifier == species }
    fun allows(species: String): Boolean = ResourceLocation.tryParse(species)?.let { allows(it) } == true

    fun entry(species: ResourceLocation): Entry? = entries().firstOrNull { it.species.resourceIdentifier == species }
}
