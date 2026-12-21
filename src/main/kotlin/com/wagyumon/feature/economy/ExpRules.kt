package com.wagyumon.feature.economy

import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * 트레이너 경험치 규칙과 바닐라 경험치 대체 비용 (Minecraft 타입 없음, 단위 테스트 대상).
 *
 * 트레이너 경험치는 포켓몬 경험치와 별개로 저장하지만, 양은 포켓몬 기준으로 정한다.
 * - 배틀(야생·트레이너): 기본적으로 배율 적용이 끝난 포켓몬 경험치 합계를 지급한다.
 * - 포획: 그 포켓몬을 쓰러뜨렸다면 얻었을 양 ([capture], Cobblemon 표준 공식).
 * - 퀘스트: 퀘스트마다 지정 (로드맵 5단계).
 */
object ExpRules {
    /** 한 번에 받는 트레이너 경험치 상한. */
    const val MAX_GAIN = 1_000_000L
    /** 인챈트 테이블: 원래 소모하던 레벨(1~3)당 포켓달러. */
    const val ENCHANT_PRICE = 500L
    /** 모루: 표시 비용(레벨)당 포켓달러. */
    const val ANVIL_PRICE = 100L

    fun trainerRate(pokemon: Double, configured: Double, follow: Boolean?): Double =
        if (follow ?: (configured == 2.0)) pokemon else configured

    /** 학습장치 등 개별 보정은 유지하고 합계에서 한 번만 반올림한다. */
    fun battle(total: Long, pokemonMultiplier: Double, trainerMultiplier: Double): Long {
        if (total <= 0 || !pokemonMultiplier.isFinite() || pokemonMultiplier <= 0 ||
            !trainerMultiplier.isFinite() || trainerMultiplier <= 0) return 0L
        if (pokemonMultiplier == trainerMultiplier) return total.coerceAtMost(MAX_GAIN)
        return (total / pokemonMultiplier * trainerMultiplier).roundToLong().coerceIn(0L, MAX_GAIN)
    }

    /**
     * 포획 경험치 = 쓰러뜨렸을 때 받을 포켓몬 경험치 (Cobblemon StandardExperienceCalculator 의 공통 부분):
     * 기본 경험치 × 상대 레벨 / 5 × ((2 × 상대 레벨 + 10) / (상대 레벨 + 내 포켓몬 레벨 + 10))^2.5 × 트레이너 경험치 배율.
     * 포켓몬마다 다른 보정(행운의알·교환·진화 직전·친밀도)은 넣지 않는다. 최소 1.
     */
    fun capture(baseYield: Int, opponentLevel: Int, receiverLevel: Int, multiplier: Double = 1.0): Long {
        if (!multiplier.isFinite() || multiplier <= 0) return 0L
        val lo = opponentLevel.coerceAtLeast(1).toDouble()
        val lp = receiverLevel.coerceAtLeast(1).toDouble()
        val raw = baseYield.coerceAtLeast(0) * lo / 5.0 * ((2 * lo + 10) / (lo + lp + 10)).pow(2.5) * multiplier.coerceAtLeast(0.0)
        return raw.roundToLong().coerceIn(1, MAX_GAIN)
    }

    /** 인챈트 테이블 [slot] 번째 줄(0~2) 비용. */
    fun enchant(slot: Int): Long = (slot.coerceIn(0, 2) + 1) * ENCHANT_PRICE
    fun anvil(cost: Int): Long = cost.coerceAtLeast(0) * ANVIL_PRICE
}
