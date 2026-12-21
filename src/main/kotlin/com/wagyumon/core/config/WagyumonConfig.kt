package com.wagyumon.core.config

/**
 * config/wagyumon/config.json 에 저장되는 설정.
 *
 * 모든 필드에 기본값이 있어야 한다 (Kotlin 이 no-arg 생성자를 만들어 Gson 이 누락된 필드를 기본값으로 채움).
 * 새 기능을 추가할 때는 여기에 하위 설정 클래스를 추가하면 된다.
 */
data class WagyumonConfig(
    /** 디버그 로그 출력 여부 */
    var debug: Boolean = false,
    /** 배틀과 포획으로 받는 트레이너 경험치 배율. */
    var trainerExperienceMultiplier: Double = 2.0,
    /** 미지정 시 기존 기본값(2.0)은 포켓몬 배율을 따르고, 별도 지정한 값은 유지한다. */
    var trainerExperienceFollowsPokemon: Boolean? = null,
    /** 채팅 메시지 접두사 (§ 색상 코드 사용 가능) */
    var messagePrefix: String = "§6[와규몬]§r ",
    /** 모듈 활성화 여부. 키는 모듈 id. 누락된 모듈은 모듈의 기본값으로 자동 추가된다. */
    var modules: MutableMap<String, Boolean> = linkedMapOf(),

    var network: NetworkConfig = NetworkConfig(),
    var announcer: AnnouncerConfig = AnnouncerConfig(),
    var genderless: GenderlessConfig = GenderlessConfig(),
    var wildBoss: WildBossConfig = WildBossConfig(),
)

data class WildBossConfig(
    /** Percent among ordinary regional spawns. Explicit boss entries remain bosses. */
    var chancePercent: Double = 1.0,
    var goldCapPercent: Double = 5.0,
    var rewards: Boolean = true,
    var scale: Float = 1.35f,
)

data class GenderlessConfig(
    /**
     * 원래 무성인 종(마기라스, 메타몽, 전설 등)에 줄 수컷 비율. 0.5 = 암수 50:50, 0 = 전부 암컷, 1 = 전부 수컷.
     * -1 이면 끈다 (원래대로 무성). 서버를 재시작해야 반영된다.
     */
    var maleRatio: Float = 0.5F,
    /** 무성으로 남길 종 id. 진화형에는 따로 적어야 한다. */
    var exclude: MutableList<String> = mutableListOf("cobblemon:maushold", "cobblemon:ditto"),
    /**
     * 종별 고정 수컷 비율 (모든 폼 포함). 원래 무성이 아니어도 적용된다. 0 = 암컷만, 1 = 수컷만.
     * 진화형도 같은 비율을 따른다 (진화형을 따로 적으면 그 값이 우선).
     */
    var fixed: MutableMap<String, Float> = linkedMapOf(
        // 암컷만
        "cobblemon:reshiram" to 0F,
        "cobblemon:celesteela" to 0F,
        "cobblemon:meloetta" to 0F,
        "cobblemon:magearna" to 0F,
        "cobblemon:diancie" to 0F,
        "cobblemon:pheromosa" to 0F,
        // 수컷만
        "cobblemon:zekrom" to 1F,
        "cobblemon:kyurem" to 1F,
        "cobblemon:kartana" to 1F,
        // 스타팅: 수컷 12.5%
        "cobblemon:fennekin" to 0.125F,
        "cobblemon:popplio" to 0.125F,
        "cobblemon:sprigatito" to 0.125F,
        // 스타팅: 수컷 87.5%
        "cobblemon:squirtle" to 0.875F,
        "cobblemon:totodile" to 0.875F,
        "cobblemon:cyndaquil" to 0.875F,
        "cobblemon:mudkip" to 0.875F,
        "cobblemon:turtwig" to 0.875F,
        "cobblemon:chespin" to 0.875F,
        "cobblemon:froakie" to 0.875F,
        "cobblemon:tepig" to 0.875F,
        "cobblemon:litten" to 0.875F,
        // 나머지 스타팅: 50:50
        "cobblemon:bulbasaur" to 0.5F,
        "cobblemon:charmander" to 0.5F,
        "cobblemon:chikorita" to 0.5F,
        "cobblemon:treecko" to 0.5F,
        "cobblemon:torchic" to 0.5F,
        "cobblemon:chimchar" to 0.5F,
        "cobblemon:piplup" to 0.5F,
        "cobblemon:snivy" to 0.5F,
        "cobblemon:oshawott" to 0.5F,
        "cobblemon:rowlet" to 0.5F,
        "cobblemon:grookey" to 0.5F,
        "cobblemon:scorbunny" to 0.5F,
        "cobblemon:sobble" to 0.5F,
        "cobblemon:fuecoco" to 0.5F,
        "cobblemon:quaxly" to 0.5F,
    ),
)

data class NetworkConfig(
    /** Wagyumon 이 설치되지 않은 클라이언트의 접속을 막는다 */
    var requireClientMod: Boolean = true,
    /** 서버와 업데이트 번호(u<N>)가 다른 클라이언트의 접속을 막는다 */
    var requireSameVersion: Boolean = true,
)

data class AnnouncerConfig(
    /** 이로치 포획 시 전체 공지 */
    var announceShinyCapture: Boolean = true,
    /** 전설/환상 포켓몬 포획 시 전체 공지 */
    var announceLegendaryCapture: Boolean = true,
    /** {player}, {pokemon}, {level} 치환 */
    var shinyMessage: String = "§e✦ {player}§f 님이 §d이로치 {pokemon}§f(Lv.{level})을(를) 포획했습니다!",
    var legendaryMessage: String = "§e★ {player}§f 님이 §6{pokemon}§f(Lv.{level})을(를) 포획했습니다!",
)
