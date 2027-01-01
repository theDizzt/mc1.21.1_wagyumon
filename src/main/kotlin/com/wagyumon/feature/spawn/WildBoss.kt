package com.wagyumon.feature.spawn

import com.cobblemon.mod.common.api.pokemon.feature.FlagSpeciesFeature
import com.cobblemon.mod.common.api.pokemon.feature.FlagSpeciesFeatureProvider
import com.cobblemon.mod.common.api.pokemon.feature.SpeciesFeatures
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.feature.evpoints.EvPoints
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
    const val FIXED_LEVEL = "wagyumon_wild_boss_level"

    fun prepare(entity: PokemonEntity, regional: Boolean, forced: Boolean) {
        val mon = entity.pokemon
        if (entity.ownerUUID != null || entity.isBattleClone() || entity.battleId != null || !mon.isWild()) return
        val cfg = ConfigManager.config.wildBoss
        val alpha = mon.isAlpha || "alpha" in mon.aspects ||
            mon.features.any { it is FlagSpeciesFeature && it.name == "alpha" && it.enabled }
        if (!forced && !alpha && !(regional && BossRules.roll(cfg.chancePercent))) return

        val targetLevel = (mon.level + 5).coerceAtMost(100)
        val stats = EvPoints.STATS
        val values = stats.map { mon.ivs.getOrDefault(it) }
        for (index in BossRules.upgrades(values)) mon.setIV(stats[index], 31)
        mon.isAlpha = true
        if (SpeciesFeatures.getFeaturesFor(mon.species).any { it is FlagSpeciesFeatureProvider && "alpha" in it.keys }) {
            FlagSpeciesFeature("alpha", true).apply(mon)
        }
        if (cfg.scale.isFinite()) mon.scaleModifier = maxOf(mon.scaleModifier, cfg.scale.coerceIn(1f, 3f))
        mon.level = targetLevel
        mon.persistentData.putInt(FIXED_LEVEL, targetLevel)
        mon.heal()
    }
}
