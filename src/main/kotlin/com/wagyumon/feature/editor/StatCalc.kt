package com.wagyumon.feature.editor

/**
 * Main-series stat formula (same as Cobblemon). Stat order: HP, Attack, Defence, Sp. Atk, Sp. Def, Speed.
 * Pure: shared by the editor preview and tests.
 */
object StatCalc {
    /**
     * @param raised index of the stat the (effective) nature raises, [lowered] the one it lowers; null or equal = neutral.
     * @param singleHp Shedinja: HP is always 1.
     */
    fun stats(base: List<Int>, ivs: List<Int>, evs: List<Int>, level: Int, raised: Int?, lowered: Int?, singleHp: Boolean = false): List<Int> {
        require(base.size == 6 && ivs.size == 6 && evs.size == 6) { "능력치는 6개입니다." }
        val lv = level.coerceIn(1, 100)
        return (0 until 6).map { i ->
            val core = (2 * base[i] + ivs[i].coerceIn(0, 31) + evs[i].coerceIn(0, 252) / 4) * lv / 100
            if (i == 0) {
                if (singleHp) 1 else core + lv + 10
            } else {
                val value = core + 5
                when {
                    raised == lowered -> value
                    i == raised -> value * 110 / 100
                    i == lowered -> value * 90 / 100
                    else -> value
                }
            }
        }
    }
}
