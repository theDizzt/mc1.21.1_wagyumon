# 퀘스트

퀘스트는 `config/wagyumon/quests.json`에 정의하고 트레이너 NPC 이벤트로 받고 완료합니다. 진행 기록은 플레이어 데이터에 저장합니다. 퀘스트 로그는 **J** 키 또는 `/wm quest`로 엽니다.

## 흐름

1. NPC의 **말 걸 때** 이벤트 결과 **퀘스트 시작**(`quest_start`)으로 받습니다.
2. 목표를 채우면 화면 아래에 진행도가 표시되고, 모두 채우면 "의뢰한 NPC에게 보고하세요" 알림이 나옵니다.
3. NPC의 이벤트 결과 **퀘스트 완료(보고)**(`quest_complete`)로 보고합니다. 전달 아이템을 가져가고 보상을 지급합니다.

조건 **퀘스트 상태**(`quest`)로 NPC가 상태에 따라 다르게 반응하게 합니다.

| 상태 (`value`) | 뜻 |
|---|---|
| `done` (빈칸) | 한 번 이상 완료 |
| `active` | 진행 중 (보고 가능 포함) |
| `ready` | 진행 중이고 목표를 모두 채움 |
| `available` | 지금 받을 수 있음 (진행 중 아님, 완료 전이거나 반복 가능, 선행 퀘스트 모두 완료) |
| `not_started` | 아직 받은 적 없음 |

`negate`를 켜면 반대 조건이 됩니다.

### 예: 의뢰 NPC 하나로 받기·보고

```json
"events": [
  { "trigger": "interact", "conditions": [ { "type": "quest", "id": "lost_item", "value": "available" } ],
    "actions": [ { "type": "message", "value": "내 물건 좀 찾아 줄래?" }, { "type": "quest_start", "id": "lost_item" } ] },
  { "trigger": "interact", "conditions": [ { "type": "quest", "id": "lost_item", "value": "ready" } ],
    "actions": [ { "type": "quest_complete", "id": "lost_item" }, { "type": "message", "value": "정말 고마워!" } ] }
]
```

이벤트는 위에서부터 차례로 검사합니다. 위 예에서 첫 이벤트로 퀘스트를 받으면 상태가 `active`가 되므로 같은 대화에서 두 번째 이벤트는 실행되지 않습니다. 시작이나 완료에 실패하면(이미 진행 중, 목표 미달 등) 이유를 알리고 그 이벤트의 남은 결과는 실행하지 않습니다.

**의뢰 NPC는 "대화 전용 NPC"로 만드세요.** 트레이너 편집기 기본 탭의 **대화 전용 NPC**(`talkOnly: true`)를 켜면 말 걸 때 배틀 대화창을 열지 않고 이벤트만 실행합니다. 실행된 이벤트가 없으면 대사 탭의 대사(조건부 분기·클리어 후 대사 반영)를 채팅으로 보여 줍니다. 일반 트레이너에게 퀘스트 이벤트를 달면 이벤트 실행 뒤 평소처럼 도전 대화창이 뜹니다.

## 목표

| 종류 (`type`) | `id` | `count` | 채워지는 때 |
|---|---|---|---|
| `trainer` | 트레이너 ID | 1~999 | 퀘스트를 받은 뒤 그 트레이너에게 이길 때마다 |
| `capture` | 종 (`pikachu`, `cobblemon:pikachu`, 빈칸 = 아무 종) | 1~999 | 받은 뒤 포획할 때마다 |
| `deliver` | 아이템 ID | 1~2304 | 가지고 있는 수 (손상된 도구 제외). 보고할 때 가져감 |
| `talk` | 트레이너(NPC) ID | 1 | 그 NPC에게 말 걸 때. 그 NPC의 이벤트보다 먼저 채워지므로 같은 대화에서 보고할 수 있음 |
| `visit` | 영역 ID (`region.json`) | 1 | 그 영역에 들어갈 때. 받을 때 이미 그 안에 있으면 바로 채워짐 |

