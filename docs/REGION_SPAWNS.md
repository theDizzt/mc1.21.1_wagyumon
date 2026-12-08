# 영역별 야생 포켓몬 스폰

`region.json` 의 영역마다 등장하는 야생 포켓몬을 정합니다. 설정 파일은 서버의 `config/wagyumon/region_spawns.json` 입니다 (없으면 빈 설정으로 만들어집니다).

영역 시스템(`region.json` 의 `enabled`)이 켜져 있어야 동작합니다.

## 기본 자연 스폰 전역 차단

`blockDefaultSpawns: true`가 기본입니다. 기존 파일에 이 키가 없어도 `true`로 해석합니다. 영역 스폰 기능이 활성화된 동안 Cobblemon 플레이어 스포너의 기본 야생 포켓몬 후보를 모든 차원에서 차단하고, 등록 영역의 지정 목록만 주입합니다. 목록이 없는 장소, 빈 목록, 서식지·날씨·희귀도 조건에 맞는 후보가 없는 경우에는 생성하지 않습니다. 이미 생성된 포켓몬은 삭제하지 않습니다.

전역 차단은 영역의 `replaceDefault: false`보다 우선합니다. `blockDefaultSpawns: false`로 변경하면 예전 방식(영역별 `replaceDefault`)으로 돌아갑니다. `enabled: false` 또는 `modules.region_spawns: false`는 이 기능 전체를 끄므로 전역 차단도 해제됩니다. 영역 시스템만 끈 경우에는 영역 후보가 없어지고 전역 차단은 유지됩니다.

GUI의 **전역 차단** 또는 `/wm spawn edit blockDefaultSpawns true`로 저장·즉시 반영합니다. 직접 파일 수정 후에는 `/wm spawn reload`를 사용하세요. 저장 위치는 `Cobblemon_1211\config\wagyumon\region_spawns.json`입니다. `/wm spawn list`와 `/wm spawn here`에서 적용 상태를 확인할 수 있습니다.

플레이어 파티 소환, 관리자 명령 생성, 트레이너·배틀 타워의 파티, 낚시는 이 자연 스폰 필터를 통과하지 않아 기존 동작을 유지합니다. 별도 애드온이 Cobblemon 플레이어 스포너를 거치지 않고 직접 생성하는 포켓몬은 이 필터의 적용 대상이 아닙니다. 설정 리로드 실패 시 기존 정상 정책을 유지하며, 최초 서버 시작부터 설정이 잘못되어 읽을 수 없으면 기능이 활성화되지 않으므로 서버 로그를 확인해야 합니다.

수동 확인: 영역 밖·다른 차원·빈 목록에서 기본 야생 생성 차단, 등록 목록의 레벨/서식지/날씨 조건 유지, 전역 차단 해제 시 `replaceDefault` 복귀, 모듈 비활성화, 파티 소환·트레이너·타워·낚시 유지. 테스트와 빌드는 실행하지 않았습니다.

## 예시

```json
{
  "schemaVersion": 1,
  "enabled": true,
  "blockDefaultSpawns": true,
  "regions": {
    "zone02": {
      "replaceDefault": true,
      "airMinHeight": 4,
      "airMaxHeight": 12,
      "spawns": [
        { "pokemon": "pidgey",   "habitat": "land",  "level": "3-6", "weight": 10 },
        { "pokemon": "rattata",  "habitat": "land",  "level": "2-5", "weight": 8 },
        { "pokemon": "hoothoot", "habitat": "land",  "level": "4-6", "weight": 6, "condition": { "timeRange": "night" } },
        { "pokemon": "magikarp", "habitat": "water", "level": "2-5", "weight": 10 },
        { "pokemon": "spearow",  "habitat": "air",   "level": "4-7", "weight": 3, "bucket": "uncommon" }
      ]
    }
  }
}
```

## 영역 설정

