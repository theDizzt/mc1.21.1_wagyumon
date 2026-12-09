package com.wagyumon.feature.trainer

import com.cobblemon.mod.common.api.battles.model.PokemonBattle
import com.cobblemon.mod.common.api.battles.model.ai.BattleAI
import com.cobblemon.mod.common.api.moves.Moves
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
 */
object TrainerBattleAi {
    val MODES = listOf("default", "random", "aggressive", "story_leader", "noop")

    /** null = keep the AI Cobblemon created (StrongBattleAI with the trainer's skill). */
    fun create(mode: String, skill: Int): BattleAI? = when (mode) {
        "random" -> RandomBattleAI()
        "aggressive" -> AggressiveAI(skill)
        "story_leader" -> StoryLeaderAI(skill)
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

        override fun choose(active: ActiveBattlePokemon, battle: PokemonBattle, aiSide: BattleSide, moveset: ShowdownMoveset?, forceSwitch: Boolean): ShowdownActionResponse {
            val pokemon = active.battlePokemon
            if (!forceSwitch && left > 0 && pokemon != null && pokemon.health > 0 && pokemon.health.toDouble() <= pokemon.maxHealth * HEAL_BELOW) {
                val stack = net.minecraft.world.item.ItemStack(item)
                val bag = BagItems.getConvertibleForStack(stack)?.getBagItem(stack)
                if (bag != null && bag.canUse(stack, battle, pokemon)) {
                    left--
                    return BagItemActionResponse(bag, pokemon, "")
                }
            }
            return inner.choose(active, battle, aiSide, moveset, forceSwitch)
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
}