`text`에 적으면 로그에 그 문구를 보여 주고, 비우면 "체육관 관장에게 승리 2번"처럼 자동으로 만듭니다. 목표는 1~8개이며 모두 동시에 진행합니다.

## 퀘스트 정의

```json
{ "quests": [
  { "id": "lost_item", "name": "잃어버린 물건", "description": "마을 사람이 물건을 잃어버렸다.",
    "main": false, "repeatable": false, "requires": [],
    "objectives": [
      { "type": "visit", "id": "route_01", "count": 1, "text": "" },
      { "type": "deliver", "id": "minecraft:bread", "count": 3, "text": "빵 3개 가져다주기" }
    ],
    "rewardMoney": 1000, "rewardExp": 500,
    "rewardItems": [ { "item": "cobblemon:poke_ball", "count": 5 } ],
    "rewardCommands": [],
    "unlockRegions": [ "route_02" ] }
] }
```

- `main`: 메인 퀘스트(로그 위쪽, ★). `repeatable`: 완료 후 다시 받기 가능(목표 진행은 새로 시작).
- `requires`: 선행 퀘스트 ID(최대 8개, 모두 완료해야 받을 수 있음). 없는 ID나 순환은 저장·불러오기에서 거절합니다.
- 보상: `rewardMoney` 포켓달러, `rewardExp` 트레이너 경험치(최대 1,000,000), `rewardItems` 최대 16종(가득 차면 발밑), `rewardCommands` 서버 권한 명령 최대 8개(`{player}`, `{uuid}`).

## 지역 개방

`unlockRegions`에 적은 영역은 **그 퀘스트를 완료하기 전에는 들어갈 수 없습니다.** 들어가면 마지막으로 서 있던 바깥 위치로 되돌아가고(위치 기록이 없으면 월드 스폰), 화면 아래에 필요한 퀘스트를 알립니다. 타운맵 공중날기 목적지로도 쓸 수 없습니다(지도에 잠김 사유 표시).

- 여러 퀘스트가 같은 영역을 열면 그중 하나만 완료해도 열립니다.
- 크리에이티브·관전 모드는 막지 않습니다(관리자 작업용).
- 월드 스폰이나 접속 위치가 잠긴 영역 안이면 계속 되돌려지니 피해서 설정하세요.

## 로그와 편집기

- **퀘스트 로그** (J, `/wm quest`): 진행 중 / 완료 탭, 목표별 진행 막대, 보상·개방 지역. 열 때의 기록이며 다시 열면 갱신됩니다. 클라이언트에 Wagyumon이 없으면 채팅으로 진행 중인 퀘스트를 보여 줍니다.
- **편집기** (`/wm quest edit [ID]`, OP): 퀘스트 목록·새 퀘스트, 기본 정보(메인·반복 버튼, 선행 퀘스트 쉼표 구분), 목표(종류 버튼으로 바꾸기), 보상, 개방 영역. 저장하면 서버가 검증해 `quests.json`에 쓰고 바로 반영합니다. 다른 퀘스트의 선행 퀘스트인 퀘스트는 삭제할 수 없습니다.

## 명령어

| 명령어 | 권한 | 설명 |
|---|---|---|
| `/wm quest` | 모두 | 퀘스트 로그 |
| `/wm quest edit [ID]` | OP | 편집기 |
| `/wm quest list` / `reload` | OP | 목록 / `quests.json` 다시 읽기 |
| `/wm quest start <플레이어> <ID>` | OP | 조건 무시하고 시작 |
| `/wm quest complete <플레이어> <ID>` | OP | 목표 무시하고 완료(아이템은 가져가지 않음, 보상 지급) |
| `/wm quest reset <플레이어> <ID>` | OP | 그 퀘스트 기록(진행·완료) 삭제 |

퀘스트 기능은 `config.json`의 `modules.quests`로 끌 수 있습니다(끄면 지역 잠금도 풀림). 서버와 클라이언트 모두 업데이트해야 로그·편집 화면이 열립니다.