| 키 | 설명 |
|---|---|
| `regions` 의 키 | `region.json` 의 영역 `id` (예: `zone02`) |
| `replaceDefault` | `true`(기본): 이 영역 안에서는 이 목록의 포켓몬만 스폰. Cobblemon·애드온 모드의 기본 야생 스폰은 막음.<br>`false`: 기본 스폰은 그대로 두고 이 목록을 더함 |
| `spawns` | 스폰 항목 목록 |

영역이 겹치면 **스폰 목록이 있는 영역 중 우선순위(`priority`)가 가장 높은 영역** 하나만 적용됩니다. 예를 들어 마을 안 시설 영역에 목록이 없으면 마을의 목록을 따릅니다.

## 스폰 항목

| 키 | 필수 | 설명 |
|---|---|---|
| `pokemon` | ✔ | 포켓몬과 속성. Cobblemon 형식 그대로 (예: `"vulpix alolan"`, `"floette flower=red"`) |
| `weight` | ✔ | 같은 등급(`bucket`) 안에서의 상대 확률. 0보다 큰 수 |
| `habitat` | | 서식지. 생략하면 `land` |
| `level` | | `"5"` 또는 `"3-7"` |
| `bucket` | | 희귀도 등급: `common`(기본) / `uncommon` / `rare` / `ultra-rare` / `boss` |
| `condition` / `anticondition` | | Cobblemon 스폰 조건 (시간대 `timeRange`, 날씨 `isRaining`, 밝기, 바이옴 등) |
| `weather` | | 이 날씨일 때만 스폰. 예: `"sandstorm"`, `["rain", "thunder"]`. 영역 날씨([날씨 문서](REGION_WEATHER.md)) 기준, 영역 날씨가 없으면 월드 날씨(`clear`/`rain`/`thunder`) |
| `id` | | 생략하면 `wagyumon-<영역>-<번호>` |

그 밖의 Cobblemon 스폰 항목 키(`presets`, `weightMultiplier`, `heldItems`, `drops` 등)도 그대로 쓸 수 있습니다.

### 서식지 (`habitat`)

| 값 | 스폰 위치 |
|---|---|
| `land` | 육상 (지면 위) |
| `water` | 수중 (물속) |
| `surface` | 수면 위 |
| `seafloor` | 물 바닥 |
| `lava` | 용암 바닥 |
| `air` | 실제 공중 위치에서 비행 상태로 생성. 기본 지면 후보보다 4~12블록 위에서 안전한 위치를 찾습니다 |

### 공중 높이 설정

영역 스폰 표의 `airMinHeight` / `airMaxHeight`로 지면 기준 높이 범위를 지정합니다(각각 기본 4 / 12, 허용 2~128 정수, 최소 ≤ 최대). `/wm spawn edit`에서 영역을 선택한 뒤 **공중 높이** 버튼으로 편집할 수도 있습니다. 같은 영역의 모든 `air` 항목에 적용되며 서버 `Cobblemon_1211\config\wagyumon\region_spawns.json`에 저장됩니다.

Cobblemon의 지면 후보로 추첨·시간·날씨·밝기 등의 조건을 평가한 뒤, 엔티티를 월드에 넣기 **전**에 설정 범위의 높이를 무작위 순서로 검사합니다. 포켓몬 크기에 여유 공간 0.25블록을 더해 영역 경계, 월드 높이/경계, 로드된 청크, 블록·엔티티 충돌, 물·용암을 검사합니다. 허용 공간이 없으면 생성 취소하며 지면으로 대체 생성하지 않습니다. 실제 비행 가능 여부는 비행 타입이 아닌 Cobblemon의 해당 포켓몬/폼 행동 데이터 `canFly`를 따릅니다. 비행 불가능한 포켓몬을 `air`에 넣으면 생성이 취소됩니다.

