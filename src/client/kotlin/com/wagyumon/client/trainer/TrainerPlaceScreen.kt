package com.wagyumon.client.trainer

import com.wagyumon.client.editor.EditorScroll
import com.wagyumon.client.editor.EditorTheme
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.trainer.TrainerPlaceView
import com.wagyumon.feature.trainer.TrainerPlacementRequest
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * [01] Wand placement: the admin right-clicked the ground with the trainer editor tool. Pick a saved trainer to place
 * there, or create a new one (blank or from a preset; the server assigns an `npc_0001`-style ID and opens the editor).
 * The server remembers the spot; this screen only sends the choice.
 */
class TrainerPlaceScreen(private val view: TrainerPlaceView) : Screen(Component.literal("트레이너 배치")) {
    private data class Row(val label: String, val tip: String, val kind: String, val id: String, val search: String)
    private val rows: List<Row> = buildList {
        add(Row("+ 새 트레이너 (빈 설정)", "기본 설정으로 새 트레이너를 만들어 배치하고 편집기를 엽니다.", "blank", "", "새 빈"))
        view.presets.forEach { add(Row("+ 새로: ${it.name}", "프리셋 '${it.id}'으로 새 트레이너를 만들어 배치하고 편집기를 엽니다.", "preset", it.id, "새 ${it.name} ${it.id}")) }
        view.trainers.forEach {
            add(Row("${it.name} · ${it.id}${if (it.placed > 0) " (배치 ${it.placed})" else ""}",
                "저장된 트레이너 '${it.id}'를 여기에 배치합니다. 같은 ID의 NPC는 설정을 함께 씁니다.", "trainer", it.id, "${it.name} ${it.id}"))
        }
    }
    private val scroll = EditorScroll(22)
    private var query = ""
    private lateinit var search: EditBox
    private val listWidgets = mutableListOf<AbstractWidget>()
    private var panelW = 0
    private var left = 0

    override fun init() {
        panelW = minOf(width - 20, 380)
        left = (width - panelW) / 2
        search = EditBox(font, left + 8, 30, panelW - 16, 18, Component.literal("검색"))
        search.setHint(Component.literal("트레이너·프리셋 이름 또는 ID 검색"))
        search.value = query
        search.setResponder { query = it; scroll.reset(); layoutList() }
        addRenderableWidget(search)
        addRenderableWidget(Button.builder(Component.literal("취소")) { onClose() }.bounds(width / 2 - 40, height - 26, 80, 20).build())
        setInitialFocus(search)
        layoutList()
    }

    private fun layoutList() {
        listWidgets.forEach(::removeWidget); listWidgets.clear()
        scroll.begin(left + 8, 54, panelW - 24, height - 32)
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        rows.filter { row -> words.all { row.search.lowercase().contains(it) || row.label.lowercase().contains(it) } }.forEach { row ->
            val y = scroll.row(20, 2) ?: return@forEach
            val button = Button.builder(Component.literal(font.plainSubstrByWidth(row.label, panelW - 36))) { pick(row) }
                .bounds(left + 8, y, panelW - 24, 20).build()
            button.tooltip = Tooltip.create(Component.literal(row.tip))
            listWidgets += addRenderableWidget(button)
        }
        if (scroll.finish()) layoutList()
    }

    private fun pick(row: Row) {
        if (!WagyumonClientNetwork.send(TrainerPlacementRequest(row.kind, row.id))) return
        minecraft!!.setScreen(null)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scroll.contains(mouseX, mouseY) && scroll.scroll(scrollY)) { layoutList(); return true }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }
    override fun isPauseScreen() = false

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        EditorTheme.frame(g, left, 4, left + panelW, height - 30)
    }
    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawString(font, "트레이너 배치 · %.1f %.1f %.1f".format(java.util.Locale.ROOT, view.x, view.y, view.z), left + 10, 10, 0xFFFFFF, false)
        g.drawString(font, "나를 바라보는 방향으로 세웁니다.", left + 10, 20, 0xBBD0DE, false)
        scroll.renderBar(g)
    }
}
