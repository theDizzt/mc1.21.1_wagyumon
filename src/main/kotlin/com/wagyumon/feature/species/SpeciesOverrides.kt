package com.wagyumon.feature.species

import com.cobblemon.mod.common.api.abilities.Abilities
import com.cobblemon.mod.common.api.abilities.AbilityPool
import com.wagyumon.mixin.FormDataAccessor
import com.cobblemon.mod.common.api.abilities.CommonAbility
import com.cobblemon.mod.common.api.moves.MoveTemplate
import com.cobblemon.mod.common.api.moves.Moves
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.api.pokemon.stats.Stats
import com.cobblemon.mod.common.api.types.ElementalTypes
import com.cobblemon.mod.common.pokemon.Species
import com.cobblemon.mod.common.pokemon.abilities.HiddenAbility
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.SpeciesAccess
import com.wagyumon.core.config.ConfigManager
import net.minecraft.resources.ResourceLocation
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 이 서버 전용 종 데이터 (종족값 / 특성 / 배우는 기술 / 타입).
 *
 * 저장: `config/wagyumon/species_overrides.json`. 종마다 바꾼 묶음(그룹)만 적는다. 적지 않은 묶음은 Cobblemon·애드온
 * 값을 그대로 따른다. 형식은 Cobblemon 종 파일과 같다 (abilities: "h:" 접두사, moves: "1:tackle", "tm:..." 등).
 *
 * 반영: Cobblemon 이 종 파일과 species_additions(CCC, Mega Showdown 등)를 모두 적용한 직후, 종을 초기화하고
 * 배틀 엔진(Showdown)에 넘기기 전에 [applyAll] 이 값을 덮어쓴다 (SpeciesAdditions 구독, 가장 높은 우선순위).
 * 그래서 다른 애드온보다 항상 나중에 적용되고, 배틀·도감·클라이언트 동기화가 모두 바뀐 값을 쓴다.
 * 파일을 고친 뒤에는 /reload (또는 편집기의 [반영]) 해야 적용된다.
 */
object SpeciesOverrides {
    val STATS = listOf(Stats.HP, Stats.ATTACK, Stats.DEFENCE, Stats.SPECIAL_ATTACK, Stats.SPECIAL_DEFENCE, Stats.SPEED)
    private val STAT_KEYS = listOf("hp", "attack", "defence", "special_attack", "special_defence", "speed")

    private val file = ConfigManager.configDir.resolve("species_overrides.json")
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    /** 바꾼 묶음만 값이 있다 (null = 그 묶음은 원래 값). */
    data class Override(
        val types: Pair<String, String>? = null,
        val stats: List<Int>? = null,
        val abilities: Pair<List<String>, List<String>>? = null,
        val moves: SpeciesData? = null, // levelUp / tm / egg / tutor / legacy / other 만 쓴다
    ) {
        fun isEmpty() = types == null && stats == null && abilities == null && moves == null

        /** [base] 에 이 수정을 얹은 결과. */
        fun over(base: SpeciesData) = base.copy(
            primaryType = types?.first ?: base.primaryType,
            secondaryType = types?.second ?: base.secondaryType,
            baseStats = stats ?: base.baseStats,
            abilities = abilities?.first ?: base.abilities,
            hiddenAbilities = abilities?.second ?: base.hiddenAbilities,
            levelUp = moves?.levelUp ?: base.levelUp,
            tm = moves?.tm ?: base.tm,
            egg = moves?.egg ?: base.egg,
            tutor = moves?.tutor ?: base.tutor,
            legacy = moves?.legacy ?: base.legacy,
            other = moves?.other ?: base.other,
        )

        companion object {
            /** [edited] 와 [original] 이 다른 묶음만 남긴다. */
            fun diff(original: SpeciesData, edited: SpeciesData) = Override(
                types = if (edited.sameTypes(original)) null else edited.primaryType to edited.secondaryType,
                stats = if (edited.sameStats(original)) null else edited.baseStats,
                abilities = if (edited.sameAbilities(original)) null else edited.abilities to edited.hiddenAbilities,
                moves = if (edited.sameMoves(original)) null else edited,
            )
        }
    }

