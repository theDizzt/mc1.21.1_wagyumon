# Wagyumon

Cobblemon 서버용 Fabric 확장 모드 (Minecraft 1.21.1).

| 항목 | 버전 |
|---|---|
| Minecraft | 1.21.1 |
| Fabric Loader | 0.18.6 |
| Fabric API | 0.116.18+1.21.1 |
| Cobblemon | 1.8.4+1.21.1 |
| Kotlin / fabric-language-kotlin | 2.2.20 / 1.13.6 |
| Java | 21 |
| 매핑 | Mojang 공식 매핑 (Cobblemon 소스와 동일한 이름) |

버전은 모두 `gradle.properties` 에서 관리합니다.

## 빌드 / 실행

JDK 21 이 필요합니다 (`JAVA_HOME` 을 JDK 21 로 지정).

```bash
./gradlew build        # build/libs/wagyumon-<버전>.jar
./gradlew runServer    # run/server 에서 Cobblemon 포함 개발 서버 실행 (최초 1회 run/server/eula.txt 에서 eula=true 로 동의 필요)
./gradlew runClient    # run/client 에서 클라이언트 실행 (접속 테스트용)
```

IntelliJ 에서는 프로젝트를 Gradle 로 열면 Loom 이 실행 구성(Minecraft Server/Client)을 만들어 줍니다.

### 서버 배포

`mods/` 폴더에 다음을 넣습니다.

- `wagyumon-*.jar` (이 모드)
- Cobblemon (Fabric) 1.8.4 이상
- Fabric API
- Fabric Language Kotlin

서버 전용 기능 위주라 **클라이언트에는 이 모드가 없어도 접속 가능**합니다
(메시지는 번역 키 대신 리터럴 텍스트를 사용합니다).

## 구조

```
src/main/kotlin/com/wagyumon/
├─ Wagyumon.kt                  진입점. 설정 로드 → 모듈 등록 → 이벤트/명령 등록
├─ Messages.kt                  채팅 메시지 헬퍼 (접두사, 플레이스홀더, 공지)
├─ config/
│  ├─ WagyumonConfig.kt         config/wagyumon/config.json 스키마
│  └─ ConfigManager.kt          로드/저장/리로드
├─ cobblemon/
│  ├─ CobblemonBridge.kt        Cobblemon API 헬퍼 (파티, PC, 포켓몬 생성/지급, 회복)
│  ├─ CobblemonListener.kt      모듈이 받을 수 있는 Cobblemon 이벤트 목록
│  └─ CobblemonHooks.kt         Cobblemon 이벤트 구독 → 활성 모듈에 전달
├─ data/
│  ├─ PlayerData.kt             플레이어별 데이터 (stats/flags 범용 맵)
│  └─ PlayerDataStore.kt        world/wagyumon/players/<uuid>.json 저장/캐시
├─ module/
│  ├─ WagyumonModule.kt         기능 모듈 인터페이스
│  └─ ModuleManager.kt          모듈 등록, 활성화 관리, 예외 격리
├─ command/
│  ├─ WagyumonCommands.kt       /wagyumon (/wm) 명령 트리
│  └─ Permissions.kt            권한 검사 일원화 (현재 OP 레벨)
└─ modules/                     실제 기능 (예제)
   ├─ AnnouncerModule.kt        이로치/전설 포획 서버 공지
   └─ StatsModule.kt            포획/승리/진화 통계 + /wagyumon stats
```

### 새 기능 추가하기

1. `modules/` 에 `WagyumonModule` 을 구현하는 `object` 를 만듭니다.
2. 필요한 Cobblemon 이벤트 메서드(`onPokemonCaptured` 등)와 서버 이벤트(`onPlayerJoin` 등)를 override 합니다.
3. `Wagyumon.kt` 의 `ModuleManager.register(...)` 에 추가합니다.
4. 설정이 필요하면 `WagyumonConfig` 에 하위 설정 클래스를 추가합니다.

```kotlin
object WelcomeModule : WagyumonModule {
    override val id = "welcome"

    override fun onStarterChosen(event: StarterChosenEvent) {
        Messages.send(event.player, "스타팅 포켓몬을 골랐습니다!")
    }
}
```

모듈은 `config.json` 의 `modules.<id>` 로 켜고 끌 수 있으며, `/wagyumon reload` 로 즉시 반영됩니다.
한 모듈에서 예외가 나도 다른 모듈과 Cobblemon 에는 영향을 주지 않습니다.

### Cobblemon 이벤트 추가하기

`CobblemonEvents` 에는 훨씬 많은 이벤트가 있습니다 (배틀 시작, 거래, 포켓몬 스폰, 경험치 획득 등).
필요하면 `CobblemonListener` 에 메서드를 추가하고 `CobblemonHooks.register()` 에 `relay(...)` 한 줄을 추가하면 됩니다.

## 명령어

| 명령 | 권한 | 설명 |
|---|---|---|
| `/wagyumon info` | 모두 | 모드/Cobblemon 버전 |
| `/wagyumon stats [player]` | 모두 (타인은 OP) | 포획/승리/진화 기록 |
| `/wagyumon reload` | OP | 설정 다시 읽기 |
| `/wagyumon modules` | OP | 모듈 활성 상태 |
| `/wagyumon give <player> <properties>` | OP | 포켓몬 지급 (예: `pikachu level=10 shiny=yes`) |
| `/wagyumon party <player>` | OP | 파티 조회 |
| `/wagyumon heal <player>` | OP | 파티 회복 |

`/wm` 은 `/wagyumon` 의 별칭입니다.
