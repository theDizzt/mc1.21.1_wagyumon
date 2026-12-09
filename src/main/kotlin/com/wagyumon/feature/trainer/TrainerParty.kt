package com.wagyumon.feature.trainer

import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.pokemon.Pokemon
import com.wagyumon.feature.editor.PokemonEditor
import com.wagyumon.feature.samples.PokemonSampleStore
import com.wagyumon.feature.samples.PokemonSamples

/**
 * Existing properties strings and explicit sample references can coexist, in party order.
 * Either may end with a Wagyumon size suffix: `pikachu level=5 #scale=1.3`, `@sample:onix #scale=0.8`.
 */
object TrainerParty {
    const val SAMPLE_PREFIX = "@sample:"
    const val MIN_SCALE = 0.5f
    const val MAX_SCALE = 2.0f
    private val SCALE = Regex("""\s+#scale=(\S*)$""")

    /** (entry without the size suffix, raw size text or null). Pure: shared with the client editor. */
    @JvmStatic fun split(value: String): Pair<String, String?> {
        val match = SCALE.find(value) ?: return value to null
        return value.substring(0, match.range.first) to match.groupValues[1]
    }
    /** Re-attach a size text (blank = none) to an entry. */
    @JvmStatic fun join(base: String, scale: String?): String =
        if (scale.isNullOrBlank()) base.trimEnd() else "${base.trimEnd()} #scale=${scale.trim()}"

    private fun scale(value: String): Float? {
        val text = split(value).second ?: return null
        val number = requireNotNull(text.toFloatOrNull()) { "크기 배율은 숫자여야 합니다: $text" }
        require(number.isFinite() && number in MIN_SCALE..MAX_SCALE) { "크기 배율은 $MIN_SCALE~$MAX_SCALE 입니다: $text" }
        return number
    }

    fun sampleId(value: String): String? {
        val base = split(value).first
        if (!base.startsWith(SAMPLE_PREFIX)) return null
        return base.removePrefix(SAMPLE_PREFIX).also { PokemonSampleStore.checkId(it) }
    }

    /** A properties entry without `moves=`: its moves follow the level when level scaling changes it. */
    fun autoMoves(value: String): Boolean =
        sampleId(value) == null && PokemonProperties.parse(split(value).first).moves.isNullOrEmpty()

    fun validate(values: List<String>, resolveSamples: Boolean = true) {
        if (resolveSamples) { create(values); return }
        require(values.size in 1..6 && values.all { it.isNotBlank() && it.length <= 2048 }) { "파티는 1~6마리, 항목별 최대 2048자입니다." }
        values.forEach(::scale)
        // Keep the editor accessible when a referenced file was removed outside the game.
        values.forEach { if (sampleId(it) == null) create(listOf(it)) }
    }

    /** Resolve every member before assigning the party to an NPC. Copies never share HP/PP/UUID. */
    fun create(values: List<String>): List<Pokemon> {
        require(values.size in 1..6 && values.all { it.isNotBlank() && it.length <= 2048 }) { "파티는 1~6마리, 항목별 최대 2048자입니다." }
        val ids = values.map(::sampleId)
        val samples = ids.filterNotNull().distinct().associateWith(PokemonSamples::readSpec)
        return values.mapIndexed { index, text ->
            val scale = try { scale(text) } catch (e: Exception) { throw IllegalArgumentException("파티 ${index + 1}: ${e.message}", e) }
            val pokemon = ids[index]?.let { PokemonEditor.createFromSpec(samples.getValue(it)) } ?: run {
                val properties = PokemonProperties.parse(split(text).first)
                require(properties.species?.let { PokemonSpecies.getByName(it) } != null) { "알 수 없는 포켓몬: $text" }
                require(properties.level?.let { it in 1..100 } != false) { "레벨은 1~100입니다." }
                properties.create()
            }
            require(pokemon.level in 1..100) { "파티 ${index + 1}: 트레이너 포켓몬 레벨은 1~100입니다." }
            if (scale != null) pokemon.scaleModifier = scale
            pokemon
        }
    }
}
