# 트레이너 배틀 AI 조사 ([03])

조사일: 2026-12-09. 대상 환경: Minecraft 1.21.1, Fabric, Cobblemon 1.8.4. 외부 모드 정보는 각 배포 페이지 기준이며 직접 설치해 시험하지는 않았습니다.

## 요약

- 로드맵 [03]의 AI 목록(Default, Random, Aggressive, Tactical, Advanced, Kingfisher, No Op, Raid)은 **Pixelmon의 NPC 트레이너 AI 목록**입니다. Cobblemon에는 이런 선택지가 없습니다. [Pixelmon Wiki](https://pixelmonmod.com/wiki/NPC_Trainer)
- Cobblemon 1.8.4에 내장된 AI는 `RandomBattleAI`와 `StrongBattleAI(skill 0~5)` 두 가지뿐입니다. Wagyumon 트레이너는 이미 `StrongBattleAI`를 쓰며, `trainers.json`의 `skill`이 그 숙련도입니다.
- **Cobblemon 1.8.x에서 동작하고, 다른 모드가 NPC별로 AI를 고를 수 있는 공개 API를 제공하는 애드온은 찾지 못했습니다.** 후보들은 버전이 맞지 않거나, 자체 트레이너 시스템(RCT)에 묶여 있거나, 전역 설정만 있습니다.
- **권장: 직접 구현.** Cobblemon의 `BattleAI` 인터페이스로 AI를 만들고, 배틀 시작 시 트레이너 NPC의 AI만 교체하는 방식이 가장 확실합니다. 교체 지점도 확인했습니다(아래).

## Cobblemon 1.8.4 내장 구조 (jar 확인)

| 항목 | 내용 |
|---|---|
| 인터페이스 | `com.cobblemon.mod.common.api.battles.model.ai.BattleAI` — `choose(activeBattlePokemon, battle, aiSide, moveset, forceSwitch): ShowdownActionResponse`, `onHealthChange(packet)` |
| 내장 AI | `RandomBattleAI()` (무작위), `StrongBattleAI(skill: Int)` (피해량 계산·타입 상성·교체 판단·능력 상승/상태이상 고려, skill이 낮을수록 판단을 자주 건너뜀) |
| NPC 기본값 | `NPCBattleActor(npc, pokemon, skill, ai = StrongBattleAI(skill))` — `BattleBuilder.pvn(player, npc)`은 AI를 받는 매개변수가 없음 |
| 저장 위치 | `AIBattleActor.battleAI` (private final 필드, getter만 공개) |

**교체 방법**: `AIBattleActor.battleAI`에 `@Mutable @Accessor` 믹스인(Cobblemon 대상이라 `remap = false`)을 두고, `BATTLE_STARTED_PRE`에서 Wagyumon 트레이너의 `NPCBattleActor`만 골라 트레이너 설정에 맞는 AI로 바꿉니다. 다른 NPC, 배틀 타워, 다른 모드의 배틀에는 영향이 없습니다.

## 외부 애드온 비교

| 모드 | 대상 버전 | 라이선스 | AI 특징 | NPC별 지정 / API | 판단 |
|---|---|---|---|---|---|
| [Smart Battle AI for Cobblemon](https://www.curseforge.com/minecraft/mc-mods/smart-battle-ai-for-cobblemon) | MC 1.21.1, **Cobblemon 1.7.1**, Fabric | ARR | 기술 선택·타입 기반 교체·레벨별 회복 아이템 | 명령어로 전역 켜기/끄기만, API 없음, 베타 | ✗ 버전 불일치, NPC별 지정 불가 |
| [Radical Cobblemon Trainers API](https://modrinth.com/mod/rctapi) ([소스](https://gitlab.com/srcmc/rct/api)) | MC 1.21.1, Cobblemon 1.6+, Fabric/NeoForge | MCOML | `RCTBattleAI`: 기술·교체·아이템 사용, 배틀 규칙(아이템 사용 횟수 등) | 라이브러리. 임의 Cobblemon NPC에 붙이는 방법은 문서화되지 않음(소스 확인 필요) | △ 가장 유력하지만 RCT 트레이너 체계에 맞춰져 있음 |
| [Cobblemon: Run & Bun (Advanced Trainer AI)](https://modrinth.com/mod/cobblemon-recobbled-%28advanced-trainer-ai%29) | MC 1.21.1, **Cobblemon 1.7**, RCT 0.17 + RCT API 0.14 | AGPL-3.0 | 확정 1·2타 계산, 상성·스피드·날씨·트릭룸·순풍, 교체 점수, 싱글/더블, 메가·다이맥스(Mega Showdown) | RCT 트레이너 JSON의 `"ai": {"type": "rb"}`, 외부 API 없음 | ✗ RCT 전용, 버전 불일치 |
| [Cobblemon Battle Plus](https://www.curseforge.com/minecraft/mc-mods/cobblemonbattleplus) 3.1 | MC 1.21.1, **Cobblemon 1.8.x**, RCT API 0.16, Fabric/NeoForge | ARR | NPC별 AI 프로필: RCTAPI AI / Cobblemon Standard / Tactical / Story Leader(교체 안 함·고정 순서), skill 0~5 | 자체 트레이너 NPC·편집 지팡이로 설정, 외부 API 없음 | ✗ 자체 트레이너 시스템이 Wagyumon과 겹침 |
| [NPCMega](https://modrinth.com/mod/npcmega) | MC 1.21.1, Fabric (Cobblemon 버전 미표기) | ARR | AI는 그대로, NPC가 메가·Z·테라·다이맥스 사용 | NPC 트레이너에 자동 적용, 설정 없음 | ○ AI 대체가 아니라 보완. [08] 특수 배틀 시스템 후보 (Mega Showdown 필요, 우리 NPC와의 호환 확인 필요) |

참고: 2026년 7월~11월 갱신 기준. Battle Plus 3.0의 RCT API 요구 버전(0.16)과 Run & Bun의 요구 버전(0.14)이 달라 둘을 함께 쓰기도 어렵습니다.

## 권장 구현 계획

1. **1단계 (작음)** — **구현함 (2026-12-09)**. 트레이너 정의에 `ai` 필드 추가, 위 교체 지점 구현 (`TrainerBattleAi.kt`, `AIBattleActorAccessor`). `noop`은 배틀이 멈추지 않도록 Showdown 기본 선택(첫 기술)으로 구현.
   - `default`: 지금과 같은 `StrongBattleAI(skill)`
   - `random`: `RandomBattleAI`
   - `aggressive`: 매 턴 기대 피해량이 가장 큰 기술만 사용, 교체·변화기 없음 (직접 구현, 단순)
   - `story_leader`: 강한 AI지만 스스로 교체하지 않음 (체육관 관장용, `StrongBattleAI`를 감싸 교체 응답만 기술로 대체)
   - `noop`: 테스트용(행동 없음). 관리자 테스트에만 노출
2. **2단계 (중간)** — **구현함 (2026-12-11)** `tactical`: 변화기·능력 상승·회복·상태이상 판단과 교체 점수를 직접 구현. Cobblemon 기본 AI의 공개 계산 함수(`calculateDamage`, `typeMatchup` 등)를 참고·재사용.
3. **선택** — 회복 아이템 사용(로드맵 [03] 난이도 옵션): Cobblemon 쇼다운 액션에 NPC 아이템 사용이 가능한지 확인 후 결정.
4. **선택** — RCT API를 선택 의존성으로 연동: 소스에서 `RCTBattleAI`를 임의 NPC 배틀에 붙일 수 있는지 확인되면, 설치된 서버에서만 `ai: "rct"` 선택지를 노출.
5. **2026-12-21 구현** — 설치 모드에 Kingfisher·Raid AI가 없어 와규몬 전술형을 기반으로 두 가지 선택지를 추가했습니다. 외부 AI와 레이드 전투 규칙은 포함하지 않습니다.
   - `predictive`는 현재 상대가 한 마리이고 상성상 교체가 유리하면, 이미 출전한 생존 상대 중 상성이 가장 까다로운 후보를 고릅니다. 공격기 점수에 현재 상대 66%, 교체 후보 34%를 반영합니다. 플레이어가 입력한 기술이나 교체 명령은 읽지 않습니다.
   - `boss`는 자발적 교체를 하지 않습니다. 광역기는 상대별 예상 피해를 더하고 아군 예상 피해를 뺍니다. HP가 절반 아래이고 예상 피해를 버틸 수 있으면 같은 회복기의 첫 두 번에 가산점을 줍니다. 강제 교체와 난이도에 따른 실수는 전술형 규칙을 따릅니다.

특수 배틀([08])은 AI와 분리해, NPCMega + Mega Showdown 조합을 먼저 시험해 보는 것을 권장합니다.

**[08] 구현 (2026-12-11)**: NPCMega 대신 직접 구현. Cobblemon 1.8.4 `MoveActionResponse(move, target, gimmickID)`가 `mega`/`ultra`/`zmove`/`max`/`terastal`을 받고, Showdown 요청의 `ShowdownMoveset`이 `canMegaEvo`·`canUltraBurst`·`canZMove`·`canDynamax`·`canTerastallize`로 가능 여부를 알려 줍니다. Mega Showdown은 키 아이템이 없는 **플레이어**에게만 기능을 막으므로(`ShowdownActionRequestMixin`) NPC는 조건만 갖추면 됩니다. `TrainerBattleAi.withGimmicks`가 어떤 AI든 감싸서 고른 기술에 기능을 붙이고, `isValid`로 검증한 뒤 실패하면 원래 응답을 씁니다.
