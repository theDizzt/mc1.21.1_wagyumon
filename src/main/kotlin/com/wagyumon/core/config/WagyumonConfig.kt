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
    /** 채팅 메시지 접두사 (§ 색상 코드 사용 가능) */
    var messagePrefix: String = "§6[와규몬]§r ",
    /** 모듈 활성화 여부. 키는 모듈 id. 누락된 모듈은 모듈의 기본값으로 자동 추가된다. */
    var modules: MutableMap<String, Boolean> = linkedMapOf(),

    var network: NetworkConfig = NetworkConfig(),
    var announcer: AnnouncerConfig = AnnouncerConfig(),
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
