"""SUITE Variable 에서 고정 두께 TTF 를 만든다.

Minecraft 1.21.1 의 TTF 렌더러(FreeType)는 가변 폰트의 축을 지정하지 않으므로
SUITE-Variable.ttf 를 그대로 쓰면 기본 인스턴스(wght 300, Light)로만 그려진다.
그래서 원하는 두께를 정적 인스턴스로 잘라 리소스에 넣는다.

  python scripts/make_fonts.py            # 아래 WEIGHTS 로 생성
  python scripts/make_fonts.py 450 750    # regular / bold 두께를 직접 지정

SUITE 는 SIL OFL 1.1 이며 "SUITE" 가 예약 폰트 이름(RFN)이다.
변형본(인스턴스)은 그 이름을 쓸 수 없으므로 패밀리 이름을 FAMILY 로 바꾸고,
저작권 고지와 라이선스(ofl.txt)는 그대로 함께 배포한다.
"""
import shutil
import sys
from pathlib import Path

from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / 'font' / 'SUITE-Variable.ttf'
LICENSE = ROOT / 'font' / 'LICENSE'
OUT = ROOT / 'src' / 'client' / 'resources' / 'assets' / 'wagyumon' / 'font'

FAMILY = 'Wagyumon Sans'
# 기본 두께 (wght 300..900). 작은 GUI 글자가 지형 위에서도 또렷하도록 400 보다 두껍게 잡는다.
WEIGHTS = {'regular': 600, 'bold': 800}


def use_tabular_digits(font: TTFont) -> None:
    """숫자 0-9 를 고정폭(tabular) 글리프로 바꾼다.

    Minecraft 는 OpenType 기능(tnum)을 적용하지 않으므로, tnum 이 가리키는 글리프(zero.tf ...)를
    cmap 에 직접 연결한다. 점수·레벨·HP 처럼 바뀌는 숫자가 흔들리지 않는다.
    """
    gsub = font['GSUB'].table
    tabular = {}
    for record in gsub.FeatureList.FeatureRecord:
        if record.FeatureTag != 'tnum':
            continue
        for index in record.Feature.LookupListIndex:
            for sub in gsub.LookupList.Lookup[index].SubTable:
                tabular.update(getattr(sub, 'mapping', None) or {})
    digits = range(ord('0'), ord('9') + 1)
    for table in font['cmap'].tables:
        if not table.isUnicode():
            continue
        for code in digits:
            if code in table.cmap and table.cmap[code] in tabular:
                table.cmap[code] = tabular[table.cmap[code]]
    widths = {font['hmtx'][font.getBestCmap()[c]][0] for c in digits}
    if len(widths) != 1:
        sys.exit(f'고정폭 숫자 적용 실패: 숫자 폭이 {sorted(widths)} 로 서로 다릅니다')


def build(style: str, weight: float) -> Path:
    font = TTFont(SOURCE)
    lo, hi = next((a.minValue, a.maxValue) for a in font['fvar'].axes if a.axisTag == 'wght')
    if not lo <= weight <= hi:
        sys.exit(f'{style}: wght {weight} 는 {lo:g}..{hi:g} 범위여야 합니다')
    font = instantiateVariableFont(font, {'wght': weight}, updateFontNames=False)

    sub = 'Bold' if style == 'bold' else 'Regular'
    full = f'{FAMILY} {sub}'
    ps = f'{FAMILY.replace(" ", "")}-{sub}'
    version = font['name'].getDebugName(5) or 'Version 1.0'
    names = {
        1: FAMILY, 2: sub, 3: f'{ps};{version};wght{weight:g}', 4: full, 6: ps,
        5: f'{version}; static instance wght {weight:g}',
    }
    name = font['name']
    # 예약 이름(SUITE)이 들어간 패밀리/타이포그래픽/가변 관련 레코드를 정리한다. 0(저작권)·7(상표)·13/14(라이선스)는 유지.
    name.names = [n for n in name.names if n.nameID in (0, 7, 8, 9, 11, 12, 13, 14)]
    for name_id, value in names.items():
        name.setName(value, name_id, 3, 1, 0x409)
        name.setName(value, name_id, 1, 0, 0)
    font['OS/2'].usWeightClass = int(weight)
    font['OS/2'].fsSelection = (font['OS/2'].fsSelection & ~0b1100001) | (0b100000 if style == 'bold' else 0b1000000)
    font['head'].macStyle = 1 if style == 'bold' else 0
    for table in ('STAT',):
        if table in font:
            del font[table]
    use_tabular_digits(font)

    OUT.mkdir(parents=True, exist_ok=True)
    target = OUT / f'wagyumon_sans_{style}.ttf'
    font.save(target)
    return target


def main() -> None:
    weights = dict(WEIGHTS)
    if len(sys.argv) == 3:
        weights = {'regular': float(sys.argv[1]), 'bold': float(sys.argv[2])}
    for style, weight in weights.items():
        path = build(style, weight)
        print(f'{style:8} wght {weight:g} -> {path.relative_to(ROOT)} ({path.stat().st_size // 1024} KiB)')
    # 리소스 경로는 소문자만 허용된다 (OFL.txt 는 "Invalid path" 로 무시됨)
    shutil.copyfile(LICENSE, OUT / 'ofl.txt')
    print(f'license  -> {(OUT / "ofl.txt").relative_to(ROOT)}')


if __name__ == '__main__':
    main()