기본적으로 하늘이 보이는 지면만 후보가 됩니다. 동굴 비행 포켓몬은 기존처럼 `condition.canSeeSky: false`를 명시할 수 있습니다. 고도·밝기 등 Cobblemon 조건은 최종 공중 위치가 아닌 원래 지면 후보에서 평가한다는 점에 주의하세요. 영역은 지면 후보와 생성할 높이 모두를 포함해야 합니다. 생성 이후 이동·착륙은 Cobblemon AI가 제어하며 지정 고도에 계속 고정하지 않습니다.

수동 확인: 비행 가능 포켓몬 생성 위치·비행 상태, 고정 높이(최소=최대), 낮은 영역 천장·장애물·물·월드 경계에서 생성 취소, 육상/수중 항목 유지, GUI 저장·재시작 후 높이 유지. 테스트와 빌드는 실행하지 않았습니다.

`seafloor`, `lava` 는 Cobblemon 기본 설정의 `spawnablePositionTypeWeights` 에 들어 있지 않아 야생 스포너가 그 위치를 거의(또는 전혀) 고르지 않을 수 있습니다. 실제로 나오는지 게임에서 확인하세요.

## 알아둘 점

- **등급별로 뽑습니다.** Cobblemon 은 먼저 등급(기본값 common 94 · uncommon 5 · rare 0.5 · boss 0.3 · ultra-rare 0.2 비율. `config/cobblemon` 의 best spawner 설정 `worldBuckets`)을 고르고, 그 등급의 항목 중에서 `weight` 로 고릅니다. `replaceDefault` 영역에 어떤 등급의 항목이 없으면 그 등급이 뽑힌 차례에는 아무것도 나오지 않습니다 (스폰이 조금 줄어듦).
- **서식지별로도 마찬가지입니다.** `replaceDefault` 영역에 `water` 항목이 없으면 그 영역 물에서는 야생 포켓몬이 나오지 않습니다.
- **낚시는 바뀌지 않습니다.** 낚시는 Cobblemon 의 낚시 스폰 목록을 따릅니다.
- 존재하지 않는 포켓몬, 잘못된 값이 하나라도 있으면 파일 전체를 적용하지 않고 기존 설정을 유지합니다. 서버 로그와 명령 결과에 위치(`zone02.spawns[3]` 등)가 나옵니다.

## 명령어 (관리자)

| 명령 | 설명 |
|---|---|
| `/wm spawn reload` | `region_spawns.json` 다시 불러오기 |
| `/wm spawn here` | 지금 서 있는 곳에 적용되는 영역과 스폰 목록 |
| `/wm spawn list` | 스폰 목록이 있는 영역 전체 |

`/wm reload` 도 함께 다시 불러옵니다.

## 게임 안에서 스폰 편집

### GUI

관리자는 `/wm spawn edit`을 인자 없이 입력하면 편집 화면을 엽니다. 서버와 클라이언트 모두 업데이트해야 합니다.

- 상단 화살표로 `region.json`의 영역을 선택하고, 이전/다음 항목 버튼으로 스폰 항목을 탐색합니다. 마지막 항목 다음은 새 항목 입력 칸입니다.
- 포켓몬 ID/속성(예: `pikachu`), 최소·최대 레벨, 상대 가중치를 입력합니다. 서식지 및 희귀도 버튼을 누르면 값이 순환합니다.
- 서식지는 육상·수중·공중·수면·물 바닥·용암 바닥, 희귀도는 `common`, `uncommon`, `rare`, `ultra-rare`, `boss`입니다. 가중치는 같은 등급 안의 상대 값이며 절대 등장 확률(%)이 아닙니다.
- **저장**은 현재 항목을 추가/수정하고 즉시 반영합니다. **삭제**는 확인 후 현재 항목을 삭제합니다. **전체 스폰**은 영역 스폰 설정의 활성 상태, **영역 기본 스폰**은 선택한 영역의 `replaceDefault`를 변경합니다. 이 두 설정을 변경하면 저장하지 않은 항목 입력은 다시 불러옵니다.
- 시간대·날씨·추가 조건 등 GUI에 없는 기존 속성은 보존합니다. 고급 조건은 JSON으로 편집합니다. 다른 관리자나 파일 편집으로 설정이 변경되었으면 저장을 거부하며, 새로고침 후 다시 편집해야 합니다.
- 저장 위치는 서버 `Cobblemon_1211\config\wagyumon\region_spawns.json`입니다. 기존 저장 검증·`.bak` 백업·리로드 실패 시 복구 경로를 공유합니다.

