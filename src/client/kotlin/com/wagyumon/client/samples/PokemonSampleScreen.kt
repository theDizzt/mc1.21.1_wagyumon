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
class PokemonSampleScreen(private val parent: Screen? = null) : Screen(Component.literal("포켓몬 샘플")), com.wagyumon.client.editor.LightEditor {
    companion object {
        private var sequence = 0
        fun register() {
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
    }

    /** Fetch on each opening, without refreshing or discarding the trainer's unsaved draft. */
    private class SamplePicker(private val parent: Screen, private val onPick: (String) -> Unit) : Screen(Component.literal("파티용 샘플")), com.wagyumon.client.editor.LightEditor {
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
            minecraft!!.setScreen(OptionPickerScreen(parent, Component.literal("파티에 넣을 샘플"),
                view.samples.map { Option(it.id, "${it.name} · ${it.id}") }, "", onPick = onPick))
        }
        override fun init() {
            addRenderableWidget(Button.builder(Component.literal("다시 읽기")) { fetch() }.bounds(width / 2 - 104, height - 30, 100, 20).build()).active = pending < 0
            addRenderableWidget(Button.builder(Component.literal("돌아가기")) { onClose() }.bounds(width / 2 + 4, height - 30, 100, 20).build())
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
    private var listPage = 0
    private var page = 0
    private var tab = 0
    private var pending = -1
    private var waitingTicks = 0
    private var replaceSpecies = false
    private var status = "불러오는 중…"
    private val labels = mutableListOf<Triple<String, Int, Int>>()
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
            page = 0
        }
        if (minecraft != null) rebuildWidgets()
    }
    private fun button(text: String, x: Int, y: Int, w: Int, action: () -> Unit): Button =
        addRenderableWidget(Button.builder(Component.literal(text)) { action() }.bounds(x, y, w.coerceAtLeast(20), 20).build()).also { it.active = !waiting }

