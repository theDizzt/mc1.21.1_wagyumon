package com.wagyumon.client.editor

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.editor.BlockForm
import com.wagyumon.feature.editor.BlockFormPayload
import com.wagyumon.feature.editor.BlockFormSubmit
import com.wagyumon.feature.editor.BlockFormSubmitPayload
import com.wagyumon.feature.editor.BlockForms
import com.wagyumon.feature.editor.FormField
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW

/**
 * Edit form for pole signs, sign boards and statues. The server sends the fields with their current
 * values; [저장] sends every value back and the server answers with the refreshed form (or an error).
 * All fields sit in one list that scrolls with the mouse wheel or the scrollbar; Tab scrolls to the focused field.
 */
class BlockFormScreen(private var form: BlockForm) : Screen(Component.literal(form.title)), ThemedEditor {
    private val values = linkedMapOf<String, String>()
    private var scroll = 0
    private var maxScroll = 0
    private var dragging = false
    private var waiting = false
    private var waitTicks = 0
    /** A field with `refresh` changed in the picker: ask the server for the new form once back on this screen. */
    private var refreshPending = false
    private var left = 0; private var top = 0; private var w = 0; private var h = 0
    private var viewTop = 0; private var viewBottom = 0
    private class Label(val text: String, val x: Int, val y: Int, val width: Int, val header: Boolean)
    private val labels = mutableListOf<Label>()
    /** Widgets of the scrolling list with their unscrolled y. */
    private val scrolled = mutableListOf<Pair<AbstractWidget, Int>>()

    init { reset() }
    private fun reset() { values.clear(); form.fields.filter { it.type != "header" }.forEach { values[it.key] = it.value } }
    private fun same(other: BlockForm) = other.kind == form.kind && other.dimension == form.dimension &&
        other.x == form.x && other.y == form.y && other.z == form.z

    /** A newer form for the same block: keep the scroll position, take the server's values. */
    fun accept(next: BlockForm) {
        val keep = same(next)
        form = next; waiting = false; reset()
        if (!keep) scroll = 0
        rebuildWidgets()
    }
    private fun changed() = form.fields.any { it.type != "header" && values[it.key] != it.value }

    override fun init() {
        labels.clear(); scrolled.clear()
        w = minOf(width - 16, 560).coerceAtLeast(240)
        h = minOf(height - 16, 420).coerceAtLeast(180)
        left = (width - w) / 2; top = (height - h) / 2
        viewTop = top + 22; viewBottom = top + h - 42
        val columns = if (w >= 420) 2 else 1
        val gap = 10
        val cellW = (w - 24 - gap * (columns - 1)) / columns
        var y = 0; var column = 0
        form.fields.forEach { field ->
            if (field.type == "header") {
                if (column != 0) { column = 0; y += ROW }
                labels += Label(field.label, left + 8, y + 4, w - 24, true)
                y += HEADER_ROW
                return@forEach
            }
            val x = left + 8 + column * (cellW + gap)
            labels += Label(field.label, x, y, cellW, false)
            widget(field, x, y + 10, cellW)
            if (++column == columns) { column = 0; y += ROW }
        }
        if (column != 0) y += ROW
        maxScroll = (y - (viewBottom - viewTop)).coerceAtLeast(0)
        scroll = scroll.coerceIn(0, maxScroll)
        place()

        val by = top + h - 24
        var bx = left + 8
        fun button(label: String, width: Int, active: Boolean = true, action: () -> Unit) =
            addRenderableWidget(Button.builder(Component.literal(label)) { action() }.bounds(bx, by, width, 18).build())
                .also { it.active = active && !waiting; bx += width + 4 }
        form.actions.forEach { (id, label) -> button(label, font.width(label) + 14) { send(id) } }
        bx = left + w - 8 - (56 * 3 + 8)
        button("되돌리기", 56, changed()) { reset(); rebuildWidgets() }
        button("§a저장", 56) { send("") }.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Ctrl+S")))
        button("닫기", 56) { onClose() }
    }

    /** Moves the list widgets to the scroll position; ones not fully inside the view are hidden. */
    private fun place() {
        scrolled.forEach { (widget, baseY) ->
            widget.y = viewTop + baseY - scroll
            widget.visible = widget.y >= viewTop && widget.y + widget.height <= viewBottom
        }
    }
    private fun scrollTo(value: Int) { scroll = value.coerceIn(0, maxScroll); place() }

