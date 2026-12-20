package com.wagyumon.feature.trainer

import com.cobblemon.mod.common.api.battles.model.PokemonBattle
import com.cobblemon.mod.common.api.battles.model.ai.BattleAI
import com.cobblemon.mod.common.api.moves.MoveTemplate
import com.cobblemon.mod.common.api.moves.Moves
import com.cobblemon.mod.common.api.pokemon.stats.Stats
import com.cobblemon.mod.common.battles.pokemon.BattlePokemon
import com.cobblemon.mod.common.api.moves.categories.DamageCategories
import com.cobblemon.mod.common.battles.ActiveBattlePokemon
import com.cobblemon.mod.common.battles.BagItemActionResponse
import com.cobblemon.mod.common.battles.BagItems
import com.cobblemon.mod.common.battles.BattleSide
import com.cobblemon.mod.common.battles.DefaultActionResponse
import com.cobblemon.mod.common.battles.InBattleMove
import com.cobblemon.mod.common.battles.MoveActionResponse
import com.cobblemon.mod.common.battles.ShowdownActionResponse
import com.cobblemon.mod.common.battles.ShowdownMoveset
import com.cobblemon.mod.common.battles.SwitchActionResponse
import com.cobblemon.mod.common.battles.Targetable
import com.cobblemon.mod.common.battles.ai.RandomBattleAI
import com.cobblemon.mod.common.battles.ai.StrongBattleAI
import com.cobblemon.mod.common.battles.ai.strongBattleAI.AIUtility
import com.cobblemon.mod.common.net.messages.client.battle.BattleHealthChangePacket

/**
 * [03] per-trainer battle AI (stage 1). See docs/BATTLE_AI.md.
 *
 * - default: Cobblemon's StrongBattleAI(skill), unchanged
 * - random: Cobblemon's RandomBattleAI
 * - aggressive: always the move with the highest expected damage, never switches voluntarily
 * - story_leader: StrongBattleAI decisions, but never switches voluntarily; replacements in party order
 * - noop: test mode, always Showdown's default choice (first available move / next Pokémon)
 * - tactical (stage 2): scores every move — estimated damage with KOs first, status moves on healthy targets that can
 *   take them, stat boosts and screens while safe, recovery when low, hazards once — and switches out of a matchup
 *   that is likely to lose. Lower skill makes more mistakes. See [TacticalAI].
 */
object TrainerBattleAi {
    val MODES = listOf("default", "random", "aggressive", "tactical", "predictive", "boss", "story_leader", "noop")

    /** null = keep the AI Cobblemon created (StrongBattleAI with the trainer's skill). */
    fun create(mode: String, skill: Int): BattleAI? = when (mode) {
        "random" -> RandomBattleAI()
        "aggressive" -> AggressiveAI(skill)
        "story_leader" -> StoryLeaderAI(skill)
        "tactical" -> TacticalAI(skill)
        "predictive" -> TacticalAI(skill, predict = true)
        "boss" -> TacticalAI(skill, boss = true)
        "noop" -> NoOpAI
        else -> null
    }

    /** HP at or below this share makes the healing wrapper use an item. */
    const val HEAL_BELOW = 0.3

    /**
     * Difficulty option: the NPC uses [item] (a Cobblemon bag item such as a potion) on its active Pokémon when its HP
     * drops to [HEAL_BELOW] or less, at most [uses] times per battle. Not with the bag clause, never on a forced switch.
     */
    fun withHealing(inner: BattleAI, item: net.minecraft.world.item.Item, uses: Int, bagClause: Boolean): BattleAI =
        if (uses <= 0 || bagClause) inner else HealingAI(inner, item, uses)

    private class HealingAI(private val inner: BattleAI, private val item: net.minecraft.world.item.Item, uses: Int) : BattleAI {
        private var left = uses

