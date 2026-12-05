# 영역과 배경음악

서버의 `config/wagyumon`을 설정의 원본으로 사용합니다. 클라이언트에는 같은 버전의 Wagyumon 모드가 필요하며, **별도 리소스팩은 필요하지 않습니다**. 서버에 있는 OGG Vorbis 파일을 필요한 플레이어에게 보내고 클라이언트가 직접 스트리밍 재생합니다.

```text
config/wagyumon/
├─ config.json         기존 공통 설정 (modules.regions)
├─ regions.json        영역 좌표·우선순위·공용 음악 ID
├─ music.json          중복 없는 곡 목록, 곡명·등장 게임명·음원 파일
└─ music/
   ├─ bgm01.ogg
   └─ bgm28.ogg
```

파일이 없을 때만 jar의 기본 JSON을 복사합니다. `/wm region reload`는 두 JSON을 함께 검증하고 다시 읽으며, 파싱/설정 검증 실패 시 이전 설정을 유지합니다. 사용자가 입력한 JSON을 자동으로 덮어쓰지 않습니다. 파일이 없거나 잘못된 OGG 헤더인 음원은 서버 로그에 표시하고 해당 곡을 보내지 않습니다.

## 공용 음악 목록: music.json

곡 정보는 이 파일에 **한 번만** 등록합니다. 지역 이름을 곡 이름으로 대신 채우지 않습니다.

```json
{
  "schemaVersion": 1,
  "tracks": [
    {
      "id": "bgm28",
      "title": "여기에 배경음악 이름",
      "gameTitle": "여기에 등장한 게임 타이틀",
      "file": "bgm28.ogg",
      "introFile": "",
      "volume": 0.3,
      "fadeTicks": 30,
      "loop": true
    }
  ]
}
```

| 항목 | 의미 |
|---|---|
| `id` | 여러 영역에서 공유할 고유 음악 ID. 영문 소문자·숫자·`_./-`, 최대 64자 |
| `title` | 배경음악 이름. 미확인 곡은 빈 문자열, 최대 256자 |
| `gameTitle` | 곡이 등장한 게임 타이틀. 미확인 항목은 빈 문자열, 최대 256자 |
| `file` | 서버의 `config/wagyumon/music/` 아래 파일명. 영문·숫자·`_-`와 `.ogg` 확장자, 하위 폴더/절대 경로 불가 |
| `introFile` | 선택 사항. 한 번 재생할 인트로 파일. 이후 `file`로 전환 |
| `volume` | 곡 자체 음량 0~1. 게임 설정의 음악/마스터 음량도 적용 |
| `fadeTicks` | 페이드 시간 0~200틱. 30틱은 약 1.5초 |
| `loop` | `file`의 끝에 도달하면 반복. 서버 TPS나 이전 데이터팩의 초 단위 타이머에 의존하지 않음 |

음원은 **OGG Vorbis**, 파일당 최대 32 MiB입니다. MP3나 Opus 파일의 확장자만 바꾸면 재생되지 않습니다. 서버 폴더에서 OGG 파일이 발견되지 않아 이번에 준비한 파일에는 `bgmXX.ogg` 이름만 연결했습니다. 실제 파일과 `title`/`gameTitle`을 채워야 합니다.

이미 설치된 모드의 사운드 이벤트를 사용할 경우 `file` 대신 `sound: "namespace:event"`를 지정할 수도 있습니다. `file`과 `sound`는 동시에 지정하지 않습니다. 이 방식은 해당 이벤트/음원이 클라이언트에 이미 존재해야 합니다. 옛 `minecraft:custom.bgmXX` 이벤트는 별도 리소스팩 없이는 제공되지 않으므로 기본 설정은 파일 방식을 사용합니다.

전체 곡 반복과 분리된 인트로/루프 파일을 지원합니다. 인트로 전환은 Minecraft의 사운드 종료 감지를 이용하므로 짧은 간격이 생길 수 있습니다. 한 파일의 특정 초 구간으로 이동하는 `loopStart`/`loopEnd` 및 샘플 단위 무간격 인트로 전환은 아직 구현하지 않았습니다.

## 영역 설정: regions.json

음악은 `music`에 **ID만** 씁니다. 예를 들어 가져온 설정의 `zone18`과 `zone29`는 모두 `"music": "bgm28"`입니다. 곡명·게임명·파일·음량을 한 번 바꾸면 두 지역에 함께 반영됩니다. 같은 곡을 쓰는 영역으로 직접 이동하면 처음부터 다시 재생하지 않습니다.

