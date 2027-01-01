package com.wagyumon.feature.editor

import com.wagyumon.compat.cobblemon.CaptureRecord
import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.abilities.Abilities
import com.cobblemon.mod.common.api.moves.Moves
import com.cobblemon.mod.common.api.pokeball.PokeBalls
import com.cobblemon.mod.common.api.pokemon.Natures
import com.cobblemon.mod.common.api.pokemon.stats.Stats
import com.cobblemon.mod.common.api.types.tera.TeraTypes
import com.cobblemon.mod.common.battles.BattleRegistry
import com.cobblemon.mod.common.pokemon.Gender
import com.cobblemon.mod.common.pokemon.Pokemon
import com.cobblemon.mod.common.pokemon.abilities.HiddenAbility
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.CobblemonBridge
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.evpoints.EvPoints
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.util.UUID

/**
 * 관리자용 포켓몬 개체 편집기 (서버 쪽).
 *
 * `/wagyumon edit <플레이어>` 로 관리자 클라이언트에 편집 화면을 띄운다. 대상은 접속 중인 플레이어의 파티와 PC.
 * 수정 요청은 [validate] 로 전부 검사한 뒤 문제가 없을 때만 [apply] 한다 (일부만 바뀌는 일이 없다).
 * 모든 수정은 서버 로그에 남는다.
 */
object PokemonEditor {
    /** IV/EV 칸 순서 (패킷과 화면도 같은 순서). */
    val STATS = listOf(Stats.HP, Stats.ATTACK, Stats.DEFENCE, Stats.SPECIAL_ATTACK, Stats.SPECIAL_DEFENCE, Stats.SPEED)
    const val MAX_IV = 31
    const val MAX_EV = EvPoints.MAX_EV
    const val MAX_EV_TOTAL = EvPoints.MAX_TOTAL
    const val MAX_FRIENDSHIP = 255
    const val MAX_NICKNAME = 32
    const val MOVE_SLOTS = 4
    const val PARTY_SLOTS = 6
    const val BOX_SLOTS = 30
    /** 추가 실패 결과를 알리는 상세 패킷의 포켓몬 id. */
    val ADD_RESULT: UUID = UUID(0L, 0L)

    fun register() {
        WagyumonNetwork.s2c(EditorOpenPayload.TYPE, EditorOpenPayload.CODEC)
        WagyumonNetwork.s2c(EditorDetailPayload.TYPE, EditorDetailPayload.CODEC)
        WagyumonNetwork.c2s(EditorSelectPayload.TYPE, EditorSelectPayload.CODEC) { payload, admin ->
            if (!isAdmin(admin)) return@c2s
            sendDetail(admin, payload.target, payload.pokemon, "", true)
        }
        WagyumonNetwork.c2s(EditorApplyPayload.TYPE, EditorApplyPayload.CODEC) { payload, admin ->
            if (!isAdmin(admin)) return@c2s
            handleApply(admin, payload)
        }
        WagyumonNetwork.c2s(EditorAddPayload.TYPE, EditorAddPayload.CODEC) { payload, admin ->
            if (!isAdmin(admin)) return@c2s
            handleAdd(admin, payload)
        }
    }

    private fun isAdmin(player: ServerPlayer): Boolean {
        if (Permissions.isAdmin(player.createCommandSourceStack())) return true
        Wagyumon.LOGGER.warn("[편집기] 권한 없는 편집 요청을 무시했습니다: {}", player.gameProfile.name)
        return false
    }

    /** 편집 화면을 연다. 관리자 클라이언트에 Wagyumon 이 없으면 false. */
    fun open(admin: ServerPlayer, target: ServerPlayer): Boolean =
        WagyumonNetwork.send(admin, EditorOpenPayload(target.uuid, com.wagyumon.feature.nickname.NicknameModule.label(target), CobblemonBridge.pc(target).boxes.size, entries(target)))

