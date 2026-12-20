package com.wagyumon.feature.trainer

import kotlin.random.Random

/** Fixed positions are one-based. The normal party determines team size, even with extra candidates. */
data class TrainerBattleDraw(
    var enabled: Boolean = false,
    var duplicates: Boolean = false,
    var fixed: List<Int> = emptyList(),
    var pool: List<String> = emptyList(),
) {
    private fun key(value: String) = TrainerParty.split(value).first.trim()

    fun candidates(party: List<String>): List<String> {
        val locked = party.filterIndexed { i, _ -> i + 1 in fixed }.map(::key).toSet()
        return (party.filterIndexed { i, _ -> i + 1 !in fixed } + pool)
            .filter { duplicates || key(it) !in locked }.distinctBy(::key)
    }

    fun validate(party: List<String>) {
        require(pool.size <= 24) { "추가 후보는 최대 24마리입니다." }
        require(fixed.distinct().size == fixed.size && fixed.all { it in 1..party.size }) { "고정 슬롯을 확인하세요." }
        if (!enabled) return
        val slots = party.size - fixed.size
        require(slots > 0) { "추첨할 슬롯을 한 칸 이상 남겨 주세요." }
        val count = candidates(party).size
        require(count >= (if (duplicates) 1 else slots)) { "추첨 칸 ${slots}개에 후보 ${count}개입니다. 후보를 추가하거나 중복을 허용하세요." }
    }

    fun draw(party: List<String>, random: Random = Random.Default): List<String> {
        if (!enabled) return party
        validate(party)
        val choices = candidates(party).shuffled(random)
        var next = 0
        return party.mapIndexed { i, original ->
            when {
                i + 1 in fixed -> original
                duplicates -> choices.random(random)
                else -> choices[next++]
            }
        }
    }
}
