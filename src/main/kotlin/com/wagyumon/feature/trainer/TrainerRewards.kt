package com.wagyumon.feature.trainer

import kotlin.math.roundToLong

/**
 * Difficulty option: reward multiplier. Pure, unit-tested.
 *
 * multiplier = [TrainerDefinition.rewardMultiplier] × (1 + level offset / 50 when [TrainerDefinition.levelRewardBonus]
 * and the trainer uses level scaling). Item counts and experience are scaled and rounded (an item that was given keeps
 * at least 1 unless the multiplier is 0). Reward commands can use `{x:N}`, replaced by N × multiplier (rounded),
 * e.g. `cobbledollars give {player} {x:500}`.
 */
object TrainerRewards {
    private val SCALED = Regex("\\{x:(\\d{1,9})}")
    const val MAX_COUNT = 64 * 36
    const val MAX_EXPERIENCE = 1_000_000

    fun multiplier(base: Double, levelMode: String, levelBonus: Boolean): Double {
        val offset = TrainerBattleRules.LEVEL_OFFSETS[levelMode]
        return base * if (levelBonus && offset != null) 1 + offset / 50.0 else 1.0
    }

    fun multiplier(t: TrainerDefinition) = multiplier(t.rewardMultiplier, t.rules.levelMode, t.levelRewardBonus)

    fun count(count: Int, multiplier: Double): Int =
        if (count <= 0 || multiplier <= 0.0) 0 else (count * multiplier).roundToLong().coerceIn(1, MAX_COUNT.toLong()).toInt()

    fun experience(experience: Int, multiplier: Double): Int =
        if (experience <= 0 || multiplier <= 0.0) 0 else (experience * multiplier).roundToLong().coerceAtMost(MAX_EXPERIENCE.toLong()).toInt()

    fun command(command: String, multiplier: Double): String =
        SCALED.replace(command) { (it.groupValues[1].toLong() * multiplier).roundToLong().coerceAtLeast(0).toString() }

    /**
     * Prize money (포켓달러) for a win, every win (first and repeat).
     * [fixed] > 0: exactly that amount. Otherwise [base] × opponent's highest level × [multiplier] (rounded).
     * [amulet]: doubled (Amulet Coin). Capped at MoneyRules.MAX.
     */
    fun prize(fixed: Long, base: Int, topLevel: Int, multiplier: Double, amulet: Boolean): Long {
        val amount = if (fixed > 0) fixed
            else if (base <= 0 || multiplier <= 0.0) 0L
            else (base.toLong() * topLevel.coerceIn(1, 100) * multiplier).roundToLong()
        return (if (amulet) amount * 2 else amount).coerceIn(0, com.wagyumon.feature.economy.MoneyRules.MAX)
    }

    /** [11] 보상 포켓달러 × [multiplier] (반올림, 0~MoneyRules.MAX). 상금과 달리 부적금화는 적용하지 않는다. */
    fun money(amount: Long, multiplier: Double): Long =
        if (amount <= 0 || multiplier <= 0.0) 0L
        else (amount * multiplier).roundToLong().coerceIn(0, com.wagyumon.feature.economy.MoneyRules.MAX)

    /** "1.5", "2", "0.25" */
    fun format(multiplier: Double): String =
        "%.2f".format(java.util.Locale.ROOT, multiplier).trimEnd('0').trimEnd('.')
}
