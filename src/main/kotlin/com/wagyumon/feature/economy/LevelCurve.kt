package com.wagyumon.feature.economy

/**
 * 트레이너(유저) 레벨 곡선 (Minecraft 타입 없음, 단위 테스트 대상).
 * 레벨 1 = 누적 0, 레벨 2~100 에 도달하는 누적 경험치는 [THRESHOLDS] (기획 표, 최대 Lv.100 = 12,334,889).
 */
object LevelCurve {
    const val MAX_LEVEL = 100

    /** THRESHOLDS[i] = 레벨 i + 2 에 도달하는 누적 경험치. */
    private val THRESHOLDS = longArrayOf(
        377L, 886L, 1_593L, 2_564L, 3_865L, 5_562L, 7_721L, 10_408L,
        13_689L, 17_870L, 22_777L, 28_476L, 35_033L, 42_514L, 50_985L, 60_512L,
        71_161L, 82_998L, 96_089L, 110_932L, 127_161L, 144_842L, 164_041L, 184_824L,
        207_257L, 231_406L, 257_337L, 285_116L, 314_809L, 347_260L, 381_757L, 418_366L,
        457_153L, 498_184L, 541_525L, 587_242L, 635_401L, 686_068L, 739_309L, 796_590L,
        856_577L, 919_336L, 984_933L, 1_053_434L, 1_124_905L, 1_199_412L, 1_277_021L, 1_357_798L,
        1_441_809L, 1_531_639L, 1_624_835L, 1_721_463L, 1_821_589L, 1_925_279L, 2_032_599L, 2_143_615L,
        2_258_393L, 2_376_999L, 2_499_499L, 2_630_494L, 2_765_515L, 2_904_628L, 3_047_899L, 3_195_394L,
        3_347_179L, 3_503_320L, 3_663_883L, 3_828_934L, 3_998_539L, 4_180_927L, 4_368_001L, 4_559_827L,
        4_756_471L, 4_957_999L, 5_164_477L, 5_375_971L, 5_592_547L, 5_814_271L, 6_041_209L, 6_288_120L,
        6_540_377L, 6_798_046L, 7_061_193L, 7_329_884L, 7_604_185L, 7_884_162L, 8_169_881L, 8_461_408L,
        8_758_809L, 9_088_598L, 9_424_393L, 9_766_260L, 10_114_265L, 10_468_474L, 10_828_953L, 11_195_768L,
        11_568_985L, 11_948_670L, 12_334_889L,
    )

    val MAX_EXP: Long = total(MAX_LEVEL)

    init { check(THRESHOLDS.size == MAX_LEVEL - 1) }

    /** 레벨 [level] 시작 누적 경험치. */
    fun total(level: Int): Long {
        val n = level.coerceIn(1, MAX_LEVEL)
        return if (n == 1) 0L else THRESHOLDS[n - 2]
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
