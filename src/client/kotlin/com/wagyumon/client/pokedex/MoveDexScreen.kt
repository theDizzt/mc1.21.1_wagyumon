package com.wagyumon.client.pokedex

import com.cobblemon.mod.common.api.moves.MoveTemplate
import com.cobblemon.mod.common.api.moves.Moves
import com.wagyumon.client.editor.MoveVisuals
import com.wagyumon.client.tm.matchesTmTags
import com.wagyumon.feature.tm.TechnicalMachines
import com.wagyumon.feature.tm.TmCatalog
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW

internal class MoveDexScreen(private val parent: Screen) : Screen(Component.literal("기술 도감")) {
    private val ink = 0xFF23374D.toInt()
    private val muted = 0xFF546B82.toInt()
    private val blue = 0xFF387BC6.toInt()
    private val categories = listOf("전체 분류", "물리", "특수", "변화")
    private val sorts = listOf("번호순", "이름순", "위력순", "명중순", "PP순", "우선도순")
    private val moves = Moves.all().sortedBy { it.num }
    private val types = moves.map { it.elementalType }.distinctBy { it.name }
    private var query = ""
    private var type = 0
    private var category = 0
    private var sort = 0
    private var shown = moves
    private var selected: MoveTemplate? = moves.firstOrNull()
    private var first = 0
    private var offset = 0
    private var maxOffset = 0
    private val split get() = width * 43 / 100
    private val rows get() = ((height - 80) / 20).coerceAtLeast(1)
    private val trackHeight get() = rows * 20 - 2
    private val thumbHeight get() = maxOf(9, trackHeight * rows / shown.size.coerceAtLeast(1))
    private var dragAnchor: Double? = null
    private var catalog = TechnicalMachines.clientEntries
    private var tags = TechnicalMachines.clientTraits
    private var machines = (catalog ?: TmCatalog.defaults).groupBy { it.move }

    override fun tick() {
        if (catalog !== TechnicalMachines.clientEntries || tags !== TechnicalMachines.clientTraits) {
            catalog = TechnicalMachines.clientEntries
            tags = TechnicalMachines.clientTraits
            machines = (catalog ?: TmCatalog.defaults).groupBy { it.move }
            filter()
        }
    }