    private fun <T : AbstractWidget> listed(widget: T, baseY: Int): T {
        addRenderableWidget(widget); scrolled += widget to baseY; return widget
    }

    private fun widget(field: FormField, x: Int, y: Int, cellW: Int) {
        val current = values[field.key] ?: ""
        fun changedTo(value: String) {
            values[field.key] = value
            if (field.refresh && value != field.value) send("") else rebuildWidgets()
        }
        when (field.type) {
            "toggle" -> {
                val on = current == "true"
                listed(Button.builder(Component.literal(if (on) "§a켜짐" else "꺼짐")) { changedTo((!on).toString()) }
                    .bounds(x, 0, cellW, 18).build(), y)
            }
            "choice" -> {
                val options = field.options.filter { it.size == 2 }
                val index = options.indexOfFirst { it[0] == current }
                val label = options.getOrNull(index)?.get(1) ?: current
                if (options.size > 4) {
                    // Long lists (sign designs, fonts) open the searchable picker.
                    listed(Button.builder(Component.literal("$label ▾")) {
                        minecraft?.setScreen(OptionPickerScreen(this, Component.literal(field.label),
                            options.map { Option(it[0], it[1]) }, current) { picked ->
                            values[field.key] = picked
                            if (field.refresh && picked != field.value) refreshPending = true
                        })
                    }.bounds(x, 0, cellW, 18).build(), y)
                } else {
                    listed(Button.builder(Component.literal("$label  ⇆")) {
                        if (options.isNotEmpty()) changedTo(options[(index + 1).mod(options.size)][0])
                    }.bounds(x, 0, cellW, 18).build(), y)
                }
            }
            "species" -> {
                val id = if (current.contains(':')) current else "cobblemon:$current"
                val name = runCatching { EditorOptions.speciesName(id) }.getOrDefault(current)
                listed(Button.builder(Component.literal("$name ($current) ▾")) {
                    val all = PokemonSpecies.species.map { Option(it.resourceIdentifier.path, it.translatedName.string) }.sortedBy { it.label }
                    minecraft?.setScreen(OptionPickerScreen(this, Component.literal(field.label), all, current.removePrefix("cobblemon:")) { picked ->
                        values[field.key] = picked
                    })
                }.bounds(x, 0, cellW, 18).build(), y)
            }
            else -> {
                val box = EditBox(font, x + 1, 0, cellW - 2, 18, Component.literal(field.label))
                box.setMaxLength(when {
                    field.maxLength > 0 -> field.maxLength
                    field.key == "banners" -> 4096
                    else -> 160
                })
                box.value = current
                if (field.hint.isNotEmpty()) box.setHint(Component.literal("§7" + field.hint))
                box.setResponder { values[field.key] = it }
                if (field.type == "number") box.setFilter { it.isEmpty() || it.matches(Regex("-?[0-9]*\\.?[0-9]*")) }
                listed(box, y)
            }
        }
    }

    private fun send(action: String) {
        if (waiting) return
        val request = BlockFormSubmit(form.kind, form.dimension, form.x, form.y, form.z, LinkedHashMap(values), action)
        if (WagyumonClientNetwork.send(BlockFormSubmitPayload(BlockForms.gson.toJson(request)))) {
            waiting = true; waitTicks = 0; rebuildWidgets()
        }
    }

    override fun tick() {
        if (refreshPending && !waiting) { refreshPending = false; send("") }
        if (waiting && ++waitTicks > 100) { waiting = false; form = form.copy(message = "서버 응답이 없습니다. 다시 시도하세요.", ok = false); rebuildWidgets() }
    }

