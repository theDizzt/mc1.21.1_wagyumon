package com.wagyumon.feature.spawn

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.battles.model.actor.ActorType
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.api.pokemon.feature.FlagSpeciesFeature
import com.cobblemon.mod.common.api.pokemon.feature.FlagSpeciesFeatureProvider
import com.cobblemon.mod.common.api.pokemon.feature.SpeciesFeatures
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.cobblemon.mod.common.pokemon.Pokemon
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.feature.evpoints.EvPoints
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import kotlin.random.Random

internal object BossRules {
    fun upgrades(ivs: List<Int>, random: Random = Random.Default): List<Int> {
        require(ivs.size == 6)
        val candidates = ivs.indices.filter { ivs[it] < 31 }
        return candidates.shuffled(random).take((3 - ivs.count { it == 31 }).coerceAtLeast(0))
    }

    fun roll(percent: Double) = percent.isFinite() && percent > 0 && Random.nextDouble(100.0) < percent.coerceAtMost(100.0)
}

internal object WildBoss {
    private const val CLAIM = "wagyumon_wild_boss_reward"

    fun prepare(entity: PokemonEntity, regional: Boolean, forced: Boolean) {
        val mon = entity.pokemon
        if (entity.ownerUUID != null || !mon.isWild()) return
        val cfg = ConfigManager.config.wildBoss
        val alpha = mon.isAlpha || "alpha" in mon.aspects ||
            mon.features.any { it is FlagSpeciesFeature && it.name == "alpha" && it.enabled }
        if (!forced && !alpha && !(regional && BossRules.roll(cfg.chancePercent))) return

        val stats = EvPoints.STATS
        val values = stats.map { mon.ivs.getOrDefault(it) }
        for (index in BossRules.upgrades(values)) mon.setIV(stats[index], 31)
        mon.isAlpha = true
        if (SpeciesFeatures.getFeaturesFor(mon.species).any { it is FlagSpeciesFeatureProvider && "alpha" in it.keys }) {
            FlagSpeciesFeature("alpha", true).apply(mon)
        }
        if (cfg.scale.isFinite()) mon.scaleModifier = maxOf(mon.scaleModifier, cfg.scale.coerceIn(1f, 3f))
        if (cfg.rewards) mon.persistentData.putString(CLAIM, mon.uuid.toString())
    }

    fun register() {
        CobblemonEvents.POKEMON_CAPTURED.subscribe(Priority.LOW) { event ->
            reward(event.player, event.pokemon)
        }
        CobblemonEvents.BATTLE_VICTORY.subscribe(Priority.LOW) { event ->
            if (event.wasWildCapture || event.battle.isPvP) return@subscribe
            val winner = event.winners.filterIsInstance<PlayerBattleActor>().firstNotNullOfOrNull { it.entity }
                ?: return@subscribe
            for (actor in event.losers.filter { it.type == ActorType.WILD }) {
                for (bp in actor.pokemonList) {
                    if (bp.effectedPokemon.currentHealth <= 0) reward(winner, bp.originalPokemon)
                }
            }
        }
    }

    private fun reward(player: ServerPlayer, mon: Pokemon) {
        if (!mon.persistentData.contains(CLAIM) || mon.persistentData.getString(CLAIM) != mon.uuid.toString()) return
        mon.persistentData.remove(CLAIM)
        mon.onChange()
        val cfg = ConfigManager.config.wildBoss
        if (!cfg.rewards) return
        val gold = BossRules.roll(cfg.goldCapPercent)
        val stack = ItemStack(if (gold) BottleCaps.gold else BottleCaps.silver)
        val name = stack.hoverName
        player.inventory.add(stack)
        if (!stack.isEmpty) player.drop(stack, false)
        player.sendSystemMessage(Component.literal("§6[야생 우두머리] §f").append(mon.getDisplayName())
            .append(" · ").append(name).append(" 1개 획득"))
    }
}
