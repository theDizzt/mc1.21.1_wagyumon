# 영역별 날씨

`regions.json` 의 영역마다 날씨를 정합니다. 설정 파일은 서버의 `config/wagyumon/region_weather.json` 입니다 (없으면 빈 설정으로 만들어집니다).

영역 시스템(`regions.json` 의 `enabled`)이 켜져 있어야 동작합니다.

## 예시

```json
{
  "schemaVersion": 1,
  "enabled": true,
  "cycleMinutes": 20,
  "regions": {
    "zone36": { "fixed": "fog" },
    "zone45": { "fixed": "sandstorm" },
    "zone02": { "weights": { "clear": 60, "rain": 30, "thunder": 10 } },
    "zone26": { "weights": { "clear": 50, "snow": 50 }, "cycleMinutes": 10 }
  }
}
```

## 설정

| 키 | 설명 |
|---|---|
| `cycleMinutes` | 순환 날씨를 다시 뽑는 간격(분, 실제 시간). 영역마다 따로 정할 수도 있음. 기본 20, 1~1440 |
| `regions` 의 키 | `regions.json` 의 영역 `id` |
| `fixed` | **고정**: 항상 이 날씨 |
| `weights` | **확률 순환**: 날씨별 비율. `cycleMinutes` 마다 이 비율로 다시 뽑음 (같은 날씨가 다시 나올 수 있음) |

영역 하나에는 `fixed` 와 `weights` 중 하나만 씁니다. 설정이 없는 영역은 월드 날씨를 그대로 따릅니다.

영역이 겹치면 **날씨 설정이 있는 영역 중 우선순위(`priority`)가 가장 높은 영역**을 따릅니다. 예를 들어 마을 안 시설에 날씨 설정이 없으면 마을 날씨를 따릅니다.

### 날씨 종류

| 값 | 날씨 | 화면 | 스폰 조건 |
|---|---|---|---|
| `clear` | 맑음 | 비가 그침 | 비 아님 |
| `rain` | 비 | 비 (사막 바이옴에서도 내림) | 비 |
| `thunder` | 뇌우 | 비 + 어두운 하늘 | 비 + 뇌우 |
| `snow` | 눈 | 눈 (따뜻한 바이옴에서도 내림) | 비 |
| `sandstorm` | 모래바람 | 모래빛 안개, 시야 약 14칸, 날리는 모래 | 비 아님 |
| `fog` | 안개 | 회색 안개, 시야 약 22칸 | 비 아님 |

날씨가 바뀌거나 영역을 오갈 때 약 2.5초에 걸쳐 자연스럽게 바뀝니다.

## 어디까지 적용되나

마인크래프트는 월드마다 날씨가 하나라서 영역 날씨는 실제 월드 날씨를 바꾸지 않습니다.

- **화면**: 각 플레이어에게 자기가 있는 영역의 날씨가 보입니다. Wagyumon 클라이언트가 필요합니다.
- **Cobblemon 스폰 조건**: 스폰 항목의 `isRaining` / `isThundering` 조건은 스폰 위치의 영역 날씨로 판정합니다. 눈은 비로 칩니다 (마인크래프트와 같음).
- **영역 스폰의 `weather`**: `region_spawns.json` 항목에 `"weather": ["sandstorm"]` 처럼 쓰면 그 날씨일 때만 스폰됩니다. 모래바람·안개처럼 Cobblemon 조건으로 표현할 수 없는 날씨는 이것으로 지정합니다. [영역 스폰 문서](REGION_SPAWNS.md)
- **그대로인 것**: 번개 낙뢰, 농작물, 눈 쌓임, 몹 행동, 배틀 날씨 등은 월드 날씨를 따릅니다.

## 명령어

| 명령 | 권한 | 설명 |
|---|---|---|
| `/wm weather here` | 모두 | 지금 있는 곳의 영역 날씨 |
| `/wm weather list` | 관리자 | 날씨 설정이 있는 영역과 지금 날씨, 다음 변경까지 남은 시간 |
| `/wm weather reroll <영역>` | 관리자 | 그 영역의 순환 날씨를 지금 다시 뽑기 (확인용) |
| `/wm weather reload` | 관리자 | `region_weather.json` 다시 불러오기 |

`/wm reload` 도 함께 다시 불러옵니다. 다시 불러오면 모든 순환 날씨를 새로 뽑습니다. 서버를 재시작해도 새로 뽑습니다.