    /** 파일에 저장된 수정. */
    private val saved = LinkedHashMap<String, Override>()

    /** 마지막 반영 때 실제로 적용한 수정. saved 와 다르면 "반영 대기". */
    private val applied = HashMap<String, Override>()

    /** 마지막 반영 때 덮어쓰기 직전의 값 (= 이 서버 수정이 없을 때의 값). */
    private val originals = HashMap<String, SpeciesData>()
    // Preserve the pre-mainland comparison separately from the editor's reset point.
    private var dexBase: Map<String, SpeciesData> = emptyMap()
    @Volatile internal var dexPatches: List<DexPatch> = emptyList()
        private set

    fun register() {
        load()
        SpeciesAccess.afterAdditions(::applyAll)
    }

    // ------------------------------------------------------------------ 조회

    fun species(id: String): Species? = ResourceLocation.tryParse(id)?.let { PokemonSpecies.getByIdentifier(it) }

    fun status() = SpeciesStatus(
        overridden = applied.keys.sorted(),
        pending = (saved.keys + applied.keys).filter { saved[it] != applied[it] }.distinct().sorted(),
    )

    fun live(id: String): SpeciesData? = species(id)?.let(::dataOf)

    /** 이 서버 수정이 없을 때의 값. 아직 한 번도 수정이 반영된 적 없는 종은 지금 값과 같다. */
    fun original(id: String): SpeciesData? = originals[id] ?: live(id)

    /** 저장된 수정을 반영했을 때의 값. 저장된 수정이 없으면 null. */
    fun saved(id: String): SpeciesData? {
        val override = saved[id] ?: return null
        return original(id)?.let(override::over)
    }

    fun dataOf(species: Species): SpeciesData {
        val levelUp = species.moves.levelUpMoves.flatMap { (level, moves) -> moves.map { LevelMove(level, it.name) } }
            .sortedWith(compareBy({ it.level }, { it.move }))
        val learnset = species.moves
        return SpeciesData(
            primaryType = species.primaryType.name,
            secondaryType = species.secondaryType?.name ?: "",
            baseStats = STATS.map { species.baseStats[it] ?: 0 },
            abilities = species.abilities.filterIsInstance<CommonAbility>().map { it.template.name },
            hiddenAbilities = species.abilities.filterIsInstance<HiddenAbility>().map { it.template.name },
            levelUp = levelUp,
            tm = learnset.tmMoves.map { it.name },
            egg = learnset.eggMoves.map { it.name },
            tutor = learnset.tutorMoves.map { it.name },
            legacy = learnset.legacyMoves.map { it.name },
            other = learnset.specialMoves.map { "special:${it.name}" } + learnset.formChangeMoves.map { "form_change:${it.name}" },
        )
    }

    // ------------------------------------------------------------------ 검사·저장

    fun validate(data: SpeciesData): List<String> {
        val errors = ArrayList<String>()
        if (ElementalTypes.get(data.primaryType) == null) errors += "첫 번째 타입이 올바르지 않습니다: ${data.primaryType}"
        if (data.secondaryType.isNotEmpty()) {
            if (ElementalTypes.get(data.secondaryType) == null) errors += "두 번째 타입이 올바르지 않습니다: ${data.secondaryType}"
            if (data.secondaryType == data.primaryType) errors += "두 타입이 같습니다."
        }
        if (data.baseStats.size != STATS.size) errors += "종족값은 6개여야 합니다."
        if (data.baseStats.any { it !in 1..255 }) errors += "종족값은 1~255 사이여야 합니다."
        if (data.abilities.isEmpty()) errors += "일반 특성이 하나는 있어야 합니다."
        if (data.abilities.size > 2) errors += "일반 특성은 2개까지입니다."
        if (data.hiddenAbilities.size > 1) errors += "숨겨진 특성은 1개까지입니다."
        (data.abilities + data.hiddenAbilities).filter { Abilities.get(it) == null }.forEach { errors += "없는 특성: $it" }
        val moveNames = data.levelUp.map { it.move } + data.tm + data.egg + data.tutor + data.legacy +
            data.other.map { it.substringAfter(':') }
        moveNames.distinct().filter { Moves.getByName(it) == null }.forEach { errors += "없는 기술: $it" }
        if (data.levelUp.any { it.level !in 0..1000 }) errors += "레벨업 기술의 레벨이 올바르지 않습니다."
        return errors.take(8)
    }