        override fun choose(activeBattlePokemon: ActiveBattlePokemon, battle: PokemonBattle, aiSide: BattleSide, moveset: ShowdownMoveset?, forceSwitch: Boolean): ShowdownActionResponse {
            val pokemon = activeBattlePokemon.battlePokemon
            if (!forceSwitch && left > 0 && pokemon != null && pokemon.health > 0 && pokemon.health.toDouble() <= pokemon.maxHealth * HEAL_BELOW) {
                val stack = net.minecraft.world.item.ItemStack(item)
                val bag = BagItems.getConvertibleForStack(stack)?.getBagItem(stack)
                if (bag != null && bag.canUse(stack, battle, pokemon)) {
                    left--
                    return BagItemActionResponse(bag, pokemon, "")
                }
            }
            return inner.choose(activeBattlePokemon, battle, aiSide, moveset, forceSwitch)
        }

        override fun onHealthChange(packet: BattleHealthChangePacket) = inner.onHealthChange(packet)
    }

    // ------------------------------------------------------------------ [08] battle gimmicks

    /** Gimmicks a trainer may use, in editor order. "mega" also covers Ultra Burst. */
    val GIMMICKS = listOf("mega", "zmove", "max", "terastal")
    val GIMMICK_LABELS: Map<String, String> = linkedMapOf(
        "mega" to "메가진화", "zmove" to "Z기술", "max" to "다이맥스", "terastal" to "테라스탈",
    )

    /**
     * [08] Lets the NPC use [gimmicks] on top of [inner]'s move choice. Showdown (with Mega Showdown) only offers a gimmick
     * when the Pokémon qualifies — mega stone / Z-crystal held, tera type, dynamax — and the battle allows it.
     * - mega / Ultra Burst: as soon as it is offered
     * - terastal, dynamax: on the ace (last Pokémon in party order), or on whoever is the last one standing
     * - Z-move: on the first damaging move that has a Z version
     * Each gimmick once per battle. An answer Cobblemon would reject falls back to the plain move.
     */
    fun withGimmicks(inner: BattleAI, gimmicks: Collection<String>): BattleAI =
        if (gimmicks.isEmpty()) inner else GimmickAI(inner, gimmicks.toSet())

    private class GimmickAI(private val inner: BattleAI, private val allowed: Set<String>) : BattleAI {
        private val used = HashSet<String>()

        override fun choose(activeBattlePokemon: ActiveBattlePokemon, battle: PokemonBattle, aiSide: BattleSide, moveset: ShowdownMoveset?, forceSwitch: Boolean): ShowdownActionResponse {
            val choice = inner.choose(activeBattlePokemon, battle, aiSide, moveset, forceSwitch)
            if (forceSwitch || moveset == null || choice !is MoveActionResponse || choice.gimmickID != null) return choice
            return try { withGimmick(activeBattlePokemon, moveset, choice) ?: choice } catch (e: Exception) { choice }
        }

        private fun withGimmick(active: ActiveBattlePokemon, moveset: ShowdownMoveset, choice: MoveActionResponse): ShowdownActionResponse? {
            val index = moveset.moves.indexOfFirst { it.id == choice.moveName }
            if (index < 0) return null
            val move = moveset.moves[index]
            val damaging = Moves.getByName(move.id)?.let { it.damageCategory != DamageCategories.STATUS && it.power > 0.0 } ?: false
            val ace = isAce(active)
            // (option, Showdown gimmick id) in order of preference.
            val options = buildList {
                if (moveset.canMegaEvo) add("mega" to "mega")
                if (moveset.canUltraBurst) add("mega" to "ultra")
                if (ace && moveset.canTerastallize != null) add("terastal" to "terastal")
                if (ace && damaging && moveset.canDynamax) add("max" to "max")
                if (damaging && moveset.canZMove?.getOrNull(index) != null) add("zmove" to "zmove")
            }
            for ((option, id) in options) {
                if (option !in allowed || option in used) continue
                val response = MoveActionResponse(choice.moveName, gimmickTarget(active, move, choice.targetPnx, id), id)
                if (!response.isValid(active, moveset, false)) continue
                used += option
                return response
            }
            return null
        }

