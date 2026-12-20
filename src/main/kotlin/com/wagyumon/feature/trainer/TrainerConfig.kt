package com.wagyumon.feature.trainer

import com.cobblemon.mod.common.api.npc.NPCClasses
import com.google.gson.GsonBuilder
import com.wagyumon.core.config.ConfigManager
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import java.nio.file.Files

data class TrainerReward(var item: String = "minecraft:emerald", var count: Int = 1)
/** [11] 기술머신 보상: technical_machines.json 번호와 수량 (기술머신은 번호가 붙은 한 아이템이라 일반 아이템 칸으로는 줄 수 없음). */
data class TrainerTmReward(var number: Int = 1, var count: Int = 1)
data class TrainerWaypoint(var x: Double = 0.0, var y: Double = 0.0, var z: Double = 0.0, var waitTicks: Int = 40)
data class TrainerPatrolConfig(
    var enabled: Boolean = false, var speed: Double = 0.8, var mode: String = "loop",
    var points: List<TrainerWaypoint> = emptyList(),
)
/**
 * Movement/engagement when no route is enabled: stand still or wander; optionally spot players and request a battle.
 * The roadmap's four modes: still / still+engage / wander / wander+engage.
 */
data class TrainerBehavior(
    var wander: Boolean = false, var wanderRadius: Double = 5.0,
    var engage: Boolean = false, var sightRange: Int = 8, var approach: Boolean = true,
    var reengageSeconds: Int = 60, var lookAtPlayers: Boolean = true,
    /** [20] 대기 동작: 서 있을 때 [idleInterval]초마다 이 동작을 재생 (빈칸: 없음). NpcAnimations.NAMES 중 하나. */
    var idleAnimation: String = "", var idleInterval: Int = 20,
    /** 게임 시각에 맞는 첫 항목의 이동과 감지 방식을 적용한다. */
    var schedule: List<TrainerScheduleEntry> = emptyList(),
)
/**
 * [20] 시간대 항목. [from]~[to] 시 (0~23, [to] 미포함, from > to 면 자정을 넘김. 예: 20→6 = 밤).
 * [x]/[y]/[z]: 배치 지점 기준 상대 좌표. [yaw]: 도착 후 바라볼 방향 -180~180 (빈칸: 그대로). [pose]: NpcPoses (빈칸: 기본 자세).
 */
data class TrainerScheduleEntry(
    var label: String = "", var from: Int = 8, var to: Int = 18,
    var x: Double = 0.0, var y: Double = 0.0, var z: Double = 0.0,
    var yaw: String = "", var pose: String = "",
    var activity: String = "hold", var detection: String = "inherit",
) {
    fun detects(base: Boolean) = when (detection) {
        "off" -> false
        "call", "approach" -> true
        else -> base
    }
    fun approaches(base: Boolean) = if (detection == "inherit") base else detection == "approach"
    fun facing(): Float? = yaw.trim().toFloatOrNull()
    fun covers(hour: Int): Boolean = if (from <= to) hour in from until to else hour >= from || hour < to
}
/**
 * [01] NPC 외형·물리. 무적은 항상 켜져 있다 (트레이너가 쓰러져 사라지지 않게).
 * [scale]: 모델과 히트박스 크기 배율 (어린이 크기는 0.6 정도). [hitboxWidth]/[hitboxHeight]: 0 이면 NPC 클래스 기본 (× scale).
 */