    /** 수정을 파일에 저장한다 (반영은 따로). 원래 값과 같아진 묶음은 저장하지 않는다. */
    fun save(id: String, edited: SpeciesData): Override {
        val base = original(id) ?: error("없는 종: $id")
        val override = Override.diff(base, edited)
        if (override.isEmpty()) saved.remove(id) else saved[id] = override
        write()
        return override
    }

    fun delete(id: String): Boolean {
        val removed = saved.remove(id) != null
        if (removed) write()
        return removed
    }

    // ------------------------------------------------------------------ 적용

    private fun applyAll() {
        // 이번 리로드에서 종 객체가 새로 만들어졌으므로 이전 원본은 버린다.
        originals.clear()
        applied.clear()
        load()
        var count = 0
        val before = applyMainland()
        for ((id, override) in saved) {
            val species = species(id)
            if (species == null) {
                Wagyumon.LOGGER.warn("[종 편집] 없는 종이라 건너뜁니다: {}", id)
                continue
            }
            try {
                originals[id] = dataOf(species)
                applyTo(species, override)
                applied[id] = override
                before.putIfAbsent(id, originals.getValue(id))
                count++
            } catch (e: Exception) {
                Wagyumon.LOGGER.error("[종 편집] {} 에 적용하지 못했습니다", id, e)
            }
        }
        dexBase = before
        refreshPatches()
        if (count > 0) Wagyumon.LOGGER.info("[종 편집] 서버 전용 종 데이터 {}종을 적용했습니다", count)
    }

    private fun refreshPatches() {
        dexPatches = (originals + dexBase).mapNotNull { (id, base) ->
            live(id)?.let { DexPatch.compare(id, base, it) }
        }
    }

    // Cobblemon 1.8.4 normally loads SpeciesAdditions only once per server.
    // Reconcile just the edited groups, keeping existing species and form references alive.
    internal fun reloadEdits(): List<SpeciesSavePayload> {
        check(load()) { "species_overrides.json을 읽지 못했습니다." }
        val updates = mutableListOf<SpeciesSavePayload>()
        for (id in status().pending) {
            val species = species(id) ?: continue
            val current = dataOf(species)
            val base = originals.getOrPut(id) { current }
            val edit = saved[id]
            val target = edit?.over(base) ?: base
            val delta = Override.diff(current, target)
            if (!delta.isEmpty()) {
                val errors = validate(target)
                if (errors.isNotEmpty()) {
                    Wagyumon.LOGGER.warn("[종 편집] {} 반영 실패: {}", id, errors)
                    continue
                }
                applyTo(species, delta)
                updates += SpeciesSavePayload(id, dataOf(species))
            }
            if (edit == null) applied.remove(id) else applied[id] = edit
        }
        if (updates.isNotEmpty()) {
            refreshPatches()
            SpeciesAccess.refreshShowdownSpecies()
        }
        return updates
    }

    fun syncClient(id: String, data: SpeciesData) {
        val current = species(id) ?: return
        applyTo(current, Override.diff(dataOf(current), data))
    }

