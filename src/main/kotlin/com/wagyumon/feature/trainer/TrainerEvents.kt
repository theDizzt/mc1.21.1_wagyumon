package com.wagyumon.feature.trainer

/**
 * [13] 조건, [14] 결과, [12] 이벤트 (1단계). Minecraft 타입 없음: 검사·설명·검증만 하고 단위 테스트한다.
 *
 * - 조건 [NpcCondition]: badge(배지 보유) · badge_count(배지 N개 이상) · trainer(트레이너에게 N번 이상 승리) ·
 *   flag(플래그 값, value 가 비면 "켜짐") · item(아이템 N개 이상 소지) · money(포켓달러 N 이상) · level(트레이너 레벨 N 이상). negate 면 반대.
 * - 결과 [NpcAction]: message(대사) · item(아이템 지급) · command(서버 권한 명령) · flag(플래그 설정, 값 "-" 는 지움) · heal(파티 회복) ·
 *   money(포켓달러 지급, count 가 음수면 차감 — 모자라면 그 이벤트의 남은 결과를 멈춤).
 * - 이벤트 [NpcEvent]: trigger(interact 말 걸기 · win 플레이어 승리 · lose 플레이어 패배) 때 조건이 모두 맞으면 결과를 차례로 실행.
 *   once 면 플레이어마다 한 번.
 *
 * 플래그는 플레이어 데이터의 `custom.<키>` 에 저장해 시스템 기록(trainer.* 등)과 섞이지 않는다.
 */
data class NpcCondition(
    var type: String = "badge",
    var id: String = "",
    var value: String = "",
    var count: Int = 1,
    var negate: Boolean = false,
)

data class NpcAction(
    var type: String = "message",
    var id: String = "",
    var value: String = "",
    var count: Int = 1,
)

data class NpcEvent(
    var trigger: String = "interact",
    var once: Boolean = false,
    var conditions: MutableList<NpcCondition> = mutableListOf(),
    var actions: MutableList<NpcAction> = mutableListOf(),
)

/**
 * [10]·[11]·[09] 조건부 분기. 위에서부터 조건이 모두 맞는 첫 변형 하나만 적용한다 (조건이 없으면 항상 맞음).
 * 빈 대사·메시지는 기본값을 그대로 쓰고, 보상은 기본 보상(첫/반복)에 **더해서** 승리마다 지급한다.
 * [bypassRematch] 면 재도전 제한(쿨타임·1회·하루 1회)을 무시한다.
 */
data class TrainerVariant(
    var conditions: MutableList<NpcCondition> = mutableListOf(),
    var dialogue: MutableList<String> = mutableListOf(),
    var winMessage: String = "",
    var loseMessage: String = "",
    var bypassRematch: Boolean = false,
    var rewards: MutableList<TrainerReward> = mutableListOf(),
    var experience: Int = 0,
    var rewardCommands: MutableList<String> = mutableListOf(),
)

/** 조건 검사에 필요한 플레이어 정보. */
interface NpcFacts {
    fun badges(): Set<String>
    fun trainerWins(id: String): Long
    /** `custom.<key>` 값, 없으면 null. */
    fun flag(key: String): String?
    fun items(id: String): Int
    fun money(): Long = 0
    /** 트레이너(유저) 레벨. */
    fun level(): Int = 1
    /** 퀘스트 [id] 가 [state] 인가 (QuestRules.STATES). */
    fun quest(id: String, state: String): Boolean = false
}

object TrainerEvents {
    val CONDITION_TYPES = listOf("badge", "badge_count", "trainer", "flag", "item", "money", "level", "quest")
    val ACTION_TYPES = listOf("message", "item", "command", "flag", "heal", "money", "shop", "quest_start", "quest_complete")
    val TRIGGERS = listOf("interact", "win", "lose")
    val FLAG_KEY = Regex("[a-z0-9_.:-]{1,64}")
    private val ID = Regex("[a-z0-9_-]{1,48}")
    const val FLAG_PREFIX = "custom."
    const val MAX_CONDITIONS = 8
    const val MAX_ACTIONS = 8
    const val MAX_EVENTS = 16
    const val MAX_VARIANTS = 8
    /** 조건 `quest` 상태 표시 이름. */
    val QUEST_STATE_LABELS = linkedMapOf("done" to "완료", "active" to "진행 중", "ready" to "보고 가능", "available" to "받을 수 있음", "not_started" to "받지 않음")

    /** 조건이 모두 맞는 첫 변형, 없으면 null. */
    fun variant(variants: List<TrainerVariant>, facts: NpcFacts): TrainerVariant? = variants.firstOrNull { unmet(it.conditions, facts).isEmpty() }

