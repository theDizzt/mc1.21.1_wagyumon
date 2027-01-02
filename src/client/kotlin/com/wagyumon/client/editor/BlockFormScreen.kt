package com.wagyumon.client.editor

import com.wagyumon.feature.signboard.SignBoardData
import com.wagyumon.feature.station.StationLine

import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.components.Tooltip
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
class BlockFormScreen(private var form: BlockForm) : Screen(Component.literal(form.title)), com.wagyumon.client.editor.WidgetEditor {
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
    private class Label(val text: String, val x: Int, val y: Int, val width: Int, val header: Boolean, val field: FormField? = null)
    private var side = 0
    private var selectedSection: Int? = null
    private val sections = mutableListOf<Pair<Button, Int>>()
    private lateinit var undo: Button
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
        if (!keep) { scroll = 0; selectedSection = null }
        rebuildWidgets()
    }
    private fun changed() = form.fields.any { it.type != "header" && values[it.key] != it.value }

    override fun init() {
        labels.clear(); scrolled.clear(); sections.clear(); dragging = false
        w = minOf(width - 16, 860).coerceAtLeast(240)
        h = minOf(height - 16, 560).coerceAtLeast(180)
        left = (width - w) / 2; top = (height - h) / 2
        viewTop = top + 29; viewBottom = top + h - 48
        val fields = if (form.fields.firstOrNull()?.type != "header" && form.fields.any { it.type == "header" })
            listOf(FormField("", "기본 설정", "header", "")) + form.fields else form.fields
        val groups = fields.count { it.type == "header" }
        side = if (groups >= 2) (w / 4).coerceIn(80, 142) else 0
        val available = w - side - 24
        val gap = 12
        val columns = ((available + gap) / (136 + gap)).coerceIn(1, 5)
        val unit = (available + gap) / columns
        var y = 0; var column = 0
        fields.forEach { field ->
            if (field.type == "header") {
                if (column != 0) { column = 0; y += ROW }
                labels += Label(field.label, left + side + 8, y + 4, w - side - 24, true)
                if (side > 0) {
                    val target = y
                    val step = minOf(24, (viewBottom - viewTop) / groups)
                    val name = field.label.substringBefore(" (").substringBefore(" ·")
                    val jump = addRenderableWidget(Button.builder(Component.literal(name)) { scrollTo(target, target) }
                        .bounds(left + 4, viewTop + sections.size * step, side - 10, step - 2).build())
                    jump.setTooltip(Tooltip.create(Component.literal(field.label)))
                    sections += jump to target
                }
                y += HEADER_ROW
                return@forEach
            }
            val preferred = when (field.type) {
                "number", "toggle", "species" -> 100
                "signOffset" -> 150
                "choice" -> field.options.maxOfOrNull { font.width(it.getOrNull(1).orEmpty()) + 18 }?.coerceAtMost(260) ?: 100
                "signLines" -> 320
                else -> if (field.maxLength in 1..16) 120 else 260
            }
            val desired = maxOf(preferred, font.width(field.label) + 16)
            val span = ((desired + gap + unit - 1) / unit).coerceIn(1, columns)
            if (column + span > columns) { column = 0; y += ROW }
            val x = left + side + 8 + column * unit
            val cellW = span * unit - gap
            labels += Label(field.label, x, y, cellW, false, field)
            widget(field, x, y + 13, cellW)
            column += span
            if (column == columns) { column = 0; y += ROW }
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
        bx = left + w - 8 - (56 * 2 + 4)
        undo = button("되돌리기", 56, changed()) { reset(); rebuildWidgets() }
        button("§e저장", 56) { send("") }.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Ctrl+S")))
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(left + w - 6, top + 4) { onClose() }).active = !waiting
    }

    /** Moves the list widgets to the scroll position; ones not fully inside the view are hidden. */
    private fun place() {
        val current = sections.firstOrNull { it.second == selectedSection } ?: sections.lastOrNull { it.second <= scroll + 3 }
        sections.forEach { entry ->
            val button = entry.first
            val name = button.message.string.removePrefix("§e")
            button.message = Component.literal(if (entry === current) "§e$name" else name)
        }
        scrolled.forEach { (widget, baseY) ->
            widget.active = !waiting
            widget.y = viewTop + baseY - scroll
            widget.visible = widget.y >= viewTop && widget.y + widget.height <= viewBottom
        }
    }
    private fun scrollTo(value: Int, section: Int? = null) { selectedSection = section; scroll = value.coerceIn(0, maxScroll); place() }

    private fun <T : AbstractWidget> listed(widget: T, baseY: Int): T {
        addRenderableWidget(widget); scrolled += widget to baseY; return widget
    }

    private fun drawRouteColor(g: GuiGraphics, option: Option, left: Int, top: Int): Int {
        val hex = StationLine.entries.find { it.prefix == option.id }?.hex ?: option.id
        val rgb = hex.removePrefix("#").toIntOrNull(16) ?: return 0
        g.fill(left, top + 1, left + 10, top + 11, rgb or 0xFF000000.toInt())
        return 10
    }

    private fun applyRoutePreset(key: String, prefix: String) {
        val route = StationLine.entries.find { it.prefix == prefix } ?: return
        val index = key.removePrefix("routePreset").toIntOrNull() ?: return
        val entrance = form.kind == "entrance"
        if (entrance) {
            val suffix = if (index == 1) "" else index.toString()
            values["line$suffix"] = route.title
            values["lineEnglish$suffix"] = route.english
        }
        for (i in if (entrance) index..index else 0..2) {
            values["color$i"] = route.hex
            val old = values["number$i"].orEmpty().trim()
            val digits = Regex("[A-Za-z]{0,8}[ -]?([0-9]{1,4})").matchEntire(old)?.groupValues?.get(1)
            if (digits != null) values["number$i"] = route.prefix + digits
        }
    }

    private fun widget(field: FormField, x: Int, y: Int, cellW: Int) {
        val current = values[field.key] ?: ""
        fun changedTo(value: String) {
            values[field.key] = value
            if (field.refresh && value != field.value) send("") else rebuildWidgets()
        }
        when (field.type) {
            "signOffset" -> {
                val box = EditBox(font, x + 24, 0, cellW - 94, 18, Component.literal(field.label))
                box.setMaxLength(16)
                box.value = current
                box.setFilter { it.matches(Regex("-?[0-9]*\\.?[0-9]*")) }
                box.setResponder {
                    values[field.key] = it
                    undo.active = !waiting && changed()
                }
                fun step(direction: Int) {
                    val value = box.value.toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO
                    val next = (value + "0.0625".toBigDecimal() * direction.toBigDecimal())
                        .coerceIn((-1).toBigDecimal(), 1.toBigDecimal())
                    box.value = next.stripTrailingZeros().toPlainString()
                }
                listed(Button.builder(Component.literal("−")) { step(-1) }.bounds(x, 0, 20, 18).build(), y)
                listed(box, y)
                listed(Button.builder(Component.literal("+")) { step(1) }.bounds(x + cellW - 66, 0, 20, 18).build(), y)
                listed(Button.builder(Component.literal("초기화")) { box.value = "0" }
                    .bounds(x + cellW - 42, 0, 42, 18).build(), y)
            }
            "signLines" -> {
                listed(Button.builder(Component.literal("줄·글자 편집 및 미리보기")) {
                    minecraft?.setScreen(SignLineScreen(this, form, values.toMap()) { words, styles ->
                        values["text"] = words
                        values[field.key] = styles
                    })
                }.bounds(x, 0, cellW, 18).build(), y)
            }
            "toggle" -> {
                val on = current == "true"
                listed(Button.builder(Component.literal(if (on) "§a켜짐" else "꺼짐")) { changedTo((!on).toString()) }
                    .bounds(x, 0, cellW, 18).build(), y)
            }
            "choice" -> {
                val options = field.options.filter { it.size == 2 }
                val index = options.indexOfFirst { it[0] == current }
                val label = options.getOrNull(index)?.get(1) ?: current
                if (form.kind == "signboard" && field.key in setOf("font", "image", "design")) {
                    listed(Button.builder(Component.literal("$label ▾")) {
                        minecraft?.setScreen(SignPickerScreen(this, form, values.toMap(), field.key,
                            field.label, options.map { Option(it[0], it[1]) }, current) { picked ->
                            values[field.key] = picked
                            if (field.refresh && picked != field.value) refreshPending = true
                        })
                    }.bounds(x, 0, cellW, 18).build(), y)
                } else if (options.size > 4) {
                    // Long lists (sign designs, fonts) open the searchable picker.
                    listed(Button.builder(Component.literal("$label ▾")) {
                        minecraft?.setScreen(OptionPickerScreen(this, Component.literal(field.label),
                            options.map { Option(it[0], it[1]) }, current,
                            decorate = if (field.key.startsWith("routePreset")) ::drawRouteColor else null) { picked ->
                            values[field.key] = picked
                            if (field.key.startsWith("routePreset")) applyRoutePreset(field.key, picked)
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
                    val all = EditorOptions.species { it.resourceIdentifier.path }
                    minecraft?.setScreen(OptionPickerScreen(this, Component.literal(field.label), all, current.removePrefix("cobblemon:")) { picked ->
                        values[field.key] = picked
                    })
                }.bounds(x, 0, cellW, 18).build(), y)
            }
            else -> {
                val routeColor = (form.kind == "station" || form.kind == "entrance") && field.key.startsWith("color")
                if (routeColor) {
                    listed(Button.builder(Component.literal("색상")) {
                        val palette = StationLine.entries.map { Option(it.hex, it.label) } +
                            UiAccent.entries.map { Option("#%06X".format(it.main and 0xFFFFFF), it.label) }
                        minecraft?.setScreen(OptionPickerScreen(this, Component.literal("노선 색상"), palette,
                            values[field.key].orEmpty(), decorate = ::drawRouteColor) { picked -> values[field.key] = picked })
                    }.bounds(x + cellW - 34, 0, 34, 18).build(), y)
                }
                val box = EditBox(font, x + 1, 0, cellW - (if (routeColor) 39 else 2), 18, Component.literal(field.label))
                box.setMaxLength(when {
                    field.maxLength > 0 -> field.maxLength
                    field.key == "banners" -> 4096
                    else -> 160
                })
                box.value = current
                if (field.hint.isNotEmpty()) box.setHint(Component.literal("§7" + field.hint))
                box.setResponder { text ->
                    if (field.key == "text" && "lineStyles" in values) {
                        val before = values["text"].orEmpty().split("\\n")
                        val after = text.split("\\n")
                        val rows = SignBoardData.decode(values["lineStyles"].orEmpty())
                        if (rows.any { it.charSizes.isNotEmpty() }) {
                            values["lineStyles"] = SignBoardData.encode(rows.mapIndexed { i, row ->
                                if (i in before.indices && i in after.indices) row.retext(before[i], after[i]) else row
                            })
                        }
                    }
                    values[field.key] = text
                    undo.active = !waiting && changed()
                }
                if (field.type == "number") box.setFilter { it.isEmpty() || it.matches(Regex("-?[0-9]*\\.?[0-9]*")) }
                listed(box, y)
            }
        }
    }

    private fun send(action: String) {
        if (waiting) return
        val request = BlockFormSubmit(form.kind, form.dimension, form.x, form.y, form.z, LinkedHashMap(values), action)
        if (WagyumonClientNetwork.send(BlockFormSubmitPayload(BlockForms.gson.toJson(request)))) {
            if (form.kind == "center" && action == "preview") {
                minecraft?.setScreen(null)
                return
            }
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
        if (y < viewTop + 13) scrollTo(entry.second - 13)
        else if (y + 18 > viewBottom) scrollTo(entry.second + 18 - (viewBottom - viewTop))
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        if (maxScroll > 0 && mouseX >= left && mouseX <= left + w && mouseY >= viewTop && mouseY <= viewBottom && verticalAmount != 0.0) {
            scrollTo(scroll - (verticalAmount * ROW).toInt()); return true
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

    override fun onClose() {
        if (waiting) return
        if (!changed()) return super.onClose()
        minecraft?.setScreen(ConfirmScreen({ discard ->
            minecraft?.setScreen(if (discard) null else this)
        }, Component.literal(form.title), Component.literal("저장하지 않은 변경을 버리고 닫을까요?")))
    }

    override fun isPauseScreen() = false
    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        LightTheme.screen(g, width, height)
        LightTheme.banner(g, left, top, w, 23)
        LightTheme.tile(g, left, viewBottom + 3, w, top + h - viewBottom - 3)
        if (side > 0) LightTheme.tile(g, left, viewTop - 4, side, viewBottom - viewTop + 6)
        g.enableScissor(left + side, viewTop, left + w, viewBottom)
        for (label in labels) {
            val y = viewTop + label.y - scroll
            if (y + ROW < viewTop || y >= viewBottom) continue
            val hover = mouseX in label.x until label.x + label.width && mouseY in y until y + 32
            if (label.header) {
                LightTheme.tile(g, label.x - 3, y - 2, label.width + 6, 15, LightTheme.ACCENT_SOFT, LightTheme.ACCENT_PALE)
            } else {
                val tint = LightTheme.optionColor(label.field?.type, label.text)
                LightTheme.tile(g, label.x - 4, y - 2, label.width + 8, 35, if (hover) tint else -1, tint)
            }
        }
        g.disableScissor()
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        LightTheme.accentMark(g, left + 6, top + 6, 11)
        g.drawString(font, font.plainSubstrByWidth("${form.title} · ${form.x}, ${form.y}, ${form.z}", w - 39), left + 13, top + 7, LightTheme.TEXT, false)
        var tooltip: String? = null
        g.enableScissor(left + side, viewTop, left + w, viewBottom)
        labels.forEach { label ->
            val y = viewTop + label.y - scroll
            if (y + 10 < viewTop || y > viewBottom) return@forEach
            val field = label.field
            val value = field?.let { values[it.key] }
            val colorField = field?.key?.contains("color", ignoreCase = true) == true && field.type == "text"
            val room = label.width - if (colorField) 24 else 10
            val modified = field != null && value != field.value
            val ink = when {
                modified -> 0xFFB76913.toInt()
                label.header -> LightTheme.ACCENT_TEXT
                else -> LightTheme.TEXT
            }
            if (modified || label.header) g.fill(label.x, y, label.x + 2, y + 10, ink)
            g.drawString(font, font.plainSubstrByWidth(label.text, room), label.x + 5, y + 1, ink, false)
            if (colorField) {
                val hex = value.orEmpty().trim().removePrefix("#")
                val rgb = if (hex.length == 6) hex.toIntOrNull(16) else null
                val right = label.x + label.width
                g.fill(right - 16, y, right, y + 10, if (rgb == null && hex.isNotEmpty()) LightTheme.BAD else LightTheme.TEXT_FAINT)
                g.fill(right - 15, y + 1, right - 1, y + 9, rgb?.or(0xFF000000.toInt()) ?: LightTheme.PANEL)
            }
            if (mouseX in label.x until label.x + label.width && mouseY in y until y + 11 && mouseY in viewTop until viewBottom) {
                tooltip = listOfNotNull(label.text, field?.hint?.takeIf { it.isNotEmpty() }).joinToString("\n")
            }
        }
        g.disableScissor()
        if (maxScroll > 0) {
            val track = viewBottom - viewTop
            val thumb = thumbHeight()
            val thumbY = viewTop + ((track - thumb) * scroll / maxScroll.toDouble()).toInt()
            g.fill(barX, viewTop, barX + 4, viewBottom, LightTheme.TRACK)
            g.fill(barX, thumbY, barX + 4, thumbY + thumb, if (dragging) LightTheme.ACCENT_TEXT else LightTheme.ACCENT)
            // Fade hints that more fields are above/below.
            if (scroll > 0) g.fillGradient(left + side + 2, viewTop, left + w - 12, viewTop + 6, 0x18000000, 0x00000000)
            if (scroll < maxScroll) g.fillGradient(left + side + 2, viewBottom - 6, left + w - 12, viewBottom, 0x00000000, 0x18000000)
        }
        val (status, color) = when {
            waiting -> "저장 중…" to LightTheme.TEXT_DIM
            !form.ok && form.message.isNotEmpty() -> form.message to LightTheme.BAD
            changed() -> "미저장 변경 · Ctrl+S로 저장" to 0xFFB76913.toInt()
            form.message.isNotEmpty() -> form.message to LightTheme.GOOD
            maxScroll > 0 -> "휠 또는 스크롤바로 이동 · Ctrl+S로 저장" to LightTheme.TEXT_DIM
            else -> "Ctrl+S로 저장" to LightTheme.TEXT_DIM
        }
        g.drawString(font, font.plainSubstrByWidth(status, w - 16), left + 8, top + h - 39, color, false)
        if (mouseY in top + h - 42 until top + h - 26 && mouseX in left until left + w) tooltip = status
        tooltip?.let { g.renderTooltip(font, font.split(Component.literal(it), minOf(260, w - 24)), mouseX, mouseY) }
    }

    companion object {
        private const val ROW = 38
        private const val HEADER_ROW = 23
        fun register() {
            WagyumonClientNetwork.receive(com.wagyumon.feature.signboard.SignPreview.TYPE) { packet, client ->
                (client.screen as? SignLineScreen)?.accept(packet)
                (client.screen as? SignPickerScreen)?.accept(packet)
            }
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
