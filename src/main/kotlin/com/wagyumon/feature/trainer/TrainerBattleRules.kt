package com.wagyumon.feature.trainer

/**
 * [05] level scaling and [06] basic battle rules. Pure: no Minecraft/Cobblemon types, unit-tested.
 *
 * - [levelMode] `fixed` keeps the party's written levels. Any other mode moves the NPC party so its highest member
 *   sits at (player's highest party level + offset), keeping the gaps between members, clamped to 1..100.
 * - [format] singles / doubles / triples.
 * - [partySize] 0 = whole party, otherwise the challenger selects up to N eligible Pokémon in deployment order.
 * - [levelCap] 0 = none. Player Pokémon above it battle at the cap; with [raiseToCap] lower ones are raised to it.
 * - [fullHeal] heals the player's battle team at the start.
 * - [clauses] [07] restrictions. Team rules (species/item/legendary/monotype/ohko/evasion/batonpass) are checked on
 *   the challenger's battle team before the battle; battle-time rules (sleep/bag/no_tera) go to the battle format.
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
    var clauses: MutableList<String> = mutableListOf(),
    var teamPreview: Boolean = false,
    var turnTime: Int = 0,
    var exitable: Boolean = true,
) {
    /** True when the player's team must be copied before the battle. */
    fun usesCopies() = partySize > 0 || levelCap > 0

    fun validate(id: String) {
        require(levelMode in LEVEL_OFFSETS) { "$id: levelMode는 ${LEVEL_OFFSETS.keys.joinToString("/")}" }
        require(format in FORMATS) { "$id: format은 ${FORMATS.joinToString("/")}" }
        require(partySize in 0..6) { "$id: 참가 수는 0(제한 없음)~6" }
        require(levelCap in 0..100) { "$id: 레벨 상한은 0(없음)~100" }
        require(turnTime in 0..MAX_TURN_SECONDS) { "$id: 턴 제한 시간은 0(무제한)~${MAX_TURN_SECONDS}초" }
        require(!raiseToCap || levelCap > 0) { "$id: 레벨 상향은 레벨 상한을 정해야 사용할 수 있습니다." }
        val list = requireNotNull(clauses) { "$id: clauses가 비어 있습니다." }
        list.firstOrNull { it !in CLAUSES }?.let { throw IllegalArgumentException("$id: 알 수 없는 제한 규칙 $it (${CLAUSES.joinToString("/")})") }
        require(list.distinct().size == list.size) { "$id: 제한 규칙이 중복되었습니다." }
    }

    /** Showdown/Cobblemon rule names to add to the battle format. */
    fun formatRules(): List<String> = clauses.mapNotNull { FORMAT_RULES[it] }

    /** One Pokémon of the challenger's battle team, reduced to what the team clauses look at. */
    data class Member(
        val name: String,
        val dex: Int,
        val types: List<String>,
        val item: String?,
        val legendary: Boolean,
        val moves: List<String>,
    )

    companion object {
        const val MAX_TURN_SECONDS = 600
        val FORMATS = listOf("singles", "doubles", "triples")
        /** [07] clauses in editor order. */
        val CLAUSES = listOf("species", "item", "legendary", "monotype", "ohko", "evasion", "batonpass", "sleep", "bag", "no_tera")
        val CLAUSE_LABELS: Map<String, String> = linkedMapOf(
            "species" to "같은 포켓몬 금지", "item" to "같은 지닌 물건 금지", "legendary" to "전설·환상 금지",
            "monotype" to "같은 타입만", "ohko" to "일격필살 기술 금지", "evasion" to "회피율 기술 금지",
            "batonpass" to "배턴터치 금지", "sleep" to "잠듦 1마리 제한", "bag" to "가방 아이템 금지", "no_tera" to "테라스탈 금지",
        )
        /** Clauses enforced by the battle itself: Showdown rules, and Cobblemon's own Bag Clause. */
        val FORMAT_RULES = mapOf("sleep" to "Sleep Clause Mod", "bag" to "Bag Clause", "no_tera" to "Terastal Clause")
        val OHKO_MOVES = setOf("fissure", "guillotine", "horndrill", "sheercold")
        val EVASION_MOVES = setOf("doubleteam", "minimize")

        private fun moveId(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

        /**
         * First team clause the challenger's battle [team] breaks, as a message for the player; null when it passes.
         * Battle-time clauses ([FORMAT_RULES]) are ignored here.
         */
        fun clauseViolation(clauses: Collection<String>, team: List<Member>): String? {
            if ("species" in clauses) team.groupBy { it.dex }.values.firstOrNull { it.size > 1 }?.let {
                return "같은 포켓몬을 2마리 이상 데리고 도전할 수 없습니다 (${it.first().name})."
            }
            if ("item" in clauses) team.mapNotNull { it.item }.groupBy { it }.entries.firstOrNull { it.value.size > 1 }?.let {
                return "같은 지닌 물건을 2마리 이상에게 지니게 할 수 없습니다 (${it.key})."
            }
            if ("legendary" in clauses) team.firstOrNull { it.legendary }?.let {
                return "전설·환상의 포켓몬은 참가할 수 없습니다 (${it.name})."
            }
            if ("monotype" in clauses && team.isNotEmpty()) {
                val shared = team.map { m -> m.types.map { it.lowercase() }.toSet() }.reduce { a, b -> a intersect b }
                if (shared.isEmpty()) return "참가하는 포켓몬이 모두 같은 타입을 가져야 합니다."
            }
            fun banned(key: String, moves: Set<String>, label: String): String? {
                if (key !in clauses) return null
                for (m in team) m.moves.firstOrNull { moveId(it) in moves }?.let { return "$label 기술은 사용할 수 없습니다 (${m.name}: $it)." }
                return null
            }
            return banned("ohko", OHKO_MOVES, "일격필살") ?: banned("evasion", EVASION_MOVES, "회피율 상승")
                ?: banned("batonpass", setOf("batonpass"), "배턴터치")
        }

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

        fun <K, V : Any> selectedTeam(available: Map<K, V>, picks: List<K>, limit: Int): List<V>? {
            if (picks.isEmpty() || picks.size != minOf(limit, available.size) || picks.distinct().size != picks.size) return null
            return picks.map { available[it] ?: return null }
        }
    }
}
