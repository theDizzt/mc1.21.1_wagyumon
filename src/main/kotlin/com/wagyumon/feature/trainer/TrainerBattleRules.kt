package com.wagyumon.feature.trainer

/**
 * [05] level scaling and [06] basic battle rules. Pure: no Minecraft/Cobblemon types, unit-tested.
 *
 * - [levelMode] `fixed` keeps the party's written levels. Any other mode moves the NPC party so its highest member
 *   sits at (player's highest party level + offset), keeping the gaps between members, clamped to 1..100.
 * - [format] singles / doubles / triples.
 * - [partySize] 0 = whole party, otherwise the first N Pokémon able to battle (party order).
 * - [levelCap] 0 = none. Player Pokémon above it battle at the cap; with [raiseToCap] lower ones are raised to it.
 * - [fullHeal] heals the player's battle team at the start.
 *
 * Party size and level rules make the player battle with copies (battle-facility style): experience, HP and
 * PP changes are not kept. [fullHeal] alone heals the real party.
 */
data class TrainerBattleRules(
    var levelMode: String = "fixed",
    var format: String = "singles",
    var partySize: Int = 0,
    var levelCap: Int = 0,
    var raiseToCap: Boolean = false,
    var fullHeal: Boolean = false,
) {
    /** True when the player's team must be copied before the battle. */
    fun usesCopies() = partySize > 0 || levelCap > 0

    fun validate(id: String) {
        require(levelMode in LEVEL_OFFSETS) { "$id: levelMode는 ${LEVEL_OFFSETS.keys.joinToString("/")}" }
        require(format in FORMATS) { "$id: format은 ${FORMATS.joinToString("/")}" }
        require(partySize in 0..6) { "$id: 참가 수는 0(제한 없음)~6" }
        require(levelCap in 0..100) { "$id: 레벨 상한은 0(없음)~100" }
        require(!raiseToCap || levelCap > 0) { "$id: 레벨 상향은 레벨 상한을 정해야 사용할 수 있습니다." }
    }

    companion object {
        val FORMATS = listOf("singles", "doubles", "triples")
        /** Roadmap [05] tiers: offset added to the player's highest level. null = fixed levels. */
        val LEVEL_OFFSETS: Map<String, Int?> = linkedMapOf(
            "fixed" to null, "equal" to 0, "common" to 5, "uncommon" to 10, "rare" to 20, "haunted" to 25,
            "epic" to 30, "legendary" to 40, "ultimate" to 50, "drowned" to 75,
        )

        /** NPC levels after scaling; [written] are the party's own levels, [playerTop] the player's highest level. */
        fun scaledLevels(mode: String, written: List<Int>, playerTop: Int): List<Int> {
            val offset = LEVEL_OFFSETS[mode] ?: return written
            if (written.isEmpty()) return written
            val top = written.max()
            val target = playerTop.coerceIn(1, 100) + offset
            return written.map { (target - (top - it)).coerceIn(1, 100) }
        }

        /** Player level for one Pokémon under a cap (0 = no cap). */
        fun cappedLevel(level: Int, cap: Int, raise: Boolean): Int = when {
            cap <= 0 -> level
            level > cap -> cap
            raise -> cap
            else -> level
        }

        /**
         * Indices of the player's party that take part, in party order. Without [heal] fainted Pokémon are skipped
         * when a size limit applies (they could not battle anyway).
         */
        fun participants(alive: List<Boolean>, size: Int, heal: Boolean): List<Int> {
            val usable = alive.indices.filter { heal || alive[it] || size == 0 }
            return if (size > 0) usable.take(size) else usable
        }
    }
}
