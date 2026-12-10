package com.wagyumon.feature.species

import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.wagyumon.Wagyumon
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.feature.samples.PokemonSamples
import com.wagyumon.feature.trainer.TrainerConfig
import com.wagyumon.feature.trainer.TrainerParty
import net.minecraft.resources.ResourceLocation
import java.nio.file.Files

/**
 * 회화 본토·비경 도감 밖의 포켓몬을 쓰는 설정 찾기.
 *
 * 저장은 막지 않는다 (기존 트레이너·스폰이 깨지지 않도록). 편집기 저장 메시지에 경고를 붙이고,
 * `/wm dex check` 로 트레이너·프리셋·샘플·스폰 전체를 점검한다.
 */
object HoehwaDexAudit {
    /** 속성 문자열("pikachu level=5")의 종. 해석할 수 없으면 null. */
    private fun speciesOf(properties: String): ResourceLocation? = runCatching {
        PokemonProperties.parse(properties).species?.let { PokemonSpecies.getByName(it.lowercase()) ?: ResourceLocation.tryParse(it)?.let(PokemonSpecies::getByIdentifier) }
            ?.resourceIdentifier
    }.getOrNull()

    private fun outside(id: ResourceLocation?) = id != null && !HoehwaDex.allows(id)
    private fun name(id: ResourceLocation) = PokemonSpecies.getByIdentifier(id)?.name?.lowercase() ?: id.toString()

    /** 파티 목록(속성 문자열·@sample:ID)에서 도감 밖 종 이름. 없는 샘플은 건너뛴다. */
    fun partyIssues(party: List<String>): List<String> = party.mapNotNull { entry ->
        val sample = TrainerParty.sampleId(entry)
        val id = if (sample != null) runCatching { ResourceLocation.tryParse(PokemonSamples.readSpec(sample).species) }.getOrNull()
            else speciesOf(TrainerParty.split(entry).first)
        id?.takeIf(::outside)?.let(::name)
    }.distinct()

    fun speciesIssue(species: String): String? = ResourceLocation.tryParse(species)?.takeIf(::outside)?.let(::name)

    /** JSON 안의 모든 "pokemon" 문자열 값(스폰 항목)에서 도감 밖 종 이름. */
    fun spawnIssues(root: JsonElement): List<String> {
        val found = LinkedHashSet<String>()
        fun walk(e: JsonElement) {
            when {
                e.isJsonObject -> e.asJsonObject.entrySet().forEach { (k, v) ->
                    if (k == "pokemon" && v.isJsonPrimitive) speciesOf(v.asString)?.takeIf(::outside)?.let { found += name(it) }
                    else walk(v)
                }
                e.isJsonArray -> e.asJsonArray.forEach(::walk)
            }
        }
        walk(root)
        return found.toList()
    }

    /** 저장 메시지 뒤에 붙일 경고. 없으면 빈 문자열. */
    fun warning(names: Collection<String>): String {
        if (names.isEmpty()) return ""
        val shown = names.take(6).joinToString(", ")
        return " ⚠ 회화 본토·비경 도감에 없는 포켓몬: $shown" + if (names.size > 6) " 외 ${names.size - 6}종" else ""
    }

    /** 전체 점검. "위치: 종, 종" 줄 목록 (문제 없으면 빈 목록). */
    fun report(): List<String> {
        val lines = ArrayList<String>()
        fun add(where: String, names: List<String>) { if (names.isNotEmpty()) lines += "$where: ${names.joinToString(", ")}" }
        runCatching { TrainerConfig.load(false).values.forEach { add("트레이너 ${it.id}", partyIssues(it.party)) } }
            .onFailure { lines += "트레이너 설정을 읽지 못했습니다: ${it.message}" }
        val presets = ConfigManager.configDir.resolve("trainer_presets")
        if (Files.isDirectory(presets)) Files.list(presets).use { files ->
            files.filter { it.fileName.toString().endsWith(".json") }.sorted().forEach { file ->
                runCatching {
                    val party = JsonParser.parseString(Files.readString(file)).asJsonObject.getAsJsonObject("trainer")
                        ?.getAsJsonArray("party")?.map { it.asString }.orEmpty()
                    add("프리셋 ${file.fileName.toString().removeSuffix(".json")}", partyIssues(party))
                }
            }
        }
        runCatching { PokemonSamples.infos().forEach { s -> speciesIssue(s.spec.species)?.let { add("샘플 ${s.id}", listOf(it)) } } }
            .onFailure { lines += "샘플을 읽지 못했습니다: ${it.message}" }
        runCatching { com.wagyumon.feature.spawn.RegionSpawnModule.readJson() }
            .onSuccess { add("야생 스폰(region_spawns.json)", spawnIssues(it)) }
            .onFailure { lines += "스폰 설정을 읽지 못했습니다: ${it.message}" }
        if (HoehwaDex.entries().isEmpty()) lines.add(0, "회화도감 데이터를 불러오지 못했습니다 (data/wagyumon/dexes).")
        Wagyumon.LOGGER.info("[회화도감 점검] {}건{}", lines.size, if (lines.isEmpty()) "" else "\n" + lines.joinToString("\n"))
        return lines
    }
}