    private fun entries(target: ServerPlayer): List<EditorEntry> {
        val list = ArrayList<EditorEntry>()
        val party = CobblemonBridge.party(target)
        for (slot in 0 until party.size()) {
            party.get(slot)?.let { list += entry(it, -1, slot) }
        }
        CobblemonBridge.pc(target).boxes.forEachIndexed { boxIndex, box ->
            box.getNonEmptySlots().forEach { (slot, pokemon) -> list += entry(pokemon, boxIndex, slot) }
        }
        return list
    }

    private fun entry(pokemon: Pokemon, box: Int, slot: Int) = EditorEntry(
        uuid = pokemon.uuid,
        box = box,
        slot = slot,
        species = pokemon.species.resourceIdentifier.toString(),
        label = pokemon.getDisplayName(false).string,
        level = pokemon.level,
        shiny = pokemon.shiny,
    )

    private fun find(target: ServerPlayer, uuid: UUID): Pokemon? =
        CobblemonBridge.party(target)[uuid] ?: CobblemonBridge.pc(target)[uuid]

    private fun sendDetail(admin: ServerPlayer, targetId: UUID, pokemonId: UUID, message: String, success: Boolean) {
        val target = admin.server.playerList.getPlayer(targetId)
        val pokemon = target?.let { find(it, pokemonId) }
        val payload = if (pokemon == null) {
            EditorDetailPayload(targetId, pokemonId, null, null, "포켓몬을 찾을 수 없습니다 (대상이 접속을 끊었거나 포켓몬이 옮겨졌습니다).", false)
        } else if (!com.wagyumon.feature.species.HoehwaDex.allows(pokemon.species.resourceIdentifier)) {
            EditorDetailPayload(targetId, pokemonId, null, null, "회화 본토·비경 도감에 없는 포켓몬은 조회할 수 없습니다.", false)
        } else {
            EditorDetailPayload(targetId, pokemonId, specOf(pokemon), optionsOf(pokemon), message.take(1024), success,
                CaptureRecord.of(pokemon), OwnedPokemonFields(pokemon).fields)
        }
        WagyumonNetwork.send(admin, payload)
    }

    // ------------------------------------------------------------------ 읽기

    fun specOf(pokemon: Pokemon) = PokemonSpec(
        species = pokemon.species.resourceIdentifier.toString(),
        form = pokemon.form.name,
        level = pokemon.level,
        ivs = STATS.map { pokemon.ivs[it] ?: 0 },
        evs = STATS.map { pokemon.evs[it] ?: 0 },
        nature = pokemon.nature.name.toString(),
        mintedNature = pokemon.mintedNature?.name?.toString() ?: "",
        ability = pokemon.ability.name,
        moves = pokemon.moveSet.getMovesWithNulls().map { it?.name ?: "" }.let { it + List((MOVE_SLOTS - it.size).coerceAtLeast(0)) { "" } }.take(MOVE_SLOTS),
        shiny = pokemon.shiny,
        gender = pokemon.gender.name,
        nickname = pokemon.nickname?.string ?: "",
        ball = pokemon.caughtBall.name.toString(),
        heldItem = pokemon.heldItem().let { if (it.isEmpty) "" else BuiltInRegistries.ITEM.getKey(it.item).toString() },
        friendship = pokemon.friendship,
        teraType = pokemon.teraType.id.toString(),
        originalTrainer = pokemon.originalTrainerName ?: pokemon.originalTrainer ?: "",
    )

    fun optionsOf(pokemon: Pokemon): SpecOptions {
        val form = pokemon.form
        val abilities = form.abilities.toList()
        val forms = pokemon.species.forms.ifEmpty { listOf(pokemon.species.standardForm) }
        return SpecOptions(
            forms = forms.map { it.name },
            genders = form.possibleGenders.map { it.name },
            abilities = abilities.map { it.template.name }.distinct(),
            // 우선순위로는 구분할 수 없다 (일반 특성 LOWEST, 숨겨진 특성 LOW). 클래스로 구분한다.
            hiddenAbilities = abilities.filterIsInstance<HiddenAbility>().map { it.template.name }.distinct(),
            legalMoves = form.moves.getAllLegalMoves().map { it.name }.distinct().sorted(),
            formStats = forms.map { f -> STATS.map { f.baseStats[it] ?: 0 } },
        )
    }

