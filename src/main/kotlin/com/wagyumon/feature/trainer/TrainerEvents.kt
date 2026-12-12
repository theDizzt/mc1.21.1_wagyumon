package com.wagyumon.feature.trainer

/**
 * [13] 조건, [14] 결과, [12] 이벤트 (1단계). Minecraft 타입 없음: 검사·설명·검증만 하고 단위 테스트한다.
 *
 * - 조건 [NpcCondition]: badge(배지 보유) · badge_count(배지 N개 이상) · trainer(트레이너에게 N번 이상 승리) ·
 *   flag(플래그 값, value 가 비면 "켜짐") · item(아이템 N개 이상 소지) · money(포켓달러 N 이상) · level(트레이너 레벨 N 이상) ·
 *   quest(퀘스트 상태) · pokemon(value 속성에 맞는 포켓몬 N마리 이상, id "party" 면 파티만) · story(스토리 단계 N 이상). negate 면 반대.
 * - 결과 [NpcAction]: message(대사) · item(아이템 지급) · command(서버 권한 명령) · flag(플래그 설정, 값 "-" 는 지움) · heal(파티 회복) ·
 *   money(포켓달러 지급, count 가 음수면 차감 — 모자라면 그 이벤트의 남은 결과를 멈춤) · shop · quest_start · quest_complete ·
 *   pokemon(value 포켓몬 지급) · teach_move(id 기술을 고른 포켓몬에게, count 가격) · trade(id 종을 받고 value 포켓몬을 줌) · story(단계를 count 로).
 *   teach_move·trade 는 Cobblemon 선택 화면을 열고, 플레이어가 끝내야 남은 결과를 이어서 실행한다 (취소하면 멈춤).
 *   choice(대화 선택지): value 질문, options 보기 2~4개. 고른 번호(1~4)를 플래그 `custom.<id>` 에 저장하고, 이 NPC 의
 *   `choice` 시점 이벤트 중 그 키의 플래그 조건이 있는 것을 실행한 뒤 남은 결과를 잇는다 (닫으면 멈춤).
 * - 이벤트 [NpcEvent]: trigger(interact 말 걸기 · detect 플레이어 감지 · battle_start 배틀 시작 · dialogue_end 도전하지 않고 대화 닫기 ·
 *   win 플레이어 승리 · lose 플레이어 패배 · choice 선택지를 고른 뒤) 때 조건이 모두 맞으면 결과를 차례로 실행.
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
    /** `choice` 의 보기 (2~4개). 다른 결과에서는 비워 둔다. */
    var options: MutableList<String> = mutableListOf(),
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
    /** [properties] (Cobblemon 속성 문자열, 빈칸: 아무 포켓몬) 에 맞는 포켓몬 수. [partyOnly] 가 아니면 PC 포함. */
    fun pokemon(properties: String, partyOnly: Boolean): Int = 0
    /** 스토리 진행 단계 (기본 0). */
    fun story(): Int = 0
}

object TrainerEvents {
    val CONDITION_TYPES = listOf("badge", "badge_count", "trainer", "flag", "item", "money", "level", "quest", "pokemon", "story")
    val ACTION_TYPES = listOf("message", "item", "command", "flag", "heal", "money", "shop", "quest_start", "quest_complete",
        "pokemon", "teach_move", "trade", "story", "hall_of_fame", "choice", "animation")
    val TRIGGERS = listOf("interact", "detect", "battle_start", "dialogue_end", "win", "lose", "choice")
    /** 선택 화면을 여는 결과: 플레이어가 끝내야 남은 결과를 실행한다. */
    val INTERACTIVE_ACTIONS = setOf("teach_move", "trade", "choice")

    /** `choice` 시점 이벤트 중 선택지 [key] 에 반응하는 것: 그 키의 플래그 조건이 있는 이벤트. */
    fun answersChoice(event: NpcEvent, key: String): Boolean =
        event.trigger == "choice" && event.conditions.any { it.type == "flag" && it.id == key }

