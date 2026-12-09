# 설정 경로 및 로드맵 점검

점검일: 2026-12-09. 대상: 현재 작업 트리의 서버·클라이언트 소스와 로드맵, 저장소에 포함된 서버 설정 파일 목록.
코드 정적 점검이며 빌드·실제 서버 실행·게임 내 검증 결과는 아니다. 서버 설정이나 월드 데이터는 변경하지 않았다.

## 결과

- 서버 설정 파일은 `ConfigManager.configDir`에서 경로를 결정한다. 구현은 `FabricLoader.getInstance().configDir.resolve(Wagyumon.MOD_ID)`이며, 이 서버 인스턴스에서는 `Cobblemon_1211/config/wagyumon`에 해당한다. 다른 실행 디렉터리의 개발 서버는 그 인스턴스의 config를 사용한다.
- 서버 설정 파일 경로에 개발 PC 절대 경로를 고정하거나, 클라이언트 캐시를 설정 원본으로 읽는 코드는 발견하지 못했다. 이번 점검으로 필요한 파일 경로 수정은 없다.
- 같은 파일을 읽고 쓰더라도 백업 유무와 리로드 방법은 서로 다르다. 모든 파일에 자동 백업이나 `/wm reload`가 동일하게 적용되는 것으로 안내하면 안 된다.
- NPC와 블록의 배치별 값은 월드 NBT에 남아 있다. 이것은 별도 설정 파일이 아니지만, config 폴더만 복사해서 맵 전체를 복원할 수 있다는 뜻도 아니다. 프리셋으로 옮길 범위는 아래에 기록했다.

## 서버 설정 파일

아래 경로는 모두 서버 `config/wagyumon/` 기준이다. 자동 백업은 코드에서 확인한 것만 표시했다. 파일 자체를 처음 생성하는 경우에는 이전 파일 백업이 없을 수 있다.

| 기능 | 원본 경로 | 편집·백업 및 적용 경로 |
|---|---|---|
| 공통 설정 | `config.json` | `ConfigManager.load/save`가 동일 파일 사용. 자동 백업 없음. `/wm reload`에서 읽음 |
| 영역·지도·공중날기 | `region.json` | `RegionConfigFile` / `RegionEditor`. 편집 전 `.bak`, 같은 폴더 임시 파일 후 교체·리로드 |
| 음악 목록·배틀곡 | `music.json` | `MusicEditor`가 `RegionConfigFile.musicPath` 사용. `.bak` 및 같은 폴더 `.tmp`, 영역 설정과 함께 리로드 |
| 음악 원본 | `music/*.ogg` | `MusicEditor` 목록과 `ServerAudioLibrary`가 같은 폴더 사용. 원본 파일 수동 관리, 영역 리로드 시 읽음 |
| 지도 이미지 | `townmap/map.png` | `TownMapModule`이 서버 파일을 읽고 전송. `/wm townmap reload` 또는 모듈 리로드 |
| 영역 스폰 | `region_spawns.json` | `RegionSpawnModule` / `RegionSpawnEditor`. `.bak`, 같은 폴더 임시 파일 후 교체·리로드 |
| 영역 날씨 | `region_weather.json` | `RegionWeatherModule`이 읽음. 파일 수동 편집 후 모듈 리로드, 자동 백업 없음 |
| 시계 | `clock.json` | `ClockModule`이 읽음. 파일 수동 편집 후 모듈 리로드, 자동 백업 없음 |
| 트레이너 | `trainers.json` | `TrainerConfig` / `TrainerEditor` / `TrainerEditorUi`가 같은 파일 사용. `.bak`, 같은 폴더 임시 파일 후 교체·정의 리로드 |
| 포켓몬 샘플 (점검 후 구현) | `pokemon_samples/<ID>.json` | `PokemonSampleStore`가 읽기·저장·삭제 담당. 수정·삭제 전 `.json.bak`, 같은 폴더 임시 파일 후 교체. `/wm samples reload` 및 화면의 서버 다시 읽기. [사용법](POKEMON_SAMPLES.md) |
| 기술머신 | `technical_machines.json` | `TmCatalog`가 읽기·GUI 저장 담당. `.bak`, 같은 폴더 임시 파일 후 교체. 전용 리로드/GUI 불러오기 지원 |
| 기술 스펙 | `move_overrides.json` | `MoveOverrides`가 읽기·저장 담당. `.bak`, 같은 폴더 임시 파일 후 교체. 기술 데이터 리로드 과정에서 배틀 엔진에 반영; [사용법](MOVE_SPECS.md) 참조 |
| 포켓몬 종 스펙 | `species_overrides.json` | `SpeciesOverrides`가 읽기·저장 담당. 같은 폴더 `.tmp` 후 교체, 자동 백업 없음. `/reload` 또는 종 편집기의 반영 버튼 사용 |
| 배지 정의 | `badges.json` | `BadgeCatalog.reload`. 파일 수동 편집, 자동 백업 없음. `/wm reload`에서도 읽음 |
| 배틀 타워 | `battle_tower.json` | `TowerSettings.reload`. 파일 수동 편집, 자동 백업 없음. 모듈/타워 리로드 사용. 진행 중 도전은 시작 시점 설정 유지 |
| 폴사인 이미지 | `polesign/images/` | `PoleImageLibrary`가 서버 폴더 읽기·전송. 주기적 변경 확인 및 모듈 리로드 |
| 입체 간판 | `signboards/designs.json`, `signboards/fonts/`, `signboards/images/` | `SignBoardLibrary`가 읽기·디자인 저장 담당. 저장 전 `designs.json.prev`, 같은 폴더 `.tmp`. 주기적 변경 확인 및 모듈 리로드 |