    private fun filter() {
        val terms = query.trim().split(' ').filter { it.isNotBlank() }
        val result = moves.filter { m ->
            (type == 0 || m.elementalType.name == types[type - 1].name) &&
                (category == 0 || MoveVisuals.categoryName(m) == categories[category]) &&
                terms.all { term ->
                    when {
                        term.startsWith("#") -> matchesTmTags(tags[m.name], term)
                        term.toIntOrNull() != null -> m.num == term.toInt()
                        else -> m.displayName.string.contains(term, true) || m.name.contains(term, true) ||
                            DexData.typeName(m.elementalType).contains(term) || MoveVisuals.categoryName(m).contains(term) ||
                            machines[m.name].orEmpty().any { it.label().contains(term, true) } ||
                            matchesTmTags(tags[m.name], term)
                    }
                }
        }
        shown = when (sort) {
            1 -> result.sortedBy { it.displayName.string }
            2 -> result.sortedByDescending { it.power }
            3 -> result.sortedByDescending { it.accuracy }
            4 -> result.sortedByDescending { it.pp }
            5 -> result.sortedByDescending { it.priority }
            else -> result
        }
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
        addRenderableWidget(DexButton(width - 80, 6, 70, 16, "포켓몬 도감", { blue }) { onClose() })
        val search = addRenderableWidget(EditBox(font, 11, 31, width - 214, 16, Component.literal("기술 검색")))
        search.setHint(Component.literal("이름·번호·#태그"))
        search.value = query
        search.setResponder { query = it; filter() }
        fun cycle(x: Int, w: Int, label: () -> String, change: () -> Unit) {
            lateinit var button: DexButton
            button = addRenderableWidget(DexButton(x, 30, w, 18, label(), { blue }) {
                change()
                button.label = label()
                filter()
            })
        }
        cycle(width - 197, 58, { if (type == 0) "전체 타입" else DexData.typeName(types[type - 1]) }) {
            type = (type + 1) % (types.size + 1)
        }
        cycle(width - 135, 58, { categories[category] }) { category = (category + 1) % categories.size }
        cycle(width - 73, 63, { sorts[sort] }) { sort = (sort + 1) % sorts.size }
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
        g.fillGradient(0, 0, width, height, 0xFFF6FAFF.toInt(), 0xFFE0EDF9.toInt())
    }

    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.render(g, mx, my, delta)
        DexDraw.scaled(g, font, DexDraw.bold("기술 도감"), 10f, 8f, 1.45f, ink)
        g.drawString(font, "${shown.size} / ${moves.size}", 86, 10, muted, false)
        if (shown.isEmpty()) {
            g.drawCenteredString(font, Component.literal("일치하는 기술이 없습니다. 검색어나 필터를 바꿔 보세요."), width / 2, height / 2, muted)
            return
        }
        for (i in 0 until rows) {
            val m = shown.getOrNull(first + i) ?: break
            val y = 56 + i * 20
            val active = m == selected
            val bg = when {
                active -> blue
                mx in 8 until split - 4 && my in y until y + 20 -> 0xFFD3E6FC.toInt()
                else -> -1
            }
            DexDraw.roundRect(g, 8, y, split - 14, 18, bg, 4f)
            g.drawString(font, m.num.toString().padStart(3, '0'), 12, y + 5, if (active) -1 else muted, false)
            MoveVisuals.typeIcon(g, m, 38, y + 5, true)
            MoveVisuals.categoryIcon(g, m, split - 25, y + 4)
            val name = DexDraw.bold(m.displayName.string)
            DexDraw.scaled(g, font, name, 51f, y + 5f, minOf(1f, (split - 79f) / font.width(name)), if (active) -1 else ink)
        }
        if (shown.size > rows) {
            val top = 56 + (trackHeight - thumbHeight) * first / (shown.size - rows)
            DexDraw.pill(g, split - 5, top, 3, thumbHeight, blue)
        }
        g.drawString(font, "${first + 1} – ${minOf(first + rows, shown.size)} / ${shown.size}", 12, height - 16, muted, false)
        selected?.let { detail(g, it) }
    }

    private fun detail(g: GuiGraphics, m: MoveTemplate) {
        val x = split + 4
        val w = width - x - 8
        val accent = (TmCatalog.types[m.elementalType.name] ?: 0x387BC6) or 0xFF000000.toInt()
        DexDraw.roundRect(g, x, 56, w, height - 64, -1, 7f)
        DexDraw.roundRect(g, x + 4, 60, w - 8, 42, DexDraw.lighten(accent, .78f), 5f)
        MoveVisuals.typeIcon(g, m, x + 12, 71, false)
        val name = DexDraw.bold(m.displayName.string)
        DexDraw.scaled(g, font, name, x + 37f, 66f, minOf(1.45f, (w - 48f) / font.width(name)), ink)
        MoveVisuals.categoryIcon(g, m, x + 37, 85)
        val caption = "${DexData.typeName(m.elementalType)} · ${MoveVisuals.categoryName(m)}"
        g.drawString(font, caption, x + 55, 86, ink, false)

        val stats = listOf("위력" to (m.power.toInt().takeIf { it > 0 }?.toString() ?: "—"),
            "명중" to (m.accuracy.toInt().takeIf { it > 0 }?.toString() ?: "—"),
            "PP" to m.pp.toString(), "우선도" to (if (m.priority > 0) "+${m.priority}" else m.priority.toString()))
        val cell = (w - 12) / 4
        stats.forEachIndexed { i, (label, value) ->
            val center = x + w / 2 + (2 * i - 3) * cell / 2
            val number = DexDraw.bold(value)
            g.drawString(font, label, center - font.width(label) / 2, 110, muted, false)
            g.drawString(font, number, center - font.width(number) / 2, 123, ink, false)
        }
        g.fill(x + 9, 138, x + w - 9, 139, 0xFFE0E8F2.toInt())
        val bottom = height - 15
        g.enableScissor(x + 5, 143, x + w - 5, bottom)
        var y = 146 - offset
        fun paragraph(text: String, color: Int) {
            for (line in font.split(Component.literal(text), w - 24)) {
                g.drawString(font, line, x + 10, y, color, false)
                y += 12
            }
            y += 5
        }
        val tms = machines[m.name].orEmpty()
        val description = m.description.string.takeUnless { it.isBlank() || it.startsWith("cobblemon.move.") }
            ?: tms.firstOrNull()?.description?.takeIf { it.isNotBlank() } ?: "효과 설명이 없습니다."
        paragraph(description, ink)
        tags[m.name]?.lines()?.forEach { paragraph(it, if (it.startsWith("성능")) 0xFF664EA3.toInt() else 0xFF2368A6.toInt()) }
        if (tms.isNotEmpty()) paragraph(tms.joinToString(" · ") { "TM" + it.number.toString().padStart(3, '0') }, muted)
        paragraph(m.name, muted)
        g.disableScissor()
        maxOffset = maxOf(0, y + offset - bottom)
        offset = offset.coerceAtMost(maxOffset)
        if (maxOffset > 0) {
            val track = bottom - 143
            val thumb = maxOf(8, track * track / (track + maxOffset))
            DexDraw.pill(g, x + w - 6, 143 + (track - thumb) * offset / maxOffset, 3, thumb, accent)
        }
    }
}
