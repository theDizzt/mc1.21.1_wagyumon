# 입체 간판

`wagyumon:sign_board`는 글자·이미지 윤곽에 실제 옆면과 두께를 만드는 장식용 간판 블록입니다.
기본은 검정 바탕판 + 밝은 세로 글자, 표시 크기 1×4블록, 돌출 두께 0.12블록입니다.
옆에서 보면 글자가 바탕판 위로 돌출됩니다. `board: false`로 바탕판을 없앨 수도 있습니다.

## 설치

```mcfunction
/give @s wagyumon:sign_board
/wm signboard list
/wm signboard <x> <y> <z> default
```

크리에이티브 와규몬 탭에서도 찾을 수 있습니다. 놓을 때 플레이어를 향해 간판 앞면이 정해집니다.
`<x> <y> <z>`는 설치한 작은 받침 블록의 위치이며, 설정 명령은 OP 전용입니다.
디자인 ID는 월드에 저장되고 재접속·재시작 후 유지됩니다. 철거한 아이템은 설정을 보존하지 않습니다.

**설치 기준 블록은 1칸**입니다. 표시물은 기준 블록의 바닥에서 위로, 가로 중심에서 좌우로 확장됩니다.
확장된 그림·글자는 장식용으로 주변 블록을 덮어쓰거나 추가 충돌 영역을 만들지 않습니다.
충돌·선택·철거 대상은 아래의 작은 받침 블록입니다. 충분한 표시 공간을 확보해 설치하세요.
바탕판을 없애도 설치 기준용 받침은 남습니다.

## 자동 생성되는 config 폴더

```text
config/wagyumon/signboards/
  designs.json
  fonts/
    a로케트.ttf
    GFCRedSpirit-Black.ttf
    HakgyoansimEdgeTTF.ttf
    kodia.ttf
    NeoDunggeunmoPro-Regular.ttf
    SUITE-Variable.ttf
  images/
```

프로젝트 `font/`의 6개 폰트를 기본으로 제공합니다. 첫 서버 실행 때 config로 복사하며,
같은 이름의 파일이 이미 있으면 덮어쓰지 않습니다. 추가 TTF/OTF도 `fonts/`에 넣을 수 있습니다.
서버에서 폰트와 그림을 처리하고 결과를 접속자에게 전달하므로 별도 폰트 설치나 리소스팩이 필요 없습니다.
폴더 변경은 약 5초마다 자동 확인합니다. `/wm reload`로 강제 갱신할 수도 있습니다.

## 사진·그림만 넣기

`images/logo.png`를 넣으면 `logo` 디자인이 자동으로 추가됩니다.

```mcfunction
/wm signboard <x> <y> <z> logo
```

PNG/JPG/JPEG를 지원합니다. 파일 이름에서 확장자를 제외한 부분이 ID이며 공백·특수문자는 `_`로 바뀝니다.
자동 등록 이미지는 기본 1×4블록으로 표시합니다. 크기나 바탕판을 바꾸려면 아래 JSON에 같은 ID를 정의하세요.

**윤곽을 돌출시키려면 투명 배경 PNG를 사용하세요.** 불투명한 사진은 사진 전체가 직사각형으로 돌출됩니다.
검정 배경의 로고라면 `keyColor: "#000000"`으로 정확히 같은 색을 투명 처리할 수도 있습니다.
사진 속 대상을 자동으로 분리하는 기능은 아닙니다.

## 글꼴·문구·입체감 설정

`designs.json` 예시:

```json
{
  "designs": [
    {
      "id": "default",
      "text": "폐\n고\n물\n상",
      "font": "a로케트.ttf",
      "width": 1.0,
      "height": 4.0,
      "depth": 0.12,
      "board": true,
      "boardColor": "#101010",
      "color": "#FFF4DC",
      "emissive": true,
      "vertical": true
    },
    {
      "id": "zone14",
      "text": "14",
      "font": "GFCRedSpirit-Black.ttf",
      "vertical": false,
      "width": 1.0,
      "height": 1.0,
      "depth": 0.15,
      "color": "#FFFFFF"
    },
    {
      "id": "logo",
      "image": "logo.png",
      "width": 2.0,
      "height": 2.0,
      "depth": 0.1,
      "board": false,
      "emissive": false,
      "keyColor": ""
    }
  ]
}
```

- `image`가 있으면 그림을 사용하고, 없으면 `text`와 `font`를 사용합니다.
- `vertical: true`인 한 줄 문구는 글자마다 세로로 배치합니다. `\n`으로 직접 줄을 나눌 수도 있습니다.
- `width`/`height`: 표시 크기, 0.25~8블록. `depth`: 글자·그림의 두께, 0.01~0.5블록.
- `board`/`boardColor`: 바탕판 표시 여부·색. `color`: 글자색. 색상은 `#RRGGBB`.
- `emissive: true`: 글자·그림을 어두운 곳에서도 밝게 표시합니다. 주변에 실제 광원을 생성하지 않으며,
  셰이더 블룸은 셰이더 설정에 따릅니다.
- `keyColor`: 그림에서 투명하게 처리할 정확한 RGB 색. 빈 문자열이면 원래 투명도를 사용합니다.
- 표시 크기에 맞춰 문구와 그림을 맞춥니다. 최대 한 변 128픽셀의 픽셀 형태로 입체화합니다.
  원본 이미지의 색과 비율을 보존하려면 같은 비율의 `width`/`height`를 지정하세요.

디자인은 자동 이미지 포함 최대 32개, 문구는 256자/32줄입니다. 이미지 원본은 최대 8 MiB,
한 변 4096px/4메가픽셀, 폰트는 최대 16 MiB입니다. 매우 복잡한 투명 윤곽은 제외하고 로그를 남깁니다.
설정 오류는 서버 로그에 표시됩니다. config 폴더 밖의 파일은 읽지 않습니다.

기존 폴사인 광고 순환은 `config/wagyumon/polesign/images/`를 사용하며,
이 입체 간판은 선택한 디자인을 고정 표시합니다. 모듈 설정은 `modules.sign_boards`입니다.

## 사용자 확인 항목

테스트와 빌드는 실행하지 않았습니다. 설치 방향, 폰트별 한글·숫자, PNG 투명 윤곽의 옆면,
바탕판 켜기/끄기, 두께·크기 변경, 접속자 동기화, config 자동 갱신 및 재시작 후 디자인 보존을 확인하세요.

## 편집 도구

크리에이티브 **와규몬** 탭의 **간판 편집 도구**(`wagyumon:sign_board_editor`)로 간판 블록을 우클릭하면
현재 디자인과 디자인 목록·변경 메뉴가 채팅에 표시됩니다. 항목을 클릭하고 디자인 ID를 입력한 뒤 Enter로 적용합니다.
OP 레벨 2 이상만 사용할 수 있습니다. 디자인의 문구·폰트·이미지·돌출 설정은 기존처럼 config에서 정의합니다.
간판 블록도 기존 기능 블록 탭 대신 와규몬 탭에서 찾을 수 있습니다.
