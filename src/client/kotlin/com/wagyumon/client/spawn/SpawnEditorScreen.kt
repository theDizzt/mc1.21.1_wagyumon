package com.wagyumon.client.spawn

import com.wagyumon.client.editor.EditorOptions
import com.wagyumon.client.editor.OptionPickerScreen
import com.wagyumon.client.editor.Option
import com.wagyumon.client.pokedex.DexModels
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.wagyumon.feature.spawn.SpawnCatalogEntry as Entry
import com.wagyumon.client.editor.EditorScroll
import com.wagyumon.client.editor.WidgetEditor
import com.wagyumon.client.editor.LightTheme
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.spawn.SpawnEditRequest
import com.wagyumon.feature.spawn.SpawnEditView
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

class SpawnEditorScreen(private var state: JsonObject) : Screen(Component.literal("영역 포켓몬 스폰 편집")), WidgetEditor {
    private var pokemon = ""
    private var min = "5"
    private var max = "10"
    private var weight = "10"
    private var habitat = "land"
    private var bucket = "common"
    private var dirty = false
    private var waiting = false
    private var receivedAt = net.minecraft.Util.getMillis()
    private var ticks = 0
    private var message = ""
    private val sidebar get() = (width * 2 / 5).coerceIn(120, 210)
    private val catalog = EditorScroll(36)
    private val habitats = linkedMapOf("land" to "육상", "water" to "수중", "air" to "공중",
        "surface" to "수면", "seafloor" to "물 바닥", "lava" to "용암 바닥")
    private val tiers = linkedMapOf("common" to "일반", "uncommon" to "고급", "rare" to "희귀",
        "ultra-rare" to "초희귀", "boss" to "보스")
    private val entries = mutableListOf<Entry>()
    private val visibleRows = mutableListOf<Pair<Entry, Int>>()
    private var results = emptyList<Entry>()
    private var query = ""
    private var refilter = false
    private lateinit var search: EditBox

    private fun acceptCatalog(packet: JsonObject) {
        if (packet["region"] != state["region"] || packet["revision"] != state["revision"] ||
            packet["start"].asInt != entries.size) return
        for (row in packet.getAsJsonArray("catalog")) {
            val fields = row.asJsonArray
            val id = fields[0].asString
            val name = EditorOptions.speciesName(if (':' in id) id else "cobblemon:$id")
            val area = fields[2].asString
            val tier = fields[3].asString
            entries += Entry(entries.size, id, name, fields[1].asString, area, tier, fields[4].asString)
        }
        if (entries.size == state["count"].asInt) {
            reveal = true
            filterCatalog()
        }
    }

