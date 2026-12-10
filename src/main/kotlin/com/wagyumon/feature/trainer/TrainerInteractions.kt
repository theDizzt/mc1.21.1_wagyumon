package com.wagyumon.feature.trainer

import com.cobblemon.mod.common.api.callback.MoveSelectCallbacks
import com.cobblemon.mod.common.api.callback.PartySelectCallbacks
import com.cobblemon.mod.common.api.moves.BenchedMove
import com.cobblemon.mod.common.api.moves.Moves
import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.battles.BattleRegistry
import com.cobblemon.mod.common.pokemon.Pokemon
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.CobblemonBridge
import com.wagyumon.feature.economy.Money
import com.wagyumon.feature.economy.MoneyRules
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer

/**
 * [13]·[14] 포켓몬 관련 조건·결과: 보유 수 세기, 지급, 기술 가르치기, 교환.
 * 가르치기·교환은 Cobblemon 의 파티 선택·기술 선택 화면을 쓰며, 끝까지 마치면 [onDone] 으로 이벤트의 남은 결과를 잇는다.
 * 선택하는 동안 상황이 바뀔 수 있으므로(배틀 시작, 포켓몬을 PC 로 보냄, 돈을 씀) 선택한 뒤에 다시 확인한다.
 */
object TrainerInteractions {
    private fun tell(player: ServerPlayer, text: String) = player.sendSystemMessage(Component.literal("[트레이너] $text"))

    fun moveExists(id: String): Boolean = Moves.getByName(id) != null

    /** 속성 문자열 검사. [create] 면 실제 지급용(sample: 포함, 종 필수), 아니면 비교용(종이 있으면 존재 확인). */
    fun checkPokemon(value: String, create: Boolean, resolveSamples: Boolean = true) {
        if (create) { TrainerParty.validate(listOf(value), resolveSamples); return }
        val properties = PokemonProperties.parse(value)
        properties.species?.let { name ->
            val found = if (':' in name) ResourceLocation.tryParse(name)?.let { PokemonSpecies.getByIdentifier(it) } else PokemonSpecies.getByName(name)
            require(found != null) { "알 수 없는 포켓몬: $name" }
        }
    }

    private fun matcher(properties: String): (Pokemon) -> Boolean {
        if (properties.isBlank()) return { true }
        val parsed = PokemonProperties.parse(properties)
        return { parsed.matches(it) }
    }

    /** 조건 `pokemon`: 맞는 포켓몬 수 (파티 + [partyOnly] 가 아니면 PC). */
    fun count(player: ServerPlayer, properties: String, partyOnly: Boolean): Int {
        val match = matcher(properties)
        var n = CobblemonBridge.party(player).count(match)
        if (!partyOnly) n += CobblemonBridge.pc(player).count(match)
        return n
    }

    /** 결과 `pokemon`: 지급 (파티가 차면 PC). 실패하면 이유. */
    fun give(player: ServerPlayer, value: String): String? {
        val pokemon = try { TrainerParty.create(listOf(value)).single() }
            catch (e: Exception) { Wagyumon.LOGGER.error("[트레이너] 포켓몬 지급 생성 실패: {}", value, e); return "포켓몬을 만들 수 없습니다. 관리자에게 알려 주세요." }
        if (!CobblemonBridge.givePokemon(player, pokemon)) return "파티와 PC에 빈자리가 없습니다."
        tell(player, "§a${CobblemonBridge.displayName(pokemon)}을(를) 받았습니다!")
        return null
    }

    private fun battling(player: ServerPlayer) = BattleRegistry.getBattleByParticipatingPlayer(player) != null
    private fun inParty(player: ServerPlayer, pokemon: Pokemon) = CobblemonBridge.party(player).any { it.uuid == pokemon.uuid }