data class TrainerAppearance(
    var nameTag: Boolean = true,
    var scale: Double = 1.0,
    var hitboxWidth: Double = 0.0,
    var hitboxHeight: Double = 0.0,
    /** false: 플레이어·몹이 밀어도 움직이지 않음 (밀림 방지). */
    var pushable: Boolean = false,
    /**
     * NPC 모델: player (플레이어형, 스킨 적용) · pokemon (포켓몬 모델, [model] = 종 ID, [modelAspects] = 쉼표 구분 aspects)
     * · mob (다른 몹 모델, [model] = 엔티티 ID). 포켓몬·몹 모델이면 히트박스 0일 때 그 모델 크기를 따른다.
     */
    var modelKind: String = "player",
    var model: String = "",
    var modelAspects: String = "",
    /** [20] 포켓몬 모델 NPC가 서 있을 때 자세: stand · sleep · hover · fly · swim · float. */
    var pose: String = "stand",
    /** [20] 플레이어형 NPC의 유지 자세 (NpcPoses, 빈칸: 서 있기). 제자리 행동일 때만, 배틀 중에는 서 있음. */
    var npcPose: String = "",
) {
    /** [model] with the default namespace (cobblemon for Pokémon, minecraft for mobs). */
    fun modelId(): String = when {
        model.isBlank() -> ""
        ':' in model -> model.trim().lowercase()
        modelKind == "pokemon" -> "cobblemon:${model.trim().lowercase()}"
        else -> "minecraft:${model.trim().lowercase()}"
    }
    fun aspects(): Set<String> = modelAspects.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    companion object {
        val MODEL_KINDS = listOf("player", "pokemon", "mob")
        val POSES = listOf("stand", "sleep", "hover", "fly", "swim", "float")
        /** Mob models that would break or mislead as an NPC body. */
        val BLOCKED_MOBS = setOf("minecraft:player", "minecraft:ender_dragon", "cobblemon:npc", "cobblemon:pokemon")
        private val MODEL_ID = Regex("[a-z0-9_.-]+(:[a-z0-9_./-]+)?")
        private val ASPECTS = Regex("[a-z0-9_=.,: -]*")
        fun checkModel(look: TrainerAppearance, owner: String) {
            require(look.modelKind in MODEL_KINDS) { "$owner: 모델 종류는 ${MODEL_KINDS.joinToString("/")}" }
            if (look.modelKind == "player") return
            require(look.model.isNotBlank()) { "$owner: ${if (look.modelKind == "pokemon") "포켓몬 종" else "몹 엔티티 ID"}를 입력하세요." }
            require(look.model.length <= 96 && MODEL_ID.matches(look.model.trim().lowercase())) { "$owner: 모델 ID 형식이 잘못되었습니다: ${look.model}" }
            require(look.modelAspects.length <= 128 && ASPECTS.matches(look.modelAspects.lowercase())) { "$owner: aspects는 쉼표로 구분한 영문 소문자·숫자 (최대 128자)" }
            if (look.modelKind == "mob") require(look.modelId() !in BLOCKED_MOBS) { "$owner: ${look.modelId()}는 NPC 모델로 쓸 수 없습니다." }
            require(look.pose in POSES) { "$owner: 자세는 ${POSES.joinToString("/")}" }
        }
        const val MIN_SCALE = 0.3
        const val MAX_SCALE = 3.0
        const val CHILD_SCALE = 0.6
        const val MAX_HITBOX = 4.0
    }
}
data class TrainerDefinition(
    var id: String = "route_01", var name: String = "초보 트레이너", var npcClass: String = "cobblemon:standard",
    var skinPlayer: String = "", var skill: Int = 2,
    /** [18] 대화창 기본 초상화 ID: config/wagyumon/portraits/<ID>.png (빈칸: NPC 모델을 그림). */
    var portrait: String = "",
    /** 배틀 AI 종류는 TrainerBattleAi.MODES에서 관리한다. */
    var ai: String = "default",
    /** [08] Battle gimmicks this NPC may use: mega (incl. Ultra Burst) | zmove | max | terastal. See TrainerBattleAi.withGimmicks. */
    var gimmicks: MutableList<String> = mutableListOf(),
    /** File skin ID in `trainer_skins/` (takes priority over skinPlayer); skinModel is default (4px arms) or slim (3px). */
    var skinFile: String = "", var skinModel: String = "default",
    var dialogue: List<String> = listOf("이 길에서 만난 것도 인연이네요!", "제 포켓몬과 배틀해 보실래요?"),
    var winMessage: String = "멋진 배틀이었어요! 다음에 또 만나요.",
    var loseMessage: String = "포켓몬을 회복시키고 다시 도전해 주세요!",
    var party: List<String> = listOf("pidgey level=8", "rattata level=7"),
    var cooldownSeconds: Int = 300, var rewardOnce: Boolean = true,
    var rewards: List<TrainerReward> = listOf(TrainerReward()), var experience: Int = 0,
    var patrol: TrainerPatrolConfig = TrainerPatrolConfig(),
    var battleMusic: String = "",
    /** cooldown (cooldownSeconds after each win) | once (hidden from the winner) | once_per_player | game_day | real_day */
    var rematch: String = "cooldown",
    /** Replaces [dialogue] once the player has beaten this trainer (empty: keep [dialogue]). */
    var clearedDialogue: List<String> = emptyList(),
    var battleStartMessage: String = "",
    /** Win message for second and later wins (empty: [winMessage]). */
    var rematchWinMessage: String = "",
    /** Shown while waiting for the cooldown; {time} = remaining time (empty: default text). */
    var waitMessage: String = "",
    /** Shown when no more battles are allowed (once_per_player / day limits; empty: default text). */
    var doneMessage: String = "",
    /** Run by the server on a reward-giving win; {player} = player name, {uuid} = player UUID. */
    var rewardCommands: List<String> = emptyList(),
    /** With rewardOnce, wins after the first give these instead of nothing. */
    var repeatRewards: List<TrainerReward> = emptyList(), var repeatExperience: Int = 0,
    var repeatRewardCommands: List<String> = emptyList(),
    var behavior: TrainerBehavior = TrainerBehavior(),
    /** [05] level scaling and [06] battle rules. */
    var rules: TrainerBattleRules = TrainerBattleRules(),
    /** Difficulty: reward multiplier (item counts, experience, {x:N} in reward commands). See TrainerRewards. */
    var rewardMultiplier: Double = 1.0,
    /** Also multiply rewards by the level mode: 1 + offset / 50 (common 1.1, rare 1.4 … drowned 2.5). */
    var levelRewardBonus: Boolean = false,
    /** Difficulty: healing items the NPC may use per battle (0 = none) and which Cobblemon bag item. */
    var healItems: Int = 0,
    var healItem: String = "cobblemon:hyper_potion",
    /** [13] Conditions to challenge this trainer (all must pass). See TrainerEvents. */
    var requirements: MutableList<NpcCondition> = mutableListOf(),
    /** Shown when [requirements] fail (empty: list of unmet conditions). */
    var requirementMessage: String = "",
    /** [12]·[14] Events: on interact / win / lose, run actions when their conditions pass. */
    var events: MutableList<NpcEvent> = mutableListOf(),
    /** [10]·[11]·[09] Condition-based dialogue / result messages / extra rewards / rematch bypass. See TrainerVariant. */
    var variants: MutableList<TrainerVariant> = mutableListOf(),
    /** 포켓달러 상금 = prizeBase × 상대 최고 레벨 × 보상 배율 (승리마다). 0: 상금 없음. 유형별 예: 도로 16, 관장 100, 챔피언 200. */
    var prizeBase: Int = 16,
    /** 0보다 크면 prizeBase 대신 이 금액을 그대로 지급 (배율 미적용, 부적금화는 적용). */
    var prizeMoney: Long = 0,
    /** [17] 대화 전용 NPC: 배틀 대화창을 열지 않고 말 걸 때 이벤트만 실행 (실행된 이벤트가 없으면 대사를 채팅으로). 시선 감지도 안 함. */
    var talkOnly: Boolean = false,
    /** [11] 첫 승리(rewardOnce 끔: 매 승리) 보상 포켓달러 — 상금과 별도, × 보상 배율. */
    var rewardMoney: Long = 0,
    /** [11] 반복 승리 보상 포켓달러 (× 보상 배율). */
    var repeatRewardMoney: Long = 0,
    /** [11] 첫 승리 / 반복 승리 기술머신 (수량 × 보상 배율). */
    var rewardTms: List<TrainerTmReward> = emptyList(),
    var repeatRewardTms: List<TrainerTmReward> = emptyList(),
    /** [11] 첫 승리 / 반복 승리 포켓몬 (속성 문자열 또는 `@sample:<ID>`, 배율 미적용). 파티가 차면 PC, 둘 다 차면 안내. */
    var rewardPokemon: List<String> = emptyList(),
    var repeatRewardPokemon: List<String> = emptyList(),
    /** [01] 이름표·크기·히트박스·밀림. */
    var appearance: TrainerAppearance = TrainerAppearance(),
    var battleDraw: TrainerBattleDraw = TrainerBattleDraw(),
) {
    fun partySources() = party + battleDraw.pool
    companion object {
        val REMATCH_MODES = listOf("cooldown", "once", "once_per_player", "game_day", "real_day")
        const val MAX_TM_REWARDS = 16
        const val MAX_POKEMON_REWARDS = 3
    }
}
data class TrainerSettings(var trainers: List<TrainerDefinition> = listOf(TrainerDefinition()))