    // ------------------------------------------------------------------ 수정

    private fun handleApply(admin: ServerPlayer, payload: EditorApplyPayload) {
        val target = admin.server.playerList.getPlayer(payload.target)
        if (target == null) {
            sendDetail(admin, payload.target, payload.pokemon, "", false)
            return
        }
        if (BattleRegistry.getBattleByParticipatingPlayer(target) != null) {
            sendDetail(admin, payload.target, payload.pokemon, "${com.wagyumon.feature.nickname.NicknameModule.label(target)} 님이 배틀 중이라 수정할 수 없습니다.", false)
            return
        }
        val pokemon = find(target, payload.pokemon)
        if (pokemon == null || !com.wagyumon.feature.species.HoehwaDex.allows(pokemon.species.resourceIdentifier)) {
            sendDetail(admin, payload.target, payload.pokemon, "", false)
            return
        }
        val extras = OwnedPokemonFields(pokemon)
        val baseErrors = validate(pokemon, payload.spec)
        val errors = baseErrors + listOfNotNull(payload.capture?.error(),
            if (baseErrors.isEmpty()) extras.error(payload.edits, payload.spec) else null)
        if (errors.isNotEmpty()) {
            sendDetail(admin, payload.target, payload.pokemon, "수정하지 않았습니다: " + errors.joinToString(" / "), false)
            return
        }
        val before = specOf(pokemon)
        val changed = apply(pokemon, before, payload.spec).toMutableList()
        val extraChanges = extras.applyChanges(payload.edits)
        if (payload.edits.keys.any { it.startsWith("ev:") } || before.evs != payload.spec.evs) {
            EvPoints.send(target, pokemon, "")
        }
        if (extraChanges.isNotEmpty()) changed += "확장 " + extraChanges.distinct().joinToString("·")
        payload.capture?.takeIf { it != CaptureRecord.of(pokemon) }?.let { record ->
            record.save(pokemon)
            WagyumonNetwork.send(target, record.forSummary())
            changed += "포획 기록"
        }
        if (changed.isEmpty()) {
            sendDetail(admin, payload.target, payload.pokemon, "바뀐 값이 없습니다.", true)
            return
        }
        Wagyumon.LOGGER.info(
            "[편집기] {} → {} 의 {} ({}) 수정: {}",
            admin.gameProfile.name, target.gameProfile.name, before.species, pokemon.uuid,
            changed.joinToString(", ") { field -> if (field == "포획 기록" || field.startsWith("확장 ")) field else "$field ${describe(before, field)} → ${describe(specOf(pokemon), field)}" },
        )
        sendDetail(admin, payload.target, payload.pokemon, "적용했습니다: " + changed.joinToString(", "), true)
        open(admin, target) // 목록의 이름·레벨 갱신
    }

    private fun id(text: String): ResourceLocation? = ResourceLocation.tryParse(text)

