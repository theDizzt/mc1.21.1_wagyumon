package com.wagyumon.feature.trainer

import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.pokemon.Pokemon
import com.wagyumon.feature.editor.PokemonEditor
import com.wagyumon.feature.samples.PokemonSampleStore
import com.wagyumon.feature.samples.PokemonSamples

/** Existing properties strings and explicit sample references can coexist, in party order. */
object TrainerParty {
    const val SAMPLE_PREFIX = "@sample:"

    fun sampleId(value: String): String? {
        if (!value.startsWith(SAMPLE_PREFIX)) return null
        return value.removePrefix(SAMPLE_PREFIX).also { PokemonSampleStore.checkId(it) }
    }

    fun validate(values: List<String>, resolveSamples: Boolean = true) {
        if (resolveSamples) { create(values); return }
        require(values.size in 1..6 && values.all { it.isNotBlank() && it.length <= 2048 }) { "파티는 1~6마리, 항목별 최대 2048자입니다." }
        // Keep the editor accessible when a referenced file was removed outside the game.
        values.forEach { if (sampleId(it) == null) create(listOf(it)) }
    }

    /** Resolve every member before assigning the party to an NPC. Copies never share HP/PP/UUID. */
    fun create(values: List<String>): List<Pokemon> {
        require(values.size in 1..6 && values.all { it.isNotBlank() && it.length <= 2048 }) { "파티는 1~6마리, 항목별 최대 2048자입니다." }
        val ids = values.map(::sampleId)
        val samples = ids.filterNotNull().distinct().associateWith(PokemonSamples::readSpec)
        return values.mapIndexed { index, text ->
            val pokemon = ids[index]?.let { PokemonEditor.createFromSpec(samples.getValue(it)) } ?: run {
                val properties = PokemonProperties.parse(text)
                require(properties.species?.let { PokemonSpecies.getByName(it) } != null) { "알 수 없는 포켓몬: $text" }
                require(properties.level?.let { it in 1..100 } != false) { "레벨은 1~100입니다." }
                properties.create()
            }
            require(pokemon.level in 1..100) { "파티 ${index + 1}: 트레이너 포켓몬 레벨은 1~100입니다." }
            pokemon
        }
    }
}