        /** Z-moves and Max Moves have their own target rules: keep the chosen target if it is allowed, else the first foe. */
        private fun gimmickTarget(active: ActiveBattlePokemon, move: InBattleMove, chosen: String?, id: String): String? {
            if (id != "zmove" && id != "max") return chosen
            val list = move.gimmickMove?.target?.let { it.targetList(active) } ?: return chosen
            if (list.isEmpty()) return null
            return list.firstOrNull { it.getPNX() == chosen }?.getPNX()
                ?: (list.firstOrNull { !it.isAllied(active) } ?: list.first()).getPNX()
        }

        /** The last Pokémon in party order, or the only one still able to fight. */
        private fun isAce(active: ActiveBattlePokemon): Boolean {
            val self = active.battlePokemon ?: return false
            val party = active.actor.pokemonList
            return party.lastOrNull()?.uuid == self.uuid || party.none { it.uuid != self.uuid && it.health > 0 }
        }

        override fun onHealthChange(packet: BattleHealthChangePacket) = inner.onHealthChange(packet)
    }

    /** Expected damage score of [move] against [target]: power × accuracy × STAB × type effectiveness. 0 for status moves. */
    private fun score(active: ActiveBattlePokemon, move: InBattleMove, target: Targetable?): Double {
        val template = Moves.getByName(move.id) ?: return 0.0
        if (template.damageCategory == DamageCategories.STATUS || template.power <= 0.0) return 0.0
        val accuracy = template.accuracy.let { if (it > 0.0 && it <= 100.0) it / 100.0 else 1.0 }
        val user = active.battlePokemon?.effectedPokemon
        val stab = if (user != null && user.types.any { it == template.elementalType }) 1.5 else 1.0
        val defender = (target as? ActiveBattlePokemon)?.battlePokemon?.effectedPokemon
        val effectiveness = defender?.types?.fold(1.0) { total, type -> total * AIUtility.getDamageMultiplier(template.elementalType, type) } ?: 1.0
        return template.power * accuracy * stab * effectiveness
    }

    /** Opponent targets of a move, or every listed target when it only hits allies/self; empty = no target needed. */
    private fun targets(active: ActiveBattlePokemon, move: InBattleMove): List<Targetable> {
        val all = move.target.targetList(active) ?: return emptyList()
        return all.filter { !it.isAllied(active) }.ifEmpty { all }
    }

    /** Highest-scoring usable move and its best target. Falls back to the first usable move when nothing deals damage. */
    fun strongestMove(active: ActiveBattlePokemon, moveset: ShowdownMoveset?): ShowdownActionResponse? {
        val usable = moveset?.moves?.filter { it.canBeUsed() }.orEmpty()
        if (usable.isEmpty()) return null
        var best: Triple<InBattleMove, Targetable?, Double>? = null
        for (move in usable) {
            val options = targets(active, move)
            val candidates: List<Targetable?> = options.ifEmpty { listOf(null) }
            for (target in candidates) {
                val value = score(active, move, target)
                if (best == null || value > best.third) best = Triple(move, target, value)
            }
        }
        val (move, target) = best ?: return null
        return if (target == null) MoveActionResponse(move.id) else MoveActionResponse(move.id, target.getPNX())
    }

    /** First Pokémon in party order that can come in, marked so a doubles partner does not pick it too. */
    fun nextInOrder(active: ActiveBattlePokemon): ShowdownActionResponse {
        val next = active.actor.pokemonList.firstOrNull { it.canBeSentOut() } ?: return DefaultActionResponse()
        next.willBeSwitchedIn = true
        return SwitchActionResponse(next.uuid)
    }

    private class AggressiveAI(skill: Int) : BattleAI {
        /** Replacement choice after a faint uses Cobblemon's matchup logic. */
        private val strong = StrongBattleAI(skill)
        override fun choose(activeBattlePokemon: ActiveBattlePokemon, battle: PokemonBattle, aiSide: BattleSide, moveset: ShowdownMoveset?, forceSwitch: Boolean): ShowdownActionResponse {
            if (forceSwitch || activeBattlePokemon.isGone()) return strong.choose(activeBattlePokemon, battle, aiSide, moveset, forceSwitch)
            return strongestMove(activeBattlePokemon, moveset) ?: DefaultActionResponse()
        }
        override fun onHealthChange(packet: BattleHealthChangePacket) = strong.onHealthChange(packet)
    }

