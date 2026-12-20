package com.wagyumon.feature.editor

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.mark.Marks
import com.cobblemon.mod.common.api.pokemon.feature.*
import com.cobblemon.mod.common.api.pokemon.status.Statuses
import com.cobblemon.mod.common.api.riding.stats.RidingStat
import com.cobblemon.mod.common.pokemon.Pokemon
import com.cobblemon.mod.common.pokemon.status.PersistentStatus
import com.wagyumon.feature.evpoints.EvPoints
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items

/** Rebuild the allowlist from the actual owned Pokémon before applying any changes. */
internal class OwnedPokemonFields(private val mon: Pokemon) {
    private data class Binding(val field: ExtraField, val valid: (String) -> Boolean, val set: (String) -> Unit)
    private val entries = linkedMapOf<String, Binding>()
    val fields get() = entries.values.map { it.field }
    private var group = "상태"

    private fun bind(key: String, label: String, value: Any, hint: String = "", choices: List<String> = emptyList(),
                     valid: (String) -> Boolean = { it in choices }, set: (String) -> Unit) {
        if (entries.size >= 256 || key.length > 256 || label.length > 256 || value.toString().length > 256 ||
            choices.size > 4096 || choices.any { it.length > 256 }) return
        entries[key] = Binding(ExtraField(group, key, label, value.toString(), hint, choices), valid, set)
    }
    private fun flag(key: String, label: String, value: Boolean, set: (Boolean) -> Unit) =
        bind(key, label, value, choices = listOf("false", "true")) { set(it.toBoolean()) }
    private fun integer(key: String, label: String, value: Int, range: IntRange, set: (Int) -> Unit) =
        bind(key, label, value, "${range.first}~${range.last}", valid = { it.toIntOrNull() in range }) { set(it.toInt()) }
    private fun decimal(key: String, label: String, value: Float, min: Float, max: Float, set: (Float) -> Unit) =
        bind(key, label, value, "$min~$max", valid = { it.toFloatOrNull()?.let { n -> n in min..max } == true }) { set(it.toFloat()) }

