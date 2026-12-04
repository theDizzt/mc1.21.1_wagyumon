package com.wagyumon.client.font;

import com.mojang.blaze3d.font.SheetGlyphInfo;

/**
 * 상하좌우에 빈 텍셀 1칸을 두른 TTF 글리프.
 * 선형 필터링에서 쿼드가 잉크 경계에서 잘리지 않고 자기 투명 테두리 안에서 사라지므로,
 * 글자 주변의 흐린 사각형 선과 울퉁불퉁한 가장자리가 생기지 않는다. (GunGang 모드에서 이식)
 */
public record PaddedGlyph(SheetGlyphInfo glyph) implements SheetGlyphInfo {
    public static boolean wanted(SheetGlyphInfo glyph) {
        return !(glyph instanceof PaddedGlyph) && !glyph.isColored() && glyph.getOversample() > 1;
    }

    private float texel() { return 1 / glyph.getOversample(); }

    @Override public int getPixelWidth() { return glyph.getPixelWidth() + 2; }
    @Override public int getPixelHeight() { return glyph.getPixelHeight() + 2; }
    // 아틀라스는 생성 시 비워 두므로(FontTextureMixin) 테두리 텍셀은 이미 투명하다.
    @Override public void upload(int x, int y) { glyph.upload(x + 1, y + 1); }
    @Override public boolean isColored() { return false; }
    @Override public float getOversample() { return glyph.getOversample(); }
    // 1.21.1: left = bearingLeft, top = 7 - bearingTop. 1텍셀만큼 왼쪽/위로 넓힌다.
    @Override public float getBearingLeft() { return glyph.getBearingLeft() - texel(); }
    @Override public float getBearingTop() { return glyph.getBearingTop() + texel(); }
}
