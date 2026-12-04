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

추후 작업할 기능 목록은 [docs/ROADMAP.md](docs/ROADMAP.md) 에 있습니다.

## 빌드 / 실행

JDK 21 이 필요합니다 (`JAVA_HOME` 을 JDK 21 로 지정).

```bash
./gradlew runServer    # run/server 에서 Cobblemon 포함 개발 서버 실행 (최초 1회 run/server/eula.txt 에서 eula=true 로 동의 필요)
./gradlew runClient    # run/client 에서 클라이언트 실행 (접속 테스트용)
./gradlew test         # 단위 테스트 (src/test, build·exportJar 때도 실행됨)
./gradlew exportJar    # 릴리스 빌드 → dist/wagyumon_1.21.1_u<업데이트>_<yyMMdd>.jar
```

IntelliJ 에서는 프로젝트를 Gradle 로 열면 Loom 이 실행 구성(Minecraft Server/Client)을 만들어 줍니다.

### 릴리스 빌드 (`export-jar.bat`)

`export-jar.bat` 을 더블클릭하면 JDK 21 을 자동으로 찾아 빌드하고, 진행 막대와 함께 jar 를 `dist/` 로 내보낸 뒤 mods 폴더에 설치합니다.

- **업데이트 번호**: `version.properties` 의 `update` 는 마지막으로 성공한 릴리스 번호입니다. 빌드는 `update + 1` 을 사용하고, **성공했을 때만** 번호가 저장됩니다 (`build`, `exportJar`. `runServer`/`runClient`/컴파일은 번호를 올리지 않습니다).
- **버전 형식**: 모드 버전 `<업데이트>.<yyMMdd>` (예: `3.261204`), 파일 `wagyumon_1.21.1_u3_261204.jar` (날짜는 한국 시간 기준).
- **번호 직접 지정**: `./gradlew exportJar -PreleaseUpdate=10` (마지막 번호보다 커야 함).
- **자동 설치**: `export-paths.example.json` 을 `export-paths.json` 으로 복사하고 `serverMods` / `instanceMods` 에 mods 폴더의 절대 경로를 적습니다 (빈 값이면 건너뜀, 이 파일은 git 에 올라가지 않음). 기존 Wagyumon jar 만 교체하며, 이전 jar 는 `mods/.wagyumon-backups/` 에 보관됩니다.
- **JDK 탐색 순서**: `JDK21_HOME` → `JAVA_HOME` → `C:\Program Files\Java\jdk-21*` 등.
- 전체 Gradle 로그는 `build/export-jar.log`, 배너 아트는 `art.txt` 입니다.

### 서버 배포

`mods/` 폴더에 다음을 넣습니다.

- `wagyumon_1.21.1_u*.jar` (이 모드, `dist/` 에서)
- Cobblemon (Fabric) 1.8.4 이상
- Fabric API
- Fabric Language Kotlin

서버와 클라이언트 **양쪽에 같은 jar 를 설치**합니다.
접속할 때(월드에 들어가기 전) 서버가 클라이언트의 Wagyumon 버전을 확인합니다.

- 클라이언트에 Wagyumon 이 없으면 → 접속 거부 (`config.json` 의 `network.requireClientMod`)
- 업데이트 번호(`u<N>`)가 다르면 → 서버/클라 버전을 보여 주며 접속 거부 (`network.requireSameVersion`)
- 업데이트 번호가 같고 날짜만 다른 빌드는 접속 허용 (서버 로그에만 기록)

## 글꼴

게임 기본 글꼴을 **Wagyumon Sans** 로 바꿉니다. `font/SUITE-Variable.ttf`(SUNN, SIL OFL 1.1)에서 고정 두께로 잘라낸 글꼴입니다.

| 용도 | 파일 | 두께 (wght) |
|---|---|---|
| 일반 글씨 (기본 글꼴) | `wagyumon_sans_regular.ttf` | 600 |
| 굵은 글씨 (`§l`, `ChatFormatting.BOLD`) | `wagyumon_sans_bold.ttf` | 800 |

- **두께 변경**: `python scripts/make_fonts.py <regular> <bold>` (예: `python scripts/make_fonts.py 500 800`, 범위 300~900). 기본값은 스크립트의 `WEIGHTS`. fontTools 가 필요합니다.
  Minecraft 의 TTF 렌더러는 가변 폰트의 두께 축을 지정하지 못해서(그대로 쓰면 기본값 300 Light 로 그려짐) 정적 인스턴스를 미리 만들어 둡니다.
- **숫자는 고정폭**: 0~9 는 모두 같은 폭(tabular figures)이라 레벨·HP·카운트다운이 바뀌어도 흔들리지 않습니다.
- **이름**: SUITE 는 예약 글꼴 이름(RFN)이라 변형본은 `Wagyumon Sans` 로 이름을 바꿨고, 라이선스는 `assets/wagyumon/font/ofl.txt` 로 함께 배포합니다.
- **끄기**: 리소스팩 화면의 `Wagyumon Font` 내장 팩을 끄면 바닐라 글꼴로 돌아갑니다 (굵은 글씨 교체도 함께 꺼짐).
  다른 리소스팩이 기본 글꼴을 덮어쓰면 그 팩을 따릅니다.