    // Apply the bundled CSV differences first, so server edits retain priority.
    private fun applyMainland(): MutableMap<String, SpeciesData> {
        val before = linkedMapOf<String, SpeciesData>()
        val rows = checkNotNull(javaClass.getResourceAsStream("/hoehwa_a_species.json"))
            .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
        for ((key, value) in rows.entrySet()) {
            val id = "cobblemon:" + key.substringBefore('/')
            val species = species(id) ?: continue
            val form = if ('/' in key) {
                species.forms.find { it.name.equals(key.substringAfter('/'), true) } ?: continue
            } else null
            val row = value.asJsonObject
            val additions = row.remove("moves")?.asJsonArray
            val edits = fromJson(row).copy(stats = row.getAsJsonArray("stats")?.map { it.asInt })
            if (form == null) {
                before[id] = dataOf(species)
                applyTo(species, edits)
            } else {
                val access = form as FormDataAccessor
                edits.types?.let { (primary, secondary) ->
                    access.wagyumonSetPrimary(requireNotNull(ElementalTypes.get(primary)))
                    access.wagyumonSetSecondary(secondary.takeIf { it.isNotEmpty() }?.let { ElementalTypes.get(it) })
                }
                edits.stats?.let { stats ->
                    SpeciesAccess.setFormStats(species, form, STATS, stats)
                }
                edits.abilities?.let { (common, hidden) ->
                    val pool = AbilityPool()
                    replaceAbilities(pool, common, hidden)
                    access.wagyumonSetAbilities(pool)
                }
            }
            if (additions != null) {
                val moves = if (form == null) species.moves else {
                    val access = form as FormDataAccessor
                    SpeciesAccess.copyMoves(access.wagyumonGetMoves() ?: species.moves).also {
                        access.wagyumonSetMoves(it)
                    }
                }
                for (entry in additions) {
                    val move = Moves.getByName(entry.asString)
                    if (move != null) SpeciesAccess.addRecallMove(moves, move)
                    else Wagyumon.LOGGER.warn("[회화본토] {} 기술 없음: {}", key, entry)
                }
            }
        }
        return before
    }

    private fun applyTo(species: Species, override: Override) {
        override.types?.let { (primary, secondary) ->
            val p = ElementalTypes.get(primary) ?: error("없는 타입: $primary")
            val s = if (secondary.isEmpty()) null else ElementalTypes.get(secondary) ?: error("없는 타입: $secondary")
            SpeciesAccess.setTypes(species, p, s)
        }
        override.stats?.let { stats -> STATS.forEachIndexed { i, stat -> species.baseStats[stat] = stats[i] } }
        override.abilities?.let { (common, hidden) ->
            replaceAbilities(species.abilities, common, hidden)
        }
        override.moves?.let { moves -> replaceMoves(species, moves) }
    }

    private fun replaceAbilities(pool: AbilityPool, common: List<String>, hidden: List<String>) {
        // 조건부 특성 같은 다른 종류는 그대로 둔다.
        val kept = pool.filter { it !is CommonAbility && it !is HiddenAbility }
        pool.clear()
        common.forEach { name -> CommonAbility(Abilities.get(name) ?: error("없는 특성: $name")).let { pool.add(it.priority, it) } }
        hidden.forEach { name -> HiddenAbility(Abilities.get(name) ?: error("없는 특성: $name")).let { pool.add(it.priority, it) } }
        kept.forEach { pool.add(it.priority, it) }
    }

    private fun replaceMoves(species: Species, moves: SpeciesData) {
        val learnset = species.moves
        fun template(name: String): MoveTemplate = Moves.getByName(name) ?: error("없는 기술: $name")

        @Suppress("UNCHECKED_CAST")
        val levelUp = learnset.levelUpMoves as MutableMap<Int, MutableList<MoveTemplate>>
        levelUp.clear()
        moves.levelUp.sortedBy { it.level }.forEach { levelUp.getOrPut(it.level) { ArrayList() } += template(it.move) }
        fun replace(list: List<MoveTemplate>, names: List<String>) {
            @Suppress("UNCHECKED_CAST")
            val target = list as MutableList<MoveTemplate>
            target.clear()
            names.forEach { target += template(it) }
        }
        replace(learnset.tmMoves, moves.tm)
        replace(learnset.eggMoves, moves.egg)
        replace(learnset.tutorMoves, moves.tutor)
        replace(learnset.legacyMoves, moves.legacy)
        replace(learnset.specialMoves, moves.other.filter { it.startsWith("special:") }.map { it.substringAfter(':') })
        replace(learnset.formChangeMoves, moves.other.filter { it.startsWith("form_change:") }.map { it.substringAfter(':') })
    }

