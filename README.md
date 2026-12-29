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

기술머신 TM001~132, 개인 기술머신 케이스, 관리자 추가·편집 GUI 사용법은 [기술머신 안내](docs/TECHNICAL_MACHINES.md)를 참고하세요.

실제 배틀의 기술 위력·명중률·PP는 관리자 명령 `/wm moves`에서 별도로 편집합니다. 저장·반영·기본값 복원·변경 내역과 서버 설정 파일은 [기술 스펙 편집 안내](docs/MOVE_SPECS.md)를 참고하세요.

배지 케이스는 `/wm badges` 또는 `wagyumon:badge_case` 우클릭으로 엽니다. 지정 트레이너 승리·DB 획득 기록·공개 전시·공중날기 해금 조건은 [배지 안내](docs/BADGES.md)를 참고하세요.

포켓달러·트레이너 레벨·와규몬 상점은 [경제 안내](docs/ECONOMY.md), 퀘스트(**J** 키 로그·NPC 이벤트로 받기/보고·지역 개방)는 [퀘스트 안내](docs/QUESTS.md)를 참고하세요.

랜덤 엔트리 배틀 타워는 `/wm tower`에서 시작합니다. 임시 파티·연승 기록·단계별 보상·서버 설정은 [배틀 타워 안내](docs/BATTLE_TOWER.md)를 참고하세요.

## 빌드 / 실행

현실 날짜·낮밤 주기와 우측 상단 시계 HUD는 [시간 설정 안내](docs/WORLD_CLOCK.md)를 참고하세요. 기본 낮/밤은 각각 현실 1시간이며 식물 보호를 위해 랜덤 틱을 정지합니다.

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
- **자동 설치** 시 `export-paths.example.json`을 `export-paths.json`으로 복사하고 `serverMods`와 `instanceMods`에 mods 폴더의 절대 경로를 적습니다. 빈 경로는 건너뛰며 설정 파일은 Git에 올라가지 않습니다. 설정한 폴더를 찾지 못하면 `export-jar.bat`에서 재탐색 여부를 묻습니다. N 또는 Enter는 모든 설치를 생략하고 `dist` 빌드 성공으로 종료합니다. Y를 누르면 후보 번호 또는 직접 입력한 경로를 저장하고 설치를 진행합니다. 경로 선택 중 Enter를 누르면 설정을 바꾸지 않고 종료합니다. 기존 Wagyumon JAR을 성공적으로 교체하면 각 `mods/.wagyumon-backups/`에 직전 설치본 한 세트만 남깁니다.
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

[글꼴별 저작권과 라이선스](font/WAGYUMON-FONT-LICENSES.txt)는 배포 JAR 루트와 서버의 `config/wagyumon/fonts/`에 포함됩니다. `font/LICENSE`는 SUITE 원문입니다. K리그·경남FC·코레일 등 별도 조건이 있는 글꼴은 외부 배포 전에 수정·재배포 허가를 확인하세요.

게임 기본 글꼴을 **Wagyumon Sans** 로 바꿉니다. `font/SUITE-Variable.ttf`(SUNN, SIL OFL 1.1)에서 고정 두께로 잘라낸 글꼴입니다.

| 용도 | 파일 | 두께 (wght) |
|---|---|---|
| 일반 글씨 (기본 글꼴) | `wagyumon_sans_regular.ttf` | 600 |
| 굵은 글씨 (`§l`, `ChatFormatting.BOLD`) | `wagyumon_sans_bold.ttf` | 800 |

- **두께 변경**: `python scripts/make_fonts.py <regular> <bold>` (예: `python scripts/make_fonts.py 500 800`, 범위 300~900). 기본값은 스크립트의 `WEIGHTS`. fontTools 가 필요합니다.
  Minecraft 의 TTF 렌더러는 가변 폰트의 두께 축을 지정하지 못해서(그대로 쓰면 기본값 300 Light 로 그려짐) 정적 인스턴스를 미리 만들어 둡니다.