object TrainerConfig {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    val file get() = ConfigManager.configDir.resolve("trainers.json")

    /** Inspect disk without resolving samples (avoids a deletion-check dependency cycle). Fail closed. */
    fun sampleUsers(id: String): List<String> {
        com.wagyumon.feature.samples.PokemonSampleStore.checkId(id)
        if (!Files.exists(file)) return emptyList()
        require(Files.size(file) <= 1024 * 1024) { "trainers.json 최대 1 MiB" }
        val settings = Files.newBufferedReader(file).use { gson.fromJson(it, TrainerSettings::class.java) }
        return requireNotNull(settings) { "트레이너 사용 여부를 확인할 수 없습니다." }.trainers
            .filter { t -> t.partySources().any { TrainerParty.sampleId(it) == id } }.map { it.id }
    }

    /** Validate the entire file before replacing the active definitions. */
    fun load(resolveSamples: Boolean = true): Map<String, TrainerDefinition> {
        Files.createDirectories(file.parent)
        if (!Files.exists(file)) Files.newBufferedWriter(file).use { gson.toJson(TrainerSettings(), it) }
        require(Files.size(file) <= 1024 * 1024) { "trainers.json 최대 1 MiB" }
        val settings = Files.newBufferedReader(file).use { gson.fromJson(it, TrainerSettings::class.java) }
        return validate(requireNotNull(settings) { "trainers.json은 객체여야 합니다." }, resolveSamples)
    }