    /** 선택지에서 [index] (0부터) 를 고르면 플래그에 저장되는 값: "1"~"4". */
    fun choiceValue(index: Int) = (index + 1).toString()
    const val MAX_STORY = 10000
    const val STORY_KEY = "story.stage"
    val FLAG_KEY = Regex("[a-z0-9_.:-]{1,64}")
    private val ID = Regex("[a-z0-9_-]{1,48}")
    private val MOVE = Regex("[a-z0-9]{1,48}")
    private val SPECIES = Regex("([a-z0-9_.-]+:)?[a-z0-9_.-]{1,64}")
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
            "pokemon" -> facts.pokemon(c.value, c.id == "party") >= c.count.coerceAtLeast(1)
            "story" -> facts.story() >= c.count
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
            "pokemon" -> "${if (c.id == "party") "파티에 " else ""}${c.value.ifBlank { "포켓몬" }} ${c.count.coerceAtLeast(1)}마리 ${if (no) "미만" else "이상"}"
            "story" -> "스토리 ${c.count}단계 ${if (no) "전" else "이상"}"
            else -> c.type
        }
    }

    /** 잘못된 값이 있으면 IllegalArgumentException. [itemExists] 는 아이템 ID 확인 (서버에서 레지스트리로). */
    fun validateConditions(where: String, conditions: List<NpcCondition>, itemExists: (String) -> Boolean,
                           pokemonCheck: (String, Boolean) -> Unit = { _, _ -> }) {
        require(conditions.size <= MAX_CONDITIONS) { "$where: 조건은 최대 $MAX_CONDITIONS 개" }
        conditions.forEachIndexed { i, c ->
            val at = "$where 조건 ${i + 1}"
            require(c.type in CONDITION_TYPES) { "$at: 종류는 ${CONDITION_TYPES.joinToString("/")}" }
            if (c.type == "money") require(c.count in 0..com.wagyumon.feature.economy.MoneyRules.MAX) { "$at: 금액은 0~${com.wagyumon.feature.economy.MoneyRules.MAX}" }
            else if (c.type == "story") require(c.count in 0..MAX_STORY) { "$at: 스토리 단계는 0~$MAX_STORY" }
            else if (c.type == "level") require(c.count in 1..com.wagyumon.feature.economy.LevelCurve.MAX_LEVEL) { "$at: 레벨은 1~${com.wagyumon.feature.economy.LevelCurve.MAX_LEVEL}" }
            else require(c.count in 0..10000) { "$at: 수량은 0~10000" }
            val valueLimit = if (c.type == "pokemon") 256 else 64
            require(c.value.length <= valueLimit && c.value.none { it.isISOControl() }) { "$at: 값은 최대 ${valueLimit}자" }
            when (c.type) {
                "badge", "trainer" -> require(c.id.matches(ID)) { "$at: ID는 소문자·숫자·_·- 1~48자" }
                "flag" -> require(c.id.matches(FLAG_KEY)) { "$at: 플래그 키는 소문자·숫자·_.:- 1~64자" }
                "item" -> require(itemExists(c.id)) { "$at: 알 수 없는 아이템 ${c.id}" }
                "quest" -> {
                    require(c.id.matches(ID)) { "$at: 퀘스트 ID는 소문자·숫자·_·- 1~48자" }
                    require(c.value.isEmpty() || c.value in com.wagyumon.feature.quest.QuestRules.STATES) { "$at: 퀘스트 상태는 ${com.wagyumon.feature.quest.QuestRules.STATES.joinToString("/")}" }
                }
                "pokemon" -> {
                    require(c.id.isEmpty() || c.id == "party") { "$at: 범위는 빈칸(파티+PC) 또는 party" }
                    if (c.value.isNotBlank()) pokemonCheck(c.value, false)
                }
            }
        }
    }

    /**
     * [pokemonCheck] (서버): 포켓몬 속성 문자열 검사, 두 번째 인자가 true 면 실제로 만들 수 있어야 함 (지급). 문제면 예외.
     * [moveExists] (서버): 기술 ID 확인.
     */
    fun validateEvents(where: String, events: List<NpcEvent>, itemExists: (String) -> Boolean,
                       pokemonCheck: (String, Boolean) -> Unit = { _, _ -> }, moveExists: (String) -> Boolean = { true }) {
        require(events.size <= MAX_EVENTS) { "$where: 이벤트는 최대 $MAX_EVENTS 개" }
        events.forEachIndexed { i, e ->
            val at = "$where 이벤트 ${i + 1}"
            require(e.trigger in TRIGGERS) { "$at: 시점은 ${TRIGGERS.joinToString("/")}" }
            validateConditions(at, requireNotNull(e.conditions) { "$at: conditions가 비었습니다." }, itemExists, pokemonCheck)
            if (e.trigger == "choice") require(e.conditions.any { it.type == "flag" && !it.negate }) {
                "$at: '선택지를 고른 뒤' 이벤트에는 선택지 키의 플래그 조건(예: 키 answer, 값 1)이 필요합니다."
            }
            val actions = requireNotNull(e.actions) { "$at: actions가 비었습니다." }
            require(actions.size <= MAX_ACTIONS) { "$at: 결과는 최대 $MAX_ACTIONS 개" }
            actions.forEachIndexed { j, a ->
                val ap = "$at 결과 ${j + 1}"
                require(a.type in ACTION_TYPES) { "$ap: 종류는 ${ACTION_TYPES.joinToString("/")}" }
                require(a.value.length <= 512 && a.value.none { it.isISOControl() }) { "$ap: 값은 최대 512자" }
                when (a.type) {
                    "message" -> {
                        require(a.value.isNotBlank()) { "$ap: 대사를 입력하세요." }
                        DialogueLines.problem(a.value)?.let { throw IllegalArgumentException("$ap: $it") }
                    }
                    "item" -> require(itemExists(a.id) && a.count in 1..64) { "$ap: 알 수 없는 아이템이거나 수량이 1~64가 아닙니다: ${a.id}" }
                    "command" -> require(a.value.isNotBlank() && a.value.length <= 256) { "$ap: 명령어는 1~256자" }
                    "flag" -> require(a.id.matches(FLAG_KEY) && a.value.length <= 64) { "$ap: 플래그 키는 소문자·숫자·_.:- 1~64자, 값은 최대 64자" }
                    "shop" -> require(a.id.matches(ID)) { "$ap: 상점 ID(shops.json)를 입력하세요." }
                    "quest_start", "quest_complete" -> require(a.id.matches(ID)) { "$ap: 퀘스트 ID(quests.json)를 입력하세요." }
                    "pokemon" -> {
                        require(a.value.isNotBlank()) { "$ap: 지급할 포켓몬(속성 문자열 또는 @sample:<ID>)을 입력하세요." }
                        runCatching { pokemonCheck(a.value, true) }.onFailure { throw IllegalArgumentException("$ap: ${it.message}") }
                    }
                    "teach_move" -> {
                        require(a.id.matches(MOVE) && moveExists(a.id)) { "$ap: 알 수 없는 기술 ID: ${a.id} (예: thunderbolt)" }
                        require(a.value.isEmpty() || a.value == "any") { "$ap: 조건은 빈칸(배울 수 있는 포켓몬만) 또는 any" }
                        require(a.count in 0..com.wagyumon.feature.economy.MoneyRules.MAX) { "$ap: 가격은 0~999,999,999P" }
                    }
                    "trade" -> {
                        require(a.id.isEmpty() || a.id.matches(SPECIES)) { "$ap: 받을 포켓몬 종 (예: pikachu, 빈칸: 아무 포켓몬)" }
                        require(a.value.isNotBlank()) { "$ap: 줄 포켓몬(속성 문자열 또는 @sample:<ID>)을 입력하세요." }
                        runCatching { pokemonCheck(a.value, true) }.onFailure { throw IllegalArgumentException("$ap: ${it.message}") }
                        if (a.id.isNotEmpty()) runCatching { pokemonCheck(a.id, false) }.onFailure { throw IllegalArgumentException("$ap: ${it.message}") }
                    }
                    "story" -> require(a.count in 0..MAX_STORY) { "$ap: 스토리 단계는 0~$MAX_STORY" }
                    "animation" -> require(a.value in NpcAnimations.NAMES) { "$ap: 동작은 ${NpcAnimations.NAMES.joinToString("/")}" }
                    "choice" -> {
                        require(a.id.matches(FLAG_KEY)) { "$ap: 선택지 키(플래그)는 소문자·숫자·_.:- 1~64자" }
                        require(a.value.isNotBlank()) { "$ap: 질문을 입력하세요." }
                        val options = requireNotNull(a.options) { "$ap: options가 비었습니다." }
                        require(options.size in TrainerChoices.MIN_OPTIONS..TrainerChoices.MAX_OPTIONS) {
                            "$ap: 보기는 ${TrainerChoices.MIN_OPTIONS}~${TrainerChoices.MAX_OPTIONS}개"
                        }
                        require(options.all { it.isNotBlank() && it.length <= TrainerChoices.MAX_OPTION_LENGTH && it.none(Char::isISOControl) }) {
                            "$ap: 보기는 각 1~${TrainerChoices.MAX_OPTION_LENGTH}자"
                        }
                    }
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