    private class StoryLeaderAI(skill: Int) : BattleAI {
        private val strong = StrongBattleAI(skill)
        override fun choose(activeBattlePokemon: ActiveBattlePokemon, battle: PokemonBattle, aiSide: BattleSide, moveset: ShowdownMoveset?, forceSwitch: Boolean): ShowdownActionResponse {
            if (forceSwitch || activeBattlePokemon.isGone()) return nextInOrder(activeBattlePokemon)
            val choice = strong.choose(activeBattlePokemon, battle, aiSide, moveset, false)
            if (choice !is SwitchActionResponse) return choice
            // A leader stays in: undo the switch reservation and attack instead.
            activeBattlePokemon.actor.pokemonList.firstOrNull { it.uuid == choice.newPokemonId }?.willBeSwitchedIn = false
            return strongestMove(activeBattlePokemon, moveset) ?: DefaultActionResponse()
        }
        override fun onHealthChange(packet: BattleHealthChangePacket) = strong.onHealthChange(packet)
    }

    private object NoOpAI : BattleAI {
        override fun choose(activeBattlePokemon: ActiveBattlePokemon, battle: PokemonBattle, aiSide: BattleSide, moveset: ShowdownMoveset?, forceSwitch: Boolean): ShowdownActionResponse =
            DefaultActionResponse()
    }

    // ------------------------------------------------------------------ tactical (stage 2)

    private val PERSISTENT = setOf("par", "slp", "psn", "tox", "brn", "frz")
    private val SELF_KO = setOf("explosion", "selfdestruct", "mistyexplosion", "finalgambit", "memento", "healingwish", "lunardance")

    /** Showdown stat-stage multiplier. */
    private fun stageMultiplier(stage: Int): Double = if (stage >= 0) (2.0 + stage) / 2.0 else 2.0 / (2.0 - stage)

    private fun stat(bp: BattlePokemon, stat: com.cobblemon.mod.common.api.pokemon.stats.Stat): Double =
        bp.effectedPokemon.getStat(stat) * stageMultiplier(bp.statChanges[stat] ?: 0)

    private fun statusOf(bp: BattlePokemon): String? = bp.effectedPokemon.status?.status?.showdownName

    private fun hpFraction(bp: BattlePokemon): Double = if (bp.maxHealth <= 0) 0.0 else bp.health.toDouble() / bp.maxHealth

    private fun effectiveness(type: com.cobblemon.mod.common.api.types.ElementalType, defender: BattlePokemon): Double {
        val immune = AIUtility.typeImmuneAbilities[bp(defender).ability.name.lowercase()]
        if (immune == type) return 0.0
        return defender.effectedPokemon.types.fold(1.0) { total, t -> total * AIUtility.getDamageMultiplier(type, t) }
    }

    private fun bp(b: BattlePokemon) = b.effectedPokemon

    /**
     * Estimated share of [defender]'s current HP that [template] from [attacker] takes off (1.0 = a KO), with the main
     * series damage formula: level, attack/defence with stat stages, STAB, type effectiveness (incl. type-immunity
     * abilities), burn, multi-hit average and the mean damage roll. Accuracy is applied by the caller.
     */
    private fun damageShare(attacker: BattlePokemon, template: MoveTemplate, defender: BattlePokemon): Double =
        if (template.damageCategory == DamageCategories.STATUS) 0.0
        else damageShare(attacker, template.elementalType, template.damageCategory == DamageCategories.PHYSICAL,
            template.power, defender, AIUtility.multiHitMoves[template.name])