    /**
     * 결과 `teach_move`: [anyPokemon] 이 아니면 배울 수 있는 포켓몬(레벨업·기술머신·가르침·알·특수)만 고를 수 있다.
     * 기술이 4개면 잊을 기술을 고르고, 잊은 기술은 기억해 두어(Cobblemon 기술 교체 목록) 나중에 되돌릴 수 있다.
     * [price] 는 가르칠 때 받는다. 바로 실패하면 이유, 화면을 열었으면 null.
     */
    fun teach(player: ServerPlayer, moveId: String, anyPokemon: Boolean, price: Long, onDone: () -> Unit): String? {
        val template = Moves.getByName(moveId) ?: return "알 수 없는 기술입니다: $moveId"
        if (battling(player)) return "배틀 중에는 기술을 배울 수 없습니다."
        val moveName = template.displayName.string
        fun can(p: Pokemon) = p.moveSet.getMoves().none { it.template == template } &&
            (anyPokemon || p.form.moves.getAllLegalMoves().any { it.name == template.name })
        val party = CobblemonBridge.party(player).toList()
        if (party.none(::can)) return "$moveName 을(를) 배울 수 있는 포켓몬이 파티에 없습니다."
        if (price > 0 && Money.balance(player) < price) return "포켓달러가 부족합니다. (필요 ${MoneyRules.format(price)})"
        val title = Component.literal("$moveName 가르치기" + if (price > 0) " (${MoneyRules.format(price)})" else "")
        PartySelectCallbacks.createFromPokemon(player, title, party, ::can, { tell(it, "기술 가르치기를 취소했습니다.") }) { chosen ->
            if (!inParty(player, chosen) || battling(player) || !can(chosen)) { tell(player, "지금은 이 포켓몬에게 가르칠 수 없습니다."); return@createFromPokemon }
            fun learn(slot: Int?) {
                if (!inParty(player, chosen) || battling(player) || !can(chosen)) { tell(player, "지금은 이 포켓몬에게 가르칠 수 없습니다."); return }
                if (price > 0 && !Money.take(player.uuid, price, "trainer:teach:$moveId")) {
                    tell(player, "포켓달러가 부족합니다. (필요 ${MoneyRules.format(price)})"); return
                }
                val moves = chosen.moveSet
                if (slot == null) moves.add(template.create())
                else {
                    val old = moves.getMovesWithNulls().getOrNull(slot)
                    moves.setMove(slot, template.create())
                    if (old != null) chosen.benchedMoves.add(BenchedMove(old.template, old.raisedPpStages))
                    tell(player, "${CobblemonBridge.displayName(chosen)}은(는) ${old?.displayName?.string ?: "기술"}을(를) 잊었습니다.")
                }
                tell(player, "§a${CobblemonBridge.displayName(chosen)}은(는) $moveName 을(를) 배웠습니다!")
                onDone()
            }
            if (chosen.moveSet.hasSpace()) learn(null)
            else {
                val current = chosen.moveSet.getMovesWithNulls()
                MoveSelectCallbacks.create(player, current.filterNotNull(), { true }, { tell(it, "기술 가르치기를 취소했습니다.") }) { forget ->
                    val slot = current.indexOfFirst { it === forget }
                    if (slot < 0) tell(player, "기술을 다시 골라 주세요.") else learn(slot)
                }
            }
        }
        return null
    }

    /**
     * 결과 `trade`: 파티에서 [wanted] 종(빈칸: 아무 포켓몬, 교환 불가 표시된 포켓몬 제외)을 골라 주면 [given] 포켓몬을 받는다.
     * 바로 실패하면 이유, 화면을 열었으면 null.
     */
    fun trade(player: ServerPlayer, wanted: String, given: String, onDone: () -> Unit): String? {
        if (battling(player)) return "배틀 중에는 교환할 수 없습니다."
        // Fail before opening the screen when the configured Pokémon cannot be made.
        val preview = try { TrainerParty.create(listOf(given)).single() }
            catch (e: Exception) { Wagyumon.LOGGER.error("[트레이너] 교환 포켓몬 생성 실패: {}", given, e); return "교환할 포켓몬을 만들 수 없습니다. 관리자에게 알려 주세요." }
        fun can(p: Pokemon) = p.tradeable && com.wagyumon.feature.quest.QuestRules.speciesMatches(wanted,
            p.species.resourceIdentifier.namespace, p.species.resourceIdentifier.path)
        val party = CobblemonBridge.party(player).toList()
        val wantedName = if (wanted.isEmpty()) "포켓몬" else PokemonSpecies.getByName(wanted.substringAfter(':'))?.translatedName?.string ?: wanted
        if (party.none(::can)) return "교환할 $wantedName 이(가) 파티에 없습니다."
        val title = Component.literal("교환: $wantedName → ${CobblemonBridge.displayName(preview)}")
        PartySelectCallbacks.createFromPokemon(player, title, party, ::can, { tell(it, "교환을 취소했습니다.") }) { chosen ->
            if (!inParty(player, chosen) || battling(player) || !can(chosen)) { tell(player, "지금은 이 포켓몬을 교환할 수 없습니다."); return@createFromPokemon }
            val received = try { TrainerParty.create(listOf(given)).single() }
                catch (e: Exception) { Wagyumon.LOGGER.error("[트레이너] 교환 포켓몬 생성 실패: {}", given, e); tell(player, "교환할 포켓몬을 만들 수 없습니다."); return@createFromPokemon }
            chosen.recall()
            if (!CobblemonBridge.party(player).remove(chosen)) { tell(player, "지금은 이 포켓몬을 교환할 수 없습니다."); return@createFromPokemon }
            if (!CobblemonBridge.givePokemon(player, received)) {
                // Should not happen (a party slot was just freed): put the original back.
                CobblemonBridge.givePokemon(player, chosen)
                tell(player, "빈자리가 없어 교환하지 못했습니다."); return@createFromPokemon
            }
            Wagyumon.LOGGER.info("[트레이너 교환] {}: {} → {}", player.gameProfile.name, chosen.species.resourceIdentifier, received.species.resourceIdentifier)
            tell(player, "§a${CobblemonBridge.displayName(chosen)}을(를) 보내고 ${CobblemonBridge.displayName(received)}을(를) 받았습니다!")
            onDone()
        }
        return null
    }
}
