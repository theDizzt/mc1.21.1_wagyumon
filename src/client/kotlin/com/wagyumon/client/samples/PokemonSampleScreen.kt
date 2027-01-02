package com.wagyumon.client.samples

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.wagyumon.client.editor.*
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.samples.*
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

/** Edits detached sample documents; never sends the live Pokemon editor's apply packet. */
class PokemonSampleScreen(private val parent: Screen? = null) : Screen(Component.literal("포켓몬 샘플")), com.wagyumon.client.editor.WidgetEditor {
    companion object {
        private var sequence = 0
        fun register() {
            WagyumonClientNetwork.receive(DexSamplePage.TYPE) { page, client ->
                (client.screen as? com.wagyumon.client.pokedex.DexDetailScreen)?.receiveSamples(page)
            }
            WagyumonClientNetwork.receive(SampleViewPayload.TYPE) { payload, client ->
                val view = PokemonSamples.gson.fromJson(payload.json, SampleView::class.java)
                if (view.sequence == 0 && view.result == "open") {
                    val screen = PokemonSampleScreen()
                    screen.receive(view)
                    client.setScreen(screen)
                } else when (val screen = client.screen) {
                    is PokemonSampleScreen -> screen.receive(view)
                    is SamplePicker -> screen.receive(view)
                    else -> Unit
                }
            }
        }
        fun open(parent: Screen) {
            val screen = PokemonSampleScreen(parent)
            Minecraft.getInstance().setScreen(screen)
            screen.request("list")
        }
        fun pick(parent: Screen, onPick: (String) -> Unit) {
            val screen = SamplePicker(parent, onPick)
            Minecraft.getInstance().setScreen(screen)
            screen.fetch()
        }
        fun pickCategory(parent: Screen, current: String, onPick: (String) -> Unit) {
            val screen = SamplePicker(parent, onPick, current)
            Minecraft.getInstance().setScreen(screen)
            screen.fetch()
        }
    }

