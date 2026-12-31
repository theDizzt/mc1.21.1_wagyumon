package com.wagyumon.client.stats

import com.wagyumon.client.editor.LightTheme
import com.wagyumon.client.pokedex.DexDraw

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.stats.StatsPayload
import net.minecraft.client.gui.GuiGraphics
import org.lwjgl.glfw.GLFW
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * 플레이어 기록 화면. 서버가 보내는 "이름: 값" 줄을 읽어 왼쪽 요약 패널 + 오른쪽 2열 표로 보여 준다.
 * ": " 가 없는 줄은 안내 문구로 집계 기준 화면에서 보여 준다.
 */
class StatsScreen(private val data: StatsPayload) : Screen(Component.literal("기록")), com.wagyumon.client.editor.LightEditor {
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
            Section("통신 기록", values.filterKeys { it !in used }.map { Stat(it.key, it.value) }).takeIf { it.stats.isNotEmpty() },
        )
    }

    private fun number(key: String) = values[key]?.filter(Char::isDigit)?.toIntOrNull()
    private fun winRate(): Int? {
        val won = number("배틀 승리") ?: return null
        val lost = number("배틀 패배") ?: return null
        return if (won + lost == 0) null else (won * 100L / (won.toLong() + lost)).toInt()
    }

    private var guide = false
    private var scroll = 0
    private var limit = 0
    private var dragging = false
    private val body get() = top + 31
    private val bottom get() = top + panelH - 8
    private val right get() = left + panelW - 8
    private val main get() = left + sideW + 18
    private val muted = 0xFFB6CCE6.toInt()
    private val mint = 0xFF63E4CB.toInt()
    private val blue = 0xFF3978CE.toInt()
    private val purple = 0xFF7854C2.toInt()
    private val teal = 0xFF107D76.toInt()

    override fun init() {
        panelW = minOf(500, width - 16)
        panelH = minOf(286, height - 16)
        left = (width - panelW) / 2
        top = (height - panelH) / 2
        dragging = false
        if (notes.isNotEmpty()) addRenderableWidget(LightTheme.button(right - 81, top + 5, 61, 18,
            if (guide) "기록 보기" else "집계 기준", filled = guide) {
            guide = !guide
            scroll = 0
            rebuildWidgets()
        })
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(right, top + 5) { onClose() })
    }

    override fun isPauseScreen() = false

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        g.fill(0, 0, width, height, 0x55102136)
        DexDraw.roundRect(g, left, top + 2, panelW, panelH, 0x550B1427, 7f)
        DexDraw.roundRect(g, left, top, panelW, panelH, -1, 7f)
        g.fill(left + 8, top + 27, right, top + 28, LightTheme.DIVIDER)
    }

    private fun text(g: GuiGraphics, s: String, x: Int, y: Int, room: Int, ink: Int, size: Float = 1f, end: Boolean = false) {
        val component = DexDraw.bold(s)
        val w = font.width(component).coerceAtLeast(1)
        val scale = minOf(size, room.coerceAtLeast(1).toFloat() / w)
        DexDraw.scaled(g, font, component, x + if (end) room - w * scale else 0f,
            y + (size - scale) * 4f, scale, ink)
    }

    private fun ratio(value: String): Float {
        if (value == "최대") return 1f
        val parts = value.split("/").map { it.filter(Char::isDigit).toFloatOrNull() ?: 0f }
        return if (parts.size == 2 && parts[1] > 0) (parts[0] / parts[1]).coerceIn(0f, 1f) else 0f
    }

    private fun profile(g: GuiGraphics) {
        val x = left + 8
        val l = x + 9
        val w = sideW - 18
        val h = bottom - body
        val navy = 0xFF192A47.toInt()
        DexDraw.roundRect(g, x, body, sideW, h, navy, 5f, 0xFF254368.toInt())
        fun at(f: Float) = body + (h * f).toInt()
        fun pair(label: String, value: String, y: Int, color: Int = -1) {
            val split = minOf(w / 2, font.width(DexDraw.bold(label)) + 1)
            text(g, label, l, y, split, muted)
            text(g, value, l + split + 3, y, w - split - 3, color, end = true)
        }
        fun bar(y: Int, fill: Float, color: Int) {
            DexDraw.roundRect(g, l, y, w, 3, 0xFF40597C.toInt(), 1.5f)
            DexDraw.roundRect(g, l, y, (w * fill).toInt(), 3, color, 1.5f)
        }
        val cy = body + 14
        DexDraw.disc(g, l + 6, cy, 6, mint)
        g.fill(l, cy, l + 13, cy + 1, navy)
        DexDraw.disc(g, l + 6, cy, 3, navy)
        DexDraw.disc(g, l + 6, cy, 2, -1)
        text(g, data.name, l + 17, body + 9, w - 17, -1, 1.12f)
        g.fill(l, at(.14f), l + w, at(.14f) + 1, 0x404FBAFF)
        text(g, "플레이 시간", l, at(.17f), w, muted)
        val play = values["플레이 시간"].orEmpty()
        val hours = play.substringBefore("시간", "").trim()
        val rest = play.substringAfter("시간", play).trim()
        val large = if (h < 200) 1.65f else 1.95f
        text(g, if (hours.isEmpty()) "—" else "${hours}시간", l, at(.24f), w, -1, large)
        text(g, rest, l, at(.34f), w, mint)
        pair("레벨", values["트레이너 레벨"] ?: "—", at(.43f))
        val exp = values["경험치"] ?: "—"
        bar(at(.50f), ratio(exp), mint)
        text(g, "EXP  $exp", l, at(.54f), w, muted, .9f)
        pair("소지금", values["포켓달러"] ?: "—", at(.63f), 0xFFFFDC82.toInt())
        pair("여행 시작", values["여행 시작"] ?: "—", at(.71f))
        g.fill(l, at(.80f), l + w, at(.80f) + 1, 0x404FBAFF)
        val rate = winRate()
        pair("배틀 승률", rate?.let { "$it%" } ?: "—", at(.84f), mint)
        bar(at(.93f), (rate ?: 0) / 100f, mint)
    }

    private fun highlights(g: GuiGraphics, w: Int) {
        val keys = listOf("포획", "배틀 승리", "도감 획득")
        val inks = listOf(teal, blue, purple)
        keys.forEachIndexed { i, key ->
            val x = main + (w + 4) * i / 3
            val cw = main + (w + 4) * (i + 1) / 3 - x - 4
            val ink = inks[i]
            DexDraw.roundRect(g, x, body, cw, 37, DexDraw.mix(-1, ink, .10f), 4f)
            text(g, key, x + 5, body + 5, cw - 10, ink)
            val value = values[key] ?: "—"
            val shown = if (cw < 74 && key == "도감 획득" && '/' in value) value.substringBefore('/').trim() + "종" else value
            text(g, shown, x + 5, body + 17, cw - 10, LightTheme.TEXT, 1.35f)
            if (key == "도감 획득") {
                g.fill(x + 5, body + 32, x + cw - 5, body + 34, 0xFFDCD3F2.toInt())
                g.fill(x + 5, body + 32, x + 5 + ((cw - 10) * ratio(value)).toInt(), body + 34, ink)
            }
        }
    }

    private val viewTop get() = body + if (guide) 0 else 41
    private val track get() = bottom - viewTop
    private fun thumb() = (track * track / (track + limit)).coerceAtLeast(14)
    private fun drag(my: Double) {
        scroll = ((my - viewTop - thumb() / 2.0) * limit / (track - thumb()).coerceAtLeast(1)).toInt().coerceIn(0, limit)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        LightTheme.accentMark(g, left + 9, top + 8, 11)
        text(g, "트레이너 기록", left + 16, top + 8, panelW - 140, LightTheme.TEXT, 1.15f)
        profile(g)
        val w = right - main - 6
        if (!guide) highlights(g, w)
        val lines = if (guide) notes.map { font.split(Component.literal(it), w - 21) } else emptyList()
        val columns = if (w >= 254) 2 else 1
        val rowHeight = if (track >= 194) 19 else 16
        val content = if (guide) 23 + lines.sumOf { it.size * 12 + 10 }
            else sections.sumOf { 19 + rowHeight * ((it.stats.size + columns - 1) / columns) }
        limit = (content - track).coerceAtLeast(0)
        scroll = scroll.coerceIn(0, limit)
        var y = viewTop - scroll
        g.enableScissor(main, viewTop, right, bottom)
        fun heading(name: String, ink: Int) {
            val title = DexDraw.bold(name)
            g.fill(main, y + 5, main + 2, y + 14, ink)
            g.drawString(font, title, main + 6, y + 5, LightTheme.TEXT, false)
            g.fill(main + font.width(title) + 12, y + 9, main + w, y + 10, LightTheme.DIVIDER)
            y += 19
        }
        if (guide) {
            heading("기록 집계 기준", blue)
            lines.forEachIndexed { i, paragraph ->
                text(g, (i + 1).toString(), main + 3, y + 4, 10, blue)
                paragraph.forEach {
                    g.drawString(font, it, main + 17, y + 4, LightTheme.TEXT, false)
                    y += 12
                }
                y += 10
            }
        } else for (section in sections) {
            val ink = when (section.title) {
                "전투 기록" -> blue
                "수집 기록" -> teal
                else -> purple
            }
            heading(section.title, ink)
            val cell = (w - (columns - 1) * 6) / columns
            section.stats.chunked(columns).forEachIndexed { index, row ->
                row.forEachIndexed { col, stat ->
                    val x = main + col * (cell + 6)
                    val hover = mouseX in x until x + cell && mouseY in y until y + rowHeight && mouseY in viewTop until bottom
                    if (hover || index % 2 == 0) DexDraw.roundRect(g, x, y, cell, rowHeight - 1,
                        if (hover) DexDraw.mix(-1, ink, .12f) else LightTheme.PANEL, 2f)
                    val valueW = minOf(font.width(DexDraw.bold(stat.value)), cell / 2)
                    val ty = y + (rowHeight - 9) / 2
                    text(g, stat.label, x + 5, ty, cell - valueW - 14, if (hover) ink else 0xFF55657A.toInt())
                    text(g, stat.value, x + cell - valueW - 5, ty, valueW, if (hover) ink else LightTheme.TEXT, end = true)
                }
                y += rowHeight
            }
        }
        g.disableScissor()
        if (limit > 0) LightTheme.scrollBar(g, right - 3, viewTop, bottom, viewTop + (track - thumb()) * scroll / limit, thumb())
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (limit == 0 || scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        scroll = (scroll - (scrollY * 24).toInt()).coerceIn(0, limit)
        return true
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (button == 0 && limit > 0 && mouseX >= right - 6 && mouseX <= right + 3 && mouseY >= viewTop && mouseY < bottom) {
            dragging = true
            drag(mouseY)
            return true
        }
        return super.mouseClicked(mouseX, mouseY, button)
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
        if (dragging) { drag(mouseY); return true }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY)
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        dragging = false
        return super.mouseReleased(mouseX, mouseY, button)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        scroll = when (keyCode) {
            GLFW.GLFW_KEY_PAGE_DOWN -> scroll + track - 16
            GLFW.GLFW_KEY_PAGE_UP -> scroll - track + 16
            GLFW.GLFW_KEY_HOME -> 0
            GLFW.GLFW_KEY_END -> limit
            else -> return super.keyPressed(keyCode, scanCode, modifiers)
        }.coerceIn(0, limit)
        return true
    }
}

object StatsClient {
    fun register() {
        WagyumonClientNetwork.receive(StatsPayload.TYPE) { payload, client ->
            if (client.player != null && client.level != null) client.setScreen(StatsScreen(payload))
        }
    }
}