    /** 빈 자리에 새 포켓몬을 넣는다. 자리가 이미 찼거나 종이 회화도감에 없으면 거절한다. */
    private fun handleAdd(admin: ServerPlayer, payload: EditorAddPayload) {
        fun fail(message: String) { WagyumonNetwork.send(admin, EditorDetailPayload(payload.target, ADD_RESULT, null, null, message, false)) }
        val target = admin.server.playerList.getPlayer(payload.target) ?: return fail("대상 플레이어가 접속 중이 아닙니다.")
        if (BattleRegistry.getBattleByParticipatingPlayer(target) != null) return fail("${com.wagyumon.feature.nickname.NicknameModule.label(target)} 님이 배틀 중이라 추가할 수 없습니다.")
        val speciesId = id(payload.species) ?: return fail("잘못된 종 ID입니다.")
        val species = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByIdentifier(speciesId) ?: return fail("없는 종: ${payload.species}")
        if (!com.wagyumon.feature.species.HoehwaDex.allows(speciesId)) return fail("회화 본토·비경 도감에 없는 포켓몬은 추가할 수 없습니다.")
        val maxLevel = Cobblemon.config.maxPokemonLevel
        if (payload.level !in 1..maxLevel) return fail("레벨은 1~$maxLevel")
        val party = CobblemonBridge.party(target)
        val pc = CobblemonBridge.pc(target)
        val where = if (payload.box < 0) {
            if (payload.slot !in 0 until minOf(PARTY_SLOTS, party.size())) return fail("없는 파티 자리입니다.")
            if (party.get(payload.slot) != null) return fail("이미 포켓몬이 있는 자리입니다. 목록을 새로고침합니다.").also { open(admin, target) }
            "파티 ${payload.slot + 1}번"
        } else {
            if (payload.box !in pc.boxes.indices || payload.slot !in 0 until BOX_SLOTS) return fail("없는 PC 자리입니다.")
            if (pc.get(com.cobblemon.mod.common.api.storage.pc.PCPosition(payload.box, payload.slot)) != null)
                return fail("이미 포켓몬이 있는 자리입니다. 목록을 새로고침합니다.").also { open(admin, target) }
            "박스 ${payload.box + 1}의 ${payload.slot + 1}번"
        }
        val pokemon = try {
            CobblemonBridge.createPokemon("${species.resourceIdentifier} level=${payload.level}").also {
                require(it.species.resourceIdentifier == speciesId) { "포켓몬 종을 생성할 수 없습니다." }
                it.setOriginalTrainer(target.uuid)
                it.heal()
                if (payload.box < 0) party.set(payload.slot, it)
                else pc.set(com.cobblemon.mod.common.api.storage.pc.PCPosition(payload.box, payload.slot), it)
            }
        } catch (e: Exception) {
            Wagyumon.LOGGER.error("[편집기] 포켓몬 추가 실패", e)
            return fail("추가하지 못했습니다: ${e.message ?: "서버 로그 확인"}")
        }
        Wagyumon.LOGGER.info("[편집기] {} → {} 의 {}에 {} Lv.{} ({}) 추가",
            admin.gameProfile.name, target.gameProfile.name, where, speciesId, payload.level, pokemon.uuid)
        open(admin, target)
        sendDetail(admin, payload.target, pokemon.uuid, "$where 에 추가했습니다. 값을 고친 뒤 적용하세요.", true)
    }

    /** Materialize a reusable sample without touching a player's party, PC or world entities. */
    fun createFromSpec(spec: PokemonSpec): Pokemon {
        val speciesId = requireNotNull(id(spec.species)) { "잘못된 종 ID입니다." }
        val species = requireNotNull(com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByIdentifier(speciesId)) { "없는 종: ${spec.species}" }
        val pokemon = CobblemonBridge.createPokemon("${species.resourceIdentifier} level=5")
        require(pokemon.species.resourceIdentifier == speciesId) { "포켓몬 종을 생성할 수 없습니다." }
        val errors = validate(pokemon, spec)
        require(errors.isEmpty()) { errors.joinToString(" / ") }
        pokemon.form = species.forms.firstOrNull { it.name == spec.form } ?: species.standardForm
        apply(pokemon, specOf(pokemon), spec)
        pokemon.heal()
        return pokemon
    }