    /** Fetch on each opening, without refreshing or discarding the trainer's unsaved draft. */
    private class SamplePicker(private val parent: Screen, private val onPick: (String) -> Unit,
                               private val categoryOnly: String? = null) : Screen(Component.literal("파티용 샘플")), com.wagyumon.client.editor.WidgetEditor {
        private var pending = -1
        private var ticks = 0
        private var message = "샘플 목록을 불러오는 중…"
        fun fetch() {
            pending = ++sequence; ticks = 0; message = "샘플 목록을 불러오는 중…"
            if (!WagyumonClientNetwork.send(SampleRequest(pending, "list"))) {
                pending = -1; message = "서버가 샘플 편집기를 지원하지 않습니다."
            }
            rebuildWidgets()
        }
        fun receive(view: SampleView) {
            if (view.sequence != pending) return
            pending = -1
            if (view.result == "error" || view.samples.isEmpty()) {
                message = if (view.result == "error") view.message else "샘플이 없습니다. 돌아가서 샘플 관리로 먼저 만드세요."
                rebuildWidgets(); return
            }
            val counts = view.samples.groupingBy { SampleCategory.key(it.id) }.eachCount()
            val categories = listOf(Option("", "전체 (${view.samples.size})")) + counts.toSortedMap().map { (key, count) ->
                Option(key, "${SampleCategory.label(key)} ($count)")
            }
            if (categoryOnly != null) {
                minecraft!!.setScreen(OptionPickerScreen(parent, Component.literal("샘플 카테고리"), categories,
                    categoryOnly, onPick = onPick))
                return
            }
            minecraft!!.setScreen(object : OptionPickerScreen(parent, Component.literal("파티에 넣을 샘플"),
                view.samples.map { Option(it.id, it.name) }, "", onPick = onPick) {
                private var category = ""
                override fun acceptsOption(option: Option, query: String) =
                    (category.isEmpty() || SampleCategory.key(option.id) == category) &&
                        (super.acceptsOption(option, query) || SampleCategory.searchId(option.id).contains(query, true))
                override fun init() {
                    super.init()
                    val w = minOf(180, width - 126)
                    val label = "카테고리 · ${SampleCategory.label(category)}"
                    addRenderableWidget(com.wagyumon.client.editor.LightTheme.button(8, height - 28, w, 18,
                        font.plainSubstrByWidth(label, w - 8), filled = category.isNotEmpty()) {
                        minecraft!!.setScreen(OptionPickerScreen(this, Component.literal("샘플 카테고리"),
                            categories, category, onPick = { category = it }))
                    })
                }
            })
        }
        override fun init() {
            addRenderableWidget(Button.builder(Component.literal("다시 읽기")) { fetch() }.bounds(width / 2 - 104, height - 30, 100, 20).build()).active = pending < 0
            addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 3) { onClose() })
        }
        override fun tick() { if (pending >= 0 && ++ticks > 200) { pending = -1; message = "응답 시간이 초과되었습니다. 다시 읽어 주세요."; rebuildWidgets() } }
        override fun onClose() { minecraft!!.setScreen(parent) }
        override fun isPauseScreen() = false
        override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) { EditorTheme.screen(g, width, height) }
        override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
            super.render(g, mx, my, delta)
            g.drawCenteredString(font, "파티에 넣을 샘플", width / 2, 16, 0xFFFFFF)
            font.split(Component.literal(message), width - 24).forEachIndexed { i, line -> g.drawString(font, line, 12, 50 + i * 12, 0xDDDD88) }
        }
    }
    private var samples = emptyList<SampleSummary>()
    private var draft: JsonObject? = null
    private var baseline = ""
    private var originalId = ""
    private var revision = ""
    private var query = ""
    private val catalogRowHeight = 30
    private val catalog = EditorScroll(catalogRowHeight + 4)
    private val detail = EditorScroll(26)
    private var matches = 0
    private val visibleSamples = mutableListOf<Pair<SampleSummary, Int>>()
    private data class Row(val field: Field, val index: Int, val y: Int)
    private val rows = mutableListOf<Row>()
    private var tab = 0
    private var pending = -1
    private var waitingTicks = 0
    private var replaceSpecies = false
    private var status = "불러오는 중…"
    private var sidebar = 140
    private val waiting get() = pending >= 0
    private fun dirty() = draft?.toString().orEmpty() != baseline

    private fun confirm(message: String, action: () -> Unit) {
        minecraft!!.setScreen(ConfirmScreen({ yes ->
            minecraft!!.setScreen(this)
            if (yes) action()
        }, Component.literal("포켓몬 샘플"), Component.literal(message)))
    }
    private fun discardThen(action: () -> Unit) {
        if (dirty()) confirm("저장하지 않은 변경을 버릴까요?", action) else action()
    }
    private fun request(action: String, id: String = "", json: String = "", expected: String = "") {
        pending = ++sequence; waitingTicks = 0; status = "처리 중…"
        try {
            if (!WagyumonClientNetwork.send(SampleRequest(pending, action, id, expected, json))) {
                pending = -1; status = "서버가 샘플 편집기를 지원하지 않습니다."
            }
        } catch (e: Exception) { pending = -1; status = e.message ?: "전송에 실패했습니다." }
        rebuildWidgets()
    }
    private fun receive(view: SampleView) {
        if (view.sequence != 0 && view.sequence != pending) return
        pending = -1; status = view.message
        if (view.result == "error") { replaceSpecies = false; if (minecraft != null) rebuildWidgets(); return }
        samples = view.samples
        if (view.result == "new" && replaceSpecies && draft != null) {
            draft!!.add("spec", view.document!!.getAsJsonObject("spec").deepCopy())
            replaceSpecies = false
        } else {
            draft = view.document?.deepCopy()
            originalId = if (view.revision.isEmpty()) "" else draft?.get("id")?.asString.orEmpty()
            revision = view.revision
            baseline = if (view.result == "new") "" else draft?.toString().orEmpty()
            detail.reset()
        }
        if (minecraft != null) rebuildWidgets()
    }
    private fun button(text: String, x: Int, y: Int, w: Int, action: () -> Unit): Button =
        addRenderableWidget(Button.builder(Component.literal(text)) { action() }.bounds(x, y, w.coerceAtLeast(20), 20).build()).also { it.active = !waiting }

    override fun init() {
        rows.clear()
        visibleSamples.clear()
        sidebar = if (width < 480) 110 else 150
        val search = addRenderableWidget(EditBox(font, 6, 27, sidebar - 12, 18, Component.literal("샘플 검색")))
        search.setMaxLength(64); search.value = query; search.setHint(Component.literal("이름 / ID 검색"))
        search.setResponder { query = it } // explicit search avoids rebuilding the focused input
        button("검색", 6, 48, (sidebar - 14) / 2) { catalog.reset(); rebuildWidgets() }
        button("새 샘플", sidebar / 2 + 1, 48, (sidebar - 14) / 2) { discardThen { chooseSpecies(false) } }
        val filtered = samples.filter { it.id.contains(query, true) || it.name.contains(query, true) }
        matches = filtered.size
        catalog.begin(6, 74, sidebar - 16, height - 57)
        filtered.forEach { sample ->
            val y = catalog.row(catalogRowHeight) ?: return@forEach
            val selected = sample.id == originalId
            visibleSamples += sample to y
            val entry = button(if (selected) "§e" else "", catalog.x, y, catalog.width) {
                discardThen { request("load", sample.id) }
            }
            entry.height = catalogRowHeight
            entry.setTooltip(Tooltip.create(Component.literal(sample.name + "\nID: " + sample.id)))
        }
        button("서버 다시 읽기", 6, height - 29, sidebar - 12) { discardThen { request("list") } }
        button("JSON 붙여넣기", 6, height - 53, sidebar - 12) { discardThen { importClipboard() } }
            .setTooltip(Tooltip.create(Component.literal("클립보드의 샘플 JSON(또는 spec 객체)을 새 초안으로 불러옵니다. 저장해야 서버 파일이 생깁니다.")))

        val x = sidebar + 10
        val contentW = width - x - 10
        val tabs = listOf("기본", "능력치", "기술", "외형/기타")
        tabs.forEachIndexed { i, title ->
            button(if (tab == i) "§e$title" else title, x + i * contentW / 4, 27, contentW / 4 - 3) {
                tab = i; detail.reset(); rebuildWidgets()
            }
        }
        val document = draft
        detail.begin(x, 54, contentW - 6, height - 98)
        if (document != null) {
            val fields = fields(document)
            val labelW = (detail.width / 2).coerceAtMost(105)
            fields.forEachIndexed { i, field ->
                val y = detail.row(20, 6) ?: return@forEachIndexed
                rows += Row(field, i, y)
                val inputW = if (tab == 1) 44 else minOf(detail.width - labelW, if (field.numeric) 68 else 240)
                val inputX = if (tab == 1) x + detail.width - inputW else x + labelW
                if (field.choices != null) {
                    val chosen = field.choices.firstOrNull { it.id == field.value() }?.label ?: field.value()
                    button(font.plainSubstrByWidth(chosen, inputW - 8), inputX, y, inputW) {
                        minecraft!!.setScreen(OptionPickerScreen(this, Component.literal(field.label), field.choices, field.value()) { field.set(it) })
                    }
                } else {
                    val box = addRenderableWidget(EditBox(font, inputX, y + 1, inputW, 18, Component.literal(field.label)))
                    box.setMaxLength(field.limit); box.value = field.value(); box.setEditable(field.editable && !waiting)
                    if (field.numeric) box.setFilter { it.all(Char::isDigit) }
                    box.setResponder { field.set(it) }
                }
            }
            button("JSON 복사", x + contentW - 134, height - 92, 65) { exportClipboard(document) }
                .setTooltip(Tooltip.create(Component.literal("현재 초안을 JSON으로 클립보드에 복사합니다 (저장하지 않은 변경 포함).")))
            button("종 변경", x + contentW - 65, height - 92, 65) {
                confirm("종을 바꾸면 포켓몬 스펙이 새 기본값으로 초기화됩니다. 계속할까요?") { chooseSpecies(true) }
            }
            val w = ((contentW - 12) / 4).coerceAtLeast(25)
            button("§e저장", x + (w + 4) * 3, height - 65, w) { save() }
            button("복제", x + w + 4, height - 65, w) {
                originalId = ""; revision = ""; document.addProperty("id", "")
                document.addProperty("name", (document["name"].asString.take(60) + " 복사").take(64))
                baseline = ""; tab = 0; detail.reset(); status = "새 ID를 지정해 저장하세요. 현재 초안을 복제했습니다."; rebuildWidgets()
            }
            button("불러오기", x + (w + 4) * 2, height - 65, w) { discardThen { request("load", originalId) } }.active = !waiting && originalId.isNotEmpty()
            button("삭제", x, height - 65, w) {
                confirm("샘플 '$originalId'를 삭제할까요? 초안도 버리며 파일은 .bak으로 보존됩니다.") { request("delete", originalId, expected = revision) }
            }.active = !waiting && originalId.isNotEmpty()
        }
        val resized = catalog.finish() or detail.finish()
        if (resized) return rebuildWidgets()
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 3) { onClose() })
    }

    private data class Field(val label: String, val value: () -> String, val set: (String) -> Unit,
        val choices: List<Option>? = null, val numeric: Boolean = false, val limit: Int = 256, val editable: Boolean = true)

    private fun fields(document: JsonObject): List<Field> = buildList {
        val spec = document.getAsJsonObject("spec")
        fun text(label: String, key: String, owner: JsonObject = spec, numeric: Boolean = false, limit: Int = 256, editable: Boolean = true, choices: List<Option>? = null) {
            add(Field(label, { owner[key].asString }, { value -> owner.add(key, if (numeric && value.toIntOrNull() != null) JsonPrimitive(value.toInt()) else JsonPrimitive(value)) }, choices, numeric, limit, editable))
        }
        val species = ResourceLocation.tryParse(spec["species"].asString)?.let(PokemonSpecies::getByIdentifier)
        val form = species?.forms?.firstOrNull { it.name == spec["form"].asString } ?: species?.standardForm
        when (tab) {
            0 -> {
                text("샘플 ID", "id", document, limit = 48, editable = originalId.isEmpty())
                text("샘플 이름", "name", document, limit = 64)
                text("포켓몬 종", "species", editable = false)
                text("폼", "form", choices = species?.let { (it.forms + it.standardForm).distinctBy { f -> f.name }.map { f -> Option(f.name, f.name) } })
                text("레벨", "level", numeric = true, limit = 4)
                text("성격", "nature", choices = EditorOptions.natures)
                text("특성", "ability", choices = EditorOptions.abilities())
            }
            1 -> {
                val stats = LightTheme.statNames
                for (key in listOf("ivs", "evs")) stats.forEachIndexed { index, stat ->
                    val values = spec.getAsJsonArray(key)
                    add(Field("${if (key == "ivs") "개체값" else "노력치"} · $stat", { values[index].asString }, { value ->
                        values.set(index, if (value.toIntOrNull() != null) JsonPrimitive(value.toInt()) else JsonPrimitive(value))
                    }, numeric = true, limit = 3))
                }
            }
            2 -> {
                val moves = spec.getAsJsonArray("moves")
                repeat(4) { index -> add(Field("기술 ${index + 1}", { moves[index].asString }, { moves.set(index, JsonPrimitive(it)) }, listOf(EditorOptions.NONE) + EditorOptions.moves())) }
            }
            else -> {
                text("성별", "gender", choices = form?.possibleGenders?.map { Option(it.name, EditorOptions.genderName(it.name)) })
                add(Field("이로치", { spec["shiny"].asString }, { spec.addProperty("shiny", it == "true") }, listOf(Option("false", "아니오"), Option("true", "예"))))
                text("별명", "nickname", limit = 32)
                text("지닌 물건", "heldItem", choices = listOf(EditorOptions.NONE) + EditorOptions.items())
                text("민트 성격", "mintedNature", choices = listOf(EditorOptions.NONE) + EditorOptions.natures)
                text("친밀도", "friendship", numeric = true, limit = 3)
                text("포획 볼", "ball", choices = EditorOptions.balls())
                text("테라 타입", "teraType", choices = EditorOptions.teraTypes())
            }
        }
    }
    private fun exportClipboard(document: JsonObject) {
        val pretty = com.google.gson.GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
        minecraft!!.keyboardHandler.clipboard = pretty.toJson(document)
        status = "JSON을 클립보드에 복사했습니다."; rebuildWidgets()
    }
    /** Accepts a full sample document ({schemaVersion,id,name,spec}) or a bare spec object. Server re-validates on save. */
    private fun importClipboard() {
        try {
            val text = minecraft!!.keyboardHandler.clipboard.trim()
            require(text.isNotEmpty()) { "클립보드가 비어 있습니다." }
            require(text.toByteArray(Charsets.UTF_8).size <= PokemonSampleStore.MAX_BYTES) { "JSON이 너무 깁니다 (최대 16 KB)." }
            val root = com.google.gson.JsonParser.parseString(text)
            require(root.isJsonObject) { "JSON 객체가 아닙니다." }
            val obj = root.asJsonObject
            val spec = (if (obj.has("spec")) obj["spec"].takeIf { it.isJsonObject }?.asJsonObject else obj)?.deepCopy()
                ?: error("spec 객체가 없습니다.")
            if (spec.has("originalTrainer")) spec.addProperty("originalTrainer", "")
            PokemonSamples.checkShape(spec)
            fun str(key: String) = obj[key]?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString.orEmpty()
            val id = str("id").takeIf { candidate -> runCatching { PokemonSampleStore.checkId(candidate) }.isSuccess && samples.none { it.id == candidate } }.orEmpty()
            val name = str("name").trim().take(64).ifBlank { spec["species"].asString.substringAfter(':') }
            draft = JsonObject().apply {
                addProperty("schemaVersion", 1); addProperty("id", id); addProperty("name", name); add("spec", spec)
            }
            originalId = ""; revision = ""; baseline = ""; tab = 0; detail.reset()
            status = if (id.isEmpty()) "JSON을 불러왔습니다. 새 ID를 정해 저장하세요." else "JSON을 불러왔습니다. 확인 후 저장하세요."
        } catch (e: Exception) {
            status = "불러오기 실패: ${e.message ?: "잘못된 JSON"}"
        }
        rebuildWidgets()
    }
    private fun chooseSpecies(replace: Boolean) {
        val choices = com.wagyumon.client.editor.EditorOptions.species()
        minecraft!!.setScreen(OptionPickerScreen(this, Component.literal("샘플 포켓몬 종"), choices, "") {
            replaceSpecies = replace
            request("new", it)
        })
    }
    private fun save() {
        val document = draft ?: return
        try {
            PokemonSampleStore.checkId(document["id"].asString)
            require(originalId.isEmpty() || originalId == document["id"].asString)
            request("save", document["id"].asString, document.toString(), revision)
        } catch (e: Exception) { status = e.message ?: "입력값을 확인하세요."; rebuildWidgets() }
    }
    override fun tick() {
        if (waiting && ++waitingTicks > 200) {
            pending = -1; replaceSpecies = false
            status = "응답 대기 시간이 지났습니다. 저장 여부를 다시 불러와 확인하세요. 초안은 유지됩니다."
            rebuildWidgets()
        }
    }
    override fun onClose() {
        if (waiting) { status = "처리 결과를 기다린 뒤 닫아 주세요."; return }
        discardThen { minecraft!!.setScreen(parent) }
    }
    override fun isPauseScreen() = false
    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        val pane = when {
            catalog.contains(mouseX, mouseY) -> catalog
            detail.contains(mouseX, mouseY) -> detail
            else -> return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        }
        if (pane.scroll(scrollY)) rebuildWidgets()
        return true
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        LightTheme.split(g, width, height, sidebar)
        for ((field, _, y) in rows) {
            val type = when {
                field.choices != null -> "choice"
                field.numeric -> "number"
                else -> "text"
            }
            val tint = LightTheme.optionColor(type, field.label)
            val rowW = if (tab == 1) detail.width else minOf(detail.width,
                (detail.width / 2).coerceAtMost(105) + if (field.numeric) 68 else 240)
            val hover = mouseX in detail.x until detail.x + rowW && mouseY in y until y + 20
            LightTheme.tile(g, detail.x, y, rowW, 20, tint, if (hover) tint else -1)
        }
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        val x = detail.x
        LightTheme.accentMark(g, 6, 8, 10)
        g.drawString(font, "샘플 목록  $matches", 12, 9, LightTheme.TEXT, false)
        for ((sample, y) in visibleSamples) {
            val selected = sample.id == originalId
            val filled = selected && !waiting
            if (selected) LightTheme.accentMark(g, 2, y, catalogRowHeight)
            val available = catalog.width - 12
            fun fit(value: String) = if (font.width(value) <= available) value
                else font.plainSubstrByWidth(value, available - font.width("…")) + "…"
            g.drawString(font, fit(sample.name), catalog.x + 6, y + 5, if (filled) -1 else LightTheme.TEXT, false)
            g.drawString(font, fit("ID: " + sample.id), catalog.x + 6, y + 17, if (filled) -1 else LightTheme.TEXT_DIM, false)
        }
        if (matches == 0 && !waiting) g.drawString(font, "샘플 없음", 10, 80, LightTheme.TEXT_DIM, false)
        catalog.renderBar(g)
        detail.renderBar(g)
        val spec = draft?.getAsJsonObject("spec")
        if (spec == null) {
            g.drawString(font, "샘플을 선택하거나 새로 만드세요.", x, 64, LightTheme.TEXT_DIM, false)
        } else {
            val id = spec["species"].asString
            val title = EditorOptions.dexNumber(id) + EditorOptions.speciesName(id) + "  Lv." + spec["level"].asString
            val changed = dirty()
            val marker = "● 미저장"
            val end = width - 28 - if (changed) font.width(marker) + 6 else 0
            g.drawString(font, font.plainSubstrByWidth(title, end - x), x, 9, LightTheme.TEXT, false)
            if (changed) g.drawString(font, marker, end + 6, 9, 0xFFB76913.toInt(), false)
            if (tab == 1) {
                val total = spec.getAsJsonArray("evs").sumOf { it.asString.toIntOrNull() ?: 0 }
                g.drawString(font, "노력치 $total / 510", x, height - 23,
                    if (total > 510) LightTheme.BAD else LightTheme.ACCENT_TEXT, false)
            }
        }
        for ((field, index, y) in rows) {
            g.drawString(font, field.label, x + 5, y + 6, LightTheme.TEXT, false)
            if (tab != 1) continue
            val max = if (index < 6) 31 else 252
            val value = field.value().toIntOrNull() ?: 0
            val start = x + 84
            val end = x + detail.width - 50
            val color = when {
                value > max -> LightTheme.BAD
                else -> LightTheme.STAT_COLORS[index % 6]
            }
            if (end > start) {
                g.fill(start, y + 7, end, y + 13, LightTheme.DIVIDER)
                g.fill(start, y + 7, start + (end - start) * value.coerceIn(0, max) / max, y + 13, color)
            }
        }
        g.drawString(font, font.plainSubstrByWidth(status, width - x - 10), x, height - 40, LightTheme.TEXT_DIM, false)
        if (mouseY in (height - 43)..(height - 30) && mouseX > sidebar)
            g.renderTooltip(font, font.split(Component.literal(status), (width - 30).coerceAtLeast(100)), mouseX, mouseY)
    }
}
