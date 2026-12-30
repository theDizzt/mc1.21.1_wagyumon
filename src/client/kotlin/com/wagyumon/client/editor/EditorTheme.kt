package com.wagyumon.client.editor

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics

/** Marks a screen that uses the dark-slate editor theme (also restyles its vanilla buttons and text boxes). */
interface ThemedEditor

/**
 * The editor look shared by wagyumon screens: a dark slate window with a darker title bar marked by a green
 * accent, flat slate panels and buttons, and a red close button. Buttons and text boxes inside a [ThemedEditor]
 * are recoloured by EditorButtonThemeMixin / EditorEditBoxThemeMixin.
 */
object EditorTheme {
    // 색은 화면에 따라 바뀐다: [LightEditor] 화면이면 밝은 도감 디자인, 아니면 어두운 슬레이트.
    private val light get() = LightTheme.active()
    val EDGE get() = if (light) LightTheme.DIVIDER else 0xFF12161C.toInt()
    val BODY get() = if (light) -1 else 0xFF232A35.toInt()
    val HEADER get() = if (light) LightTheme.ACCENT_PALE else 0xFF1A2029.toInt()
    val HEADER_LINE get() = if (light) LightTheme.ACCENT_SOFT else 0xFF10141A.toInt()
    val PANEL get() = if (light) LightTheme.PANEL else 0xFF1D232C.toInt()
    val PANEL_LIGHT get() = if (light) -1 else 0xFF2A323E.toInt()
    val CARD get() = if (light) LightTheme.PANEL else 0xFF2B3441.toInt()
    val ROW_HIGHLIGHT get() = if (light) LightTheme.ACCENT_SOFT else 0xFF343E4C.toInt()
    val DIVIDER get() = if (light) LightTheme.DIVIDER else 0xFF3A4452.toInt()
    val ACCENT get() = if (light) LightTheme.ACCENT else 0xFF52C77E.toInt()
    val ACCENT_DARK get() = if (light) LightTheme.ACCENT_SOFT else 0xFF1B2A22.toInt()
    val TEXT get() = if (light) LightTheme.TEXT else 0xFFE6EBF1.toInt()
    val TEXT_DIM get() = if (light) LightTheme.TEXT_DIM else 0xFF9AA5B4.toInt()
    val TEXT_FAINT get() = if (light) LightTheme.TEXT_FAINT else 0xFF6B7685.toInt()
    val INSET get() = if (light) LightTheme.PANEL else 0xFF1D232C.toInt()
    const val HEADER_HEIGHT = 17

    private const val BUTTON = 0xFF323C4A.toInt()
    private const val BUTTON_HOVER = 0xFF3F4B5C.toInt()
    private const val BUTTON_OFF = 0xFF262D37.toInt()
    private const val DANGER = 0xFFC0392B.toInt()
    private const val DANGER_HOVER = 0xFFD9493A.toInt()
    private const val DANGER_EDGE = 0xFFE87A6E.toInt()
    private const val FIELD = 0xFF151A21.toInt()
    private const val FIELD_EDGE = 0xFF3A4452.toInt()

    /** Button labels drawn as the red close button. */
    private val DANGER_LABELS = setOf("닫기", "취소")

    @JvmStatic fun active(): Boolean = Minecraft.getInstance().screen is ThemedEditor

    /** Thin dark edge, slate body and a darker title bar with a green accent mark on its left. */
    fun frame(g: GuiGraphics, x1: Int, y1: Int, x2: Int, y2: Int) {
        if (LightTheme.compact && light) {
            LightTheme.tile(g, x1, y1, x2 - x1, y2 - y1, LightTheme.PANEL)
            LightTheme.banner(g, x1 + 2, y1 + 2, x2 - x1 - 4, HEADER_HEIGHT + 2)
            return
        }
        g.fill(x1, y1, x2, y2, EDGE)
        g.fill(x1 + 1, y1 + 1, x2 - 1, y2 - 1, BODY)
        g.fill(x1 + 1, y1 + 1, x2 - 1, y1 + 4 + HEADER_HEIGHT, HEADER)
        g.fill(x1 + 1, y1 + 4 + HEADER_HEIGHT, x2 - 1, y1 + 5 + HEADER_HEIGHT, HEADER_LINE)
        accentMark(g, x1 + 4, y1 + 7, HEADER_HEIGHT - 6)
    }