GUI에서 전역 차단을 켜면 영역별 기본 스폰 허용 버튼은 비활성화됩니다. 공중 높이는 별도 버튼으로 편집합니다. 희귀 등급의 절대 추첨 확률 편집은 후속 작업입니다.

GUI 수동 확인: OP 권한, 영역 이동, 신규 추가·수정·삭제, 잘못된 레벨/포켓몬 거부, 동시 편집 충돌, 고급 조건 보존, 파일 저장·리로드·재시작. 테스트와 빌드는 사용자 확인 예정입니다.

### 기존 명령어

관리자는 맵 편집 도구의 채팅 메뉴 또는 `/wm spawn edit` 명령으로 영역 스폰을 편집할 수 있습니다.
먼저 `/wm region edit`으로 영역을 생성하세요. 예시는 `forest` 영역이 이미 있다는 전제입니다.

```text
/wm spawn edit forest set 1 land 5 10 20 pidgey
/wm spawn edit forest set 2 water 8 12 10 magikarp
/wm spawn edit forest replaceDefault true
/wm spawn edit enabled true
/wm spawn here
```

- `edit <영역ID> set <번호> <서식지> <최소레벨> <최대레벨> <가중치> <포켓몬 속성>`: 해당 번호 수정 또는 마지막 다음 번호에 추가.
- `edit <영역ID> remove <번호>`: 항목 삭제. 뒤 번호는 당겨집니다.
- `edit <영역ID> show`: 파일에 저장된 스폰 항목을 번호와 함께 조회합니다.
- `edit <영역ID> replaceDefault <true/false>`: 기본 스폰 대체 여부.
- `edit enabled <true/false>`: 영역 스폰 파일 전체 활성화. 모듈 및 영역 시스템도 켜져 있어야 실제 적용됩니다.

번호는 1부터 시작합니다. 서식지는 `land`, `water`, `surface`, `seafloor`, `lava`, `air`이며,
레벨은 1~100, 가중치는 0보다 큰 상대 등장 가중치입니다(퍼센트가 아닙니다).
`air`는 지면 후보에서 조건을 평가한 뒤 영역별 공중 높이 범위에서 생성합니다.
새 표는 기본 스폰에 추가(`replaceDefault=false`)하며, 새 항목의 버킷은 `common`입니다.
기존 항목 수정은 포켓몬·레벨·가중치·서식지만 바꾸며 날씨·조건·버킷 등 다른 속성을 보존합니다.
기존 `spawnablePositionType`은 선택한 `habitat`으로 교체됩니다. 명시된 조건은 새 서식지에도 계속 적용됩니다.
버킷·날씨·추가 조건은 JSON에서 편집합니다. 기본 스폰 대체가 켜진 표의 항목을 모두 삭제하면 그 영역의 기본 야생 스폰도 차단됩니다.

저장 전 Cobblemon의 스폰 검증을 수행하고, 직전 파일은 `region_spawns.json.bak`으로 백업합니다.
저장 후 즉시 리로드하며 실패하면 이전 파일을 복구합니다. 기존에 생성된 포켓몬은 변경하지 않습니다.
수동 확인: 권한 없는 편집 차단, 항목 추가·수정·삭제, 잘못된 포켓몬과 레벨 거부, 조건 보존,
리로드 후 새 영역 표 반영, 모듈 비활성 상태의 스폰 차단을 확인하세요. 테스트와 빌드는 실행하지 않았습니다.
