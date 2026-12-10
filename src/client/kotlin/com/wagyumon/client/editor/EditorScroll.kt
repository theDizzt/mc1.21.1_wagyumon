package com.wagyumon.client.editor

import net.minecraft.client.gui.GuiGraphics

/**
 * Vertical scrolling for editor screens that rebuild their widgets on every change.
 *
 * Call [begin] before laying out, then reserve each row with [row] in content order: it returns the row's screen y
 * when the whole row fits in the viewport (add its widgets there) or null (skip them). After layout call [finish];
 * when it returns true the offset was clamped and the layout must be rebuilt once more.
 */
class EditorScroll(private val step: Int = 20) {
    var x = 0; private set
    var top = 0; private set
    var width = 0; private set
    var bottom = 0; private set
    var offset = 0; private set
    private var contentHeight = 0
    private var cursor = 0

    fun begin(x: Int, top: Int, width: Int, bottom: Int) {
        this.x = x; this.top = top; this.width = width; this.bottom = maxOf(bottom, top + 1)
        cursor = 0
    }

    /** Reserve [height] px plus [gap] below it. Returns the screen y if the whole row is visible. */
    fun row(height: Int, gap: Int = 4): Int? {
        val y = top + cursor - offset
        cursor += height + gap
        return if (y >= top && y + height <= bottom) y else null
    }

    fun space(height: Int) { cursor += height }

    fun finish(): Boolean {
        contentHeight = cursor
        val max = maxOffset()
        if (offset > max) { offset = max; return true }
        return false
    }

    fun maxOffset() = (contentHeight - (bottom - top)).coerceAtLeast(0)

    /** Viewport plus the scrollbar strip on the right. */
    fun contains(mouseX: Double, mouseY: Double) = mouseX >= x && mouseX < x + width + 8 && mouseY >= top && mouseY < bottom

    /** Wheel input (positive = up). True when the offset moved. */
    fun scroll(amount: Double): Boolean {
        val next = (offset - (amount * step).toInt()).coerceIn(0, maxOffset())
        if (next == offset) return false
        offset = next
        return true
    }

    fun reset() { offset = 0 }

    fun renderBar(g: GuiGraphics) {
        val max = maxOffset()
        if (max <= 0) return
        val h = bottom - top
        val bar = (h.toLong() * h / contentHeight).toInt().coerceIn(12, h)
        val y = top + ((h - bar).toLong() * offset / max).toInt()
        val bx = x + width + 3
        if (LightTheme.active()) { LightTheme.scrollBar(g, bx, top, bottom, y, bar); return }
        g.fill(bx, top, bx + 3, bottom, 0x40000000)
        g.fill(bx, y, bx + 3, y + bar, EditorTheme.ACCENT)
    }
}