    /** Whole-screen editors: the frame fills the window (밝은 화면은 흰 바탕 + 몬스터볼 문양 위에 제목 띠). */
    fun screen(g: GuiGraphics, width: Int, height: Int) {
        if (!light) { frame(g, 0, 0, width, height); return }
        LightTheme.screen(g, width, height)
        if (LightTheme.compact) return LightTheme.banner(g, 2, 2, width - 4, HEADER_HEIGHT + 1)
        g.fill(0, 3, width, 4 + HEADER_HEIGHT, LightTheme.ACCENT_PALE)
        g.fill(0, 4 + HEADER_HEIGHT, width, 5 + HEADER_HEIGHT, LightTheme.ACCENT_SOFT)
        accentMark(g, 4, 7, HEADER_HEIGHT - 6)
    }

    /** Whole-screen editor with a left list panel and a right detail panel split at [splitX]. */
    fun split(g: GuiGraphics, width: Int, height: Int, splitX: Int, top: Int = HEADER_HEIGHT + 3) {
        screen(g, width, height)
        if (LightTheme.compact && light) return LightTheme.tile(g, 3, top, splitX - 4, height - top - 3)
        g.fill(3, top, splitX - 1, height - 3, PANEL)
        g.fill(splitX + 1, top, width - 3, height - 3, PANEL_LIGHT)
    }

    /** A darker sub-area (detail panes, lists). */
    fun inset(g: GuiGraphics, x1: Int, y1: Int, x2: Int, y2: Int) {
        if (LightTheme.compact && light) return LightTheme.tile(g, x1, y1, x2 - x1, y2 - y1)
        g.fill(x1, y1, x2, y2, INSET)
        g.fill(x1, y1, x2, y1 + 1, EDGE)
    }

    /** A lighter card inside a panel. */
    fun card(g: GuiGraphics, x1: Int, y1: Int, x2: Int, y2: Int) = if (LightTheme.compact && light)
        LightTheme.tile(g, x1, y1, x2 - x1, y2 - y1) else g.fill(x1, y1, x2, y2, CARD)

    /** The small green bar placed before titles. */
    fun accentMark(g: GuiGraphics, x: Int, y: Int, h: Int) = g.fill(x, y, x + 2, y + h, ACCENT)

    @JvmStatic fun button(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, active: Boolean, hovered: Boolean, focused: Boolean) =
        button(g, x, y, w, h, active, hovered, focused, "")

    @JvmStatic fun button(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, active: Boolean, hovered: Boolean, focused: Boolean, label: String) {
        if (light) { LightTheme.vanillaButton(g, x, y, w, h, active, hovered || focused, label); return }
        if (active && label in DANGER_LABELS) {
            g.fill(x, y, x + w, y + h, DANGER_EDGE)
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, if (hovered) DANGER_HOVER else DANGER)
            return
        }
        val color = if (!active) BUTTON_OFF else if (hovered) BUTTON_HOVER else BUTTON
        g.fill(x, y, x + w, y + h, color)
        if (active) g.fill(x, y, x + w, y + 1, 0x18FFFFFF)
        g.fill(x, y + h - 1, x + w, y + h, 0x50000000)
        if ((focused || hovered) && active) g.fill(x, y + h - 1, x + w, y + h, ACCENT)
    }

    @JvmStatic fun field(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, focused: Boolean, label: String) {
        if (LightTheme.active()) { LightTheme.field(g, x, y, w, h, focused, label); return }
        g.fill(x, y, x + w, y + h, FIELD)
        outline(g, x, y, w, h, if (focused) ACCENT else FIELD_EDGE)
    }

    private fun outline(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, color: Int) {
        g.fill(x, y, x + w, y + 1, color); g.fill(x, y + h - 1, x + w, y + h, color)
        g.fill(x, y, x + 1, y + h, color); g.fill(x + w - 1, y, x + w, y + h, color)
    }
}