코드 근거: [ConfigManager](../src/main/kotlin/com/wagyumon/core/config/ConfigManager.kt), [RegionConfig](../src/main/kotlin/com/wagyumon/feature/region/RegionConfig.kt), [TrainerEditor](../src/main/kotlin/com/wagyumon/feature/trainer/TrainerEditor.kt), [TmCatalog](../src/main/kotlin/com/wagyumon/feature/tm/TmCatalog.kt), [SignBoardLibrary](../src/main/kotlin/com/wagyumon/feature/signboard/SignBoardLibrary.kt).

## 이전 파일·캐시·월드 데이터

| 대상 | 현재 처리 | 이전 또는 보존 방안 |
|---|---|---|
| `regions.json` | `region.json`이 없을 때 이전 입력으로 읽음. 원본 보존 | 두 파일이 있으면 `region.json`이 원본. 구 파일이 더 최신이면 경고만 남기며 자동 병합하지 않음. 필요한 변경을 비교해 현행 파일에 반영 |
| `townmap/map.json` | `region.json`에 `townMap`이 없을 때만 통합 | 저장소 서버 폴더에도 남아 있음. 이미 `townMap`이 있으면 구 파일 편집은 반영되지 않음. 원본 보존 후 `region.json`에서 관리 |
| 클라이언트 `config/wagyumon/cache/music/` | 서버 음원을 해시 기준으로 보관하는 사본 | 서버 설정으로 이전하지 않음. 루프 재생의 OS 임시 PCM 파일도 재생용 임시 데이터 |
| 지도·폴사인·간판 클라이언트 데이터 | 전송받은 표시용 데이터/텍스처 | 서버 원본이나 백업으로 사용하지 않음 |
| `world/wagyumon/players.db` | 플레이어 통계·닉네임·진행 기록 | config로 이전하지 않음. 기존 `players/*.json`과 `nicknames.json`은 최초 DB 이전 입력이며 원본을 보존 |
| 플레이어 파티·PC의 포켓몬 | 개체 편집기는 Cobblemon 객체를 수정 | Cobblemon 저장 체계 유지. 후속 구현한 서버 포켓몬 샘플 파일 저장소와 구분 |
| 배치된 NPC | 월드 엔티티 저장, 트레이너 정의는 `trainers.json` | 월드와 config를 함께 백업. 재시작마다 NPC를 자동 재소환하지 않음 |
| 폴사인 번호·광고 목록·간격 / 간판의 디자인 ID·방향 | 블록 엔티티 NBT | 현재 배치 복원에는 월드 백업 필요. 재사용 가능한 옵션까지 파일로 관리하려면 config 프리셋을 추가하고 NBT는 프리셋 ID/배치 정보로 연결하는 별도 작업 필요. 기존 NBT를 먼저 보존하고 명시적으로 내보내는 방식으로 이전; 이번 점검에서는 월드를 변환하지 않음 |