    init {
        integer("hp", "현재 HP", mon.currentHealth, 0..mon.maxHealth) { mon.currentHealth = it.coerceAtMost(mon.maxHealth) }
        integer("food", "포만감", mon.currentFullness, 0..mon.getMaxFullness()) { mon.currentFullness = it }
        val statuses = Statuses.getPersistentStatuses().filterIsInstance<PersistentStatus>().associateBy { it.showdownName }
        bind("status", "상태 이상", mon.status?.status?.showdownName.orEmpty(), choices = listOf("") + statuses.keys) {
            if (it.isEmpty()) mon.status = null else mon.applyStatus(statuses.getValue(it))
        }
        val cap = mon.experienceGroup.getExperience(Cobblemon.config.maxPokemonLevel)
        integer("xp", "총 경험치", mon.experience, 0..cap) { mon.setExperienceAndUpdateLevel(it) }
        flag("trade", "교환 가능", mon.tradeable) { mon.tradeable = it }
        flag("visible", "도구 표시", mon.heldItemVisible) { mon.heldItemVisible = it }
        val cosmetic = mon.cosmeticItem
        bind("cosmetic", "장식 아이템", if (cosmetic.isEmpty) "" else BuiltInRegistries.ITEM.getKey(cosmetic.item).toString(),
            valid = { v -> v.isEmpty() || ResourceLocation.tryParse(v)?.let { BuiltInRegistries.ITEM.get(it) != Items.AIR } == true }) {
            if (it.isEmpty()) mon.removeCosmeticItem() else mon.swapCosmeticItem(ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(it))), false)
        }
        decimal("scale", "크기 배율", mon.scaleModifier, 0.1f, 10f) { mon.scaleModifier = it }
        flag("alpha", "우두머리", mon.isAlpha) { mon.isAlpha = it }
        integer("dmax", "다이맥스 Lv", mon.dmaxLevel, 0..Cobblemon.config.maxDynamaxLevel) { mon.dmaxLevel = it }
        if (mon.gmaxFactor || mon.species.canGmax()) flag("gmax", "거다이맥스", mon.gmaxFactor) { mon.gmaxFactor = it }

        group = "탑승"
        decimal("stamina", "남은 기력", mon.rideStamina, 0f, 1f) { mon.rideStamina = it }
        val rideLabels = mapOf("ACCELERATION" to "가속", "SKILL" to "조작", "SPEED" to "속도", "STAMINA" to "지구력", "JUMP" to "점프")
        for (stat in RidingStat.values()) {
            val max = mon.getMaxRideBoost(stat)
            if (max > 0 && max.isFinite()) decimal("ride:${stat.name}", rideLabels[stat.name] ?: stat.name, mon.getRideBoost(stat), 0f, max) {
                mon.setRideBoost(stat, it)
            }
        }

        group = "미사용 노력치 포인트"
        EvPoints.points(mon).forEachIndexed { i, points ->
            integer("ev:$i", EvPoints.NAMES[i], points, 0..EvPoints.MAX_EV) {
                val next = EvPoints.points(mon)
                next[i] = it
                EvPoints.setPoints(mon, next)
            }
        }

        group = "대단한 특훈"
        EvPoints.STATS.forEachIndexed { i, stat ->
            val trained = mon.ivs.hyperTrainedIVs[stat]
            bind("hyper:$i", EvPoints.NAMES[i], trained?.toString().orEmpty(), "0~31 · 비우면 원래 개체값",
                valid = { it.isEmpty() || it.toIntOrNull() in 0..31 }) {
                mon.hyperTrainIV(stat, it.toIntOrNull() ?: mon.ivs.getOrDefault(stat))
            }
        }

        group = "기술 PP"
        mon.moveSet.getMoves().forEach { move ->
            val key = move.name
            integer("up:$key", "PP 상승", move.raisedPpStages, 0..3) {
                move.raisedPpStages = it
                move.currentPp = move.currentPp.coerceAtMost(move.maxPp)
                move.update()
            }
            val boosted = move.template.create().also { it.raisedPpStages = 3 }
            integer("pp:$key", "현재 PP", move.currentPp, 0..boosted.maxPp) { move.currentPp = it; move.update() }
        }

        group = "증표"
        val marks = Marks.all().associateBy { it.identifier.toString() }
        val owned = mon.marks.map { it.identifier.toString() }
        bind("mark", "대표 증표", mon.activeMark?.identifier?.toString().orEmpty(), choices = listOf("") + marks.keys) {
            val mark = marks[it]
            if (mark != null && mark !in mon.marks) mon.exchangeMark(mark, true)
            mon.activeMark = mark
        }
        if (owned.isNotEmpty()) bind("removeMark", "증표 제거", "", choices = listOf("") + owned) { id ->
            mon.marks.firstOrNull { it.identifier.toString() == id }?.let {
                if (mon.activeMark == it) mon.activeMark = null
                mon.exchangeMark(it, false)
            }
        }
        group = "박스 마킹"
        repeat(6) { i ->
            bind("marking:$i", "마킹 ${i + 1}", mon.markings.getOrNull(i) ?: 0,
                choices = listOf("0", "1", "2")) { value ->
                mon.markings = List(6) { if (i == it) value.toInt() else mon.markings.getOrNull(it) ?: 0 }
            }
        }
        group = "종별 · 모드 설정"
        speciesFields()
    }

    private fun speciesFields() {
        for (provider in SpeciesFeatures.getFeaturesFor(mon.species)) {
            val name = when (provider) {
                is FlagSpeciesFeatureProvider -> provider.keys
                is IntSpeciesFeatureProvider -> provider.keys
                is AbstractChoiceSpeciesFeatureProvider<*> -> provider.keys
                else -> continue
            }.firstOrNull() ?: continue
            val key = "feature:$name"
            val label = when (name) {
                "alpha" -> "알파 (모드)"
                "mega_evolution" -> "메가진화"
                "cosplay" -> "코스튬"
                "dance_style" -> "댄스 스타일"
                else -> name
            }
            val feature = mon.features.firstOrNull { it.name == name }
            when (provider) {
                is FlagSpeciesFeatureProvider -> flag(key, label, (feature as? FlagSpeciesFeature)?.enabled ?: false) {
                    FlagSpeciesFeature(name, it).apply(mon)
                }
                is IntSpeciesFeatureProvider -> integer(key, label, (feature as? IntSpeciesFeature)?.value ?: provider.min,
                    provider.min..provider.max) { IntSpeciesFeature(name, it).apply(mon) }
                is AbstractChoiceSpeciesFeatureProvider<*> -> {
                    val choices = when (provider) {
                        is ChoiceSpeciesFeatureProvider -> provider.choices.toList()
                        is WeightedChoiceSpeciesFeatureProvider -> provider.choices.keys.toList()
                        else -> continue
                    }
                    val current = (feature as? StringSpeciesFeature)?.value ?: provider.default ?: ""
                    val allowed = (choices + listOfNotNull(provider.default)).distinct()
                    if (allowed.isNotEmpty()) bind(key, label, current, choices = allowed) { StringSpeciesFeature(name, it).apply(mon) }
                }
            }
        }
    }

    fun error(edits: Map<String, String>, spec: PokemonSpec): String? {
        for ((key, value) in edits) {
            val binding = entries[key] ?: return "포켓몬 정보가 변경되었습니다. 다시 선택하세요."
            if (!binding.valid(value)) return "${binding.field.label} 입력 오류 ${binding.field.hint}"
        }
        if ("xp" in edits && spec.level != mon.level) return "레벨과 총 경험치는 따로 적용하세요."
        if (edits["mark"] != null && edits["mark"] == edits["removeMark"]) return "제거할 증표는 대표로 지정할 수 없습니다."
        val stored = EvPoints.points(mon)
        for (i in EvPoints.STATS.indices) {
            if ("ev:$i" !in edits && spec.evs[i] == mon.evs.getOrDefault(EvPoints.STATS[i])) continue
            val points = edits["ev:$i"]?.toInt() ?: stored[i]
            if (points + spec.evs[i] > EvPoints.MAX_EV) return "${EvPoints.NAMES[i]} 노력치와 포인트의 합은 252 이하입니다."
        }
        for (move in mon.moveSet.getMoves()) {
            val name = move.name
            if ("pp:$name" !in edits && "up:$name" !in edits) continue
            if (name !in spec.moves) return "교체한 기술의 PP는 적용 후 수정하세요."
            val check = move.template.create()
            check.raisedPpStages = edits["up:$name"]?.toInt() ?: move.raisedPpStages
            if ((edits["pp:$name"]?.toInt() ?: 0) > check.maxPp) return "$name 최대 PP는 ${check.maxPp}입니다."
        }
        return null
    }

    fun applyChanges(edits: Map<String, String>): List<String> {
        val changed = mutableListOf<String>()
        // Training, experience and form changes can rescale HP. Apply an explicit HP edit last.
        for ((key, binding) in entries.entries.sortedBy { it.key == "hp" }) {
            val next = edits[key] ?: continue
            if (next == binding.field.value) continue
            binding.set(next)
            changed += binding.field.label
        }
        if (edits.keys.any { it.startsWith("feature:") }) mon.updateAspects()
        if (changed.isNotEmpty()) mon.onChange()
        return changed
    }
}