    private fun filterCatalog() {
        val terms = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        results = if (terms.isEmpty()) entries else entries.filter { it.matches(terms, habitats, tiers) }
        refilter = false
        rebuildWidgets()
    }
    private val detail = EditorScroll(24)
    private val labels = mutableListOf<Pair<String, Int>>()
    private var reveal = true
    init { load() }
    private fun load() {
        pokemon = state["pokemon"].asString
        val level = state["level"].asString.split('-')
        min = level.first(); max = level.last()
        weight = state["weight"].asString; habitat = state["habitat"].asString; bucket = state["bucket"].asString
        message = state["message"].asString; dirty = false
    }
    fun update(next: JsonObject) {
        if (next.has("catalog")) { acceptCatalog(next); return }
        waiting = false
        if (next.has("error")) message = next["error"].asString
        else {
            if (next["region"] != state["region"]) { query = ""; detail.reset() }
            if (next["reuseCatalog"]?.asBoolean != true) {
                entries.clear(); results = emptyList(); catalog.reset()
            }
            receivedAt = net.minecraft.Util.getMillis()
            state = next; reveal = true; load()
        }
        rebuildWidgets()
    }
    private fun confirm(text: String, action: () -> Unit) {
        minecraft!!.setScreen(ConfirmScreen({ yes -> minecraft!!.setScreen(this); if (yes) action() }, title, Component.literal(text)))
    }
    private fun navigate(region: String, slot: Int) {
        val action = { request("get", region, slot) }
        if (dirty) confirm("저장하지 않은 입력을 버리고 불러올까요?", action) else action()
    }
    private fun request(action: String, region: String = state["region"].asString, slot: Int = state["slot"].asInt, value: Boolean = false, airRange: IntRange? = null, extra: JsonObject? = null) {
        if (waiting) return
        try {
            val p = JsonObject().apply {
                addProperty("action", action); addProperty("region", region); addProperty("slot", slot)
                addProperty("revision", state["revision"].asString); addProperty("value", value)
                if (action == "get" && region == state["region"].asString && entries.size == state["count"].asInt)
                    addProperty("catalogRevision", state["revision"].asString)
                if (airRange != null) { addProperty("min", airRange.first); addProperty("max", airRange.last) }
                extra?.entrySet()?.forEach { (key, v) -> add(key, v) }
                if (action == "save") {
                    val lo = min.toInt(); val hi = max.toInt(); val odds = weight.toDouble()
                    require(pokemon.isNotBlank()) { "포켓몬 ID를 입력하세요." }
                    require(lo in 1..100 && hi in lo..100) { "레벨은 1~100, 최소 ≤ 최대여야 합니다." }
                    require(odds.isFinite() && odds in 0.000001..1000000.0) { "가중치는 0.000001~1000000입니다." }
                    addProperty("pokemon", pokemon); addProperty("min", lo); addProperty("max", hi)
                    addProperty("weight", odds); addProperty("habitat", habitat); addProperty("bucket", bucket)
                }
            }
            check(WagyumonClientNetwork.send(SpawnEditRequest(p.toString()))) { "서버가 편집 GUI를 지원하지 않습니다." }
            waiting = true; ticks = 0; message = "서버 응답 대기 중..."
        } catch (e: Exception) { message = e.message ?: "입력값을 확인하세요." }
    }
    private fun button(label: String, bx: Int, y: Int, bw: Int, action: () -> Unit) =
        addRenderableWidget(Button.builder(Component.literal(label)) { if (!waiting) action() }.bounds(bx, y, bw, 18).build())
    private fun field(label: String, value: String, bx: Int, y: Int, bw: Int, length: Int, change: (String) -> Unit) {
        addRenderableWidget(EditBox(font, bx, y, bw, 18, Component.literal(label)).apply {
            setMaxLength(length); this.value = value; setHint(Component.literal(label))
            setTooltip(Tooltip.create(Component.literal(label)))
            setResponder { change(it); dirty = true }
        })
    }
    override fun init() {
        labels.clear()
        val region = state["region"].asString
        val slot = state["slot"].asInt
        val count = state["count"].asInt
        val side = sidebar
        button("◀", 6, 25, 22) { navigate(state["previous"].asString, 0) }.active = state["previous"].asString != region
        button("▶", side - 28, 25, 22) { navigate(state["next"].asString, 0) }.active = state["next"].asString != region
        button("+ 추가", side - 49, 5, 43) { navigate(region, count) }.active = region.isNotEmpty()
        search = addRenderableWidget(EditBox(font, 6, 48, side - 34, 18, Component.literal("스폰 검색")).apply {
            setMaxLength(80); value = query
            setHint(Component.literal("이름 / ID / 조건"))
            setTooltip(Tooltip.create(Component.literal("이름, ID, 서식지, 희귀도 또는 #번호\n띄어쓰기로 조건 조합 (예: 수중 희귀)")))
            setResponder { query = it; refilter = true; reveal = false; catalog.reset() }
        })
        button("×", side - 25, 48, 19) { search.value = "" }
        visibleRows.clear()
        catalog.begin(6, 72, side - 16, height - 32)
        results.forEach { row ->
            val y = catalog.row(32) ?: return@forEach
            visibleRows += row to y
            val entry = button(if (row.index == slot) "§e" else "", 6, y, catalog.width) { navigate(region, row.index) }
            entry.height = 32
            entry.tooltip = Tooltip.create(Component.literal("#${row.index + 1}  ${row.name} · ${row.id}\nLv.${row.level}  ${habitats[row.area]} · ${tiers[row.tier]}\n상대 가중치 ${row.weight}"))
        }
        val half = (side - 16) / 2
        val prev = results.lastOrNull { it.index < slot }
        val next = results.firstOrNull { it.index > slot }
        button("이전", 6, height - 26, half) { prev?.let { navigate(region, it.index) } }.active = prev != null
        button("다음", 10 + half, height - 26, half) { next?.let { navigate(region, it.index) } }.active = next != null
        val x = side + 9
        val w = width - x - 12
        button("추가 설정", width - 92, 6, 64) {
            val open = { minecraft!!.setScreen(OptionsScreen()) }
            if (dirty) confirm("추가 설정을 저장하면 현재 미저장 항목 입력을 다시 불러옵니다. 계속할까요?", open) else open()
        }
        detail.begin(x, 34, w, height - 48)
        fun row(label: String, draw: (Int, Int, Int) -> Unit) {
            val y = detail.row(18, 6) ?: return
            labels += label to y
            val lw = minOf(86, w / 3)
            draw(x + lw, y, w - lw)
        }
        row("포켓몬") { a, y, b ->
            field("포켓몬 ID / 속성 (예: pikachu)", pokemon, a, y, b - 39, 2048) { pokemon = it }
            button("선택", a + b - 35, y, 35) {
                val current = pokemon.trim().substringBefore(' ')
                minecraft!!.setScreen(OptionPickerScreen(this, Component.literal("스폰 포켓몬 선택"),
                    EditorOptions.species { it.resourceIdentifier.path }, current.substringAfter(':')) {
                    pokemon = it + pokemon.trim().removePrefix(current)
                    dirty = true
                })
            }
        }
        row("대량발생") { a, y, b ->
            button(if (state.has("outbreak")) "일정 관리" else "일정 추가", a, y, b) {
                if (dirty) message = "스폰 항목을 먼저 저장하거나 갱신하세요."
                else minecraft!!.setScreen(OutbreakScreen())
            }.active = slot < count || state.has("outbreak")
        }
        row("레벨 범위") { a, y, b ->
            field("최소 레벨", min, a, y, b / 2 - 3, 3) { min = it }
            field("최대 레벨", max, a + b / 2 + 3, y, b / 2 - 3, 3) { max = it }
        }
        row("가중치") { a, y, b -> field("상대 가중치 (퍼센트 아님)", weight, a, y, b, 20) { weight = it } }
        row("서식지") { a, y, b ->
            button((habitats[habitat] ?: habitat) + " ▾", a, y, b) {
                minecraft!!.setScreen(OptionPickerScreen(this, Component.literal("서식지 선택"),
                    habitats.map { Option(it.key, it.value) }, habitat) { habitat = it; dirty = true })
            }
        }
        row("희귀도") { a, y, b ->
            val chance = state.getAsJsonObject("bucketChances")[bucket]?.asString?.let { " $it%" } ?: ""
            button((tiers[bucket] ?: bucket) + chance + " ▾", a, y, b) {
                minecraft!!.setScreen(OptionPickerScreen(this, Component.literal("희귀도 선택"),
                    tiers.map { Option(it.key, it.value) }, bucket) { bucket = it; dirty = true })
            }.tooltip = Tooltip.create(Component.literal("등급 확률은 추가 설정에서 편집합니다. 같은 등급 안에서는 상대 가중치로 포켓몬을 고릅니다."))
        }
        val blocked = state["blockDefault"].asBoolean
        row("영역 스폰") { a, y, b ->
            val enabled = state["enabled"].asBoolean
            button(if (enabled) "§a활성" else "비활성", a, y, b) {
                confirm("전체 영역 스폰 활성 상태를 변경할까요? 저장하지 않은 입력은 다시 불러옵니다.") { request("enabled", value = !enabled) }
            }
        }
        row("기본 스폰") { a, y, b ->
            button(if (blocked) "전역 차단" else "영역별 설정", a, y, b) {
                confirm("기본 자연 스폰 전역 차단을 변경할까요? 켜면 영역 안팎에서 등록 목록만 생성합니다. 영역 스폰이 켜져 있어야 적용됩니다. 미저장 입력은 다시 불러옵니다.") {
                    request("blockDefault", value = !blocked)
                }
            }
        }
        row("현재 영역") { a, y, b ->
            button(if (blocked) "전역 우선" else if (state["replace"].asBoolean) "기본 스폰 차단" else "기본 스폰 허용", a, y, b) {
                confirm("이 영역의 기본 자연 스폰 정책을 변경할까요? 저장하지 않은 입력은 다시 불러옵니다.") { request("replace", value = !state["replace"].asBoolean) }
            }.active = !blocked
        }
        if (catalog.finish() or detail.finish()) return rebuildWidgets()
        if (reveal) {
            reveal = false
            val oldOffset = catalog.offset
            catalog.reset()
            val index = results.indexOfFirst { it.index == slot }
            catalog.scroll(-maxOf(0, index - (catalog.bottom - catalog.top) / 72).toDouble())
            if (catalog.offset != oldOffset) return rebuildWidgets()
        }
        val bw = (w - 12) / 4
        button("§e저장", x + (bw + 4) * 3, height - 26, bw) { request("save") }.active = region.isNotEmpty()
        button("삭제", x + bw + 4, height - 26, bw) {
            confirm("현재 스폰 항목을 삭제할까요?") { request("delete") }
        }.active = slot < count
        button("갱신", x + (bw + 4) * 2, height - 26, bw) { navigate(region, slot) }
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 8, 7) { onClose() })
    }
    private inner class OutbreakScreen : Screen(Component.literal("대량발생 설정")) {
        private val previous = state.getAsJsonObject("outbreak")
        private val schedule = previous?.let { com.wagyumon.feature.spawn.Outbreak.read(it) }
        private val keys = listOf("delay", "minutes", "repeatMinutes", "chance", "shinyDenominator", "perfectChance")
        private val names = listOf("시작 대기 (분)", "지속 시간 (분)", "반복 주기 (분)", "대상 우선 추첨 (%)", "추가 이로치 (1/N)", "개체값 1개 최대 (%)")
        private val defaults = listOf("0", "30", "0", "60", "0", "0")
        private val values = keys.mapIndexed { i, key -> previous?.get(key)?.asString ?: defaults[i] }.toMutableList()
        private val top get() = (height - 228) / 2
        private val left get() = width / 2 - 146
        private var errorText = ""

        override fun init() {
            names.forEachIndexed { i, name ->
                addRenderableWidget(EditBox(font, left + 192, top + 48 + i * 21, 88, 17, Component.literal(name)).apply {
                    setMaxLength(7)
                    setFilter { text -> text.all { it in '0'..'9' } }
                    value = values[i]
                    setResponder { values[i] = it }
                })
            }
            fun control(i: Int, label: String, action: () -> Unit) =
                addRenderableWidget(com.wagyumon.client.pokedex.DexButton(left + 10 + 92 * i, top + 200, 88, 19,
                    label, { if (i == 1) 0xFFC44754.toInt() else 0xFF286ABC.toInt() }, i == 2) { action() })
            addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(left + 286, top + 4) { onClose() })
            control(1, "일정 삭제") {
                confirm("이 지역의 대량발생과 반복 일정을 종료할까요?") { request("stopOutbreak") }
            }.active = previous != null
            control(2, if (previous == null) "시작 / 예약" else "일정 교체") {
                val v = values.map { it.toIntOrNull() ?: -1 }
                errorText = when {
                    v[0] !in 0..10080 -> "시작 대기는 0~10080분입니다."
                    v[1] !in 1..1440 -> "지속 시간은 1~1440분입니다."
                    v[2] != 0 && v[2] !in (v[1] + 1)..10080 -> "반복 주기는 지속 시간보다 길게 설정하세요 (최대 10080분)."
                    v[3] !in 1..100 || v[5] !in 0..100 -> "우선 추첨은 1~100%, 개체값은 0~100%입니다."
                    v[4] !in 0..1000000 -> "이로치 분모는 0~1000000입니다."
                    else -> ""
                }
                if (errorText.isEmpty()) {
                    val extra = JsonObject().apply {
                        addProperty("delay", v[0])
                        add("outbreak", JsonObject().apply { for (i in 1..5) addProperty(keys[i], v[i]) })
                    }
                    confirm("${state["region"].asString} · $pokemon 대량발생을 ${v[0]}분 후부터 ${v[1]}분간 진행할까요? 기존 일정은 교체됩니다.") {
                        request("outbreak", extra = extra)
                    }
                }
            }.active = state["slot"].asInt < state["count"].asInt
        }

        override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
            super.renderBackground(g, mx, my, delta)
            g.fill(left, top, left + 292, top + 228, 0xFFF4F8FF.toInt())
            g.fill(left, top, left + 292, top + 24, 0xFF243C61.toInt())
            fun line(text: String, y: Int, color: Int = 0xFF273E5E.toInt()) {
                g.drawString(font, font.plainSubstrByWidth(text, 274), left + 10, top + y, color, false)
            }
            line("대량발생 · ${state["region"].asString} · $pokemon", 8, -1)
            val status = if (schedule == null) "등록된 일정 없음" else {
                val now = state["outbreakTime"].asLong + (net.minecraft.Util.getMillis() - receivedAt) / 1000L
                val phase = if (state["outbreakAvailable"].asBoolean) schedule.status(now) else "중지 · 스폰 설정 확인"
                "$phase · ${schedule.pokemon}"
            }
            line(status, 31)
            names.forEachIndexed { i, name -> line(name, 52 + i * 21) }
            line("대기 0은 즉시 시작 · 반복 0은 일회성", 175)
            line(errorText.ifEmpty { "이로치와 개체값 보너스는 0이면 꺼집니다." }, 187,
                if (errorText.isEmpty()) 0xFF526789.toInt() else 0xFFC53543.toInt())
        }
        override fun onClose() { minecraft!!.setScreen(this@SpawnEditorScreen) }
        override fun isPauseScreen() = false
    }

    override fun onClose() {
        if (dirty) confirm("저장하지 않은 입력을 버리고 닫을까요?") { minecraft!!.setScreen(null) }
        else super.onClose()
    }
    override fun tick() {
        if (refilter) {
            val active = search.isFocused
            val cursor = search.cursorPosition
            filterCatalog()
            if (active) { setFocused(search); search.moveCursorTo(cursor, false) }
        }
        if (waiting && ++ticks > 200) { waiting = false; message = "응답 지연. 새로고침으로 저장 여부를 확인하세요." }
    }
    override fun isPauseScreen() = false
    private abstract class SettingsScreen(title: Component) : Screen(title), WidgetEditor {
        override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
            LightTheme.screen(g, width, height)
        }
    }
    private inner class OptionsScreen : SettingsScreen(Component.literal("스폰 추가 설정")) {
        override fun init() {
            fun option(label: String, y: Int, action: () -> Unit) {
                addRenderableWidget(Button.builder(Component.literal(label)) { action() }.bounds(width / 2 - 110, y, 220, 20).build())
            }
            option("영역 희귀 등급 확률 (%)", 52) { minecraft!!.setScreen(AdvancedScreen(true)) }
            option("현재 포켓몬 시간대 / 날씨", 80) { minecraft!!.setScreen(AdvancedScreen(false)) }
            option("영역 공중 높이", 108) { minecraft!!.setScreen(AirHeightScreen(state["airMin"].asInt, state["airMax"].asInt)) }
            option("영역 밀도 / 현황 / 야생 정리", 136) { minecraft!!.setScreen(DensityScreen()) }
            addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 3) { onClose() })
        }
        override fun onClose() { minecraft!!.setScreen(this@SpawnEditorScreen) }
        override fun isPauseScreen() = false
        override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
            super.render(g, mx, my, delta)
            g.drawCenteredString(font, title, width / 2, 24, LightTheme.TEXT)
        }
    }
    private inner class LiveDensity(val parent: Screen) : SettingsScreen(Component.literal("실시간 밀도")) {
        var sample: JsonObject? = null
        private var age = 0
        private var pollTicks = 0
        override fun init() {
            addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 3) { onClose() })
        }
        override fun onClose() { minecraft!!.setScreen(parent) }
        override fun isPauseScreen() = false
        override fun tick() {
            age++
            if (pollTicks++ % 20 != 0) return
            val packet = JsonObject().apply {
                addProperty("action", "monitor")
                addProperty("region", state["region"].asString)
                addProperty("slot", 0)
            }
            WagyumonClientNetwork.send(SpawnEditRequest(packet.toString()))
        }
        fun receive(data: JsonObject) {
            if (data["region"] == state["region"]) { sample = data; age = 0 }
        }
        override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
            super.render(g, mx, my, delta)
            g.drawCenteredString(font, "실시간 밀도 · ${state["region"].asString} · 북쪽 ↑", width / 2, 10, LightTheme.TEXT)
            val data = sample
            if (data == null || age > 80) {
                g.drawCenteredString(font, "서버 응답 대기 중", width / 2, 42, LightTheme.TEXT_DIM)
                return
            }
            val size = minOf(24, (height - 82) / 7, (width - 164) / 7)
            val left = (width - size * 7 - 148) / 2
            val top = (height - size * 7) / 2 - 8
            val textX = left + 7 * size + 10
            val palette = intArrayOf(0xffe3eaf3.toInt(), 0xffc2eadf.toInt(), 0xff88dcd0.toInt(), 0xffffd78d.toInt(), 0xffff9784.toInt())
            data["cells"].asJsonArray.forEachIndexed { i, count ->
                val x = left + i % 7 * size
                val y = top + i / 7 * size
                if (i == 24) g.fill(x, y, x + size, y + size, 0xff2554b8.toInt())
                val pad = if (i == 24) 2 else 1
                g.fill(x + pad, y + pad, x + size - pad, y + size - pad, palette[count.asInt.coerceIn(0, 4)])
                g.drawCenteredString(font, count.asString, x + size / 2, y + (size - 8) / 2, LightTheme.TEXT)
            }
            g.drawString(font, data["grid"].asString, left, top + size * 7 + 5, LightTheme.TEXT_DIM, false)
            val lines = listOf(data["total"].asString, "반경 40 · ${data["close"].asInt}마리",
                "평균 ${data["ms"].asString} ms/tick", "최근 · ${data["last"].asString}", "서버 시작 후 누적") +
                data["stats"].asString.lines()
            lines.take((size * 7 + 12) / 13).forEachIndexed { i, line ->
                g.drawString(font, font.plainSubstrByWidth(line, 140), textX, top + i * 13, LightTheme.TEXT, false)
            }
            if (mx >= textX && my in top..(top + size * 7))
                g.renderTooltip(font, font.split(Component.literal(lines.joinToString("\n")), 205), mx, my)
        }
    }
    private inner class DensityScreen : SettingsScreen(Component.literal("영역 스폰 밀도·관리")) {
        private val distribution = state["distribution"].asJsonObject.deepCopy()
        private val keys = listOf("gridSize", "maxPerGrid", "minDistance", "sameSpeciesDistance")
        private val labels = listOf("격자 크기", "격자 한도", "최소 거리", "동종 거리")
        private val values = keys.map { distribution[it].asString }.toMutableList()
        private var limit = state["maxWild"].asString
        private var target = state["targetWild"]?.asString ?: "0"
        private var interval = state["interval"].asString
        private var error = ""
        override fun init() {
            val left = width / 2 - 130
            fun field(value: String, y: Int, label: String, change: (String) -> Unit) {
                addRenderableWidget(EditBox(font, left + 120, y, 140, 18, Component.literal(label)).apply {
                    setMaxLength(6); this.value = value; setResponder(change)
                })
            }
            field(limit, 30, "추가 한도 (-1: 기본 정책, 0: 생성 차단)") { limit = it }
            addRenderableWidget(EditBox(font, left + 72, 52, 50, 18, Component.literal("생성 간격")).apply {
                setMaxLength(5); value = interval; setResponder { interval = it }
            })
            addRenderableWidget(EditBox(font, left + 211, 52, 49, 18, Component.literal("보충 목표")).apply {
                setMaxLength(2); value = target; setResponder { target = it }
            })
            fun toggleText() = Component.literal("분포 제어 " + if (distribution["enabled"].asBoolean) "ON" else "OFF")
            addRenderableWidget(Button.builder(toggleText()) {
                distribution.addProperty("enabled", !distribution["enabled"].asBoolean)
                it.message = toggleText()
            }.bounds(left, 74, 260, 18).build())
            keys.indices.forEach { i ->
                addRenderableWidget(EditBox(font, left + 73 + 135 * (i % 2), 96 + 22 * (i / 2), 52, 18,
                    Component.literal(labels[i])).apply {
                    setMaxLength(3)
                    value = values[i]
                    setResponder { values[i] = it }
                })
            }
            addRenderableWidget(Button.builder(Component.literal("실시간 밀도 지도")) {
                minecraft!!.setScreen(LiveDensity(this@DensityScreen))
            }.bounds(left, 156, 125, 20).build())
            addRenderableWidget(Button.builder(Component.literal("야생 정리")) {
                confirm("${state["region"].asString} 영역에서 실행 시점에 로드된 야생 포켓몬을 정리합니다. 조회 시 ${state["population"].asInt}마리입니다. 되돌릴 수 없습니다. 진행할까요?") {
                    request("clearWild", extra = JsonObject().apply { addProperty("clearToken", state["clearToken"].asString) })
                }
            }.bounds(left + 135, 156, 125, 20).build())
            addRenderableWidget(Button.builder(Component.literal("저장")) {
                val max = limit.toIntOrNull(); val seconds = interval.toIntOrNull()
                if (max == null || seconds == null || max !in -1..32 || seconds !in 0..86400) error = "개체 수 -1~32, 간격 0~86400초"
                else if ((target.toIntOrNull() ?: -1) !in 0..32) error = "보충 목표 0~32 (0은 꺼짐)"
                else if (values.map { it.toIntOrNull() ?: -1 }.zip(listOf(4..128, 1..32, 0..64, 0..64)).any { it.first !in it.second })
                    error = "격자 4~128, 한도 1~32, 거리 0~64"
                else {
                    keys.forEachIndexed { i, key -> distribution.addProperty(key, values[i].toInt()) }
                    minecraft!!.setScreen(this@SpawnEditorScreen)
                    request("density", extra = JsonObject().apply { addProperty("targetWild", target.toInt()); addProperty("maxWild", max); addProperty("interval", seconds); add("distribution", distribution) })
                }
            }.bounds(left + 135, height - 28, 125, 20).build())
            addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 3) { onClose() })
        }
        override fun onClose() { minecraft!!.setScreen(this@SpawnEditorScreen) }
        override fun isPauseScreen() = false
        override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
            super.render(g, mx, my, delta)
            val left = width / 2 - 130
            g.drawCenteredString(font, title, width / 2, 16, LightTheme.TEXT)
            g.drawString(font, "추가 한도 (-1: 기본)", left, 35, LightTheme.TEXT, false)
            g.drawString(font, "생성 간격 (초)", left, 57, LightTheme.TEXT, false)
            g.drawString(font, "보충 목표 (0 꺼짐)", left + 130, 57, LightTheme.TEXT, false)
            val status = state["populationStatus"].asString
            g.drawString(font, font.plainSubstrByWidth(status, 260), left, 142, LightTheme.TEXT_DIM, false)
            labels.forEachIndexed { i, label -> g.drawString(font, label, left + 135 * (i % 2), 101 + 22 * (i / 2), LightTheme.TEXT, false) }
            if (my in 139..153) g.renderTooltip(font, font.split(Component.literal(status), 260), mx, my)
            g.drawString(font, font.plainSubstrByWidth(error, 260), left, height - 42, LightTheme.BAD, false)
        }
    }
    private inner class AdvancedScreen(private val odds: Boolean) : SettingsScreen(Component.literal(if (odds) "영역 등급 확률 (%)" else "현재 항목의 시간대·날씨")) {
        private val buckets = listOf("common", "uncommon", "rare", "ultra-rare", "boss")
        private val defaults = listOf("94", "5", "0.5", "0.2", "0.3")
        private val values = buckets.mapIndexed { i, key -> state.getAsJsonObject("bucketChances")[key]?.asString ?: defaults[i] }.toMutableList()
        private var timeChoice = 0
        private var weatherText = state["weather"].asString
        private var error = ""
        override fun init() {
            val left = width / 2 - 130
            fun button(text: String, y: Int, action: () -> Unit) {
                addRenderableWidget(Button.builder(Component.literal(text)) { action() }.bounds(left, y, 260, 18).build())
            }
            if (odds) {
                buckets.forEachIndexed { i, key ->
                    addRenderableWidget(EditBox(font, left + 115, 40 + i * 22, 145, 18, Component.literal("$key %")).apply {
                        setMaxLength(16); value = values[i]; setResponder { values[i] = it }
                    })
                }
                button("기존 Cobblemon 등급 확률 사용", 157) {
                    minecraft!!.setScreen(this@SpawnEditorScreen); request("odds", value = true)
                }
            } else {
                val labels = listOf("시간대: 기존 값 유지", "시간대: 제한 없음", "시간대: 낮", "시간대: 밤")
                button(labels[timeChoice], 65) { timeChoice = (timeChoice + 1) % labels.size; rebuildWidgets() }
                addRenderableWidget(EditBox(font, left, 112, 260, 18, Component.literal("날씨 ID, 쉼표 구분 / 빈칸은 제한 없음")).apply {
                    setMaxLength(128); value = weatherText; setResponder { weatherText = it }
                    setTooltip(Tooltip.create(Component.literal("clear,rain,thunder,snow,sandstorm,fog,heat,ash · 빈칸: 제한 없음")))
                })
            }
            addRenderableWidget(Button.builder(Component.literal("저장")) {
                try {
                    val extra = JsonObject()
                    if (odds) {
                        val chances = JsonObject()
                        val numbers = values.map { it.toDouble() }
                        require(numbers.all { it.isFinite() && it in 0.0..100.0 } && kotlin.math.abs(numbers.sum() - 100.0) < 0.000001) { "각 값 0~100, 합계 100%로 입력하세요." }
                        buckets.forEachIndexed { i, key -> chances.addProperty(key, numbers[i]) }
                        extra.add("bucketChances", chances)
                    } else {
                        require(state["slot"].asInt < state["count"].asInt) { "포켓몬 항목을 먼저 저장하세요." }
                        if (timeChoice > 0) extra.addProperty("time", listOf("", "", "day", "night")[timeChoice])
                        if (weatherText != state["weather"].asString) extra.addProperty("weather", weatherText)
                    }
                    minecraft!!.setScreen(this@SpawnEditorScreen)
                    request(if (odds) "odds" else "conditions", extra = extra)
                } catch (e: Exception) { error = e.message ?: "입력 확인" }
            }.bounds(left + 135, height - 28, 125, 20).build())
            addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 3) { onClose() })
        }
        override fun onClose() { minecraft!!.setScreen(this@SpawnEditorScreen) }
        override fun isPauseScreen() = false
        override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
            super.render(g, mx, my, delta)
            g.drawCenteredString(font, title, width / 2, 12, LightTheme.TEXT)
            val left = width / 2 - 130
            if (odds) {
                buckets.forEachIndexed { i, key -> g.drawString(font, "$key %", left, 45 + i * 22, LightTheme.TEXT, false) }
                val sum = values.mapNotNull { it.toDoubleOrNull() }.sum()
                g.drawString(font, "합계: $sum% · 등급 내에서는 항목 가중치 적용", left, 181, LightTheme.TEXT_DIM, false)
            } else {
                g.drawString(font, font.plainSubstrByWidth("기존 시간대: ${state["time"].asString}", 260), left, 42, LightTheme.TEXT, false)
                g.drawString(font, "날씨 ID (쉼표 구분 / 빈칸: 제한 없음)", left, 96, LightTheme.TEXT, false)
                g.drawString(font, "clear,rain,thunder,snow,sandstorm,fog,heat,ash", left, 140, LightTheme.TEXT_DIM, false)
                g.drawString(font, "다른 조건·제외 조건은 그대로 유지됩니다.", left, 161, LightTheme.TEXT_DIM, false)
            }
            g.drawString(font, font.plainSubstrByWidth(error, 260), left, height - 42, LightTheme.BAD, false)
        }
    }
    private inner class AirHeightScreen(low: Int, high: Int) : SettingsScreen(Component.literal("영역 공중 높이")) {
        private var lowText = low.toString()
        private var highText = high.toString()
        private var error = ""
        override fun init() {
            val left = width / 2 - 100
            fun input(label: String, value: String, offset: Int, change: (String) -> Unit) {
                addRenderableWidget(EditBox(font, left + offset, 65, 95, 20, Component.literal(label)).apply {
                    setMaxLength(3); this.value = value; setResponder(change)
                })
            }
            input("최소 높이", lowText, 0) { lowText = it }
            input("최대 높이", highText, 105) { highText = it }
            addRenderableWidget(Button.builder(Component.literal("저장")) {
                val lo = lowText.toIntOrNull(); val hi = highText.toIntOrNull()
                if (lo == null || hi == null || lo !in 2..128 || hi !in lo..128) error = "2~128, 최소 ≤ 최대로 입력하세요."
                else { minecraft!!.setScreen(this@SpawnEditorScreen); request("airHeight", airRange = lo..hi) }
            }.bounds(left + 105, 100, 95, 20).build())
            addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 3) { onClose() })
        }
        override fun onClose() { minecraft!!.setScreen(this@SpawnEditorScreen) }
        override fun isPauseScreen() = false
        override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
            super.render(g, mx, my, delta)
            g.drawCenteredString(font, title, width / 2, 20, LightTheme.TEXT)
            g.drawCenteredString(font, "지면 기준 높이 · 최소 / 최대 (블록)", width / 2, 46, LightTheme.TEXT)
            g.drawCenteredString(font, error, width / 2, 132, LightTheme.BAD)
        }
    }
    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        val pane = when {
            catalog.contains(mouseX, mouseY) -> catalog
            detail.contains(mouseX, mouseY) -> detail
            else -> return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        }
        if (pane.scroll(scrollY)) rebuildWidgets()
        return true
    }
    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        LightTheme.split(g, width, height, sidebar)
        labels.forEach { (_, y) ->
            val hover = mx in detail.x until width - 12 && my in y until y + 18
            g.fill(detail.x, y, width - 12, y + 18, if (hover) LightTheme.ACCENT_SOFT else LightTheme.ACCENT_PALE)
            if (hover) LightTheme.accentMark(g, detail.x, y, 18)
        }
    }
    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.render(g, mx, my, delta)
        val region = state["region"].asString.ifEmpty { "영역 없음" }
        val count = state["count"].asInt
        val slot = state["slot"].asInt
        val x = detail.x
        val counter = if (query.isBlank()) "스폰 $count" else "${results.size} / $count"
        g.drawString(font, counter, 7, 10, LightTheme.TEXT, false)
        if (visibleRows.isEmpty()) {
            val empty = when {
                entries.size < count -> "목록 불러오는 중…"
                count == 0 -> "등록된 항목 없음"
                else -> "검색 결과 없음"
            }
            g.drawString(font, empty, 10, 80, LightTheme.TEXT_DIM, false)
        }
        for ((row, y) in visibleRows) {
            val selected = row.index == slot
            val color = when (row.tier) {
                "boss" -> 0xFFE75455.toInt()
                "ultra-rare" -> 0xFF995BE2.toInt()
                "rare" -> 0xFF488CDB.toInt()
                "uncommon" -> 0xFF35A681.toInt()
                else -> 0xFF8996A6.toInt()
            }
            val left = catalog.x + 4
            g.fill(left, y + 5, left + 2, y + 27, color)
            PokemonSpecies.getByName(row.id.substringAfter(':'))?.let { species ->
                g.enableScissor(left + 3, y + 2, left + 32, y + 30)
                DexModels.portrait(g, species, emptySet(), left + 17f, y + 1f, 28f, false,
                    (minecraft?.player?.tickCount ?: 0) + delta)
                g.disableScissor()
            }
            val room = catalog.width - 42
            val name = "${row.index + 1}. ${row.name}"
            val area = habitats[row.area] ?: row.area
            val info = "Lv.${row.level} · $area"
            val full = "$info · ${tiers[row.tier] ?: row.tier}"
            g.drawString(font, font.plainSubstrByWidth(name, room), left + 34, y + 5,
                if (selected) -1 else LightTheme.TEXT, false)
            g.drawString(font, font.plainSubstrByWidth(if (font.width(full) <= room) full else info, room),
                left + 34, y + 18, if (selected) -1 else LightTheme.TEXT_DIM, false)
        }
        val short = font.plainSubstrByWidth(region, sidebar - 60)
        g.drawString(font, short, (sidebar - font.width(short)) / 2, 30, LightTheme.ACCENT_TEXT, false)
        val header = if (slot == count) "새 항목" else "항목 ${slot + 1} / $count"
        LightTheme.accentMark(g, x, 10, 10)
        g.drawString(font, font.plainSubstrByWidth(header + if (dirty) "  · 미저장" else "", width - x - 102),
            x + 5, 11, if (dirty) 0xFFB76913.toInt() else LightTheme.TEXT, false)
        labels.forEach { (label, y) -> g.drawString(font, label, x + 5, y + 5, LightTheme.TEXT, false) }
        catalog.renderBar(g)
        detail.renderBar(g)
        val status = message.ifEmpty { "현재 야생 ${state["population"].asInt}마리 · 가중치는 같은 등급 내 상대 비율" }
        g.drawString(font, font.plainSubstrByWidth(status, detail.width), x, height - 41, LightTheme.TEXT_DIM, false)
        if (my in height - 45..height - 30 && mx >= x) g.renderTooltip(font, font.split(Component.literal(status), width - 24), mx, my)
        if (my in 25..43 && mx in 29 until sidebar - 28) g.renderTooltip(font, Component.literal(region), mx, my)
    }
    companion object {
        fun register() {
            WagyumonClientNetwork.receive(SpawnEditView.TYPE) { packet, client ->
                val data = JsonParser.parseString(packet.json).asJsonObject
                if (data.has("monitor")) {
                    (client.screen as? LiveDensity)?.receive(data)
                    return@receive
                }
                val screen = client.screen as? SpawnEditorScreen
                if (screen != null) screen.update(data)
                else if (data.has("catalog")) return@receive
                else if (!data.has("error")) client.setScreen(SpawnEditorScreen(data))
                else client.player?.sendSystemMessage(Component.literal(data["error"].asString))
            }
        }
    }
}
