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
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * Edit form for pole signs, sign boards and statues. The server sends the fields with their current
 * values; [저장] sends every value back and the server answers with the refreshed form (or an error).
 */
class BlockFormScreen(private var form: BlockForm) : Screen(Component.literal(form.title)), ThemedEditor {
    private val values = linkedMapOf<String, String>()
    private var page = 0
    private var waiting = false
    private var waitTicks = 0
    private var left = 0; private var top = 0; private var w = 0; private var h = 0
    private val labels = mutableListOf<Triple<String, Int, Int>>()

    init { reset() }
    private fun reset() { values.clear(); form.fields.forEach { values[it.key] = it.value } }
    private fun same(other: BlockForm) = other.kind == form.kind && other.dimension == form.dimension &&
        other.x == form.x && other.y == form.y && other.z == form.z

    /** A newer form for the same block: keep the page, take the server's values. */
    fun accept(next: BlockForm) {
        val keepPage = same(next)
        form = next; waiting = false; reset()
        if (!keepPage) page = 0
        rebuildWidgets()
    }
    private fun changed() = form.fields.any { values[it.key] != it.value }

    override fun init() {
        labels.clear()
        w = minOf(width - 16, 560).coerceAtLeast(240)
        h = minOf(height - 16, 320).coerceAtLeast(180)
        left = (width - w) / 2; top = (height - h) / 2
        val columns = if (w >= 420) 2 else 1
        val gap = 10
        val cellW = (w - 16 - gap * (columns - 1)) / columns
        val rowH = 34
        val areaTop = top + 26
        val rows = ((h - 26 - 50) / rowH).coerceAtLeast(1)
        val perPage = rows * columns
        val pages = ((form.fields.size + perPage - 1) / perPage).coerceAtLeast(1)
        page = page.coerceIn(0, pages - 1)
        form.fields.drop(page * perPage).take(perPage).forEachIndexed { i, field ->
            val x = left + 8 + (i / rows) * (cellW + gap)
            val y = areaTop + (i % rows) * rowH
            labels += Triple(field.label, x, y)
            widget(field, x, y + 10, cellW)
        }
        val by = top + h - 24
        var bx = left + 8
        fun button(label: String, width: Int, active: Boolean = true, action: () -> Unit) =
            addRenderableWidget(Button.builder(Component.literal(label)) { action() }.bounds(bx, by, width, 18).build())
                .also { it.active = active && !waiting; bx += width + 4 }
        if (pages > 1) {
            button("◀", 20, page > 0) { page--; rebuildWidgets() }
            button("${page + 1}/$pages", 34, false) {}
            button("▶", 20, page < pages - 1) { page++; rebuildWidgets() }
        }
        form.actions.forEach { (id, label) -> button(label, font.width(label) + 14) { send(id) } }
        bx = left + w - 8 - (56 * 3 + 8)
        button("되돌리기", 56, changed()) { reset(); rebuildWidgets() }
        button("§a저장", 56) { send("") }
        button("닫기", 56) { onClose() }
    }

    private fun widget(field: FormField, x: Int, y: Int, cellW: Int) {
        val current = values[field.key] ?: ""
        when (field.type) {
            "toggle" -> {
                val on = current == "true"
                addRenderableWidget(Button.builder(Component.literal(if (on) "§a켜짐" else "꺼짐")) {
                    values[field.key] = (!on).toString(); rebuildWidgets()
                }.bounds(x, y, cellW, 18).build())
            }
            "choice" -> {
                val options = field.options.filter { it.size == 2 }
                val index = options.indexOfFirst { it[0] == current }
                val label = options.getOrNull(index)?.get(1) ?: current
                if (options.size > 4) {
                    // Long lists (sign designs) open the searchable picker.
                    addRenderableWidget(Button.builder(Component.literal("$label ▾")) {
                        minecraft?.setScreen(OptionPickerScreen(this, Component.literal(field.label),
                            options.map { Option(it[0], it[1]) }, current) { picked -> values[field.key] = picked })
                    }.bounds(x, y, cellW, 18).build())
                } else {
                    addRenderableWidget(Button.builder(Component.literal("$label  ⇆")) {
                        if (options.isNotEmpty()) values[field.key] = options[(index + 1).mod(options.size)][0]
                        rebuildWidgets()
                    }.bounds(x, y, cellW, 18).build())
                }
            }
            "species" -> {
                val id = if (current.contains(':')) current else "cobblemon:$current"
                val name = runCatching { EditorOptions.speciesName(id) }.getOrDefault(current)
                addRenderableWidget(Button.builder(Component.literal("$name ($current) ▾")) {
                    val all = PokemonSpecies.species.map { Option(it.resourceIdentifier.path, it.translatedName.string) }.sortedBy { it.label }
                    minecraft?.setScreen(OptionPickerScreen(this, Component.literal(field.label), all, current.removePrefix("cobblemon:")) { picked ->
                        values[field.key] = picked
                    })
                }.bounds(x, y, cellW, 18).build())
            }
            else -> {
                val box = EditBox(font, x + 1, y, cellW - 2, 18, Component.literal(field.label))
                box.setMaxLength(if (field.key == "banners") 4096 else 160)
                box.value = current
                if (field.hint.isNotEmpty()) box.setHint(Component.literal("§7" + field.hint))
                box.setResponder { values[field.key] = it }
                if (field.type == "number") box.setFilter { it.isEmpty() || it.matches(Regex("-?[0-9]*\\.?[0-9]*")) }
                addRenderableWidget(box)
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
        if (waiting && ++waitTicks > 100) { waiting = false; form = form.copy(message = "서버 응답이 없습니다. 다시 시도하세요.", ok = false); rebuildWidgets() }
    }
    override fun isPauseScreen() = false
    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        EditorTheme.frame(g, left - 4, top - 4, left + w + 4, top + h + 4)
    }
    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawString(font, font.plainSubstrByWidth("${form.title} · ${form.x}, ${form.y}, ${form.z}", w - 16), left + 8, top + 5, 0xFFFFFF, false)
        labels.forEach { (text, x, y) -> g.drawString(font, font.plainSubstrByWidth(text, w / 2), x, y, 0xEFFFFF) }
        val status = when {
            waiting -> "§7저장 중..."
            changed() -> "§6● 저장하지 않은 변경"
            form.message.isNotEmpty() -> (if (form.ok) "§a" else "§c") + form.message
            else -> ""
        }
        g.drawString(font, font.plainSubstrByWidth(status, w - 16), left + 8, top + h - 38, 0xFFFFFF)
    }

    companion object {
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
