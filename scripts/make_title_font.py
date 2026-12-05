"""학교안심 엣지(Hakgyoansim Edge)에서 지역 타이틀용 글꼴을 잘라 낸다.

  python scripts/make_title_font.py

KS X 1001 한글 2,350자 + ASCII + 자주 쓰는 기호만 남겨 jar 크기를 줄인다.
없는 글자는 wagyumon:title 정의의 다음 provider(Wagyumon Sans Bold)로 그려진다.
학교안심 글꼴 저작권: KERIS(한국교육학술정보원).
"""
from pathlib import Path

from fontTools import subset
from fontTools.ttLib import TTFont

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / 'font' / 'HakgyoansimEdgeTTF.ttf'
OUT = ROOT / 'src' / 'client' / 'resources' / 'assets' / 'wagyumon' / 'font' / 'hakgyoansim_edge.ttf'


def codepoints() -> set[int]:
    cps = set(range(0x20, 0x7F))
    cps.update(ord(c) for c in '·•―—–…※♪♬★☆♥◆◇○●□■△▲▽▼→←↑↓「」『』《》〈〉【】‘’“”')
    for cp in range(0xAC00, 0xD7A4):
        # 완성형 2바이트 코드만 (euc-kr 코덱은 나머지를 8바이트 조합형으로 인코딩한다)
        try:
            if len(chr(cp).encode('euc-kr')) == 2:
                cps.add(cp)
        except UnicodeEncodeError:
            pass
    return cps


def main() -> None:
    font = TTFont(SOURCE)
    have = set(font.getBestCmap())
    options = subset.Options()
    options.layout_features = []
    options.name_IDs = ['*']
    options.hinting = False
    options.notdef_outline = True
    sub = subset.Subsetter(options)
    sub.populate(unicodes=sorted(codepoints() & have))
    sub.subset(font)
    font.save(OUT)
    print(f'{OUT.name}: {len(font.getBestCmap())} glyphs, {OUT.stat().st_size:,} bytes')


if __name__ == '__main__':
    main()