    fun validateVariants(where: String, variants: List<TrainerVariant>, itemExists: (String) -> Boolean) {
        require(variants.size <= MAX_VARIANTS) { "$where: 조건부 변형은 최대 $MAX_VARIANTS 개" }
        variants.forEachIndexed { i, v ->
            val at = "$where 변형 ${i + 1}"
            validateConditions(at, requireNotNull(v.conditions) { "$at: conditions가 비었습니다." }, itemExists)
            val dialogue = requireNotNull(v.dialogue) { "$at: dialogue가 비었습니다." }
            require(dialogue.size <= 12 && dialogue.all { it.length <= 512 }) { "$at: 대사는 최대 12줄, 줄당 512자" }
            require((v.winMessage ?: "").length <= 512 && (v.loseMessage ?: "").length <= 512) { "$at: 결과 대사는 최대 512자" }
            val rewards = requireNotNull(v.rewards) { "$at: rewards가 비었습니다." }
            require(rewards.size <= 16 && v.experience in 0..10000) { "$at: 추가 보상 최대 16종, 경험치 0~10000" }
            rewards.forEach { require(itemExists(it.item) && it.count in 1..64) { "$at: 알 수 없는 보상 아이템 또는 수량: ${it.item}" } }
            val commands = requireNotNull(v.rewardCommands) { "$at: rewardCommands가 비었습니다." }
            require(commands.size <= 8 && commands.all { it.isNotBlank() && it.length <= 256 && it.none(Char::isISOControl) }) { "$at: 보상 명령어는 최대 8개, 각 1~256자" }
        }
    }

    fun test(c: NpcCondition, facts: NpcFacts): Boolean {
        val result = when (c.type) {
            "badge" -> c.id in facts.badges()
            "badge_count" -> facts.badges().size >= c.count
            "trainer" -> facts.trainerWins(c.id) >= c.count.coerceAtLeast(1)
            "flag" -> facts.flag(c.id).let { v -> if (c.value.isEmpty()) v != null && v.isNotEmpty() && v != "false" else v == c.value }
            "item" -> facts.items(c.id) >= c.count
            "money" -> facts.money() >= c.count
            "level" -> facts.level() >= c.count
            "quest" -> facts.quest(c.id, c.value.ifEmpty { "done" })
            else -> false
        }
        return result != c.negate
    }

    /** 맞지 않는 조건들 (모두 맞으면 빈 목록). */
    fun unmet(conditions: List<NpcCondition>, facts: NpcFacts): List<NpcCondition> = conditions.filterNot { test(it, facts) }

    /** 플레이어에게 보여 줄 조건 설명. [badgeName]·[trainerName]·[itemName] 으로 ID 를 이름으로 바꾼다. */
    fun describe(
        c: NpcCondition,
        badgeName: (String) -> String = { it },
        trainerName: (String) -> String = { it },
        itemName: (String) -> String = { it },
        questName: (String) -> String = { it },
    ): String {
        val no = c.negate
        return when (c.type) {
            "badge" -> "${badgeName(c.id)} ${if (no) "없음" else "보유"}"
            "badge_count" -> if (no) "배지 ${c.count}개 미만" else "배지 ${c.count}개 이상"
            "trainer" -> "${trainerName(c.id)}에게 ${if (no) "승리하지 않음" else if (c.count > 1) "${c.count}번 승리" else "승리"}"
            "flag" -> "진행 조건(${c.id}${if (c.value.isEmpty()) "" else "=${c.value}"}) ${if (no) "아님" else "충족"}"
            "item" -> "${itemName(c.id)} ${c.count}개 ${if (no) "미만" else "이상"}"
            "money" -> "${com.wagyumon.feature.economy.MoneyRules.format(c.count.toLong())} ${if (no) "미만" else "이상"}"
            "level" -> "트레이너 레벨 ${c.count} ${if (no) "미만" else "이상"}"
            "quest" -> "퀘스트 '${questName(c.id)}' ${QUEST_STATE_LABELS[c.value.ifEmpty { "done" }] ?: c.value}${if (no) " 아님" else ""}"
            else -> c.type
        }
    }