```json
{
  "schemaVersion": 1,
  "enabled": true,
  "checkIntervalTicks": 5,
  "showTitles": true,
  "showMusicInSubtitle": true,
  "musicEnabled": true,
  "regions": [
    {
      "id": "town",
      "name": "마을 이름",
      "description": "지역 설명",
      "dimension": "minecraft:overworld",
      "priority": 10,
      "music": "bgm28",
      "announce": true,
      "shapes": [
        { "type": "cuboid", "min": [0, 50, 0], "max": [101, 100, 101] }
      ],
      "properties": {}
    }
  ]
}
```

- `enabled`: 영역/음악 시스템 전체 활성화. 제공된 전환용 파일은 `false`입니다.
- `checkIntervalTicks`: 1~100틱, 기본 5틱. 플레이어별로 영역을 검사합니다.
- `showTitles`: 영역 진입 제목 표시. `showMusicInSubtitle`이 켜져 있고 메타데이터가 있으면 부제에 `지역 설명 · 곡명 — 게임명`을 표시합니다. 빈 항목은 생략합니다.
- `musicEnabled`: 영역 추적/진입 안내를 유지하면서 음악만 끌 수 있습니다.
- `priority`: 겹치는 영역 중 큰 값이 우선입니다. 동률은 ID 사전순입니다. 센터/상점/게이트 등 시설에는 주변 영역보다 큰 값을 지정하세요.
- `music`: 비어 있으면 겹치는 하위 우선순위 영역의 곡을 상속합니다. 모든 영역의 음악 ID가 비어 있거나 영역 밖이면 영역 음악을 해제합니다.
- `announce`: 해당 영역의 진입 안내 여부. 기존 게이트는 음악만 지정되어 있어 가져온 데이터에서는 `false`입니다.
- `shapes`: 한 영역에 여러 범위를 지정할 수 있습니다. 도로 게이트는 11개 범위를 하나의 영역으로 묶었습니다.
- `properties`: 앞으로 날씨·스폰·타운맵 등에서 사용할 자유 JSON 속성입니다. 현재는 해당 기능을 자동 실행하지 않습니다.

직육면체는 최소 좌표 포함, 최대 좌표 제외인 `[min, max)`입니다. `intersectPlayer: true`이면 발 좌표 대신 플레이어 충돌 상자와의 겹침을 판정합니다. 기존 `dx/dy/dz` 선택자를 변환할 때는 원래 판정을 유지하기 위해 최대 경계에 1을 더하고 이 옵션을 사용했습니다. 새 영역은 기본적으로 발 좌표로 판정합니다.

높이 범위가 있는 오목/볼록 다각형도 지원합니다. 자기 교차, 중복 꼭짓점, 면적 0인 다각형은 거부합니다. 다각형 테두리는 포함하고 `maxY`는 제외합니다.

```json
{
  "type": "polygon",
  "points": [[0, 0], [40, 0], [40, 20], [20, 20], [20, 40], [0, 40]],
  "minY": 50,
  "maxY": 120
}
```

## 기존 Cobblemon 서버에서 전환

`Cobblemon_1211/world/datapacks/bgm`의 실제 좌표/지역명/설명을 가져왔습니다. **24개 영역, 34개 직육면체, 중복을 제거한 23개 음악**입니다. 기존 명령의 나중 판정이 우선하는 순서를 `priority`로 보존했습니다. 좌표가 주석으로만 남아 있는 지역은 추측해 만들지 않았습니다. 기존 함수의 초 단위 예약은 가져오지 않고 실제 음원 재생을 사용합니다.

서버의 기존 `config.json`, 데이터팩, 월드, 설치된 jar는 변경하지 않았습니다. 새 `regions.json`, `music.json`, `music/`만 준비했습니다. `Cobblemon_1211`은 Git 제외 대상이며, 배포용 기본 JSON은 `src/main/resources/data/wagyumon/defaults/`에 별도로 있습니다.

1. 서버와 클라이언트에 새 Wagyumon jar를 설치합니다.
2. 서버 `config/wagyumon/music/`에 실제 OGG 파일을 넣고 `music.json`의 곡명/게임명을 작성합니다.
3. 기존 BGM 데이터팩을 `/datapack disable "file/bgm"`으로 끕니다. 기존 예약 함수와 이미 재생 중인 음악은 [전환 명령 목록](server-examples/disable_legacy_bgm.mcfunction)의 명령으로 한 번 정리합니다. 명령 파일은 자동 실행되지 않습니다.
4. 서버 `config/wagyumon/regions.json`의 `enabled`를 `true`로 변경하고 `/wm region reload`를 실행합니다. 공통 `config.json`의 `modules.regions`도 활성 상태여야 합니다.