- **특정 글꼴 지정**: `Style.withFont(WagyumonFonts.REGULAR / BOLD)` 로 팩 설정과 무관하게 쓸 수 있습니다.
- **깔끔한 출력** (GunGang 모드에서 이식, `src/client/java/.../mixin`):
  - `FontTextureMixin`: oversample 된 TTF 아틀라스를 선형 필터링 + 글리프 1텍셀 여백 → 계단 현상 없이 매끈하게
  - `FontPixelSnapMixin`: 글리프 시작점을 화면 픽셀에 맞춰 같은 글자가 항상 똑같이 보이게
  - `StyleBoldFontMixin`: 가짜 볼드(1px 겹쳐 찍기) 대신 Bold 글꼴 사용

## 한/영 입력 개선 (Windows)

`src/client/java/com/wagyumon/client/ime/` — Windows IME 를 JNA(마인크래프트 기본 포함)로 직접 제어합니다. 다른 OS 에서는 아무것도 하지 않습니다.

- **게임 중 자동 영문**: 입력칸이 없을 때는 IME 를 꺼서, 한글 상태여도 WASD·단축키가 그대로 동작
- **한글 상태 기억**: 입력칸을 닫을 때의 한/영 상태를 다음에 입력칸을 열 때 복원 (게임 실행 중에만 기억)
- **조합 중인 글자 표시**: 채팅·모루·검색창 등 `EditBox` 에서 'ㅎ→하→한' 조합 과정을 밑줄과 함께 표시. 표지판·책은 Windows 기본 조합 창 사용
- **한/영 표시**: 한국어 자판일 때 입력칸 옆에 `한` / `A` 표시

입력칸 판정: 표지판·책 편집 화면, 또는 포커스된 `EditBox` / `MultiLineEditBox` 가 있는 화면.

## 구조

Loom `splitEnvironmentSourceSets()` 로 소스셋을 나눕니다.
`main` 은 `client` 를 참조할 수 없으므로, 클라이언트 전용 클래스를 서버 코드에서 실수로 쓰면 컴파일 단계에서 막힙니다.

```
src/
├─ main/kotlin/com/wagyumon/          공통 + 서버 (데디케이티드 서버에서도 로드됨)
│  ├─ Wagyumon.kt                    진입점. 설정 로드 → 모듈 등록 → 이벤트/명령 등록
│  ├─ core/                          기반 계층 (특정 기능/모드에 의존하지 않음)
│  │  ├─ Messages.kt                 채팅 메시지 헬퍼 (접두사, 플레이스홀더, 공지)
│  │  ├─ config/                     config/wagyumon/config.json 스키마, 로드/저장/리로드
│  │  ├─ data/                       플레이어별 데이터 (world/wagyumon/players/<uuid>.json, .bak 백업, 손상 시 .corrupt-* 보존)
│  │  ├─ network/                    패킷 등록/전송 헬퍼, 접속 시 버전 확인
│  │  ├─ module/                     기능 모듈 인터페이스, 등록/활성화/예외 격리
│  │  └─ command/                    /wagyumon (/wm) 명령 트리, 권한 검사
│  ├─ compat/                        다른 모드 연동
│  │  └─ cobblemon/                  Cobblemon API 헬퍼, 이벤트 구독 → 활성 모듈에 전달
│  └─ feature/                       실제 기능 (기능마다 하위 패키지 하나)
│     ├─ announcer/                  이로치/전설 포획 서버 공지
│     └─ stats/                      포획/승리/진화 통계 + /wagyumon stats
├─ main/resources/                   fabric.mod.json, data/ (데이터팩)
├─ client/kotlin/com/wagyumon/client/  클라이언트 전용 (렌더러, GUI, HUD, 키바인드)
│  └─ WagyumonClient.kt              클라이언트 진입점
└─ client/resources/assets/wagyumon/ 모델, 텍스처, 언어 파일 (lang/ko_kr.json, en_us.json)
```

의존 방향: `client → feature → compat → core` (아래 방향으로만 참조)

### 새 기능 추가하기

1. `feature/<기능>/` 에 `WagyumonModule` 을 구현하는 `object` 를 만듭니다. 클라이언트 쪽 코드(화면, 렌더러)는 `src/client/.../client/feature/<기능>/` 에 둡니다.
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

### 패킷 추가하기

`core/network/WagyumonNetwork` (공통) 와 `client/network/WagyumonClientNetwork` (클라) 를 사용합니다. 예시는 `WagyumonNetwork` 주석 참고.

1. `CustomPacketPayload` 를 구현하는 data class 와 `StreamCodec` 을 만듭니다 (타입은 `WagyumonNetwork.type("이름")`).
2. 공통 초기화에서 `WagyumonNetwork.s2c(...)` (서버→클라) 또는 `c2s(..., handler)` (클라→서버) 로 등록합니다.
3. 서버에서 `WagyumonNetwork.send(player, payload)` / `broadcast(server, payload)`, 클라에서 `WagyumonClientNetwork.receive(TYPE) { payload, client -> }`.

클라→서버 패킷은 요청일 뿐이므로 서버 핸들러에서 권한·값을 반드시 검증합니다.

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