- **숫자는 고정폭**: 0~9 는 모두 같은 폭(tabular figures)이라 레벨·HP·카운트다운이 바뀌어도 흔들리지 않습니다.
- **없는 글자 대체 (폴백)**: Wagyumon Sans 에 없는 글자(é·ü·ñ 같은 악센트 라틴 문자, – — 등)는 SUITE 와 비슷한 기하학적 산스 **Pretendard Std**(길형진, SIL OFL 1.1)로 그립니다. 일반 글씨는 `wagyumon_fallback_regular.ttf`(Pretendard Std Bold 700), 굵은 글씨는 `wagyumon_fallback_bold.ttf`(Pretendard Std Black 900), 원본 그대로이며 라이선스는 `assets/wagyumon/font/ofl_pretendard.txt`. 그다음 특수문자 폴백은 **Noto Sans Symbols**(The Noto Project Authors, SIL OFL 1.1, 라이선스 `assets/wagyumon/font/ofl_noto_symbols.txt`)입니다. 프로젝트 `font/NotoSansSymbols-VariableFont_wght.ttf`(가변 폰트)에서 정적 인스턴스를 만들어 일반 글씨는 `wagyumon_symbol.ttf`(Regular 400), 굵은 글씨(bold·bold_large·number·title·pole_number)는 `wagyumon_symbol_bold.ttf`(Bold 700)를 씁니다. 여기에 없는 기호(화살표 ⇒·수학 기호 ∀·분수 ⅓ 등)는 마인크래프트 기본 글꼴 → unifont 순서로 대체됩니다. 순서: Wagyumon Sans → Pretendard Std → Noto Sans Symbols → 기본 → unifont. 폴사인 번호 글꼴(`wagyumon:pole_number`, **K리그 다이나믹 ExtraBold** `kleague_dynamic.ttf`)도 K리그 다이나믹 → Noto Sans Symbols Bold → 기본 → unifont 순서로 대체됩니다. (이전 특수문자 폴백 Symbola 는 2026-12-11 제거.)
- **K리그 글꼴** (프로젝트 `font/KLeague*.ttf`, © K LEAGUE): **K리그 베이직 Medium**(`kleague_basic.ttf`, 라틴·숫자만 잘라 넣음)은 숫자용 `wagyumon:number` 글꼴로 트레이너 카드 등번호·전투 체력바 숫자·도감 번호·폴사인 "WILD ZONE"에, **K리그 다이나믹 ExtraBold**(`kleague_dynamic.ttf`, 한글 전체)는 지역 진입 타이틀(`wagyumon:title`)과 폴사인 숫자에 씁니다. 없는 글자는 Wagyumon Sans 굵게로 대체됩니다.
- **이름**: SUITE 는 예약 글꼴 이름(RFN)이라 변형본은 `Wagyumon Sans` 로 이름을 바꿨고, 라이선스는 `assets/wagyumon/font/ofl.txt` 로 함께 배포합니다.
- **끄기**: 리소스팩 화면의 `Wagyumon Font` 내장 팩을 끄면 바닐라 글꼴로 돌아갑니다 (굵은 글씨 교체도 함께 꺼짐).
  다른 리소스팩이 기본 글꼴을 덮어쓰면 그 팩을 따릅니다.
