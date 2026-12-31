package com.wagyumon.client.pokedex

import net.minecraft.client.gui.GuiGraphics
import com.wagyumon.client.editor.LightTheme
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW

internal abstract class CatalogDexScreen<T : Any>(
    private val parent: Screen, heading: String, private val hint: String, protected val entries: List<T>
) : Screen(Component.literal(heading)) {
    protected val ink = 0xFF23374D.toInt()
    protected val muted = 0xFF546B82.toInt()
    protected val blue get() = LightTheme.ACCENT_TEXT
    protected var query = ""
        private set
    private var shown = entries
    private var selected = entries.firstOrNull()
    private var first = 0
    protected var offset = 0
    private var maxOffset = 0
    protected val split get() = width * 43 / 100
    private val rows get() = ((height - 80) / 20).coerceAtLeast(1)
    private val trackHeight get() = rows * 20 - 2
    private val thumbHeight get() = maxOf(9, trackHeight * rows / shown.size.coerceAtLeast(1))
    private var dragAnchor: Double? = null

    protected abstract fun results(): List<T>
    protected abstract fun filters()
    protected abstract fun row(g: GuiGraphics, m: T, y: Int, active: Boolean)
    protected abstract fun detail(g: GuiGraphics, m: T)

    protected fun filter() {
        shown = results()
        first = 0
        select(0)
    }

    private fun select(index: Int) {
        selected = shown.getOrNull(index)
        first = first.coerceIn(index - rows + 1, index).coerceAtLeast(0)
        offset = 0
    }

    override fun init() {
        first = first.coerceIn(0, maxOf(0, shown.size - rows))
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 8, 6) { onClose() })
        val search = addRenderableWidget(EditBox(font, 11, 31, width - 214, 16, Component.literal(hint)))
        search.setHint(Component.literal(hint))
        search.value = query
        search.setResponder { query = it; filter() }
        filters()
    }

    protected fun cycle(x: Int, w: Int, label: () -> String, change: () -> Unit) {
        lateinit var button: DexButton
        button = addRenderableWidget(DexButton(x, 30, w, 18, label(), { blue }) {
            change()
            button.label = label()
            filter()
        })
    }

    override fun isPauseScreen() = false
    override fun onClose() { minecraft?.setScreen(parent) }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, dx: Double, dy: Double): Boolean {
        val step = if (dy > 0) -1 else 1
        if (mouseX < split) first = (first + step * 3).coerceIn(0, maxOf(0, shown.size - rows))
        else offset = (offset + step * 22).coerceIn(0, maxOffset)
        return true
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        if (button == 0 && shown.size > rows && mouseX >= split - 8 && mouseX < split + 3 &&
            mouseY >= 56 && mouseY < 56 + trackHeight) {
            val top = 56 + (trackHeight - thumbHeight) * first / (shown.size - rows)
            dragAnchor = if (mouseY >= top && mouseY < top + thumbHeight) mouseY - top else thumbHeight / 2.0
            scrollTo(mouseY)
            return true
        }
        val row = (mouseY.toInt() - 56) / 20
        if (button == 0 && mouseX >= 8 && mouseX < split - 4 && mouseY >= 56 &&
            row in 0 until rows && first + row in shown.indices) {
            setFocused(null)
            select(first + row)
            return true
        }
        return false
    }

    private fun scrollTo(y: Double) {
        val fraction = (y - 56 - (dragAnchor ?: return)) / (trackHeight - thumbHeight).coerceAtLeast(1)
        first = (fraction.coerceIn(0.0, 1.0) * maxOf(0, shown.size - rows) + .5).toInt()
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
        if (dragAnchor == null) return super.mouseDragged(mouseX, mouseY, button, dragX, dragY)
        scrollTo(mouseY)
        return true
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        dragAnchor = null
        return super.mouseReleased(mouseX, mouseY, button)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        val step = when (keyCode) {
            GLFW.GLFW_KEY_UP -> -1
            GLFW.GLFW_KEY_DOWN -> 1
            GLFW.GLFW_KEY_PAGE_UP -> -rows
            GLFW.GLFW_KEY_PAGE_DOWN -> rows
            else -> return super.keyPressed(keyCode, scanCode, modifiers)
        }
        if (shown.isNotEmpty()) select((shown.indexOfFirst { it == selected } + step).coerceIn(shown.indices))
        return true
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        g.fillGradient(0, 0, width, height, LightTheme.ACCENT_PALE, LightTheme.ACCENT_SOFT)
    }

    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.render(g, mx, my, delta)
        DexDraw.scaled(g, font, DexDraw.bold(title.string), 10f, 8f, 1.45f, ink)
        g.drawString(font, "${shown.size} / ${entries.size}", 86, 10, muted, false)
        if (shown.isEmpty()) {
            g.drawCenteredString(font, Component.literal("일치하는 항목이 없습니다. 검색어나 필터를 바꿔 보세요."), width / 2, height / 2, muted)
            return
        }
        for (i in 0 until rows) {
            val m = shown.getOrNull(first + i) ?: break
            val y = 56 + i * 20
            val active = m == selected
            val bg = when {
                active -> blue
                mx in 8 until split - 4 && my in y until y + 20 -> LightTheme.ACCENT_BORDER
                else -> -1
            }
            DexDraw.roundRect(g, 8, y, split - 14, 18, bg, 4f)
            row(g, m, y, active)
        }
        if (shown.size > rows) {
            val top = 56 + (trackHeight - thumbHeight) * first / (shown.size - rows)
            DexDraw.pill(g, split - 5, top, 3, thumbHeight, blue)
        }
        g.drawString(font, "${first + 1} – ${minOf(first + rows, shown.size)} / ${shown.size}", 12, height - 16, muted, false)
        selected?.let { detail(g, it) }
    }

    protected fun finishScroll(g: GuiGraphics, x: Int, w: Int, top: Int, end: Int, accent: Int) {
        g.disableScissor()
        val bottom = height - 15
        maxOffset = maxOf(0, end + offset - bottom)
        offset = offset.coerceAtMost(maxOffset)
        if (maxOffset > 0) {
            val track = bottom - top
            val thumb = maxOf(8, track * track / (track + maxOffset))
            DexDraw.pill(g, x + w - 6, top + (track - thumb) * offset / maxOffset, 3, thumb, accent)
        }
    }
}
