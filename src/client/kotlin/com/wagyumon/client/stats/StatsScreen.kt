package com.wagyumon.client.stats

import com.wagyumon.client.editor.EditorTheme
import com.wagyumon.client.editor.ThemedEditor
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.stats.StatsPayload
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * 플레이어 기록 화면. 서버가 보내는 "이름: 값" 줄을 읽어 왼쪽 요약 패널 + 오른쪽 2열 표로 보여 준다.
 * ": " 가 없는 줄은 안내 문구로 오른쪽 아래에 모은다.
 */
class StatsScreen(private val data: StatsPayload) : Screen(Component.literal("기록")), ThemedEditor {
    private class Stat(val label: String, val value: String)
    private class Section(val title: String, val stats: List<Stat>)

    private val values = LinkedHashMap<String, String>()
    private val notes = ArrayList<String>()
    private val sections: List<Section>

    private var panelW = 0
    private var panelH = 0
    private var left = 0
    private var top = 0
    private val sideW get() = (panelW * 0.3).toInt().coerceIn(110, 150)

    init {
        data.rows.forEach { row ->
            val cut = row.indexOf(": ")
            if (cut < 0) { notes += row; return@forEach }
            val key = row.substring(0, cut).trim().removePrefix("- ").trim()
            var value = row.substring(cut + 2).trim()
            // "123종 (획득한 종 포함)" → 값은 짧게, 괄호 설명은 안내 문구로.
            val paren = value.indexOf(" (")
            if (paren > 0 && value.endsWith(")")) {
                notes += "$key: ${value.substring(paren + 2, value.length - 1)}"
                value = value.substring(0, paren)
            }
            values[key] = value
        }
        val battle = listOf("배틀 승리" to "배틀 승리", "배틀 패배" to "배틀 패배", "야생" to "야생 승리",
            "플레이어" to "플레이어 승리", "트레이너" to "트레이너 승리")
        val collect = listOf("포획" to "포획", "이로치 포획" to "이로치 포획", "진화" to "진화",
            "직접 포획한 종류" to "직접 포획 종류", "도감 발견" to "도감 발견", "도감 획득" to "도감 획득")
        val summary = setOf("여행 시작", "플레이 시간", "포켓달러", "트레이너 레벨", "경험치")
        val used = (battle + collect).map { it.first }.toSet() + summary
        fun pick(list: List<Pair<String, String>>) = list.mapNotNull { (k, label) -> values[k]?.let { Stat(label, it) } }
        val battleStats = pick(battle).toMutableList()
        winRate()?.let { battleStats += Stat("승률", "$it%") }
        sections = listOfNotNull(
            Section("전투 기록", battleStats).takeIf { it.stats.isNotEmpty() },
            Section("수집 기록", pick(collect)).takeIf { it.stats.isNotEmpty() },
            Section("기타", values.filterKeys { it !in used }.map { Stat(it.key, it.value) }).takeIf { it.stats.isNotEmpty() },
        )
    }

    private fun number(key: String) = values[key]?.filter(Char::isDigit)?.toIntOrNull()
    private fun winRate(): Int? {
        val won = number("배틀 승리") ?: return null
        val lost = number("배틀 패배") ?: return null
        return if (won + lost == 0) null else won * 100 / (won + lost)
    }

    override fun init() {
        panelW = minOf(460, width - 16).coerceAtLeast(260)
        panelH = minOf(280, height - 16).coerceAtLeast(160)
        left = (width - panelW) / 2
        top = (height - panelH) / 2
        addRenderableWidget(Button.builder(Component.literal("닫기")) { onClose() }
            .bounds(left + panelW - 38, top + 4, 32, 14).build())
    }

    override fun isPauseScreen() = false