음원 파일을 교체했을 때도 `/wm region reload`를 실행합니다. 새 SHA-256 해시에 해당하는 파일만 다시 전송합니다. 클라이언트 설정을 따로 배포할 필요가 없습니다. 클라이언트 캐시는 `config/wagyumon/cache/music/`이며 필요하면 게임 종료 후 삭제할 수 있습니다.

전송은 모드 패킷을 이용하며 서버가 등록하고 해당 플레이어에게 안내한 파일만 요청할 수 있습니다. 파일당 32 MiB, 청크당 16 KiB, 플레이어당 틱당 1청크, 전체 틱당 최대 16청크입니다. 처음 진입한 곡은 다운로드 후 시작되므로 잠시 기다릴 수 있습니다. 클라이언트는 SHA-256 검사에 통과한 파일만 재생하고 약 256 MiB의 디스크 캐시 한도를 적용합니다(현재 필요한 곡은 보존).

## 재생 동작과 명령

우선순위는 **Cobblemon 배틀 → 관리자 미리듣기 → 시설/영역**입니다. 배틀 중에는 영역 음악을 페이드아웃하고 기존 Cobblemon 배틀 음악에 양보합니다. 배틀이 끝나면 현재 영역 곡을 처음부터 다시 재생합니다. 야생/트레이너별 배틀곡 교체는 포함하지 않습니다.

바닐라 배경음악은 이 시스템의 곡이 재생되거나 페이드아웃되는 동안 억제합니다. 효과음/레코드/다른 플레이어의 음악을 일괄 정지하지 않습니다. 연결 종료 시 재생/다운로드 상태를 정리합니다. 설정 비활성화 시에도 클라이언트 음악을 해제합니다.

| 명령 | 권한 | 동작 |
|---|---|---|
| `/wm region here` | 일반 | 현재 겹친 영역과 우선순위 조회 |
| `/wm region list` | OP | 영역 목록/활성 상태 조회 |
| `/wm region reload` | OP | 영역·공용 곡 설정과 음원 해시 재로드. 미리듣기는 해제 |
| `/wm music list` | OP | 공용 곡명·게임명·파일 목록 |
| `/wm music play bgm28` | OP 플레이어 | 자기 클라이언트에서 미리듣기 |
| `/wm music reset` | OP 플레이어 | 미리듣기를 해제하고 현재 영역 음악으로 복귀 |

서버 기능에서는 `RegionModule.current(player)`로 모든 소속 영역을 우선순위순으로 조회하고 `RegionEvents.CHANGE`로 이전/새 소속 영역 목록을 받습니다. 두 목록의 ID 차이를 이용해 개별 진입/이탈을 처리할 수 있습니다. 이벤트는 서버 스레드에서 접속/이동/퇴장/리로드/비활성화 시 발생합니다.

기존 데이터팩에서 설정을 다시 추출할 때는 Python 3으로 다음 명령을 사용합니다. 출력 경로에 JSON이 이미 있으면 거부하므로, 입력한 곡명을 덮어쓰지 않습니다.

```text
python scripts/import_legacy_regions.py --server Cobblemon_1211 --output 새폴더
```

## 수동 확인 항목

이번 작업에서는 요청에 따라 빌드/테스트/게임 실행을 하지 않았습니다. 영역 경계·다각형·공용 곡 참조에 대한 JUnit 소스는 추가했습니다.

- 두 플레이어가 서로 다른 영역을 오갈 때 상대 음악이 재시작되지 않는지
- 모란마을 및 게이트 경계, 텔레포트, 다른 차원, 사망/재접속 시 영역 판정
- `zone18`↔`zone29` 직접 이동 시 `bgm28` 재시작 없이 지역 안내만 변경되는지
- `title`/`gameTitle`을 채운 뒤 진입 시 지역명·곡명·게임명이 표시되는지
- 첫 다운로드/캐시 재사용, 음원 교체 후 리로드, 없는 파일/잘못된 파일/리소스 리로드
- 페이드, 곡 끝 반복, 인트로 후 루프, 음악/마스터 음량 0→복구
- 배틀 진입·종료, `/wm music play`→`reset`, 영역 밖으로 이동
- 잘못된 음악 ID/중복 ID/JSON으로 리로드할 때 기존 설정을 유지하는지
- `enabled: false`, `musicEnabled: false`, `modules.regions: false` 이후 음악이 정리되는지