    // ------------------------------------------------------------------ 파일

    private fun load(): Boolean {
        if (!Files.exists(file)) {
            saved.clear()
            return true
        }
        val next = hashMapOf<String, Override>()
        try {
            val root = Files.newBufferedReader(file).use { JsonParser.parseReader(it).asJsonObject }
            for ((id, element) in root.entrySet()) {
                runCatching { fromJson(element.asJsonObject) }
                    .onSuccess { if (!it.isEmpty()) next[id] = it }
                    .onFailure {
                        Wagyumon.LOGGER.error("[종 편집] {} 항목을 읽지 못했습니다: {}", id, it.message)
                        saved[id]?.let { old -> next[id] = old }
                    }
            }
            saved.clear()
            saved.putAll(next)
            return true
        } catch (e: Exception) {
            Wagyumon.LOGGER.error("[종 편집] species_overrides.json 을 읽지 못했습니다. 서버 전용 종 데이터를 적용하지 않습니다.", e)
            return false
        }
    }

    private fun write() {
        Files.createDirectories(file.parent)
        val root = JsonObject()
        saved.toSortedMap().forEach { (id, override) -> root.add(id, toJson(override)) }
        val tmp = file.resolveSibling("species_overrides.json.tmp")
        Files.newBufferedWriter(tmp).use { gson.toJson(root, it) }
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun strings(list: List<String>) = JsonArray().also { array -> list.forEach(array::add) }

    private fun toJson(o: Override) = JsonObject().apply {
        o.types?.let { (p, s) -> add("types", strings(listOf(p) + listOfNotNull(s.ifEmpty { null }))) }
        o.stats?.let { stats -> add("baseStats", JsonObject().also { obj -> STAT_KEYS.forEachIndexed { i, key -> obj.addProperty(key, stats[i]) } }) }
        o.abilities?.let { (common, hidden) -> add("abilities", strings(common + hidden.map { "h:$it" })) }
        o.moves?.let { m ->
            add("moves", strings(
                m.levelUp.sortedWith(compareBy({ it.level }, { it.move })).map { "${it.level}:${it.move}" } +
                    m.tm.map { "tm:$it" } + m.egg.map { "egg:$it" } + m.tutor.map { "tutor:$it" } +
                    m.legacy.map { "legacy:$it" } + m.other,
            ))
        }
    }

    private fun fromJson(obj: JsonObject): Override {
        val types = obj.getAsJsonArray("types")?.map { it.asString }?.let { it[0] to (it.getOrNull(1) ?: "") }
        val stats = obj.getAsJsonObject("baseStats")?.let { s -> STAT_KEYS.map { s.get(it)?.asInt ?: error("baseStats.$it 없음") } }
        val abilities = obj.getAsJsonArray("abilities")?.map { it.asString }?.let { all ->
            all.filterNot { it.startsWith("h:") } to all.filter { it.startsWith("h:") }.map { it.removePrefix("h:") }
        }
        val moves = obj.getAsJsonArray("moves")?.map { it.asString }?.let(::parseMoves)
        return Override(types, stats, abilities, moves)
    }

    /** Cobblemon 형식 기술 목록 → SpeciesData (기술 칸만 채움). */
    fun parseMoves(lines: List<String>): SpeciesData {
        val levelUp = ArrayList<LevelMove>()
        val tm = ArrayList<String>()
        val egg = ArrayList<String>()
        val tutor = ArrayList<String>()
        val legacy = ArrayList<String>()
        val other = ArrayList<String>()
        for (line in lines) {
            val prefix = line.substringBefore(':', "")
            val move = line.substringAfter(':')
            when {
                prefix.toIntOrNull() != null -> levelUp += LevelMove(prefix.toInt(), move)
                prefix == "tm" -> tm += move
                prefix == "egg" -> egg += move
                prefix == "tutor" -> tutor += move
                prefix == "legacy" -> legacy += move
                else -> other += line
            }
        }
        return SpeciesData("", "", emptyList(), emptyList(), emptyList(), levelUp, tm, egg, tutor, legacy, other)
    }
}
