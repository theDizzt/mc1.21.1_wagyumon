package com.wagyumon.feature.species

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.pokemon.FormData
import com.cobblemon.mod.common.pokemon.Pokemon
import com.cobblemon.mod.common.pokemon.Species
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.CobblemonBridge
import com.wagyumon.compat.cobblemon.SpeciesAccess
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.mixin.FormGenderAccessor
import com.wagyumon.mixin.SpeciesGenderAccessor
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import java.util.Collections
import java.util.IdentityHashMap

/**
 * 무성 종(maleRatio = -1)에도 암수를 준다. 설정은 config.json 의 genderless:
 * - maleRatio: 무성 종 전체의 수컷 비율 (기본 0.5, -1 이면 끔)
 * - exclude: 무성으로 남길 종
 * - fixed: 종별 고정 비율 (레시라무 암컷만, 스타팅 성비 등). 진화형도 따른다. maleRatio 가 -1 이어도 적용된다.
 *
 * 종 데이터와 species_additions 를 모두 읽은 직후 성비를 바꾸고, /wagyumon reload 때도 원래 값에서 다시 적용한다.
 * 이미 가진 개체는 /wagyumon reload (접속 중인 플레이어) 와 접속할 때 파티·PC 를 검사해, 지금 성비로 가질 수 없는
 * 성별(무성 포함)이면 Cobblemon 의 checkGender 로 다시 정한다. 가능한 성별은 그대로 둔다.
 */
object GenderlessGenders {
    private const val GENDERLESS = -1F

    /**
     * 처음 바꾸기 전의 값. 다시 적용할 때 여기로 되돌린 뒤 적용한다. 종 데이터가 새로 읽히면 비운다.
     * IdentityHashMap: 이 시점의 FormData 는 아직 species 가 초기화되지 않아 hashCode() 를 부르면 예외가 난다.
     */
    private val speciesOriginal = IdentityHashMap<Species, Float>()
    private val formOriginal = IdentityHashMap<FormData, Float?>()

    fun register() {
        SpeciesAccess.afterAdditions {
            speciesOriginal.clear()
            formOriginal.clear()
            apply()
        }
        ServerPlayConnectionEvents.JOIN.register { handler, _, _ -> recheck(handler.player) }
    }

    /** /wagyumon reload: 바뀐 설정으로 다시 적용하고 접속 중인 플레이어의 포켓몬을 다시 검사한다. */
    fun reload(server: MinecraftServer) {
        restore()
        apply()
        val changed = server.playerList.players.sumOf(::recheck)
        Wagyumon.LOGGER.info("[성별] 접속 중인 플레이어의 포켓몬 {}마리의 성별을 다시 정했습니다", changed)
    }

    /** 파티·PC 에서 지금 성비로 가질 수 없는 성별인 개체를 다시 정한다. 바뀐 마릿수를 돌려준다. */
    fun recheck(player: ServerPlayer): Int {
        var changed = 0
        fun check(pokemon: Pokemon) {
            val before = pokemon.gender
            try { pokemon.checkGender() } catch (e: Exception) {
                Wagyumon.LOGGER.warn("[성별] {} 의 {} 성별 검사 실패: {}", player.gameProfile.name, pokemon.species.name, e.message)
            }
            if (pokemon.gender != before) changed++
        }
        try {
            CobblemonBridge.party(player).forEach(::check)
            CobblemonBridge.pc(player).forEach(::check)
        } catch (e: Exception) {
            Wagyumon.LOGGER.warn("[성별] {} 의 포켓몬을 검사하지 못했습니다", player.gameProfile.name, e)
        }
        return changed
    }

    private fun valid(ratio: Float, what: String): Boolean {
        if (ratio in 0F..1F) return true
        Wagyumon.LOGGER.warn("[성별] {} 의 수컷 비율은 0~1 이어야 합니다: {}. 건너뜁니다.", what, ratio)
        return false
    }

    private fun restore() {
        speciesOriginal.forEach { (species, ratio) -> (species as SpeciesGenderAccessor).`wagyumon$setMaleRatio`(ratio) }
        formOriginal.forEach { (form, ratio) -> (form as FormGenderAccessor).`wagyumon$setMaleRatio`(ratio) }
    }

    private fun apply() {
        val config = ConfigManager.config.genderless
        val default = config.maleRatio.takeIf { it != GENDERLESS && valid(it, "genderless.maleRatio") }
        val excluded = config.exclude.toSet()
        val fixed = withEvolutions(config.fixed.filter { (id, ratio) -> valid(ratio, id) })
        var filled = 0
        var pinned = 0
        for (species in PokemonSpecies.species) {
            val id = species.resourceIdentifier.toString()
            val pin = fixed[id]
            when {
                pin != null -> { set(species, pin) { true }; pinned++ }
                default != null && id !in excluded -> if (set(species, default) { it == GENDERLESS }) filled++
            }
        }
        config.fixed.keys.filter { lookup(it) == null }.forEach { Wagyumon.LOGGER.warn("[성별] genderless.fixed 의 없는 종: {}", it) }
        Wagyumon.LOGGER.info("[성별] 무성 포켓몬 {}종에 암수 부여 (수컷 비율 {}), 성비 고정 {}종", filled, default ?: "끔", pinned)
    }

    private fun lookup(id: String): Species? =
        if (':' in id) ResourceLocation.tryParse(id)?.let(PokemonSpecies::getByIdentifier) else PokemonSpecies.getByName(id)

    /** 적힌 종의 진화형(모든 단계)에 같은 비율을 준다. 진화형이 직접 적혀 있으면 그 값을 쓴다. */
    private fun withEvolutions(fixed: Map<String, Float>): Map<String, Float> {
        val result = HashMap(fixed)
        fun spread(species: Species, ratio: Float, seen: MutableSet<Species>) { // seen: identity set
            for (evolution in species.evolutions) {
                val next = evolution.result.species?.let(::lookup) ?: continue
                if (!seen.add(next)) continue
                val id = next.resourceIdentifier.toString()
                if (id in fixed) continue
                result.putIfAbsent(id, ratio)
                spread(next, ratio, seen)
            }
        }
        for ((id, ratio) in fixed) lookup(id)?.let { spread(it, ratio, Collections.newSetFromMap(IdentityHashMap<Species, Boolean>()).apply { add(it) }) }
        return result
    }

    /** [replace] 가 참인 종·폼 성비를 [ratio] 로 바꾼다. 폼의 null(= 종 값을 따름)은 건드리지 않는다. */
    private fun set(species: Species, ratio: Float, replace: (Float) -> Boolean): Boolean {
        var changed = false
        if (replace(species.maleRatio)) {
            speciesOriginal.putIfAbsent(species, species.maleRatio)
            (species as SpeciesGenderAccessor).`wagyumon$setMaleRatio`(ratio)
            changed = true
        }
        for (form in species.forms) {
            val access = form as FormGenderAccessor
            val own = access.`wagyumon$getMaleRatio`() ?: continue
            if (replace(own)) {
                if (form !in formOriginal) formOriginal[form] = own
                access.`wagyumon$setMaleRatio`(ratio)
                changed = true
            }
        }
        return changed
    }
}