최초 점검 후 포켓몬 샘플 저장소를 `pokemon_samples/`에 구현했다. 트레이너 스킨 라이브러리·트레이너 프리셋 저장소는 아직 미구현이며, 향후 각각 `trainer_skins/`, `trainer_presets/`를 공통 config 경로 아래에 연결한다. 현재 `skinPlayer`는 Cobblemon의 플레이어 스킨 조회를 사용하므로 서버 PNG 라이브러리가 구현된 것으로 표시하지 않는다.

## 로드맵 대조 결과

- 관리자 포켓몬 개체 편집: `PokemonEditor.register`, 명령의 `PokemonEditor.open`, 클라이언트 `PokemonEditorScreen`이 연결되어 있어 구현 완료로 정리. 실제 사용 검증은 대기.
- 트레이너 편집: 전용 `TrainerEditorScreen`과 서버 저장 처리가 있으므로 채팅 메뉴 기반이라는 설명을 수정.
- NPC 기본 설정·파티 설정·편집기 아이템: 기존 구현 범위를 표시하되 전체 요구사항이 남아 있어 상위 항목은 미완료 유지.
- 최초 점검 당시 샘플 제작·샘플 기반 파티·스킨 관리·프리셋은 미완료였다. 후속 작업에서 샘플 제작과 샘플 기반 파티를 구현했다. 파티 참조는 기존 `trainers.json`에 저장하며 배틀 시작 시 서버 `pokemon_samples/`의 해당 파일을 읽는다. 스킨 관리·프리셋은 여전히 미완료다.
- 영역 전용 스폰 강화: 하위 구현 체크는 유지하되 게임 내 확인이 완료되어야 한다는 기존 조건에 따라 상위 항목은 미완료 유지.
- 나머지 기존 완료 체크는 이번 정적 점검만으로 게임 내 검증 완료로 승격하지 않음. 초기 진행 순서에는 현재 다음 개발 순서를 별도로 덧붙임.

## 실제 서버 검증 대기

- [ ] 서버와 클라이언트 빌드 및 동일 버전 설치 확인.
- [ ] 트레이너·영역·스폰·기술머신 GUI 저장 후 해당 서버 config 파일과 같은 폴더 백업이 변경되는지 확인.
- [ ] 외부 파일 편집 후 각 기능의 리로드, 재접속·서버 재시작 후 값 유지 확인.
- [ ] 잘못된 설정과 동시 편집 시 오류 처리 및 기존 정상 상태 보존 확인.
- [ ] `region.json` / 구 `regions.json` / 구 지도 파일의 최초 이전과 이후 원본 선택 확인.
- [ ] `/wm edit <플레이어>`의 파티·PC 수정, OP 권한 검사, Cobblemon 저장 후 재접속 확인.
- [ ] 트레이너 저장 → 배틀 → 보상·쿨타임 → 재접속 흐름 확인.
- [ ] config와 월드를 함께 복원했을 때 NPC·폴사인·간판 배치별 값 유지 확인.

검증을 실행한 뒤에는 날짜·사용 버전·결과를 기록한다. 빌드 성공만으로 게임 내 검증 체크를 완료하지 않는다.
