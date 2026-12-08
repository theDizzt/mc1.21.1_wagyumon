package com.wagyumon.client.spawn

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

class SpawnEditorScreen(private var state: JsonObject) : Screen(Component.literal("영역 포켓몬 스폰 편집")) {
    private var pokemon = ""
    private var min = "5"
    private var max = "10"
    private var weight = "10"
    private var habitat = "land"
    private var bucket = "common"
    private var dirty = false
    private var waiting = false
    private var ticks = 0
    private var message = ""
    private val w get() = (width - 16).coerceAtMost(480)
    private val x get() = (width - w) / 2
    private val half get() = (w - 24) / 2
    init { load() }
    private fun load() {
        pokemon = state["pokemon"].asString
        val level = state["level"].asString.split('-')
        min = level.first(); max = level.last()
        weight = state["weight"].asString; habitat = state["habitat"].asString; bucket = state["bucket"].asString
        message = state["message"].asString; dirty = false
    }
    fun update(next: JsonObject) {
        waiting = false
        if (next.has("error")) message = next["error"].asString
        else { state = next; load() }
        rebuildWidgets()
    }
    private fun confirm(text: String, action: () -> Unit) {
        minecraft!!.setScreen(ConfirmScreen({ yes -> minecraft!!.setScreen(this); if (yes) action() }, title, Component.literal(text)))
    }
    private fun navigate(region: String, slot: Int) {
        val action = { request("get", region, slot) }
        if (dirty) confirm("저장하지 않은 입력을 버리고 불러올까요?", action) else action()
    }
    private fun request(action: String, region: String = state["region"].asString, slot: Int = state["slot"].asInt, value: Boolean = false, airRange: IntRange? = null) {
        if (waiting) return
        try {
            val p = JsonObject().apply {
                addProperty("action", action); addProperty("region", region); addProperty("slot", slot)
                addProperty("revision", state["revision"].asString); addProperty("value", value)
                if (airRange != null) { addProperty("min", airRange.first); addProperty("max", airRange.last) }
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
        button("공중 높이", x + w - 88, 7, 80) {
            val open = { minecraft!!.setScreen(AirHeightScreen(state["airMin"].asInt, state["airMax"].asInt)) }
            if (dirty) confirm("높이를 저장하면 현재 미저장 항목 입력을 다시 불러옵니다. 계속할까요?", open) else open()
        }
        button("◀", x + 8, 28, 22) { navigate(state["previous"].asString, 0) }
        button("▶", x + w - 30, 28, 22) { navigate(state["next"].asString, 0) }
        val region = state["region"].asString
        val slot = state["slot"].asInt
        val count = state["count"].asInt
        button("이전 항목", x + 8, 50, half) { navigate(region, (slot - 1).coerceAtLeast(0)) }
        button("다음 / 추가", x + 16 + half, 50, half) { navigate(region, (slot + 1).coerceAtMost(count)) }
        field("포켓몬 ID / 속성 (예: pikachu)", pokemon, x + 8, 84, w - 16, 2048) { pokemon = it }
        field("최소 레벨", min, x + 8, 118, half / 2 - 2, 3) { min = it }
        field("최대 레벨", max, x + 10 + half / 2, 118, half / 2 - 2, 3) { max = it }
        field("상대 가중치 (퍼센트 아님)", weight, x + 16 + half, 118, half, 20) { weight = it }
        val habitats = listOf("land", "water", "air", "surface", "seafloor", "lava")
        val names = listOf("육상", "수중", "공중", "수면", "물 바닥", "용암 바닥")
        button(names.getOrNull(habitats.indexOf(habitat)) ?: habitat, x + 8, 142, half) {
            habitat = habitats[(habitats.indexOf(habitat) + 1) % habitats.size]; dirty = true; rebuildWidgets()
        }
        val buckets = listOf("common", "uncommon", "rare", "ultra-rare", "boss")
        button("희귀도: $bucket", x + 16 + half, 142, half) {
            bucket = buckets[(buckets.indexOf(bucket) + 1) % buckets.size]; dirty = true; rebuildWidgets()
        }
        val policyWidth = (w - 24) / 3
        button("영역 스폰: " + if (state["enabled"].asBoolean) "ON" else "OFF", x + 8, 166, policyWidth) {
            confirm("전체 영역 스폰 활성 상태를 변경할까요? 저장하지 않은 입력은 다시 불러옵니다.") { request("enabled", value = !state["enabled"].asBoolean) }
        }
        button("전역 차단: " + if (state["blockDefault"].asBoolean) "ON" else "OFF", x + 12 + policyWidth, 166, policyWidth) {
            confirm("기본 자연 스폰 전역 차단을 변경할까요? ON이면 영역 안팎의 기본 스폰을 막고 등록 목록만 생성합니다. 영역 스폰이 켜져 있어야 적용됩니다. 미저장 입력은 다시 불러옵니다.") {
                request("blockDefault", value = !state["blockDefault"].asBoolean)
            }
        }
        button(if (state["blockDefault"].asBoolean) "영역: 전역 우선" else "영역 기본: " + if (state["replace"].asBoolean) "차단" else "허용", x + 16 + policyWidth * 2, 166, policyWidth) {
            confirm("이 영역의 기본 자연 스폰 정책을 변경할까요? 저장하지 않은 입력은 다시 불러옵니다.") { request("replace", value = !state["replace"].asBoolean) }
        }.active = !state["blockDefault"].asBoolean
        val bw = (w - 28) / 4
        button("저장", x + 8, height - 28, bw) { request("save") }
        button("삭제", x + 12 + bw, height - 28, bw) {
            if (slot < count) confirm("현재 스폰 항목을 삭제할까요?") { request("delete") }
        }
        button("새로고침", x + 16 + bw * 2, height - 28, bw) { navigate(region, slot) }
        button("닫기", x + 20 + bw * 3, height - 28, bw) { onClose() }
    }
    override fun onClose() {
        if (dirty) confirm("저장하지 않은 입력을 버리고 닫을까요?") { minecraft!!.setScreen(null) }
        else super.onClose()
    }
    override fun tick() {
        if (waiting && ++ticks > 200) { waiting = false; message = "응답 지연. 새로고침으로 저장 여부를 확인하세요." }
    }
    override fun isPauseScreen() = false
    private inner class AirHeightScreen(low: Int, high: Int) : Screen(Component.literal("영역 공중 높이")) {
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
            }.bounds(left, 100, 95, 20).build())
            addRenderableWidget(Button.builder(Component.literal("취소")) { onClose() }.bounds(left + 105, 100, 95, 20).build())
        }
        override fun onClose() { minecraft!!.setScreen(this@SpawnEditorScreen) }
        override fun isPauseScreen() = false
        override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
            super.render(g, mx, my, delta)
            g.drawCenteredString(font, title, width / 2, 20, 0xFFFFFF)
            g.drawCenteredString(font, "지면 기준 높이 · 최소 / 최대 (블록)", width / 2, 46, 0xFFFFFF)
            g.drawCenteredString(font, error, width / 2, 132, 0xFFAAAA)
        }
    }
    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.renderBackground(g, mx, my, delta)
        g.fill(x, 4, x + w, height - 4, 0xF0203440.toInt())
    }
    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.render(g, mx, my, delta)
        fun text(s: String, y: Int) { g.drawString(font, font.plainSubstrByWidth(s, w - 16), x + 8, y, 0xE0F6FF, false) }
        text(title.string, 12)
        g.drawCenteredString(font, font.plainSubstrByWidth(state["region"].asString.ifEmpty { "영역을 먼저 생성하세요" }, w - 76), width / 2, 33, 0xFFFFFF)
        text("항목 ${state["slot"].asInt + 1} / ${state["count"].asInt} · 포켓몬 ID / 속성", 73)
        text("최소 / 최대 레벨                         상대 가중치", 107)
        text(message.ifEmpty { "희귀도·가중치는 상대 추첨 기준입니다." }, height - 43)
        if (my in height - 45..height - 30 && message.isNotEmpty()) g.renderTooltip(font, font.split(Component.literal(message), w - 16), mx, my)
    }
    companion object {
        fun register() {
            WagyumonClientNetwork.receive(SpawnEditView.TYPE) { packet, client ->
                val data = JsonParser.parseString(packet.json).asJsonObject
                val screen = client.screen as? SpawnEditorScreen
                if (screen != null) screen.update(data)
                else if (!data.has("error")) client.setScreen(SpawnEditorScreen(data))
                else client.player?.sendSystemMessage(Component.literal(data["error"].asString))
            }
        }
    }
}
