package com.wagyumon.feature.quest

import com.google.gson.GsonBuilder
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.feature.economy.ExpRules
import com.wagyumon.feature.economy.MoneyRules
import com.wagyumon.feature.trainer.TrainerReward
import java.nio.file.Files

/**
 * 퀘스트 목표.
 * - trainer: 트레이너 [id] 에게 [count]번 승리 (퀘스트를 받은 뒤부터 셈)
 * - capture: 포켓몬 [count]마리 포획. [id] 가 비면 아무 종, 아니면 종 (`pikachu` 또는 `cobblemon:pikachu`)
 * - deliver: 아이템 [id] [count]개를 완료할 때 NPC 에게 건넴 (완료 시 가져감, 진행도는 현재 소지 수)
 * - talk: 트레이너 NPC [id] 에게 말 걸기
 * - visit: 영역 [id] 에 들어가기
 * [text]: 로그에 보일 설명 (빈칸: 자동 문구).
 */
data class QuestObjective(var type: String = "trainer", var id: String = "", var count: Int = 1, var text: String = "")

data class QuestDefinition(
    var id: String = "",
    var name: String = "새 퀘스트",
    var description: String = "",
    /** 메인 퀘스트 (로그에서 위에 표시). */
    var main: Boolean = false,
    /** 완료 후 다시 받을 수 있음. */
    var repeatable: Boolean = false,
    /** 먼저 완료해야 하는 퀘스트 ID (모두). */
    var requires: MutableList<String> = mutableListOf(),
    var objectives: MutableList<QuestObjective> = mutableListOf(QuestObjective()),
    /** 목표 순서 지정: 켜면 앞 목표를 모두 채워야 다음 목표가 진행된다 (로그에는 잠긴 목표로 표시). */
    var ordered: Boolean = false,
    var rewardMoney: Long = 0,
    /** 트레이너 경험치. */
    var rewardExp: Long = 0,
    var rewardItems: MutableList<TrainerReward> = mutableListOf(),
    /** 서버 권한 명령 ({player}, {uuid}). */
    var rewardCommands: MutableList<String> = mutableListOf(),
    /** 이 퀘스트를 완료해야 들어갈 수 있는 영역 ID (공중날기 목적지 포함). 여러 퀘스트가 같은 영역을 열면 그중 하나만 완료해도 열림. */
    var unlockRegions: MutableList<String> = mutableListOf(),
    /** 퀘스트 라인 이름 (편집기·로그에서 묶어 보여 줌, 빈칸: 라인 없음). 순서는 [requires] 로 정해진다. */
    var line: String = "",
    /** 의뢰 NPC (트레이너 ID): 말 걸면 받을 수 있을 때 이 퀘스트를 준다. 빈칸: NPC 이벤트로만 시작. */
    var giver: String = "",
    /** 의뢰할 때 NPC 대사 (빈칸: 기본 문구). */
    var offerText: String = "",
    /** 보고 NPC (빈칸: 의뢰 NPC). 목표를 모두 채우고 말 걸면 완료(보고). */
    var reporter: String = "",
    /** 진행 중에 보고 NPC에게 말 걸었을 때 대사 (빈칸: 기본 문구 + 남은 목표). */
    var progressText: String = "",
    /** 보고(완료)할 때 대사 (빈칸: 기본 문구). */
    var completeText: String = "",
) {
    /** 보고받는 NPC (지정 없으면 의뢰 NPC). */
    fun reportNpc(): String = reporter.ifEmpty { giver }
}

data class QuestSettings(var quests: MutableList<QuestDefinition> = mutableListOf())

/** 플레이어의 퀘스트 기록 (QuestModule 이 PlayerData 로 구현, 테스트는 가짜). */
interface QuestRecord {
    fun active(id: String): Boolean
    fun completions(id: String): Long
    fun progress(id: String, index: Int): Long
    fun held(item: String): Int
}

object QuestRules {
    val OBJECTIVE_TYPES = listOf("trainer", "capture", "deliver", "talk", "visit")
    /** 조건 `quest` 의 값. */
    val STATES = listOf("done", "active", "ready", "available", "not_started")
    private val ID = Regex("[a-z0-9_-]{1,48}")
    private val SPECIES = Regex("([a-z0-9_.-]+:)?[a-z0-9_.-]{1,64}")
    const val MAX_QUESTS = 256
    const val MAX_OBJECTIVES = 8

