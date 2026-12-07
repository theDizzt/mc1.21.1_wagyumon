# 타운맵 공중날기와 영역 통합 설정

배지 해금 조건도 지원합니다. `townMap.requiredFlyBadges`는 공통 조건, 각 영역의 `fly.requiredBadges`는 목적지별 추가 조건입니다. 지정된 배지를 모두 보유해야 하며, 생략하면 기존 동작을 유지합니다. [배지 설정과 예시](BADGES.md#공중날기-해금)를 참고하세요.

타운맵(U)에서 방문한 장소를 선택하고 **공중날기**를 누른 뒤 확인하면 설정된 도착 좌표로 이동한다.
건강한 파티 포켓몬이 현재 기술 또는 기억한 기술 목록에 `fly`를 가지고 있어야 한다. 단순히 배울 수 있는 종인 것만으로는 사용할 수 없다.
아이템·관리자 권한·추가 기술머신 소모는 필요하지 않다. 배틀·기절·관전·수면·탑승 상태에서는 이용할 수 없다.

## 관리 파일

이제 서버의 **`config/wagyumon/region.json`**에서 영역과 지도 설정, 공중날기 도착 지점을 함께 관리한다.

- `regions`: 기존 영역 정의. 각 영역의 `fly`에 도착 좌표를 설정한다.
- `townMap`: 기존 `townmap/map.json`의 제목·차원·월드 범위·장소 목록을 그대로 넣는다.
- 이미지 파일은 기존 `config/wagyumon/townmap/map.png`를 계속 사용한다.
- 음악 목록은 `music.json`을 계속 사용한다.
- `/wm region reload`, `/wm townmap reload` 또는 `/wm reload` 후 타운맵을 다시 연다.

아래는 독립적인 최소 구성 예시다. 기존 파일이 있으면 해당 영역의 `fly`와 루트 `townMap` 항목을 병합한다.
아래 좌표의 Y=65는 **플레이어 발 위치**이며, 실제 월드에서 Y=64에 안전한 바닥이 있어야 한다.

```json
{
  "schemaVersion": 1,
  "enabled": true,
  "musicEnabled": false,
  "townMap": {
    "title": "회화지방",
    "dimension": "minecraft:overworld",
    "minX": 0, "maxX": 128,
    "minZ": 0, "maxZ": 128,
    "places": [
      { "region": "town_square", "name": "마을 광장", "x": 0.5, "y": 0.5 }
    ]
  },
  "regions": [
    {
      "id": "town_square",
      "name": "마을 광장",
      "dimension": "minecraft:overworld",
      "shapes": [{ "type": "cuboid", "min": [0, 0, 0], "max": [128, 200, 128] }],
      "fly": { "enabled": true, "x": 64.5, "y": 65, "z": 64.5, "yaw": 0, "pitch": 0 }
    }
  ]
}
```

`fly`가 없거나 `enabled: false`이면 그 장소로 공중날기를 할 수 없다. `yaw`는 수평 방향,
`pitch`는 수직 시선(-90~90)이다. 차원은 해당 영역의 `dimension`을 사용하고 현재는 동일 차원 내 이동만 지원한다.
`townMap.places[].x/y`는 지도 이미지 좌표(0~1), `regions[].fly.x/y/z`는 실제 월드 도착 좌표이므로 서로 구분한다.

서버가 방문 DB 기록, 파티, 현재 배틀, 활성 영역, 지도 토큰과 설정 변경 여부를 재확인한다.
착지점은 해당 영역 내부·월드 경계/높이 내부여야 하고 충돌 없는 공간과 단단한 바닥이 필요하다.
물속·용암·불·마그마·선인장·모닥불·가루눈 등 위험한 위치이면 이동하지 않는다. 주변 1블록도 위험 블록을 검사한다.
안전하지 않은 좌표 대신 임의의 장소를 찾아 이동하지 않는다. 관리자가 지정 좌표를 수정해야 한다.
지도 선택은 60초간 유효하며 설정 리로드 후에는 지도를 다시 열어야 한다.

## 기존 파일 이전

`region.json`이 없으면 기존 `regions.json`에서 생성한다. 기존 두 파일이 모두 있으면 **region.json이 우선**이다.
루트 `townMap`이 없으면 기존 `townmap/map.json`을 가져온다. 옛 지도 파일도 없으면 빈 기본 지도를 생성한다.
이전 데이터를 검증한 뒤에만 통합 파일을 쓰며, 기존 `regions.json`과 `townmap/map.json`은 삭제하지 않는다.
기존 region.json에 townMap을 추가하는 경우 `region.json.bak`을 만든다.
이전이 끝난 뒤에는 옛 파일을 수정해도 반영되지 않으며, 영역/음악 편집기도 region.json을 대상으로 저장한다.

테스트와 빌드는 실행하지 않았다. 지도에서 방문/미방문, 건강한 공중날기 포켓몬 유무, 배틀 중,
안전/막힌/물속 도착점, 설정 리로드 후 오래된 화면, 파일 이전과 재시작을 게임에서 확인해야 한다.