    /** 모든 값을 검사한다. 문제가 하나라도 있으면 아무것도 바꾸지 않는다. */
    fun validate(pokemon: Pokemon, spec: PokemonSpec): List<String> {
        val errors = ArrayList<String>()
        if (spec.species != pokemon.species.resourceIdentifier.toString()) errors += "종은 바꿀 수 없습니다"
        val form = pokemon.species.forms.firstOrNull { it.name == spec.form } ?: pokemon.species.standardForm.takeIf { it.name == spec.form }
        if (form == null) errors += "없는 폼: ${spec.form}"
        val maxLevel = Cobblemon.config.maxPokemonLevel
        if (spec.level !in 1..maxLevel) errors += "레벨은 1~$maxLevel"
        if (spec.ivs.size != STATS.size || spec.ivs.any { it !in 0..MAX_IV }) errors += "개체값은 0~$MAX_IV"
        if (spec.evs.size != STATS.size || spec.evs.any { it !in 0..MAX_EV }) errors += "노력치는 칸마다 0~$MAX_EV"
        else if (spec.evs.sum() > MAX_EV_TOTAL) errors += "노력치 합계는 $MAX_EV_TOTAL 이하 (현재 ${spec.evs.sum()})"
        if (id(spec.nature)?.let(Natures::getNature) == null) errors += "없는 성격: ${spec.nature}"
        if (spec.mintedNature.isNotEmpty() && id(spec.mintedNature)?.let(Natures::getNature) == null) errors += "없는 민트 성격: ${spec.mintedNature}"
        if (Abilities.get(spec.ability) == null) errors += "없는 특성: ${spec.ability}"
        if (spec.moves.size != MOVE_SLOTS) errors += "기술 칸은 $MOVE_SLOTS 개"
        val moves = spec.moves.filter { it.isNotEmpty() }
        if (moves.isEmpty()) errors += "기술이 하나 이상 있어야 합니다"
        moves.filter { Moves.getByName(it) == null }.forEach { errors += "없는 기술: $it" }
        if (moves.size != moves.distinct().size) errors += "같은 기술이 두 번 있습니다"
        val gender = Gender.entries.firstOrNull { it.name == spec.gender }
        if (gender == null || (form != null && gender !in form.possibleGenders)) errors += "이 포켓몬이 가질 수 없는 성별: ${spec.gender}"
        if (spec.nickname.length > MAX_NICKNAME) errors += "별명은 $MAX_NICKNAME 자 이하"
        if (id(spec.ball)?.let(PokeBalls::getPokeBall) == null) errors += "없는 볼: ${spec.ball}"
        if (spec.heldItem.isNotEmpty()) {
            val item = id(spec.heldItem)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) }
            if (item == null || item == Items.AIR) errors += "없는 아이템: ${spec.heldItem}"
        }
        if (spec.friendship !in 0..MAX_FRIENDSHIP) errors += "친밀도는 0~$MAX_FRIENDSHIP"
        if (id(spec.teraType)?.let(TeraTypes::get) == null) errors += "없는 테라 타입: ${spec.teraType}"
        if (spec.originalTrainer.length > MAX_NICKNAME) errors += "어버이 이름은 $MAX_NICKNAME 자 이하"
        return errors
    }

    /** 검사를 통과한 값 중 바뀐 것만 반영한다. 반영한 항목 이름 목록을 돌려준다. */
    private fun apply(pokemon: Pokemon, before: PokemonSpec, spec: PokemonSpec): List<String> {
        val changed = ArrayList<String>()
        // 폼을 먼저 바꾼다: 폼이 바뀌면 Cobblemon 이 특성 등을 다시 정할 수 있어서, 그 뒤에 나머지를 덮어쓴다.
        if (spec.form != before.form) {
            pokemon.form = pokemon.species.forms.firstOrNull { it.name == spec.form } ?: pokemon.species.standardForm
            changed += "폼"
        }
        if (spec.level != before.level) {
            pokemon.level = spec.level
            changed += "레벨"
        }
        if (spec.ivs != before.ivs) {
            STATS.forEachIndexed { i, stat -> pokemon.setIV(stat, spec.ivs[i]) }
            changed += "개체값"
        }
        if (spec.evs != before.evs) {
            // 감소분을 먼저 반영해 합계 제한을 지키고 HP를 0 노력치 기준으로 재계산하지 않는다.
            val evs = STATS.map { pokemon.evs.getOrDefault(it) }
            for (i in STATS.indices) if (spec.evs[i] < evs[i]) pokemon.setEV(STATS[i], spec.evs[i])
            for (i in STATS.indices) if (spec.evs[i] > evs[i]) pokemon.setEV(STATS[i], spec.evs[i])
            changed += "노력치"
        }
        if (spec.nature != before.nature) {
            pokemon.nature = Natures.getNature(id(spec.nature)!!)!!
            changed += "성격"
        }
        if (spec.mintedNature != before.mintedNature) {
            pokemon.mintedNature = if (spec.mintedNature.isEmpty()) null else Natures.getNature(id(spec.mintedNature)!!)
            changed += "민트 성격"
        }
        // 폼이 바뀌며 특성이 다시 정해졌을 수 있으므로 지금 포켓몬 값과 비교한다.
        if (spec.ability != pokemon.ability.name) {
            val template = Abilities.get(spec.ability)!!
            val potential = pokemon.form.abilities.firstOrNull { it.template.name == template.name }
            // 이 폼의 특성 목록에 없는 특성은 forced 로 넣어야 Cobblemon 이 되돌리지 않는다.
            pokemon.updateAbility(template.create(potential == null, potential?.priority ?: Priority.NORMAL))
            changed += "특성"
        }
        if (spec.moves != before.moves) {
            setMoves(pokemon, spec.moves)
            changed += "기술"
        }
        if (spec.shiny != before.shiny) {
            pokemon.shiny = spec.shiny
            changed += "색이 다른 포켓몬"
        }
        if (spec.gender != before.gender) {
            pokemon.gender = Gender.valueOf(spec.gender)
            changed += "성별"
        }
        if (spec.nickname != before.nickname) {
            pokemon.nickname = if (spec.nickname.isEmpty()) null else Component.literal(spec.nickname)
            changed += "별명"
        }
        if (spec.ball != before.ball) {
            pokemon.caughtBall = PokeBalls.getPokeBall(id(spec.ball)!!)!!
            changed += "볼"
        }
        if (spec.heldItem != before.heldItem) {
            if (spec.heldItem.isEmpty()) {
                pokemon.removeHeldItem()
            } else {
                pokemon.swapHeldItem(ItemStack(BuiltInRegistries.ITEM.get(id(spec.heldItem)!!)), false)
            }
            changed += "지닌 물건"
        }
        if (spec.friendship != before.friendship) {
            pokemon.setFriendship(spec.friendship)
            changed += "친밀도"
        }
        if (spec.teraType != before.teraType) {
            pokemon.teraType = TeraTypes.get(id(spec.teraType)!!)!!
            changed += "테라 타입"
        }
        if (spec.originalTrainer != before.originalTrainer && spec.originalTrainer.isBlank()) {
            pokemon.removeOriginalTrainer()
            changed += "어버이"
        } else if (spec.originalTrainer != before.originalTrainer) {
            // 접속 중인 플레이어 이름이면 그 플레이어로, 아니면 이름만 있는 어버이로 기록한다.
            val online = Wagyumon.server?.playerList?.getPlayerByName(spec.originalTrainer)
            if (online != null) pokemon.setOriginalTrainer(online.uuid) else pokemon.setOriginalTrainer(spec.originalTrainer)
            changed += "어버이"
        }
        return changed
    }

    /** 이미 있던 기술은 PP 상태를 유지하도록 같은 Move 객체를 다시 쓴다. */
    private fun setMoves(pokemon: Pokemon, names: List<String>) {
        val moveSet = pokemon.moveSet
        val existing = moveSet.getMoves().toMutableList()
        val next = names.filter { it.isNotEmpty() }.map { name ->
            existing.firstOrNull { it.name == name }?.also { existing.remove(it) } ?: Moves.getByName(name)!!.create()
        }
        moveSet.doWithoutEmitting {
            moveSet.clear()
            next.forEach { moveSet.add(it) }
        }
        moveSet.update()
    }

    private fun describe(spec: PokemonSpec, field: String): String = when (field) {
        "폼" -> spec.form
        "레벨" -> spec.level.toString()
        "개체값" -> spec.ivs.joinToString("/")
        "노력치" -> spec.evs.joinToString("/")
        "성격" -> spec.nature
        "민트 성격" -> spec.mintedNature.ifEmpty { "없음" }
        "특성" -> spec.ability
        "기술" -> spec.moves.joinToString("/") { it.ifEmpty { "-" } }
        "색이 다른 포켓몬" -> spec.shiny.toString()
        "성별" -> spec.gender
        "별명" -> spec.nickname.ifEmpty { "없음" }
        "볼" -> spec.ball
        "지닌 물건" -> spec.heldItem.ifEmpty { "없음" }
        "친밀도" -> spec.friendship.toString()
        "테라 타입" -> spec.teraType
        "어버이" -> spec.originalTrainer
        else -> "?"
    }
}