    /** 목표 하나의 현재 진행도 (0..count). */
    fun progress(q: QuestDefinition, index: Int, record: QuestRecord): Int {
        val o = q.objectives[index]
        val raw = if (o.type == "deliver") record.held(o.id).toLong() else record.progress(q.id, index)
        return raw.coerceIn(0, o.count.toLong()).toInt()
    }

    /** 목표 [index] 가 지금 진행될 수 있는가. 순서 지정([QuestDefinition.ordered]) 퀘스트는 앞 목표를 모두 채워야 한다. */
    fun unlocked(q: QuestDefinition, index: Int, record: QuestRecord): Boolean =
        !q.ordered || (0 until index).all { progress(q, it, record) >= q.objectives[it].count }

    fun ready(q: QuestDefinition, record: QuestRecord): Boolean =
        record.active(q.id) && q.objectives.indices.all { progress(q, it, record) >= q.objectives[it].count }

    /** 지금 받을 수 있는가 (진행 중 아님, 완료 전이거나 반복 가능, 선행 퀘스트 모두 완료). */
    fun available(q: QuestDefinition, record: QuestRecord): Boolean =
        !record.active(q.id) && (q.repeatable || record.completions(q.id) == 0L) && q.requires.all { record.completions(it) > 0 }

    /** 받을 수 없는 이유 (받을 수 있으면 null). */
    fun startBlock(q: QuestDefinition, record: QuestRecord, name: (String) -> String): String? = when {
        record.active(q.id) -> "이미 진행 중인 퀘스트입니다."
        !q.repeatable && record.completions(q.id) > 0 -> "이미 완료한 퀘스트입니다."
        else -> q.requires.filter { record.completions(it) == 0L }.takeIf { it.isNotEmpty() }
            ?.let { "먼저 완료해야 하는 퀘스트: " + it.joinToString(", ") { id -> name(id) } }
    }

    fun state(q: QuestDefinition, record: QuestRecord, state: String): Boolean = when (state) {
        "done" -> record.completions(q.id) > 0
        "active" -> record.active(q.id)
        "ready" -> ready(q, record)
        "available" -> available(q, record)
        "not_started" -> !record.active(q.id) && record.completions(q.id) == 0L
        else -> false
    }

    /** 포획 목표의 종 일치: 빈 [target] 은 아무 종, 네임스페이스는 생략 가능. */
    fun speciesMatches(target: String, namespace: String, path: String): Boolean {
        if (target.isEmpty()) return true
        val t = target.lowercase()
        return if (':' in t) t == "$namespace:$path" else t == path
    }

    fun describe(o: QuestObjective, trainerName: (String) -> String = { it }, itemName: (String) -> String = { it },
                 regionName: (String) -> String = { it }): String {
        if (o.text.isNotBlank()) return o.text
        return when (o.type) {
            "trainer" -> "${trainerName(o.id)}에게 승리" + if (o.count > 1) " ${o.count}번" else ""
            "capture" -> (if (o.id.isEmpty()) "포켓몬" else o.id.substringAfter(':')) + " ${o.count}마리 포획"
            "deliver" -> "${itemName(o.id)} ${o.count}개 전달"
            "talk" -> "${trainerName(o.id)}에게 말 걸기"
            "visit" -> "${regionName(o.id)} 방문"
            else -> o.type
        }
    }

    fun validate(settings: QuestSettings, itemExists: (String) -> Boolean) {
        val quests = requireNotNull(settings.quests) { "quests 가 비었습니다." }
        require(quests.size <= MAX_QUESTS) { "퀘스트는 최대 $MAX_QUESTS 개" }
        val ids = quests.map { it.id }
        require(ids.toSet().size == ids.size) { "퀘스트 ID가 중복됩니다." }
        quests.forEach { validate(it, itemExists) }
        quests.forEach { q -> q.requires.forEach { require(it in ids) { "${q.id}: 선행 퀘스트가 없습니다: $it" } } }
        // No prerequisite cycles (a quest that could never be started).
        val byId = quests.associateBy { it.id }
        fun visit(id: String, path: List<String>) {
            require(id !in path) { "선행 퀘스트가 순환합니다: ${(path + id).joinToString(" → ")}" }
            byId[id]?.requires?.forEach { visit(it, path + id) }
        }
        ids.forEach { visit(it, emptyList()) }
    }