    private fun damageShare(attacker: BattlePokemon, type: com.cobblemon.mod.common.api.types.ElementalType, physical: Boolean,
                            power: Double, defender: BattlePokemon, hits: Pair<Int, Int>? = null): Double {
        if (power <= 0.0 || defender.health <= 0) return 0.0
        val a = stat(attacker, if (physical) Stats.ATTACK else Stats.SPECIAL_ATTACK)
        val d = stat(defender, if (physical) Stats.DEFENCE else Stats.SPECIAL_DEFENCE).coerceAtLeast(1.0)
        val level = bp(attacker).level
        var damage = ((2.0 * level / 5.0 + 2.0) * power * a / d) / 50.0 + 2.0
        if (bp(attacker).types.any { it == type }) damage *= 1.5
        damage *= effectiveness(type, defender)
        if (physical && statusOf(attacker) == "brn") damage *= 0.5
        hits?.let { (min, max) -> damage *= (min + max) / 2.0 }
        return damage * 0.925 / defender.health
    }

    /** Rough threat of [opponent] to [target]: a 80-power STAB hit of each of its types with its better attack stat. */
    private fun threatShare(opponent: BattlePokemon, target: BattlePokemon): Double {
        val physical = stat(opponent, Stats.ATTACK) >= stat(opponent, Stats.SPECIAL_ATTACK)
        return bp(opponent).types.maxOfOrNull { type -> damageShare(opponent, type, physical, 80.0, target) } ?: 0.0
    }

    private fun opponents(active: ActiveBattlePokemon): List<BattlePokemon> =
        active.getSide().getOppositeSide().activePokemon.mapNotNull { it.battlePokemon }.filter { it.health > 0 }

    /** How well [mon] would do against [opponent]: its best hit minus what it takes (shares of HP). */
    private fun matchup(mon: BattlePokemon, opponent: BattlePokemon): Double {
        val offence = mon.moveSet.getMoves().maxOfOrNull { move ->
            val t = move.template
            damageShare(mon, t, opponent) * t.accuracy.let { if (it in 0.01..100.0) it / 100.0 else 1.0 }
        } ?: 0.0
        return offence.coerceAtMost(1.2) - threatShare(opponent, mon).coerceAtMost(1.5)
    }

    private class TacticalAI(skill: Int, private val predict: Boolean = false, private val boss: Boolean = false) : BattleAI {
        private val strong = StrongBattleAI(skill)
        private val random = java.util.Random()
        /** Chance to pick a random move instead (skill 5 never, skill 0 about one turn in three). */
        private val mistakes = (5 - skill.coerceIn(0, 5)) * 0.07
        /** Moves used this battle per Pokémon, so boosts and hazards are not spammed. */
        private val used = HashMap<java.util.UUID, MutableMap<String, Int>>()
        private val lastSwitch = HashMap<java.util.UUID, Int>()
        private val seen = mutableSetOf<java.util.UUID>()

        /** Only consider opponents that have actually appeared. Never inspect the player's pending choice. */
        private fun likelySwitch(self: BattlePokemon, active: ActiveBattlePokemon): BattlePokemon? {
            if (!predict) return null
            val foes = opponents(active)
            foes.forEach { seen += it.uuid }
            val foe = foes.singleOrNull() ?: return null
            if (hpFraction(foe) < 0.25 || matchup(self, foe) < 0.35) return null
            return foe.actor.pokemonList.filter { it.uuid in seen && it.uuid != foe.uuid && it.health > 0 }
                .minByOrNull { matchup(self, it) }?.takeIf { matchup(self, it) < 0.0 }
        }

