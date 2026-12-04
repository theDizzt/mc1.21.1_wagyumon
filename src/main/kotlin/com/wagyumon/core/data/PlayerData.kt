package com.wagyumon.core.data

import java.util.UUID

/**
 * 플레이어별로 저장되는 서버 데이터.
 *
 * 스키마 변경 없이 기능을 추가할 수 있도록 범용 맵을 사용한다.
 *  - stats : 누적 수치 (포획 수, 승리 수 등)
 *  - flags : 문자열 값 (퀘스트 진행 상태, 마지막 보상 수령일 등)
 */
data class PlayerData(
    var uuid: UUID? = null,
    var lastKnownName: String = "",
    var firstJoin: Long = System.currentTimeMillis(),
    var lastSeen: Long = System.currentTimeMillis(),
    var stats: MutableMap<String, Long> = linkedMapOf(),
    var flags: MutableMap<String, String> = linkedMapOf(),
) {
    fun stat(key: String): Long = stats[key] ?: 0L

    fun increment(key: String, amount: Long = 1L): Long {
        val value = stat(key) + amount
        stats[key] = value
        return value
    }
}

/** 공용 통계 키 */
object StatKeys {
    const val CAPTURES = "captures"
    const val SHINY_CAPTURES = "shiny_captures"
    const val BATTLES_WON = "battles_won"
    const val WILD_BATTLES_WON = "wild_battles_won"
    const val PVP_BATTLES_WON = "pvp_battles_won"
    const val EVOLUTIONS = "evolutions"
}
