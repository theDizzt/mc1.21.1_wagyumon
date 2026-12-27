package com.wagyumon.client.pokedex

import com.cobblemon.mod.common.api.pokedex.Dexes
import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress
import com.cobblemon.mod.common.api.pokedex.entry.PokedexEntry
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.api.types.ElementalType
import com.cobblemon.mod.common.api.types.ElementalTypes
import com.cobblemon.mod.common.client.CobblemonClient
import com.cobblemon.mod.common.pokemon.Species
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

/** 도감 화면이 쓰는 한 줄: 도감 항목 + 종 + 그 도감 안의 번호. */
class DexRow(val entry: PokedexEntry, val species: Species, val number: Int, val appendix: Boolean, val mark: String = "") {
    fun visibleForms(): List<com.cobblemon.mod.common.api.pokedex.entry.PokedexForm> {
        val seen = runCatching { CobblemonClient.clientPokedexData.getEncounteredForms(entry) }.getOrDefault(emptyList())
        if (mark.isEmpty()) return seen.ifEmpty { entry.forms.take(1) }
        return entry.forms.filter { allowed -> seen.any { it.displayForm.equals(allowed.displayForm, true) } }
            .ifEmpty { entry.forms.take(1) }
    }

    fun knowledge(): PokedexEntryProgress =
        runCatching { CobblemonClient.clientPokedexData.getHighestKnowledgeFor(entry) }.getOrDefault(PokedexEntryProgress.UNREGISTERED)
}

/** 새 도감 화면용 데이터: 도감 목록(회화 본토 → 회화 비경 → 전국), 항목, 타입 색·상성. */
object DexData {
    val NATIONAL: ResourceLocation = ResourceLocation.fromNamespaceAndPath("cobblemon", "national")
    private val HOEHWA_B: ResourceLocation = ResourceLocation.fromNamespaceAndPath("wagyumon", "hoehwa_b")

    /** Cobblemon 도감 화면과 같은 목록: Wagyumon 지역 도감(항목이 있는 것) 다음 전국 도감. */
    fun dexes(): List<ResourceLocation> {
        val map = Dexes.dexEntryMap
        val ours = map.keys.filter { it.namespace == "wagyumon" && map[it]?.getEntries()?.isNotEmpty() == true }
        val list = ours + listOfNotNull(NATIONAL.takeIf { it in map })
        return list.ifEmpty { map.keys.toList() }
    }

    fun dexName(id: ResourceLocation): String = when {
        id == NATIONAL -> "전국 도감"
        id.path == "hoehwa_a" -> "회화 본토 도감"
        id.path == "hoehwa_b" -> "회화 비경 도감"
        else -> Component.translatable("cobblemon.ui.pokedex.region.${id.path}").string
    }

    fun rows(dex: ResourceLocation): List<DexRow> {
        val def = Dexes.dexEntryMap[dex] ?: return emptyList()
        val national = dex.namespace != "wagyumon"
        return def.getEntries().mapIndexedNotNull { i, entry ->
            val species = PokemonSpecies.getByIdentifier(entry.speciesId) ?: return@mapIndexedNotNull null
            DexRow(entry, species, if (national) species.nationalPokedexNumber else i + 1, dex == HOEHWA_B,
                com.wagyumon.feature.species.HoehwaDex.mark(dex))
        }.let { rows -> if (national) rows.sortedBy { it.number } else rows }
    }

    /** 폼 이름 (Cobblemon 도감 번역 키가 있으면 그 이름, normal = 기본). */
    fun formLabel(f: com.cobblemon.mod.common.api.pokedex.entry.PokedexForm?): String {
        return formName(f?.displayForm ?: return "기본")
    }

    fun formName(name: String): String {
        if (name.equals("normal", true)) return "기본"
        when (name.lowercase()) {
            "hisui" -> return "히스이의 모습"
            "alola" -> return "알로라의 모습"
            "galar" -> return "가라르의 모습"
            "paldea" -> return "팔데아의 모습"
        }
        val key = "cobblemon.ui.pokedex.info.form.${name.lowercase().replace(' ', '_')}"
        val t = net.minecraft.network.chat.Component.translatable(key).string
        return if (t == key) name else t
    }

    fun pad(n: Int) = n.toString().padStart(3, '0')

    // ---------- 타입 ----------

    /** 타입 이름 → 대표색 (RGB) */
    private val COLORS = mapOf(
        "normal" to 0xA8A77A, "fire" to 0xEE8130, "water" to 0x6390F0, "grass" to 0x7AC74C, "electric" to 0xF7D02C,
        "ice" to 0x96D9D6, "fighting" to 0xC22E28, "poison" to 0xA33EA1, "ground" to 0xE2BF65, "flying" to 0xA98FF3,
        "psychic" to 0xF95587, "bug" to 0xA6B91A, "rock" to 0xB6A136, "ghost" to 0x735797, "dragon" to 0x6F35FC,
        "dark" to 0x705746, "steel" to 0xB7B7CE, "fairy" to 0xD685AD,
    )

    fun color(type: ElementalType?): Int =
        (type?.let { COLORS[it.name.lowercase()] ?: it.hue } ?: 0x9AA0A8) or 0xFF000000.toInt()

    /** 두 번째 타입 색 (단일 타입이면 첫 번째 타입 색) — 그라데이션용. */
    fun color2(primary: ElementalType?, secondary: ElementalType?): Int = color(secondary ?: primary)

    fun typeName(type: ElementalType): String = type.displayName.string

    /** 공격 타입 순서 (상성표 행·열) */
    private val ORDER = listOf("normal", "fire", "water", "grass", "electric", "ice", "fighting", "poison", "ground",
        "flying", "psychic", "bug", "rock", "ghost", "dragon", "dark", "steel", "fairy")

    /** 공격 타입별 방어 타입 배율: 0 = 0배, 1 = 0.5배, 2 = 1배, 3 = 2배 (ORDER 순서). */
    private val CHART = listOf(
        "222222222222102212",
        "211323222223121232",
        "231122223222321222",
        "213122213121321212",
        "223112220322221222",
        "211321223322223212",
        "322223212111302331",
        "222322211222112203",
        "232132232021322232",
        "222312322223122212",
        "222222332212222012",
        "212322112132212311",
        "232223121323222212",
        "022222222232232122",
        "222222222222223210",
        "222222122232232121",
        "211213222222322213",
        "212222312222223312",
    )

    /** 방어 쪽 타입 상성: 공격 타입 → 배율 (1배는 빼고). */
    fun defenses(types: List<ElementalType>): List<Pair<ElementalType, Float>> {
        val defending = types.mapNotNull { ORDER.indexOf(it.name.lowercase()).takeIf { i -> i >= 0 } }
        if (defending.isEmpty()) return emptyList()
        return ORDER.mapIndexedNotNull { a, name ->
            val type = ElementalTypes.get(name) ?: return@mapIndexedNotNull null
            var m = 1f
            defending.forEach { d -> m *= when (CHART[a][d]) { '0' -> 0f; '1' -> 0.5f; '3' -> 2f; else -> 1f } }
            if (m == 1f) null else type to m
        }
    }

    private val EGG = mapOf("monster" to "괴수", "water_1" to "수중1", "water_2" to "수중2", "water_3" to "수중3", "bug" to "벌레",
        "flying" to "비행", "field" to "육상", "fairy" to "요정", "grass" to "식물", "human_like" to "인간형", "mineral" to "광물",
        "amorphous" to "부정형", "ditto" to "메타몽", "dragon" to "드래곤", "undiscovered" to "미발견")

    fun eggGroup(name: String) = EGG[name.lowercase()] ?: name
}