        override fun choose(activeBattlePokemon: ActiveBattlePokemon, battle: PokemonBattle, aiSide: BattleSide, moveset: ShowdownMoveset?, forceSwitch: Boolean): ShowdownActionResponse {
            val active = activeBattlePokemon
            if (forceSwitch || active.isGone()) return replacement(active) ?: strong.choose(active, battle, aiSide, moveset, forceSwitch)
            val self = active.battlePokemon ?: return DefaultActionResponse()
            val usable = moveset?.moves?.filter { it.canBeUsed() }.orEmpty()
            if (usable.isEmpty()) return DefaultActionResponse()
            usable.firstOrNull { it.mustBeUsed() }?.let { return respond(it, targets(active, it).firstOrNull()) }
            if (random.nextDouble() < mistakes) {
                val move = usable[random.nextInt(usable.size)]
                return respond(move, targets(active, move).randomOrNull())
            }

            var best: Triple<InBattleMove, Targetable?, Double>? = null
            var bestDamage = 0.0
            val incoming = likelySwitch(self, active)
            for (move in usable) {
                val template = Moves.getByName(move.id) ?: continue
                val candidates: List<Targetable?> = targets(active, move).ifEmpty { listOf(null) }
                for (target in candidates) {
                    val foe = (target as? ActiveBattlePokemon)?.takeIf { !it.isAllied(active) }?.battlePokemon
                    var value = value(self, template, move.id, foe, active)
                    if (incoming != null && foe != null && template.power > 0 && template.damageCategory != DamageCategories.STATUS) {
                        val coverage = this.value(self, template, move.id, incoming, active)
                        value = 0.66 * value + 0.34 * coverage
                    }
                    if (boss && template.power > 0 && template.damageCategory != DamageCategories.STATUS &&
                        move.target.name in setOf("allAdjacentFoes", "allAdjacent")) {
                        val foes = opponents(active)
                        val spread = if (foes.size > 1) 0.75 else 1.0
                        val damage = foes.sumOf { damageShare(self, template, it).coerceAtMost(1.0) }
                        val friendly = if (move.target.name == "allAdjacent") active.getSide().activePokemon
                            .mapNotNull { it.battlePokemon }.filter { it.uuid != self.uuid && it.health > 0 }
                            .sumOf { damageShare(self, template, it).coerceAtMost(1.0) } else 0.0
                        val accuracy = template.accuracy.let { if (it in 0.01..100.0) it / 100.0 else 1.0 }
                        value = (damage - friendly) * 100 * spread * accuracy
                    }
                    value += random.nextDouble() * 3.0
                    if (foe != null) bestDamage = maxOf(bestDamage, damageShare(self, template, foe))
                    if (best == null || value > best.third) best = Triple(move, target, value)
                }
            }
            if (!boss) switchOut(active, battle, moveset, self, bestDamage)?.let { return it }
            val (move, target) = best ?: return DefaultActionResponse()
            val counts = used.getOrPut(self.uuid) { HashMap() }
            counts[move.id] = (counts[move.id] ?: 0) + 1
            return respond(move, target)
        }

        private fun respond(move: InBattleMove, target: Targetable?): ShowdownActionResponse =
            if (target == null) MoveActionResponse(move.id) else MoveActionResponse(move.id, target.getPNX())

        private fun times(self: BattlePokemon, id: String) = used[self.uuid]?.get(id) ?: 0