    // super.render 가 배경 블러를 먼저 그리므로 패널은 배경 단계에서, 글자는 super.render 뒤에 그린다.
    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        g.fill(0, 0, width, height, 0x66000000)
        EditorTheme.frame(g, left, top, left + panelW, top + panelH)
        val bodyTop = top + EditorTheme.HEADER_HEIGHT + 9
        g.fill(left + 5, bodyTop, left + 5 + sideW, top + panelH - 5, EditorTheme.PANEL)
        g.fill(left + 9 + sideW, bodyTop, left + panelW - 5, top + panelH - 5, EditorTheme.PANEL_LIGHT)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawString(font, title, left + 10, top + 7, EditorTheme.TEXT, false)
        g.drawString(font, "기록 조회", left + 14 + font.width(title), top + 7, EditorTheme.TEXT_FAINT, false)
        val bodyTop = top + EditorTheme.HEADER_HEIGHT + 9
        renderSide(g, left + 5, bodyTop, sideW, top + panelH - 5)
        renderMain(g, left + 9 + sideW, bodyTop, left + panelW - 5, top + panelH - 5, mouseX, mouseY)
    }

    private fun renderSide(g: GuiGraphics, x: Int, y0: Int, w: Int, bottom: Int) {
        val inner = x + 6
        val innerW = w - 12
        var y = y0 + 6
        g.drawString(font, font.plainSubstrByWidth(data.name, innerW), inner, y, EditorTheme.TEXT_DIM, false)
        y += 13

        // 큰 글씨: 플레이 시간 중 시간 단위.
        val play = values["플레이 시간"]
        val hours = play?.substringBefore("시간", "")?.takeIf { it.isNotEmpty() && play.contains("시간") }
        val big = if (hours != null) "${hours}h" else "-"
        g.pose().pushPose()
        g.pose().translate(inner.toFloat(), y.toFloat(), 0f)
        g.pose().scale(2.5f, 2.5f, 1f)
        g.drawString(font, big, 0, 0, EditorTheme.TEXT, false)
        g.pose().popPose()
        g.drawString(font, "플레이", x + w - 6 - font.width("플레이"), y + 13, EditorTheme.TEXT_FAINT, false)
        y += 25
        g.fill(inner, y, inner + innerW, y + 3, EditorTheme.HEADER_LINE)
        y += 6
        val rest = play?.substringAfter("시간 ", play)?.trim() ?: "기록 없음"
        g.drawString(font, font.plainSubstrByWidth(rest, innerW), inner, y, EditorTheme.TEXT_DIM, false)
        y += 15

        // 트레이너 레벨·경험치 막대, 포켓달러.
        if (values["트레이너 레벨"] != null || values["포켓달러"] != null) {
            val half0 = (innerW - 4) / 2
            card(g, inner, y, half0, "트레이너 레벨", values["트레이너 레벨"] ?: "-")
            card(g, inner + half0 + 4, y, innerW - half0 - 4, "포켓달러", values["포켓달러"] ?: "-")
            y += 28
            val exp = values["경험치"]
            if (exp != null) {
                val parts = exp.split("/").map { it.filter(Char::isDigit).toLongOrNull() }
                val ratio = if (parts.size == 2 && parts[0] != null && parts[1] != null && parts[1]!! > 0) parts[0]!!.toFloat() / parts[1]!! else if (exp == "최대") 1f else 0f
                g.fill(inner, y, inner + innerW, y + 3, EditorTheme.HEADER_LINE)
                g.fill(inner, y, inner + (innerW * ratio.coerceIn(0f, 1f)).toInt(), y + 3, EditorTheme.ACCENT)
                y += 5
                g.drawString(font, font.plainSubstrByWidth("경험치 $exp", innerW), inner, y, EditorTheme.TEXT_FAINT, false)
                y += 12
            }
        }

        // 두 칸 카드: 여행 시작 / 이로치.
        val half = (innerW - 4) / 2
        card(g, inner, y, half, "여행 시작", values["여행 시작"] ?: "-")
        card(g, inner + half + 4, y, innerW - half - 4, "이로치", values["이로치 포획"] ?: "-")
        y += 30

        // 승률 막대.
        if (y + 40 <= bottom) {
            g.drawString(font, "배틀 승률", inner, y, EditorTheme.TEXT_FAINT, false)
            y += 11
            g.fill(inner, y, inner + innerW, y + 34, EditorTheme.CARD)
            val rate = winRate()
            g.drawString(font, "승 ${values["배틀 승리"] ?: "0"} · 패 ${values["배틀 패배"] ?: "0"}", inner + 5, y + 5, EditorTheme.TEXT, false)
            val rateText = rate?.let { "$it%" } ?: "-"
            g.drawString(font, rateText, inner + innerW - 5 - font.width(rateText), y + 5, EditorTheme.ACCENT, false)
            val barX = inner + 5
            val barW = innerW - 10
            g.fill(barX, y + 19, barX + barW, y + 23, EditorTheme.HEADER_LINE)
            if (rate != null) g.fill(barX, y + 19, barX + barW * rate / 100, y + 23, EditorTheme.ACCENT)
            for (i in 1..3) g.fill(barX + barW * i / 4, y + 19, barX + barW * i / 4 + 1, y + 23, EditorTheme.CARD)
            y += 40
        }

        // 도감 카드.
        if (y + 36 <= bottom && (values["도감 획득"] != null || values["도감 발견"] != null)) {
            g.drawString(font, "도감", inner, y, EditorTheme.TEXT_FAINT, false)
            y += 11
            card(g, inner, y, half, "발견", values["도감 발견"] ?: "-")
            card(g, inner + half + 4, y, innerW - half - 4, "획득", values["도감 획득"] ?: "-")
        }
    }

    private fun card(g: GuiGraphics, x: Int, y: Int, w: Int, label: String, value: String) {
        g.fill(x, y, x + w, y + 26, EditorTheme.CARD)
        g.drawString(font, font.plainSubstrByWidth(label, w - 8), x + 4, y + 4, EditorTheme.TEXT_FAINT, false)
        g.drawString(font, font.plainSubstrByWidth(value, w - 8), x + 4, y + 15, EditorTheme.ACCENT, false)
    }

    private fun renderMain(g: GuiGraphics, x1: Int, y0: Int, x2: Int, bottom: Int, mouseX: Int, mouseY: Int) {
        g.enableScissor(x1, y0, x2, bottom)
        val pad = 7
        val inner = x1 + pad
        val innerW = x2 - x1 - pad * 2
        var y = y0 + 7

        // 요약 줄: 핵심 숫자 네 개.
        val summary = listOf("포획" to values["포획"], "배틀 승리" to values["배틀 승리"],
            "도감 획득" to values["도감 획득"], "진화" to values["진화"]).filter { it.second != null }
        if (summary.isNotEmpty()) {
            val slot = innerW / summary.size
            summary.forEachIndexed { i, (label, value) ->
                val lw = font.width("$label ")
                val total = lw + font.width(value!!)
                val sx = inner + slot * i + (slot - total) / 2
                g.drawString(font, label, sx, y, EditorTheme.TEXT, false)
                g.drawString(font, value, sx + lw, y, EditorTheme.ACCENT, false)
            }
            y += 14
            g.fill(inner, y, inner + innerW, y + 1, EditorTheme.DIVIDER)
            y += 6
        }

        val colGap = 6
        val colW = (innerW - colGap) / 2
        val rowH = 14
        sections.forEach { section ->
            g.drawString(font, section.title, inner, y, EditorTheme.TEXT, false)
            val tw = font.width(section.title) + 6
            g.fill(inner + tw, y + 4, inner + innerW, y + 5, EditorTheme.DIVIDER)
            y += 13
            section.stats.chunked(2).forEach { pair ->
                pair.forEachIndexed { col, stat ->
                    val cx = inner + col * (colW + colGap)
                    val hovered = mouseX in cx until cx + colW && mouseY in y until y + rowH && mouseY < bottom
                    if (hovered) g.fill(cx, y, cx + colW, y + rowH, EditorTheme.ROW_HIGHLIGHT)
                    val vw = font.width(stat.value)
                    g.drawString(font, font.plainSubstrByWidth(stat.label, colW - vw - 12), cx + 4, y + 3,
                        if (hovered) EditorTheme.TEXT else EditorTheme.TEXT_DIM, false)
                    g.drawString(font, stat.value, cx + colW - 4 - vw, y + 3, EditorTheme.TEXT, false)
                }
                y += rowH
            }
            y += 6
        }

        // 안내 문구는 아래쪽에 작게.
        if (notes.isNotEmpty()) {
            val lines = notes.flatMap { font.split(Component.literal("· $it"), innerW) }
            var ny = maxOf(y + 2, bottom - 6 - lines.size * 10)
            lines.forEach { line ->
                g.drawString(font, line, inner, ny, EditorTheme.TEXT_FAINT, false)
                ny += 10
            }
        }
        g.disableScissor()
    }
}

object StatsClient {
    fun register() {
        WagyumonClientNetwork.receive(StatsPayload.TYPE) { payload, client ->
            if (client.player != null && client.level != null) client.setScreen(StatsScreen(payload))
        }
    }
}