    fun validate(q: QuestDefinition, itemExists: (String) -> Boolean) {
        require(q.id.matches(ID)) { "퀘스트 ID는 소문자·숫자·_·- 1~48자: ${q.id}" }
        val at = q.id
        require(q.name.isNotBlank() && q.name.length <= 48 && q.name.none(Char::isISOControl)) { "$at: 이름은 1~48자" }
        require(q.description.length <= 512 && q.description.none { it.isISOControl() && it != '\n' }) { "$at: 설명은 최대 512자" }
        val requires = requireNotNull(q.requires) { "$at: requires 가 비었습니다." }
        require(requires.size <= 8 && requires.all { it.matches(ID) && it != q.id }) { "$at: 선행 퀘스트는 최대 8개, 자기 자신 제외" }
        val objectives = requireNotNull(q.objectives) { "$at: objectives 가 비었습니다." }
        require(objectives.size in 1..MAX_OBJECTIVES) { "$at: 목표는 1~$MAX_OBJECTIVES 개" }
        objectives.forEachIndexed { i, o ->
            val ap = "$at 목표 ${i + 1}"
            require(o.type in OBJECTIVE_TYPES) { "$ap: 종류는 ${OBJECTIVE_TYPES.joinToString("/")}" }
            require(o.text.length <= 128 && o.text.none(Char::isISOControl)) { "$ap: 설명은 최대 128자" }
            when (o.type) {
                "trainer", "talk", "visit" -> require(o.id.matches(ID)) { "$ap: ID는 소문자·숫자·_·- 1~48자" }
                "capture" -> require(o.id.isEmpty() || o.id.lowercase().matches(SPECIES)) { "$ap: 종은 비우거나 pikachu / cobblemon:pikachu 형식" }
                "deliver" -> require(itemExists(o.id)) { "$ap: 알 수 없는 아이템 ${o.id}" }
            }
            val max = when (o.type) { "talk", "visit" -> 1; "deliver" -> 64 * 36; else -> 999 }
            require(o.count in 1..max) { "$ap: 수량은 1~$max" }
        }
        require(q.rewardMoney in 0..MoneyRules.MAX) { "$at: 보상 포켓달러는 0~999,999,999" }
        require(q.rewardExp in 0..ExpRules.MAX_GAIN) { "$at: 보상 경험치는 0~1,000,000" }
        val items = requireNotNull(q.rewardItems) { "$at: rewardItems 가 비었습니다." }
        require(items.size <= 16) { "$at: 보상 아이템은 최대 16종" }
        items.forEach { require(itemExists(it.item) && it.count in 1..64) { "$at: 알 수 없는 보상 아이템이거나 수량이 1~64가 아닙니다: ${it.item}" } }
        val commands = requireNotNull(q.rewardCommands) { "$at: rewardCommands 가 비었습니다." }
        require(commands.size <= 8 && commands.all { it.isNotBlank() && it.length <= 256 && it.none(Char::isISOControl) }) { "$at: 보상 명령어는 최대 8개, 각 1~256자" }
        require(q.line.length <= 48 && q.line.none(Char::isISOControl)) { "$at: 퀘스트 라인 이름은 최대 48자" }
        require(q.giver.isEmpty() || q.giver.matches(ID)) { "$at: 의뢰 NPC ID는 소문자·숫자·_·- 1~48자" }
        require(q.reporter.isEmpty() || q.reporter.matches(ID)) { "$at: 보고 NPC ID는 소문자·숫자·_·- 1~48자" }
        listOf(q.offerText, q.progressText, q.completeText).forEach {
            require(it.length <= 256 && it.none(Char::isISOControl)) { "$at: NPC 대사는 최대 256자" }
        }
        val regions = requireNotNull(q.unlockRegions) { "$at: unlockRegions 가 비었습니다." }
        require(regions.size <= 16 && regions.all { it.isNotBlank() && it.length <= 64 && it.none(Char::isISOControl) }) { "$at: 개방 영역은 최대 16개" }
    }
}

/** `config/wagyumon/quests.json`. */
object QuestConfig {
    val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    val file get() = ConfigManager.configDir.resolve("quests.json")

    fun read(): QuestSettings = if (!Files.exists(file)) QuestSettings()
        else Files.newBufferedReader(file).use { gson.fromJson(it, QuestSettings::class.java) } ?: QuestSettings()

    fun load(itemExists: (String) -> Boolean): QuestSettings {
        Files.createDirectories(file.parent)
        if (!Files.exists(file)) save(QuestSettings())
        require(Files.size(file) <= 2 * 1024 * 1024) { "quests.json 최대 2 MiB" }
        return read().also { QuestRules.validate(it, itemExists) }
    }

    fun save(settings: QuestSettings) {
        Files.createDirectories(file.parent)
        val tmp = file.resolveSibling("quests.json.tmp")
        Files.newBufferedWriter(tmp).use { gson.toJson(settings, it) }
        Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }
}