        /** Score of using [template] on [foe] (null = no opposing target). Roughly: 100 = takes all its HP. */
        private fun value(self: BattlePokemon, template: MoveTemplate, id: String, foe: BattlePokemon?, active: ActiveBattlePokemon): Double {
            val accuracy = template.accuracy.let { if (it in 0.01..100.0) it / 100.0 else 1.0 }
            val hp = hpFraction(self)
            val foes = opponents(active)
            val threat = foes.maxOfOrNull { threatShare(it, self) } ?: 0.0
            if (template.damageCategory != DamageCategories.STATUS && template.power > 0.0) {
                if (foe == null) return 10.0
                val share = damageShare(self, template, foe)
                var v = if (share >= 1.0) 130.0 else share * 100.0
                // A priority hit that finishes, or that lands before a faster foe knocks us out.
                if (template.priority > 0 && (share >= 1.0 || (threat >= 1.0 && stat(foe, Stats.SPEED) > stat(self, Stats.SPEED)))) v += 25.0
                if (id in SELF_KO) v *= if (hp < 0.25) 1.0 else 0.15
                return v * accuracy
            }
            // Status moves
            AIUtility.statusMoves[id]?.let { status ->
                if (foe == null) return 0.0
                if (status in PERSISTENT) {
                    if (statusOf(foe) != null) return 0.0
                    if (!AIUtility.canAffectWithStatus(status, bp(foe).types, bp(foe).ability)) return 0.0
                    val faster = stat(foe, Stats.SPEED) > stat(self, Stats.SPEED)
                    val physical = stat(foe, Stats.ATTACK) > stat(foe, Stats.SPECIAL_ATTACK)
                    val base = when (status) {
                        "slp" -> 75.0
                        "par" -> if (faster) 70.0 else 45.0
                        "tox" -> 60.0
                        "brn" -> if (physical) 65.0 else 35.0
                        "frz" -> 60.0
                        else -> 45.0
                    }
                    return base * accuracy * (if (hpFraction(foe) > 0.5) 1.0 else 0.5) * (if (threat >= 1.0) 0.4 else 1.0)
                }
                if (status == "leech") return if (bp(foe).types.any { it.showdownId == "grass" } || times(self, id) > 0) 0.0 else 40.0 * accuracy
                return if (times(self, id) > 0) 0.0 else 28.0 * accuracy // confusion etc.
            }
            if (id in AIUtility.selfRecoveryMoves) return when {
                boss && hp < 0.5 && threat < 1.0 && times(self, id) < 2 -> 110.0
                hp < 0.45 -> 85.0
                hp < 0.6 -> 40.0
                else -> 0.0
            }
            AIUtility.boostFromMoves[id]?.let { boosts ->
                val maxed = boosts.keys.all { (self.statChanges[it] ?: 0) >= 2 }
                if (maxed || hp < 0.7 || threat >= 0.6) return 0.0
                return (58.0 - 20.0 * times(self, id)).coerceAtLeast(0.0)
            }
            if (id in AIUtility.setupMoves) return if (times(self, id) > 0 || threat >= 0.8) 0.0 else 50.0
            if (id in AIUtility.entryHazards) {
                val remaining = foes.firstOrNull()?.actor?.pokemonList?.count { it.health > 0 } ?: 0
                return if (times(self, id) == 0 && remaining >= 3) 45.0 else 0.0
            }
            if (id in AIUtility.protectMoves) return 0.0
            return 5.0
        }

        /** Leaves a matchup that is likely lost: we barely scratch it and it probably knocks us out. At most every 3 turns. */
        private fun switchOut(active: ActiveBattlePokemon, battle: PokemonBattle, moveset: ShowdownMoveset?, self: BattlePokemon, bestDamage: Double): ShowdownActionResponse? {
            if (moveset == null || moveset.trapped) return null
            val turn = battle.turn
            if (turn - (lastSwitch[self.uuid] ?: -10) < 3) return null
            val foe = opponents(active).firstOrNull() ?: return null
            if (hpFraction(self) < 0.3 || bestDamage >= 0.35 || threatShare(foe, self) < 0.9) return null
            val current = matchup(self, foe)
            val pick = active.actor.pokemonList
                .filter { it.canBeSentOut() && !it.willBeSwitchedIn && it.uuid != self.uuid }
                .maxByOrNull { matchup(it, foe) } ?: return null
            if (matchup(pick, foe) < current + 0.3) return null
            pick.willBeSwitchedIn = true
            lastSwitch[pick.uuid] = turn
            return SwitchActionResponse(pick.uuid)
        }

        /** After a faint: the Pokémon with the best matchup against the first opponent. */
        private fun replacement(active: ActiveBattlePokemon): ShowdownActionResponse? {
            val bench = active.actor.pokemonList.filter { it.canBeSentOut() && !it.willBeSwitchedIn }
            if (bench.isEmpty()) return null
            val foe = opponents(active).firstOrNull() ?: return nextInOrder(active)
            val pick = bench.maxBy { matchup(it, foe) }
            pick.willBeSwitchedIn = true
            return SwitchActionResponse(pick.uuid)
        }

        override fun onHealthChange(packet: BattleHealthChangePacket) = strong.onHealthChange(packet)
    }
}
