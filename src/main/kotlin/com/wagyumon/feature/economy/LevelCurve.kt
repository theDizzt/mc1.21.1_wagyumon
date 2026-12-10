package com.wagyumon.feature.economy

/**
 * 트레이너(유저) 레벨 곡선 (Minecraft 타입 없음, 단위 테스트 대상).
 * 레벨 n 에 도달하는 누적 경험치 = n³ - 1 (포켓몬 "보통 빠름" 곡선과 같은 모양, 레벨 1 = 0).
 */
object LevelCurve {
    const val MAX_LEVEL = 100
    val MAX_EXP: Long = total(MAX_LEVEL)

    /** 레벨 [level] 시작 누적 경험치. */
    fun total(level: Int): Long {
        val n = level.coerceIn(1, MAX_LEVEL).toLong()
        return n * n * n - 1
    }

    fun level(exp: Long): Int {
        var level = 1
        while (level < MAX_LEVEL && exp >= total(level + 1)) level++
        return level
    }

    /** (현재 레벨에서 모은 경험치, 다음 레벨까지 필요한 양). 최대 레벨이면 (0, 0). */
    fun progress(exp: Long): Pair<Long, Long> {
        val level = level(exp)
        if (level >= MAX_LEVEL) return 0L to 0L
        return (exp - total(level)) to (total(level + 1) - total(level))
    }
}
