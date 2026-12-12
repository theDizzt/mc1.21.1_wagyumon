package com.wagyumon.core.data

import java.util.UUID

/**
 * 플레이어별로 저장되는 서버 데이터.
 *
 * 스키마 변경 없이 기능을 추가할 수 있도록 범용 맵을 사용한다.
 *  - stats : 누적 수치 (포획 수, 승리 수 등)
 *  - flags : 문자열 값 (퀘스트 진행 상태, 마지막 보상 수령일 등)
 *
 * 필드 이름·구조를 바꿀 때는 [CURRENT_VERSION] 을 올리고 PlayerDataStore 의 마이그레이션에 변환 단계를 추가한다.
 */
data class PlayerData(
    /** 저장 형식 버전. 버전 필드가 없던 파일은 0 으로 읽힌다. */
    var dataVersion: Int = CURRENT_VERSION,
    var uuid: UUID? = null,
    var lastKnownName: String = "",
    var firstJoin: Long = System.currentTimeMillis(),
    var lastSeen: Long = System.currentTimeMillis(),
    /** 여행 시작(처음 닉네임을 정한) 시각. 0 = 아직 시작 전. 기능 도입 전에 닉네임이 있던 유저는 첫 접속 시각으로 채운다. 관리자가 유저 데이터 화면에서 고칠 수 있다. */
    var journeyStart: Long = 0L,
    var stats: MutableMap<String, Long> = linkedMapOf(),
    var flags: MutableMap<String, String> = linkedMapOf(),
    /** [19] 끝까지 본 NPC 대화 (오래된 것부터). 퀘스트 로그 "대화 기록". DialogueLogRules 가 크기를 제한한다. */
    var dialogueLog: MutableList<DialogueRecord> = mutableListOf(),
) {
    fun stat(key: String): Long = stats[key] ?: 0L

    fun increment(key: String, amount: Long = 1L): Long {
        val value = stat(key) + amount
        stats[key] = value
        return value
    }

    companion object {
        const val CURRENT_VERSION = 1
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
    const val PLAY_SECONDS = "play_seconds"
    const val BATTLES_LOST = "battles_lost"
    const val TRAINER_BATTLES_WON = "trainer_battles_won"
    const val PVP_BATTLES_LOST = "pvp_battles_lost"
    const val TRADES = "trades"
    /** 첫 전당 등록 시각 (epoch 밀리초). 없으면 아직 등록 전. */
    const val HALL_OF_FAME_FIRST = "hall_of_fame.first"
    const val HALL_OF_FAME_COUNT = "hall_of_fame.count"
}

/**
 * [19] One conversation the player read to the end: the lines as shown then (nickname filled in), so later edits do not
 * change history. [quests]: quests in progress whose giver/reporter was this NPC at the time.
 */
data class DialogueRecord(
    var trainer: String = "",
    var name: String = "",
    var lines: List<String> = emptyList(),
    var hash: String = "",
    var first: Long = 0L,
    var last: Long = 0L,
    var count: Int = 1,
    var quests: List<String> = emptyList(),
)