    fun validate(settings: TrainerSettings, resolveSamples: Boolean = true): Map<String, TrainerDefinition> {
        require(settings.trainers.size <= 128) { "최대 128개 트레이너" }
        val result = linkedMapOf<String, TrainerDefinition>()
        settings.trainers.forEach { t ->
            require(t.id.matches(Regex("[a-z0-9_-]{1,48}")) && t.id !in result) { "잘못되거나 중복된 트레이너 ID: ${t.id}" }
            require(com.wagyumon.feature.nickname.NicknameRegistry.valid(t.name)) { "${t.id}: 이름은 유저 닉네임 규칙(한글·문자·숫자·공백·_·-, 최대 32바이트, 양끝 공백 불가)을 따라야 합니다." }
            require(t.battleMusic.isEmpty() || t.battleMusic.matches(Regex("[a-z0-9_./-]{1,64}"))) { "${t.id}: 잘못된 배틀 음악 ID" }
            require(NPCClasses.getByIdentifier(ResourceLocation.parse(t.npcClass)) != null) { "${t.id}: 알 수 없는 NPC 클래스" }
            require(t.skinPlayer.isEmpty() || t.skinPlayer.matches(Regex("[A-Za-z0-9_]{3,16}"))) { "${t.id}: 스킨은 Minecraft 플레이어 이름" }
            // A missing file is not fatal here (files live outside trainers.json); the NPC falls back and the log warns.
            require(t.skinFile.isEmpty() || t.skinFile.matches(TrainerSkins.ID)) { "${t.id}: 스킨 파일 ID는 소문자·숫자·_·- 1~48자" }
            require(t.skinModel in setOf("default", "slim")) { "${t.id}: skinModel은 default 또는 slim" }
            require(t.ai in TrainerBattleAi.MODES) { "${t.id}: ai는 ${TrainerBattleAi.MODES.joinToString("/")}" }
            val gimmicks = requireNotNull(t.gimmicks) { "${t.id}: gimmicks가 비었습니다." }
            gimmicks.firstOrNull { it !in TrainerBattleAi.GIMMICKS }?.let { throw IllegalArgumentException("${t.id}: 알 수 없는 특수 배틀 기능 $it (${TrainerBattleAi.GIMMICKS.joinToString("/")})") }
            require(gimmicks.distinct().size == gimmicks.size) { "${t.id}: 특수 배틀 기능이 중복되었습니다." }
            require(t.skill in 0..5 && t.cooldownSeconds in 0..2592000) { "${t.id}: skill 0~5, 쿨타임 0~2592000초" }
            require(t.dialogue.size in 1..12 && t.dialogue.all { it.length <= 512 }) { "${t.id}: 대사는 최대 12줄, 줄당 512자" }
            require(t.winMessage.length <= 512 && t.loseMessage.length <= 512) { "${t.id}: 결과 대사는 최대 512자" }
            try {
                TrainerParty.validate(t.party, resolveSamples)
                t.battleDraw.validate(t.party)
                t.battleDraw.pool.chunked(6).forEach { TrainerParty.validate(it, resolveSamples) }
            }
            catch (e: Exception) { throw IllegalArgumentException("${t.id}: ${e.message}", e) }
            require(t.rewards.size <= 16 && t.experience in 0..100000) { "${t.id}: 보상 최대 16종, 경험치 0~100000" }
            require(t.repeatRewards.size <= 16 && t.repeatExperience in 0..100000) { "${t.id}: 반복 보상 최대 16종, 반복 경험치 0~100000" }
            require(t.rematch in TrainerDefinition.REMATCH_MODES) { "${t.id}: rematch는 ${TrainerDefinition.REMATCH_MODES.joinToString("/")}" }
            require(t.clearedDialogue.size <= 12 && t.clearedDialogue.all { it.length <= 512 }) { "${t.id}: 클리어 후 대사는 최대 12줄, 줄당 512자" }
            require(listOf(t.battleStartMessage, t.rematchWinMessage, t.doneMessage).all { it.length <= 512 }) { "${t.id}: 대사는 최대 512자" }
            require(t.waitMessage.length <= 200) { "${t.id}: 대기 안내는 최대 200자" }
            val look = requireNotNull(t.appearance) { "${t.id}: appearance가 비었습니다." }
            require(look.scale.isFinite() && look.scale in TrainerAppearance.MIN_SCALE..TrainerAppearance.MAX_SCALE) {
                "${t.id}: 크기 배율은 ${TrainerAppearance.MIN_SCALE}~${TrainerAppearance.MAX_SCALE}"
            }
            for (size in listOf(look.hitboxWidth, look.hitboxHeight))
                require(size.isFinite() && (size == 0.0 || size in 0.2..TrainerAppearance.MAX_HITBOX)) { "${t.id}: 히트박스 폭·높이는 0(기본) 또는 0.2~${TrainerAppearance.MAX_HITBOX}" }
            require((look.hitboxWidth == 0.0) == (look.hitboxHeight == 0.0)) { "${t.id}: 히트박스는 폭과 높이를 함께 지정하거나 둘 다 0(기본)" }
            TrainerAppearance.checkModel(look, t.id)
            require(look.npcPose.isEmpty() || look.npcPose in NpcPoses.NAMES) { "${t.id}: NPC 자세는 ${NpcPoses.NAMES.joinToString("/")} 또는 빈칸" }
            val b = requireNotNull(t.behavior) { "${t.id}: behavior가 비었습니다." }
            require(b.wanderRadius.isFinite() && b.wanderRadius in 2.0..16.0) { "${t.id}: 배회 반경은 2~16블록" }
            require(b.sightRange in 2..16) { "${t.id}: 감지 거리는 2~16블록" }
            require(b.reengageSeconds in 0..3600) { "${t.id}: 재감지 대기는 0~3600초" }
            require(b.idleAnimation.isEmpty() || b.idleAnimation in NpcAnimations.NAMES) { "${t.id}: 대기 동작은 ${NpcAnimations.NAMES.joinToString("/")} 또는 빈칸" }
            require(b.idleInterval in 5..600) { "${t.id}: 대기 동작 간격은 5~600초" }
            require(b.schedule.size <= 8) { "${t.id}: 시간대 항목은 8개까지" }
            b.schedule.forEachIndexed { i, e ->
                val at = "${t.id}: 시간대 ${i + 1}"
                require(e.from in 0..23 && e.to in 0..23 && e.from != e.to) { "$at: 시각은 0~23시, 시작과 끝이 달라야 합니다" }
                require(listOf(e.x, e.y, e.z).all { it.isFinite() } && kotlin.math.abs(e.x) <= 64 && kotlin.math.abs(e.z) <= 64 && kotlin.math.abs(e.y) <= 16) {
                    "$at: 좌표는 배치 지점에서 가로 64칸, 높이 16칸 이내 (상대 좌표)" }
                require(e.yaw.isBlank() || e.facing()?.let { it.isFinite() && it in -180f..180f } == true) { "$at: 방향은 -180~180 또는 빈칸" }
                require(e.pose.isEmpty() || e.pose in NpcPoses.NAMES) { "$at: 자세는 ${NpcPoses.NAMES.joinToString("/")} 또는 빈칸" }
                require(e.label.length <= 24) { "$at: 메모는 24자까지" }
                require(e.activity in setOf("hold", "wander", "route")) { "$at: 행동은 hold/wander/route" }
                require(e.activity != "route" || t.patrol.points.isNotEmpty()) { "$at: 먼저 이동 경로를 지정하세요." }
                require(e.detection in setOf("inherit", "off", "call", "approach")) { "$at: 감지는 inherit/off/call/approach" }
            }
            require(t.portrait.isEmpty() || t.portrait.matches(TrainerPortraits.ID)) { "${t.id}: 초상화 ID는 소문자·숫자·_·- 1~48자 (portraits/<ID>.png)" }
            (t.dialogue + t.clearedDialogue + t.variants.flatMap { it.dialogue }).forEach { line ->
                DialogueLines.problem(line)?.let { throw IllegalArgumentException("${t.id}: $it") }
            }
            requireNotNull(t.rules) { "${t.id}: rules가 비었습니다." }.validate(t.id)
            require(t.rewardMultiplier.isFinite() && t.rewardMultiplier in 0.0..10.0) { "${t.id}: 보상 배율은 0~10" }
            require(t.healItems in 0..10) { "${t.id}: 회복 아이템 사용 횟수는 0~10" }
            val heal = ResourceLocation.tryParse(t.healItem ?: "")
            require(heal != null && BuiltInRegistries.ITEM.containsKey(heal)) { "${t.id}: 알 수 없는 회복 아이템: ${t.healItem}" }
            val itemExists = { id: String -> ResourceLocation.tryParse(id)?.let { it != ResourceLocation.withDefaultNamespace("air") && BuiltInRegistries.ITEM.containsKey(it) } == true }
            val pokemonCheck = { value: String, create: Boolean -> TrainerInteractions.checkPokemon(value, create, resolveSamples) }
            TrainerEvents.validateConditions("${t.id} 도전", requireNotNull(t.requirements) { "${t.id}: requirements가 비었습니다." }, itemExists, pokemonCheck)
            require((t.requirementMessage ?: "").length <= 512) { "${t.id}: 조건 미충족 대사는 최대 512자" }
            TrainerEvents.validateEvents(t.id, requireNotNull(t.events) { "${t.id}: events가 비었습니다." }, itemExists, pokemonCheck, TrainerInteractions::moveExists)
            require(t.prizeBase in 0..10000) { "${t.id}: 상금 기본 배율은 0~10000" }
            require(t.prizeMoney in 0..com.wagyumon.feature.economy.MoneyRules.MAX) { "${t.id}: 고정 상금은 0~999,999,999" }
            TrainerEvents.validateVariants(t.id, requireNotNull(t.variants) { "${t.id}: variants가 비었습니다." }, itemExists)
            for (commands in listOf(t.rewardCommands, t.repeatRewardCommands)) {
                require(commands.size <= 8 && commands.all { it.isNotBlank() && it.length <= 256 && it.none(Char::isISOControl) }) {
                    "${t.id}: 보상 명령어는 최대 8개, 각 1~256자"
                }
            }
            val patrol = t.patrol
            require(patrol.speed.isFinite() && patrol.speed in 0.1..2.0 && patrol.mode in setOf("loop", "ping_pong")) { "${t.id}: 이동 속도 0.1~2.0, mode는 loop/ping_pong" }
            require(patrol.points.size <= 32 && (!patrol.enabled || patrol.points.isNotEmpty())) { "${t.id}: 이동 경로는 1~32개 지점" }
            patrol.points.forEach { p ->
                require(p.x.isFinite() && p.y.isFinite() && p.z.isFinite() &&
                    p.x * p.x + p.y * p.y + p.z * p.z <= 32.0 * 32.0 && p.waitTicks in 0..12000) {
                    "${t.id}: 경로 지점은 배치 위치에서 32블록 이내, 대기는 0~12000틱"
                }
            }
            val segments = patrol.points.zipWithNext() + if (patrol.mode == "loop" && patrol.points.size > 1)
                listOf(patrol.points.last() to patrol.points.first()) else emptyList()
            require(segments.all { (a, b) ->
                val dx = a.x-b.x; val dy = a.y-b.y; val dz = a.z-b.z
                dx*dx+dy*dy+dz*dz <= 32.0*32.0
            }) { "${t.id}: 인접 경로 지점 사이는 최대 32블록" }
            for ((kind, money) in listOf("첫 승리" to t.rewardMoney, "반복 승리" to t.repeatRewardMoney))
                require(money in 0..com.wagyumon.feature.economy.MoneyRules.MAX) { "${t.id}: $kind 보상 포켓달러는 0~999,999,999" }
            for ((kind, tms) in listOf("첫 승리" to t.rewardTms, "반복 승리" to t.repeatRewardTms)) {
                requireNotNull(tms) { "${t.id}: $kind 기술머신 보상이 비었습니다." }
                require(tms.size <= TrainerDefinition.MAX_TM_REWARDS) { "${t.id}: $kind 기술머신 보상은 최대 ${TrainerDefinition.MAX_TM_REWARDS}종" }
                // 번호가 기술머신 목록에 있는지는 지급할 때 확인 (목록은 서버 시작 뒤에 불러오고 따로 바뀔 수 있음).
                tms.forEach { require(it.number in 1..9999 && it.count in 1..64) { "${t.id}: $kind 기술머신 번호 1~9999, 수량 1~64: TM${it.number}" } }
            }
            for ((kind, list) in listOf("첫 승리" to t.rewardPokemon, "반복 승리" to t.repeatRewardPokemon)) {
                requireNotNull(list) { "${t.id}: $kind 포켓몬 보상이 비었습니다." }
                require(list.size <= TrainerDefinition.MAX_POKEMON_REWARDS) { "${t.id}: $kind 포켓몬 보상은 최대 ${TrainerDefinition.MAX_POKEMON_REWARDS}마리" }
                list.forEachIndexed { i, value ->
                    require(value.isNotBlank() && value.length <= 512) { "${t.id}: $kind 포켓몬 ${i + 1}을(를) 입력하세요 (최대 512자)." }
                    try { pokemonCheck(value, true) }
                    catch (e: Exception) { throw IllegalArgumentException("${t.id}: $kind 포켓몬 ${i + 1}: ${e.message}", e) }
                }
            }
            (t.rewards + t.repeatRewards).forEach { reward ->
                val key = ResourceLocation.parse(reward.item)
                require(BuiltInRegistries.ITEM.containsKey(key) && key != ResourceLocation.withDefaultNamespace("air") && reward.count in 1..64) {
                    "${t.id}: 알 수 없는 보상 아이템 또는 수량: ${reward.item}"
                }
            }
            result[t.id] = t
        }
        return result
    }
}
