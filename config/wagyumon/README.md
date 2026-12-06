# 서버 설정 및 광고·간판 자료

이 `wagyumon` 폴더를 서버 실행 폴더의 `config/` 안에 복사하세요.
최종 경로는 `config/wagyumon/polesign/images/` 등이 되어야 합니다.
기존 설정이 있으면 폴더를 병합하고, `signboards/designs.json`은 기존 디자인을 보존하며 필요한 항목만 추가하세요.
서버와 클라이언트에는 해당 기능을 포함한 Wagyumon 모드가 필요합니다.

## 폴더 용도

| 경로 | 용도 |
|---|---|
| `technical_machines.json` | TM001~132 기본 목록. 관리자 GUI 저장 시 서버의 이 파일에 전체 목록 저장 |
| `polesign/images/` | 폴사인 순환 광고. PNG/JPG/JPEG를 넣으면 파일명 순서로 표시 |
| `signboards/images/` | 고정 입체 간판용 그림. PNG/JPG/JPEG 지원 |
| `signboards/fonts/` | 입체 간판 글꼴. TTF/OTF 파일 관리, 기본 TTF 6종 포함 |
| `signboards/designs.json` | 간판 문구, 그림, 글꼴, 크기, 두께, 색상 설정 |

두 이미지 폴더는 독립적입니다. 같은 그림을 양쪽에서 사용하려면 각각 넣으세요.

기술머신 설정 파일은 서버 실행 폴더의 `config/wagyumon/technical_machines.json`에 둡니다.
이미 편집한 파일이 있으면 제공된 기본 파일로 덮어쓰지 마세요. 파일이 없어도 서버 첫 시작 시 132개 기본 목록이 자동 생성됩니다.
`/wm tm`의 **저장**은 서버 파일에 즉시 반영하고 `.bak` 백업을 남깁니다. 직접 파일을 편집한 뒤에는 `/wm tm reload`로 반영합니다.
기술머신 스프라이트는 Cobblemon의 타입별 원본 텍스처를 사용합니다.
폴사인에는 `asset/ad_banners/`의 배너 9종을 포함했습니다.
`aguccim`, `bibeoni-coin`, `carligo-arcade`, `cucumber`, `dragon-air`,
`financial_fraud_prevention`, `gungang`, `prism_city_concert`, `surf_school` 순서로 순환합니다.
폴사인용 사본은 전체 이미지 제한에 맞춰 512×1536(세로 1:3)으로 조정했습니다.
원본은 `asset/ad_banners/`에 보관합니다.
고정 간판 폴더에는 기존 서핑교실, 금융사기 예방, 프리즘 시티 콘서트 3종이 들어 있습니다.

## 순환 광고 사용

```mcfunction
/give @s wagyumon:pole_sign
/wm reload
```

아이템을 설치하면 기본 15초 간격으로 광고가 바뀝니다.
이전에 별도 광고 목록을 지정한 폴사인은 다음 명령으로 폴더 광고로 전환하세요.
`<x> <y> <z>`는 폴사인 좌표로 바꿉니다.

```mcfunction
/wm polesign <x> <y> <z> reset
```

## 고정 간판 사용

```mcfunction
/give @s wagyumon:sign_board
/wm signboard list
/wm signboard <x> <y> <z> surf_school
/wm signboard <x> <y> <z> financial_fraud_prevention
/wm signboard <x> <y> <z> prism_city_concert
```

간판을 설치한 뒤 원하는 디자인 명령 하나를 사용하세요. 좌표는 설치한 받침 블록 위치입니다.
제공된 배너 설정은 가로 1블록 × 세로 3블록입니다.
입체 간판은 윤곽 생성 과정에서 이 크기의 이미지를 32×96으로 줄입니다.
광고 글씨와 그림을 선명하게 표시하려면 폴사인을 사용하세요.

## 그림·폰트 추가

- 순환 광고: `polesign/images/`에 세로 1:3 그림을 넣습니다.
- 고정 간판: `signboards/images/`에 그림을 넣고 `designs.json`에서 `image`에 파일명을 지정합니다.
  `id`, `width`, `height`를 함께 지정하면 원하는 이름과 비율로 사용할 수 있습니다.
  JSON에 없는 그림도 파일명을 ID로 자동 등록되지만 기본 크기는 1×4입니다.
- 글자 간판: `signboards/fonts/`에 글꼴을 넣고 디자인의 `font`에 확장자를 포함한 파일명,
  `text`에 문구를 지정합니다. `image`가 지정된 디자인은 그림을 우선 사용합니다.
- 파일은 해당 폴더 바로 아래에 넣습니다. 하위 폴더는 검색하지 않습니다.
- 변경 사항은 약 5초마다 확인하며 `/wm reload`로 강제 갱신할 수 있습니다.
- 폴사인 번호판 글꼴은 모드 리소스로 고정되어 있으며 `signboards/fonts/` 변경 대상이 아닙니다.

상세 제한과 설정은 프로젝트의 `docs/POLE_SIGNS.md`, `docs/SIGN_BOARDS.md`를 참고하세요.