- **특정 글꼴 지정**: `Style.withFont(WagyumonFonts.REGULAR / BOLD)` 로 팩 설정과 무관하게 쓸 수 있습니다.
- **깔끔한 출력** (GunGang 모드에서 이식, `src/client/java/.../mixin`):
  - `FontTextureMixin`: oversample 된 TTF 아틀라스를 선형 필터링 + 글리프 1텍셀 여백으로 처리. 비트맵/unifont 대체 글리프는 별도 아틀라스에 보관해 필터가 섞이지 않게 합니다.
  - `FontPixelSnapMixin`: GUI의 TTF 글자와 그림자를 같은 화면 픽셀 기준으로 정렬. 그림자는 0.5 GUI 픽셀 간격(화면 픽셀로 반올림, 최소 1픽셀), 기존 알파의 80%로 표시하며 밑줄·취소선도 같은 간격/알파를 따릅니다.
  - `TextPixelGrid`: 실제 투영 행렬과 화면 크기로 픽셀 간격 계산. 문자열 폭·줄바꿈·커서 계산은 유지하며, 원근 투영/회전된 텍스트에는 적용하지 않습니다. 그림자 간격과 알파 계수는 이 클래스의 상수로 조절합니다.
  - `StyleBoldFontMixin`: 가짜 볼드(1px 겹쳐 찍기) 대신 Bold 글꼴 사용

  [ModernUI-MC의 ModernTextRenderer와 TextLayout](https://github.com/BloCamLimb/ModernUI-MC/tree/4724428a0be612accbc596025e2620ab3e6522fb/common/src/main/java/icyllis/modernui/mc/text)의 별도 그림자 오프셋 및 비트맵 글꼴 구분 방식을 참고한 자체 구현입니다. ModernUI 의존성이나 SDF 렌더링 엔진은 추가하지 않습니다.

  수동 확인: GUI 배율 1~4 및 축소 채팅에서 한글/영문/숫자, 색상·굵게·기울임·밑줄·취소선, 채팅 페이드아웃, 그림자 없는 텍스트를 확인합니다. 팩을 끈 상태와 F3+T 리로드 후 비트맵 대체 글꼴, 표지판/이름표도 확인합니다.

## 영역과 배경음악

서버의 `config/wagyumon/region.json`에서 영역을 정의하고, 공용 `music.json`에 곡명(`title`)·등장 게임명(`gameTitle`)·음원 파일을 한 번만 등록합니다. 여러 영역이 같은 음악 ID를 공유합니다.

음원은 서버의 `config/wagyumon/music/*.ogg`에서 클라이언트로 전달해 재생하므로 별도 리소스팩이 필요하지 않습니다. 영역 진입 안내, 우선순위, 페이드, 반복, Cobblemon 배틀 중 양보를 지원합니다. 기존 서버 데이터에서 24개 영역·23개 공용 곡을 준비했으며, 실제 음원과 곡명/게임명은 입력해야 합니다.

설정·명령·기존 BGM 데이터팩 전환 절차는 [영역/음악 문서](docs/REGIONS_MUSIC.md)를 참고하세요. 기존 데이터팩과 중복 실행되지 않도록 기본 `enabled`는 `false`입니다.

## 한/영 입력 개선 (Windows)

`src/client/java/com/wagyumon/client/ime/` — Windows IME 를 JNA(마인크래프트 기본 포함)로 직접 제어합니다. 다른 OS 에서는 아무것도 하지 않습니다.

- **게임 중 자동 영문**: 입력칸이 없을 때는 IME 를 꺼서, 한글 상태여도 WASD·단축키가 그대로 동작
- **한글 상태 기억**: 입력칸을 닫을 때의 한/영 상태를 다음에 입력칸을 열 때 복원 (게임 실행 중에만 기억)
- **조합 중인 글자 표시**: 채팅·모루·검색창 등 `EditBox` 에서 'ㅎ→하→한' 조합 과정을 밑줄과 함께 표시. 표지판·책은 Windows 기본 조합 창 사용
- **한/영 표시**: 한국어 자판일 때 입력칸 옆에 `한` / `A` 표시

입력칸 판정: 표지판·책 편집 화면, 또는 포커스된 `EditBox` / `MultiLineEditBox` 가 있는 화면.

## 유저 데이터와 닉네임

와규몬 유저 데이터는 월드별 `world/wagyumon/players.db` SQLite 파일에서 관리합니다.
통계·트레이너 보상/쿨타임 등 기존 `PlayerData`는 `players` 테이블의 UUID별 JSON 문서로 저장하고,
닉네임과 숫자 태그는 `nicknames` 테이블로 분리해 조합에 유일성 제약을 적용합니다.
바닐라 인벤토리·월드 저장이나 Cobblemon 포켓몬·도감 파일은 각 모드의 기존 저장 방식을 유지합니다.

첫 실행 시 `wagyumon/players/<uuid>.json`을 트랜잭션으로 한 번 이전합니다. 원본 JSON은 그대로 남깁니다.
본 파일을 읽지 못하면 `.json.bak`을 확인하며, 둘 다 복구할 수 없으면 빈 데이터로 덮지 않고 이전을 중단합니다.
이전 완료 후에는 DB만 읽으므로 남은 JSON을 수정해도 반영되지 않습니다. 기존 `nicknames.json`도 있으면 한 번 이전합니다.
DB가 손상되거나 더 새로운 스키마이면 빈 DB로 자동 대체하지 않습니다. 서버를 정상 종료한 뒤 DB 파일을 복사해 백업하세요.
실행 중 외부 DB 편집은 지원하지 않습니다. 일반 진행 기록은 기존처럼 5분 주기·접속 종료·서버 종료 때 저장하고,
닉네임 변경은 응답 전에 DB에 즉시 커밋합니다. [SQLite JDBC 3.51.1.0](https://central.sonatype.com/artifact/org.xerial/sqlite-jdbc/3.51.1.0) 드라이버는 배포 jar에 포함되도록 설정했습니다.

닉네임 미설정 유저는 접속 후 입력 화면을 받습니다. 한글을 지원하고 정규화된 UTF-8 기준 32바이트까지 가능합니다.
숫자 태그 `#0001~#9999`는 이 제한에 포함하지 않습니다. 화면을 닫았으면 `/wm nickname`으로 다시 열거나
`/wm nickname choose <이름>`으로 설정할 수 있습니다. 이름을 바꾸어도 태그를 유지하고, 새 이름에서 태그가 충돌할 때만 무작위 재배정합니다.
서로 다른 이름은 같은 태그를 가질 수 있지만 같은 이름과 태그의 조합은 오프라인 사용자까지 포함해 유일합니다.
영문 대소문자는 구분합니다. 기존 태그 없는 닉네임은 접속 시 가능한 경우 이전하고, 새 길이 제한에 맞지 않으면 재입력을 요청합니다.

서바이벌·모험 모드에서는 기본 HUD의 체력·배고픔·갑옷·호흡 게이지를 숨깁니다.
실제 피해·허기·호흡 계산은 바꾸지 않으며 핫바·경험치·탈것 체력 및 포켓몬 배틀 HUD는 유지합니다.

테스트와 빌드는 실행하지 않았습니다. 기존 JSON 이전·재시작 후 기록 보존, 동일 닉네임과 태그 충돌,
한글 32바이트 경계, 서바이벌/모험 및 모드 전환 시 HUD를 게임에서 확인하세요.

## 타운맵

아이템 없이 **U** 키 또는 `/wm townmap`으로 엽니다. 와규몬 크리에이티브 탭의 **타운맵** 우클릭도 가능합니다.
Cobblemon 도감의 검은 기기 테두리와 청록색 화면 안에 지도·장소 목록·방문 기록·현재 위치를 표시합니다.
오른쪽 장소를 클릭하면 지도에 강조 표시되며, 목록의 화살표나 마우스 휠로 페이지를 넘깁니다.

**I** 키는 자신의 플레이어 통계 화면을 엽니다 (`/wm stats`). **K** 키는 트레이너 카드를 엽니다 (`/wm card`, [트레이너 카드](docs/TRAINER_CARD.md)). 모두 아이템이나 관리자 권한이 필요하지 않습니다.
**설정 → 조작 → 키 지정 → 와규몬**에서 변경할 수 있습니다. 채팅·인벤토리 등 다른 화면을 열고 있을 때는 작동하지 않습니다.
관리자는 `/give @s wagyumon:town_map`으로 지급할 수 있습니다. 제작법은 아직 없습니다.
`modules.town_map` 기본 활성. 서버와 클라이언트 양쪽에 업데이트가 필요합니다.

지도 설정은 `config/wagyumon/region.json`의 루트 `townMap` 항목에서 영역과 함께 관리합니다.
기존 `regions.json`과 `townmap/map.json`은 처음 읽을 때 통합하며 원본은 보존합니다.
`config/wagyumon/townmap/map.png`를 넣으면
서버가 등록된 영역의 경계를 이미지 위에 합성하여 클라이언트로 자동 전송합니다(PNG, 최대 4 MiB·2048×2048).
이미지가 없으면 포켓몬 타운맵 스타일의 픽셀 지도를 자동으로 그립니다. 바다 격자 위에 영역들을 감싸는 섬을 만들고,
마을·도시는 광장, 와일드 존은 풀숲, 숲은 짙은 초록, 산은 갈색으로 칠한 뒤 실제로 이어진 곳을 노란 길로 잇습니다.
같은 도로게이트 조각에 맞닿은 두 영역은 그 게이트를 지나는 길로, 서로 직접 맞닿은 영역은 바로 잇습니다(물길 영역 제외). 게이트가 해협을 건너면 다리로 그립니다.
도로게이트는 이름에 `게이트`가 들어가거나 `"mapType": "gate"`인 영역이며, 장소가 아니라 연결로만 쓰입니다.
이때 지도 범위는 영역 전체에 맞춰 자동으로 조정되며(`minX/maxX/minZ/maxZ` 무시, 직접 적은 장소 위치는 같은 월드 지점 유지),
`map.png`를 넣은 경우에만 적어 둔 범위를 그대로 사용합니다.
지도 마커는 마을·도시가 흰 테두리 빨간 점, 와일드 존이 주황 점, 그 밖의 장소는 종류 색 점이며 미방문은 회색입니다.
영역 이름으로 자동 분류하며, 각 영역의 `properties`에 `"mapType": "town"`을 넣으면 직접 지정할 수 있습니다.
지원 값은 `town`/`city`, `mountain`, `forest`, `route`/`wild`, `beach`, `sea`/`water`, `island`, `landmark`입니다.
`sea`는 영역 전체를 물길로 그려 육지를 끊고, `island`는 주변과 해협으로 떨어진 섬으로 그립니다(맞닿은 `beach`는 그 섬에 포함, 본토와는 도로게이트가 있는 곳만 다리로 연결).
`beach`는 모래사장으로 그립니다. 절반만 바다인 영역은 `properties`에 `"mapWaterHalf": "south"`(`north`/`south`/`west`/`east`)를 넣습니다.
도로게이트처럼 진입 안내가 없는 영역도 표시하며, `placeholder: true` 영역과 다른 차원의 영역은 제외합니다.
겹치는 영역은 `priority`가 높은 영역을 위에 표시합니다. 영역이 없는 빈 공간에 도로나 지형을 임의로 만들지는 않습니다.
파일을 수정한 뒤 `/wm townmap reload`(OP) 또는 `/wm reload`하고 지도를 다시 여세요.
잘못된 파일은 기존 설정을 유지합니다. 전송 중 리로드했다면 지도를 다시 열어 받으세요.

아래 객체를 `region.json`의 `townMap` 값으로 넣습니다.

```json
{
  "title": "회화지방 지도",
  "dimension": "minecraft:overworld",
  "minX": -2048,
  "maxX": 2048,
  "minZ": -2048,
  "maxZ": 2048,
  "places": [
    { "region": "town_square", "name": "마을 광장", "x": 0.5, "y": 0.5 }
  ]
}
```

- `minX/maxX/minZ/maxZ`: 이미지가 나타내는 월드 좌표 범위. 이미지 왼쪽 위가 `(minX,minZ)`, 오른쪽 아래가 `(maxX,maxZ)`입니다. 회전하지 않은 지도를 기준으로 합니다.
- `places`: 최대 256개 장소. `region`에는 **region.json에 등록된 실제 영역 ID**를 입력합니다. 위 `town_square`는 예시이며 자동 생성하지 않습니다.
- `x/y`: 이미지 안 표시 위치로 각각 `0~1`. `(0,0)`은 왼쪽 위, `(1,1)`은 오른쪽 아래입니다. 장소 이름을 비우면 ID를 표시합니다.
- 금색 십자는 현재 위치, 색 점은 방문 장소, 회색 점은 미방문 장소입니다. 점에 마우스를 올리면 이름을 표시합니다.
- 지도 위에는 와일드 존 번호만 표시합니다(마을 등 다른 이름은 목록과 마우스 오버로 확인). 겹치는 번호는 생략하고, 선택한 와일드 존 번호는 노란색입니다. 번호나 점을 클릭해 장소를 선택할 수 있습니다.
- 다른 차원이나 지도 범위 밖에서는 현재 위치 마커 대신 안내를 표시합니다. 현재 위치는 화면을 연 상태에서도 갱신합니다.

방문 여부는 점의 위치가 아니라 **기존 영역 시스템의 진입 판정**으로 기록합니다.
`modules.regions`와 `region.json`의 `enabled`가 켜져 있어야 합니다. 타운맵에 등록된 장소만 기록하며,
설정 추가 전의 방문을 소급하지 않습니다. 다만 현재 서 있는 영역은 지도를 열거나 리로드할 때 기록합니다.
방문 기록은 `players.db`의 유저 flags(`townmap.visited.<영역ID>`)로 저장하며 기존 저장 주기를 따릅니다.
화면의 방문 현황은 열 때의 기록입니다. 표시 좌표 변경은 방문 기록을 유지하지만 영역 ID를 바꾸면 별도 장소로 취급합니다.
한 지도·한 차원을 지원합니다. 방문한 장소를 선택하고 **공중날기**로 이동할 수 있습니다.
영역별 `fly.enabled`와 `fly.x/y/z/yaw/pitch`로 허용 여부·도착 좌표를 지정합니다.
건강한 공중날기 습득 포켓몬이 필요하며 배틀 중 이동과 위험한 착지점은 서버에서 거부합니다.
[통합 설정 예시와 이전 방법](docs/TOWNMAP_FLIGHT.md)을 참고하세요.

수동 확인: 지도 없는 상태·PNG 전송·비율 유지, 영역 진입 전후와 재접속 후 방문 기록,
다른 차원·범위 밖 위치 안내, 이미지 교체 후 리로드, 모듈 비활성화. 테스트와 빌드는 실행하지 않았습니다.

## 구조

분수대 노즐과 폭포 물보라 효과 블록은 와규몬 크리에이티브 탭에서 사용할 수 있습니다.
둘 다 물속 설치를 지원합니다. [물 효과 블록 안내](docs/WATER_EFFECTS.md).

Loom `splitEnvironmentSourceSets()` 로 소스셋을 나눕니다.
`main` 은 `client` 를 참조할 수 없으므로, 클라이언트 전용 클래스를 서버 코드에서 실수로 쓰면 컴파일 단계에서 막힙니다.

```
src/
├─ main/kotlin/com/wagyumon/          공통 + 서버 (데디케이티드 서버에서도 로드됨)
│  ├─ Wagyumon.kt                    진입점. 설정 로드 → 모듈 등록 → 이벤트/명령 등록
│  ├─ core/                          기반 계층 (특정 기능/모드에 의존하지 않음)
│  │  ├─ Messages.kt                 채팅 메시지 헬퍼 (접두사, 플레이스홀더, 공지)
│  │  ├─ config/                     config/wagyumon/config.json 스키마, 로드/저장/리로드
│  │  ├─ data/                       SQLite 유저 데이터 (world/wagyumon/players.db, 기존 JSON 최초 이전)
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