    /** Keyboard focus moved (Tab): bring the field into view. */
    override fun setFocused(listener: GuiEventListener?) {
        super.setFocused(listener)
        val entry = scrolled.firstOrNull { it.first === listener } ?: return
        val y = viewTop + entry.second - scroll
        if (y < viewTop + 10) scrollTo(entry.second - 10)
        else if (y + 18 > viewBottom) scrollTo(entry.second + 18 - (viewBottom - viewTop))
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        if (maxScroll > 0 && mouseX >= left && mouseX <= left + w && mouseY >= viewTop && mouseY <= viewBottom && verticalAmount != 0.0) {
            scrollTo(scroll - (verticalAmount * 24).toInt()); return true
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
    }

    private val barX get() = left + w - 9
    private fun dragTo(mouseY: Double) {
        val track = viewBottom - viewTop
        val thumb = thumbHeight()
        scrollTo(((mouseY - viewTop - thumb / 2.0) / (track - thumb).coerceAtLeast(1) * maxScroll).toInt())
    }
    private fun thumbHeight(): Int {
        val track = viewBottom - viewTop
        return (track * track / (track + maxScroll).toDouble()).toInt().coerceIn(16, track)
    }
    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (button == 0 && maxScroll > 0 && mouseX >= barX - 2 && mouseX <= barX + 6 && mouseY >= viewTop && mouseY <= viewBottom) {
            dragging = true; dragTo(mouseY); return true
        }
        return super.mouseClicked(mouseX, mouseY, button)
    }
    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
        if (dragging) { dragTo(mouseY); return true }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY)
    }
    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        dragging = false
        return super.mouseReleased(mouseX, mouseY, button)
    }
    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (keyCode == GLFW.GLFW_KEY_S && hasControlDown()) { send(""); return true }
        if (focused !is EditBox) when (keyCode) {
            GLFW.GLFW_KEY_PAGE_DOWN -> { scrollTo(scroll + (viewBottom - viewTop) - 20); return true }
            GLFW.GLFW_KEY_PAGE_UP -> { scrollTo(scroll - (viewBottom - viewTop) + 20); return true }
            GLFW.GLFW_KEY_HOME -> { scrollTo(0); return true }
            GLFW.GLFW_KEY_END -> { scrollTo(maxScroll); return true }
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    override fun isPauseScreen() = false
    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        EditorTheme.frame(g, left - 4, top - 4, left + w + 4, top + h + 4)
        EditorTheme.inset(g, left + 2, viewTop - 3, left + w - 2, viewBottom + 2)
    }
    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawString(font, font.plainSubstrByWidth("${form.title} · ${form.x}, ${form.y}, ${form.z}", w - 16), left + 8, top + 5, 0xFFFFFF, false)
        g.enableScissor(left, viewTop, left + w, viewBottom)
        labels.forEach { label ->
            val y = viewTop + label.y - scroll
            if (y + 10 < viewTop || y > viewBottom) return@forEach
            if (label.header) {
                g.drawString(font, font.plainSubstrByWidth(label.text, label.width), label.x, y, 0xFFF3B0, false)
                g.fill(label.x, y + 11, label.x + label.width, y + 12, 0x80EFFFFF.toInt())
            } else g.drawString(font, font.plainSubstrByWidth(label.text, label.width), label.x, y, 0xEFFFFF)
        }
        g.disableScissor()
        if (maxScroll > 0) {
            val track = viewBottom - viewTop
            val thumb = thumbHeight()
            val thumbY = viewTop + ((track - thumb) * scroll / maxScroll.toDouble()).toInt()
            g.fill(barX, viewTop, barX + 4, viewBottom, 0x60103040)
            g.fill(barX, thumbY, barX + 4, thumbY + thumb, if (dragging) 0xFFFFFFFF.toInt() else 0xFFBFEFF5.toInt())
            // Fade hints that more fields are above/below.
            if (scroll > 0) g.fillGradient(left + 2, viewTop, left + w - 12, viewTop + 6, 0x60000000, 0x00000000)
            if (scroll < maxScroll) g.fillGradient(left + 2, viewBottom - 6, left + w - 12, viewBottom, 0x00000000, 0x60000000)
        }
        val status = when {
            waiting -> "§7저장 중..."
            changed() -> "§6● 저장하지 않은 변경"
            form.message.isNotEmpty() -> (if (form.ok) "§a" else "§c") + form.message
            maxScroll > 0 -> "§7휠·스크롤바로 아래 항목을 볼 수 있습니다."
            else -> ""
        }
        g.drawString(font, font.plainSubstrByWidth(status, w - 16), left + 8, top + h - 36, 0xFFFFFF)
    }

    companion object {
        private const val ROW = 34
        private const val HEADER_ROW = 18
        fun register() {
            WagyumonClientNetwork.receive(BlockFormPayload.TYPE) { payload, client ->
                if (client.player == null) return@receive
                val form = BlockForms.gson.fromJson(payload.json, BlockForm::class.java) ?: return@receive
                val current = client.screen
                if (current is BlockFormScreen) current.accept(form)
                else if (current is OptionPickerScreen) Unit // the picker returns to the form, which already exists
                else client.setScreen(BlockFormScreen(form))
            }
        }
    }
}
