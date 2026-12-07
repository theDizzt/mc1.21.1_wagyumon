package com.wagyumon.client.editor

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics

/** Marks a screen that uses the device-style editor theme (also restyles its vanilla buttons and text boxes). */
interface ThemedEditor

/**
 * The editor look shared with the town map: a dark handheld-device bezel around a teal screen with a
 * darker title bar. Buttons and text boxes inside a [ThemedEditor] are recoloured by
 * EditorButtonThemeMixin / EditorEditBoxThemeMixin.
 */
object EditorTheme {
    private const val BEZEL_EDGE = 0xFF1C1F24.toInt()
    private const val BEZEL = 0xFF3A3F47.toInt()
    private const val BEZEL_LIGHT = 0xFF5D646E.toInt()
    const val BODY = 0xFF3C9FB4.toInt()
    const val HEADER = 0xFF2B7F98.toInt()
    private const val HEADER_LINE = 0xFF8BE6EA.toInt()
    const val INSET = 0x601A4F60
    const val HEADER_HEIGHT = 17

    private const val BUTTON = 0xFF2B7F98.toInt()
    private const val BUTTON_HOVER = 0xFF1D6780.toInt()
    private const val BUTTON_OFF = 0xFF5AA9BA.toInt()
    private const val FIELD = 0xFF173F4C.toInt()
    private const val FIELD_EDGE = 0xFF5FC3D3.toInt()
    private const val FIELD_FOCUS = 0xFFE8FDFF.toInt()

    @JvmStatic fun active(): Boolean = Minecraft.getInstance().screen is ThemedEditor

    /** Bezel drawn on the outer 4 px of the rectangle; teal body and title bar inside it. */
    fun frame(g: GuiGraphics, x1: Int, y1: Int, x2: Int, y2: Int) {
        g.fill(x1, y1, x2, y2, BEZEL_EDGE)
        g.fill(x1 + 1, y1 + 1, x2 - 1, y2 - 1, BEZEL)
        g.fill(x1 + 1, y1 + 1, x2 - 1, y1 + 2, BEZEL_LIGHT)
        g.fill(x1 + 1, y1 + 1, x1 + 2, y2 - 1, BEZEL_LIGHT)
        // Grip marks on both sides, like the town map device.
        val mid = (y1 + y2) / 2
        if (y2 - y1 > 80) for (i in -2..2) {
            g.fill(x1 + 1, mid + i * 4, x1 + 3, mid + i * 4 + 2, BEZEL_EDGE)
            g.fill(x2 - 3, mid + i * 4, x2 - 1, mid + i * 4 + 2, BEZEL_EDGE)
        }
        g.fill(x1 + 3, y1 + 3, x2 - 3, y2 - 3, BEZEL_EDGE)
        g.fill(x1 + 4, y1 + 4, x2 - 4, y2 - 4, BODY)
        g.fill(x1 + 4, y1 + 4, x2 - 4, y1 + 4 + HEADER_HEIGHT, HEADER)
        g.fill(x1 + 4, y1 + 4 + HEADER_HEIGHT, x2 - 4, y1 + 5 + HEADER_HEIGHT, HEADER_LINE)
    }

    /** Whole-screen editors: the frame fills the window. */
    fun screen(g: GuiGraphics, width: Int, height: Int) = frame(g, 0, 0, width, height)

    /** A darker sub-area (detail panes). */
    fun inset(g: GuiGraphics, x1: Int, y1: Int, x2: Int, y2: Int) = g.fill(x1, y1, x2, y2, INSET)

    @JvmStatic fun button(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, active: Boolean, hovered: Boolean, focused: Boolean) {
        val color = if (!active) BUTTON_OFF else if (hovered) BUTTON_HOVER else BUTTON
        g.fill(x, y, x + w, y + h, color)
        if (active) g.fill(x, y, x + w, y + 1, 0x40FFFFFF)
        g.fill(x, y + h - 1, x + w, y + h, 0x40000000)
        if (focused && active) outline(g, x, y, w, h, FIELD_FOCUS)
    }

    @JvmStatic fun field(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, focused: Boolean) {
        g.fill(x, y, x + w, y + h, FIELD)
        outline(g, x, y, w, h, if (focused) FIELD_FOCUS else FIELD_EDGE)
    }

    private fun outline(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, color: Int) {
        g.fill(x, y, x + w, y + 1, color); g.fill(x, y + h - 1, x + w, y + h, color)
        g.fill(x, y, x + 1, y + h, color); g.fill(x + w - 1, y, x + w, y + h, color)
    }
}