    /** 잘못된 값이 있으면 IllegalArgumentException. [itemExists] 는 아이템 ID 확인 (서버에서 레지스트리로). */
    fun validateConditions(where: String, conditions: List<NpcCondition>, itemExists: (String) -> Boolean) {
        require(conditions.size <= MAX_CONDITIONS) { "$where: 조건은 최대 $MAX_CONDITIONS 개" }
        conditions.forEachIndexed { i, c ->
            val at = "$where 조건 ${i + 1}"
            require(c.type in CONDITION_TYPES) { "$at: 종류는 ${CONDITION_TYPES.joinToString("/")}" }
            if (c.type == "money") require(c.count in 0..com.wagyumon.feature.economy.MoneyRules.MAX) { "$at: 금액은 0~${com.wagyumon.feature.economy.MoneyRules.MAX}" }
            else if (c.type == "level") require(c.count in 1..com.wagyumon.feature.economy.LevelCurve.MAX_LEVEL) { "$at: 레벨은 1~${com.wagyumon.feature.economy.LevelCurve.MAX_LEVEL}" }
            else require(c.count in 0..10000) { "$at: 수량은 0~10000" }
            require(c.value.length <= 64 && c.value.none { it.isISOControl() }) { "$at: 값은 최대 64자" }
            when (c.type) {
                "badge", "trainer" -> require(c.id.matches(ID)) { "$at: ID는 소문자·숫자·_·- 1~48자" }
                "flag" -> require(c.id.matches(FLAG_KEY)) { "$at: 플래그 키는 소문자·숫자·_.:- 1~64자" }
                "item" -> require(itemExists(c.id)) { "$at: 알 수 없는 아이템 ${c.id}" }
                "quest" -> {
                    require(c.id.matches(ID)) { "$at: 퀘스트 ID는 소문자·숫자·_·- 1~48자" }
                    require(c.value.isEmpty() || c.value in com.wagyumon.feature.quest.QuestRules.STATES) { "$at: 퀘스트 상태는 ${com.wagyumon.feature.quest.QuestRules.STATES.joinToString("/")}" }
                }
            }
        }
    }

    fun validateEvents(where: String, events: List<NpcEvent>, itemExists: (String) -> Boolean) {
        require(events.size <= MAX_EVENTS) { "$where: 이벤트는 최대 $MAX_EVENTS 개" }
        events.forEachIndexed { i, e ->
            val at = "$where 이벤트 ${i + 1}"
            require(e.trigger in TRIGGERS) { "$at: 시점은 ${TRIGGERS.joinToString("/")}" }
            validateConditions(at, requireNotNull(e.conditions) { "$at: conditions가 비었습니다." }, itemExists)
            val actions = requireNotNull(e.actions) { "$at: actions가 비었습니다." }
            require(actions.size <= MAX_ACTIONS) { "$at: 결과는 최대 $MAX_ACTIONS 개" }
            actions.forEachIndexed { j, a ->
                val ap = "$at 결과 ${j + 1}"
                require(a.type in ACTION_TYPES) { "$ap: 종류는 ${ACTION_TYPES.joinToString("/")}" }
                require(a.value.length <= 512 && a.value.none { it.isISOControl() }) { "$ap: 값은 최대 512자" }
                when (a.type) {
                    "message" -> require(a.value.isNotBlank()) { "$ap: 대사를 입력하세요." }
                    "item" -> require(itemExists(a.id) && a.count in 1..64) { "$ap: 알 수 없는 아이템이거나 수량이 1~64가 아닙니다: ${a.id}" }
                    "command" -> require(a.value.isNotBlank() && a.value.length <= 256) { "$ap: 명령어는 1~256자" }
                    "flag" -> require(a.id.matches(FLAG_KEY) && a.value.length <= 64) { "$ap: 플래그 키는 소문자·숫자·_.:- 1~64자, 값은 최대 64자" }
                    "shop" -> require(a.id.matches(ID)) { "$ap: 상점 ID(shops.json)를 입력하세요." }
                    "quest_start", "quest_complete" -> require(a.id.matches(ID)) { "$ap: 퀘스트 ID(quests.json)를 입력하세요." }
                    "money" -> require(a.count != 0 && kotlin.math.abs(a.count.toLong()) <= com.wagyumon.feature.economy.MoneyRules.MAX) { "$ap: 금액은 0이 아니고 ±999,999,999 이내 (음수: 차감)" }
                }
            }
        }
    }

    /** 플래그 결과 적용: 값이 "-" 이면 지우고, 비어 있으면 "true". */
    fun applyFlag(flags: MutableMap<String, String>, action: NpcAction) {
        val key = FLAG_PREFIX + action.id
        when (action.value) {
            "-" -> flags.remove(key)
            "" -> flags[key] = "true"
            else -> flags[key] = action.value
        }
    }

    /** once 이벤트의 실행 기록 키. 이벤트 순서를 바꾸면 기록도 바뀐다. */
    fun onceKey(trainerId: String, index: Int) = "trainer.$trainerId.event.$index"
}