    override fun init() {
        labels.clear()
        sidebar = if (width < 480) 110 else 150
        val search = addRenderableWidget(EditBox(font, 6, 27, sidebar - 12, 18, Component.literal("샘플 검색")))
        search.setMaxLength(64); search.value = query; search.setHint(Component.literal("이름 / ID 검색"))
        search.setResponder { query = it; listPage = 0 } // explicit search avoids rebuilding the focused input
        button("검색", 6, 48, (sidebar - 14) / 2) { rebuildWidgets() }
        button("새 샘플", sidebar / 2 + 1, 48, (sidebar - 14) / 2) { discardThen { chooseSpecies(false) } }
        val filtered = samples.filter { it.id.contains(query, true) || it.name.contains(query, true) }
        val rows = ((height - 156) / 22).coerceAtLeast(1)
        val pages = ((filtered.size + rows - 1) / rows).coerceAtLeast(1)
        listPage = listPage.coerceIn(0, pages - 1)
        filtered.drop(listPage * rows).take(rows).forEachIndexed { index, sample ->
            button(font.plainSubstrByWidth(sample.name, sidebar - 20), 6, 73 + index * 22, sidebar - 12) {
                discardThen { request("load", sample.id) }
            }.setTooltip(Tooltip.create(Component.literal(sample.id)))
        }
        button("<", 6, height - 55, 24) { listPage--; rebuildWidgets() }.active = !waiting && listPage > 0
        button(">", sidebar - 30, height - 55, 24) { listPage++; rebuildWidgets() }.active = !waiting && listPage < pages - 1
        labels += Triple("${listPage + 1}/$pages", 36, height - 49)
        button("서버 다시 읽기", 6, height - 29, sidebar - 12) { discardThen { request("list") } }
        button("JSON 붙여넣기", 6, height - 79, sidebar - 12) { discardThen { importClipboard() } }
            .setTooltip(Tooltip.create(Component.literal("클립보드의 샘플 JSON(또는 spec 객체)을 새 초안으로 불러옵니다. 저장해야 서버 파일이 생깁니다.")))

        val x = sidebar + 10
        val contentW = width - x - 10
        val tabs = listOf("기본", "능력치", "기술", "외형/기타")
        tabs.forEachIndexed { i, title ->
            button(if (tab == i) "§e$title" else title, x + i * contentW / 4, 27, contentW / 4 - 3) {
                tab = i; page = 0; rebuildWidgets()
            }
        }
        val document = draft
        if (document != null) {
            val fields = fields(document)
            val count = ((height - 157) / 37).coerceAtLeast(1)
            val fieldPages = ((fields.size + count - 1) / count).coerceAtLeast(1)
            page = page.coerceIn(0, fieldPages - 1)
            fields.drop(page * count).take(count).forEachIndexed { i, field ->
                val y = 56 + i * 37
                labels += Triple(field.label, x, y)
                if (field.choices != null) {
                    val chosen = field.choices.firstOrNull { it.id == field.value() }?.label ?: field.value()
                    button(font.plainSubstrByWidth(chosen, contentW - 8), x, y + 11, contentW) {
                        minecraft!!.setScreen(OptionPickerScreen(this, Component.literal(field.label), field.choices, field.value()) { field.set(it) })
                    }
                } else {
                    val box = addRenderableWidget(EditBox(font, x, y + 11, contentW, 18, Component.literal(field.label)))
                    box.setMaxLength(field.limit); box.value = field.value(); box.setEditable(field.editable && !waiting)
                    if (field.numeric) box.setFilter { it.all(Char::isDigit) }
                    box.setResponder { field.set(it) }
                }
            }
            button("<", x, height - 92, 26) { page--; rebuildWidgets() }.active = !waiting && page > 0
            button(">", x + 30, height - 92, 26) { page++; rebuildWidgets() }.active = !waiting && page < fieldPages - 1
            labels += Triple("${page + 1}/$fieldPages", x + 62, height - 86)
            button("JSON 복사", x + contentW - 134, height - 92, 65) { exportClipboard(document) }
                .setTooltip(Tooltip.create(Component.literal("현재 초안을 JSON으로 클립보드에 복사합니다 (저장하지 않은 변경 포함).")))
            button("종 변경", x + contentW - 65, height - 92, 65) {
                confirm("종을 바꾸면 포켓몬 스펙이 새 기본값으로 초기화됩니다. 계속할까요?") { chooseSpecies(true) }
            }
            val w = ((contentW - 12) / 4).coerceAtLeast(25)
            button("저장", x, height - 65, w) { save() }
            button("복제", x + w + 4, height - 65, w) {
                originalId = ""; revision = ""; document.addProperty("id", "")
                document.addProperty("name", (document["name"].asString.take(60) + " 복사").take(64))
                baseline = ""; tab = 0; page = 0; status = "새 ID를 지정해 저장하세요. 현재 초안을 복제했습니다."; rebuildWidgets()
            }
            button("불러오기", x + (w + 4) * 2, height - 65, w) { discardThen { request("load", originalId) } }.active = !waiting && originalId.isNotEmpty()
            button("삭제", x + (w + 4) * 3, height - 65, w) {
                confirm("샘플 '$originalId'를 삭제할까요? 초안도 버리며 파일은 .bak으로 보존됩니다.") { request("delete", originalId, expected = revision) }
            }.active = !waiting && originalId.isNotEmpty()
        }
        button("닫기", width - 68, height - 29, 60) { onClose() }.active = true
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
                text("샘플 ID · 저장 후 변경 불가", "id", document, limit = 48, editable = originalId.isEmpty())
                text("샘플 이름", "name", document, limit = 64)
                text("포켓몬 종 · 아래 종 변경 버튼 사용", "species", editable = false)
                text("폼", "form", choices = species?.let { (it.forms + it.standardForm).distinctBy { f -> f.name }.map { f -> Option(f.name, f.name) } })
                text("레벨", "level", numeric = true, limit = 4)
                text("성격", "nature", choices = EditorOptions.natures)
                text("특성 · 숨겨진 특성 포함", "ability", choices = EditorOptions.abilities())
            }
            1 -> {
                val stats = listOf("HP", "공격", "방어", "특공", "특방", "스피드")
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
                text("성별 · 현재 폼 기준", "gender", choices = form?.possibleGenders?.map { Option(it.name, EditorOptions.genderName(it.name)) })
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
            originalId = ""; revision = ""; baseline = ""; tab = 0; page = 0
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
    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) { EditorTheme.split(g, width, height, sidebar) }
    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawString(font, "포켓몬 샘플 · ${samples.size}개", 8, 9, 0xFFFFFF)
        if (dirty()) g.drawString(font, "§6저장하지 않은 변경", sidebar + 10, 9, 0xFFFFFF)
        labels.forEach { (text, x, y) -> g.drawString(font, text, x, y, 0xD0D0D0) }
        val s = draft?.getAsJsonObject("spec")
        if (tab == 1 && s != null) {
            val total = s.getAsJsonArray("evs").sumOf { it.asString.toIntOrNull() ?: 0 }
            g.drawString(font, "노력치 합계: $total / 510", sidebar + 10, height - 105, if (total > 510) 0xFF7777 else 0xDDDDDD)
        }
        g.drawString(font, font.plainSubstrByWidth(status, width - sidebar - 20), sidebar + 10, height - 39, 0xDDDD88)
        if (mouseY in (height - 42)..(height - 30) && mouseX > sidebar)
            g.renderTooltip(font, font.split(Component.literal(status), (width - 30).coerceAtLeast(100)), mouseX, mouseY)
    }
}
