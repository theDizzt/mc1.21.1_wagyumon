package com.wagyumon.client.editor

import com.wagyumon.client.pokedex.DexButton
import com.wagyumon.client.pokedex.DexDraw
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics

/**
 * 도감과 같은 밝은 편집기 디자인 (흰 바탕, 파스텔 파랑 강조, 모서리가 살짝 둥근 버튼).
 * 이 표시를 단 화면은 [EditorTheme] 의 어두운 모양 대신 이 모양을 쓴다 (글자 칸도 밝게).
 */
interface LightEditor : ThemedEditor

object LightTheme {
    /** 버튼·강조 (파스텔 파랑, 흰 바탕에서 읽히는 진하기) */
    const val ACCENT = 0xFF5E9FE3.toInt()
    /** 배경 장식용 옅은 파랑 */
    const val ACCENT_SOFT = 0xFFDCEBFC.toInt()
    const val ACCENT_PALE = 0xFFEEF5FE.toInt()
    /** 강조 글자 (흰 바탕 위) */
    const val ACCENT_TEXT = 0xFF3A78C4.toInt()
    const val TEXT = 0xFF30343B.toInt()
    const val TEXT_DIM = 0xFF6B7380.toInt()
    const val TEXT_FAINT = 0xFF9AA0A8.toInt()
    const val DIVIDER = 0xFFE3E6EA.toInt()
    const val PANEL = 0xFFF4F6F9.toInt()
    const val TRACK = 0xFFEDEEF1.toInt()
    const val GOOD = 0xFF2E9E5B.toInt()
    const val BAD = 0xFFD04545.toInt()
    /** 성격 보정 ↑ / ↓ */
    const val RAISED = 0xFFE0524A.toInt()
    const val LOWERED = 0xFF3F7FE0.toInt()
    /** 종족값 막대 (도감과 같은 파스텔): HP 빨강, 공격 주황, 방어 노랑, 특공 초록, 특방 파랑, 스피드 보라 */
    val STAT_COLORS = intArrayOf(0xFFF4A1A1.toInt(), 0xFFF8C291.toInt(), 0xFFF6DE8A.toInt(),
        0xFFA8DCA0.toInt(), 0xFF9FC3EE.toInt(), 0xFFC6A8E8.toInt())

    private const val FIELD_EDGE = 0xFFD3D7DD.toInt()

    @JvmStatic fun active(): Boolean = Minecraft.getInstance().screen is LightEditor

    /** 도감 스타일 버튼 ([filled] = 고른 것·주요 동작). */
    fun button(x: Int, y: Int, w: Int, h: Int, label: String, filled: Boolean = false, onPress: () -> Unit) =
        DexButton(x, y, w, h, label, { ACCENT }, filled, onPress = onPress)

    /** 흰 바탕 + 위쪽 파스텔 띠 + 오른쪽 아래 옅은 몬스터볼 문양. */
    fun screen(g: GuiGraphics, width: Int, height: Int) {
        g.fill(0, 0, width, height, -1)
        val r = (height * 0.55f).toInt()
        val cx = width - r / 3
        val cy = height - r / 4
        DexDraw.disc(g, cx, cy, r, ACCENT_PALE)
        DexDraw.disc(g, cx, cy, (r * 0.86f).toInt(), -1, clipTop = cy + (r * 0.04f).toInt())
        DexDraw.disc(g, cx, cy, (r * 0.36f).toInt(), ACCENT_PALE)
        DexDraw.disc(g, cx, cy, (r * 0.22f).toInt(), -1)
        g.fill(0, 0, width, 3, ACCENT_SOFT)
    }

    /** 왼쪽 목록 판 + 오른쪽 내용 (몬스터볼 문양은 오른쪽에). */
    fun split(g: GuiGraphics, width: Int, height: Int, splitX: Int) {
        screen(g, width, height)
        g.fill(0, 3, splitX - 1, height, PANEL)
        g.fill(splitX - 1, 3, splitX, height, DIVIDER)
    }

    /** 제목 앞 짧은 강조 막대. */
    fun accentMark(g: GuiGraphics, x: Int, y: Int, h: Int) = g.fill(x, y, x + 2, y + h, ACCENT)

    /** 글자 칸: 흰 바탕 + 옅은 테두리 (입력 중이면 강조색). */
    @JvmStatic fun field(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, focused: Boolean) {
        g.fill(x, y, x + w, y + h, -1)
        g.renderOutline(x, y, w, h, if (focused) ACCENT else FIELD_EDGE)
    }

    /** 스크롤 막대 */
    fun scrollBar(g: GuiGraphics, x: Int, top: Int, bottom: Int, thumbY: Int, thumbH: Int) {
        g.fill(x, top, x + 3, bottom, TRACK)
        g.fill(x, thumbY, x + 3, thumbY + thumbH, ACCENT)
    }
}
