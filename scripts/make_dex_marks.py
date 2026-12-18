"""Build original dex symbols using the vertical metrics of Wagyumon Sans."""
from pathlib import Path

from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.ttLib import TTFont

OUT = Path(__file__).resolve().parents[1] / "src/client/resources/assets/wagyumon/font"
MARKS = {0x25ED: "mainland", 0x2756: "frontier"}


def build(style):
    with TTFont(OUT / f"wagyumon_sans_{style}.ttf") as source:
        zero = source["glyf"][source.getBestCmap()[ord("0")]]
        bottom, top = zero.yMin, zero.yMax
        units = source["head"].unitsPerEm
        ascent, descent = source["hhea"].ascent, source["hhea"].descent
    height = top - bottom
    margin = round(height * 0.09)

    def glyph(*contours):
        pen = TTGlyphPen(None)
        for contour in contours:
            for i, (x, y) in enumerate(contour):
                point = margin + round(height * x), bottom + round(height * y)
                (pen.lineTo if i else pen.moveTo)(point)
            pen.closePath()
        return pen.glyph()

    # Clockwise outer triangle with a counterclockwise cutout on the right.
    stroke = 0.115 if style == "bold" else 0.085
    triangle = glyph([(0, 0), (.55, 1), (1.1, 0)],
                     [(.55, stroke), (1.1 - 1.7 * stroke, stroke), (.55, 1 - 2.1 * stroke)])
    radius = .23 if style == "bold" else .21
    offset = .5 - radius
    diamonds = glyph(*[[(x - radius, y), (x, y + radius), (x + radius, y), (x, y - radius)]
                       for x, y in ((.5, radius), (.5, .5 + offset), (radius, .5), (.5 + offset, .5))])
    fb = FontBuilder(units, isTTF=True)
    fb.setupGlyphOrder([".notdef", *MARKS.values()])
    fb.setupCharacterMap(MARKS)
    fb.setupGlyf({".notdef": glyph(), "mainland": triangle, "frontier": diamonds})
    fb.setupHorizontalMetrics({".notdef": (units, 0), "mainland": (round(height * 1.1) + 2 * margin, margin),
                               "frontier": (height + 2 * margin, margin)})
    fb.setupHorizontalHeader(ascent=ascent, descent=descent)
    fb.setupNameTable({"familyName": "Wagyumon Dex Marks", "styleName": style.title(),
                       "fullName": f"Wagyumon Dex Marks {style.title()}",
                       "psName": f"WagyumonDexMarks-{style.title()}"})
    fb.setupOS2(sTypoAscender=ascent, sTypoDescender=descent, usWinAscent=ascent,
                usWinDescent=-descent, usWeightClass=700 if style == "bold" else 400)
    fb.setupPost()
    path = OUT / f"dex_marks_{style}.ttf"
    fb.save(path)
    with TTFont(path) as font:
        assert font.getBestCmap() == MARKS
        for name in MARKS.values():
            mark = font["glyf"][name]
            assert (mark.yMin, mark.yMax) == (bottom, top)
        print(path.name, bottom, top, units)


if __name__ == "__main__":
    for weight in ("regular", "bold"):
        build(weight)
