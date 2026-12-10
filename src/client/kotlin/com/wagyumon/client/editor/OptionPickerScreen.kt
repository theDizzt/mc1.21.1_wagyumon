package com.wagyumon.client.editor

import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.ObjectSelectionList
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * 검색해서 하나를 고르는 창. 더블클릭 또는 [선택] 으로 고르고, [취소]/ESC 로 돌아간다.
 *
 * @param preferred 추천 목록(이 종의 특성, 배울 수 있는 기술 등). 있으면 ★ 를 붙여 위에 보여 주고,
 *                  [추천만] 버튼으로 추천만 볼 수 있다.
 */
class OptionPickerScreen(
    private val parent: Screen,
    title: Component,
    private val all: List<Option>,
    private val current: String,
    private val preferred: Set<String> = emptySet(),
    private val preferredLabel: String = "추천만",
    /** 줄 앞에 그릴 것 (기술 타입 아이콘 등). 그린 너비를 돌려준다. 줄 높이는 14px. */
    private val decorate: ((GuiGraphics, Option, Int, Int) -> Int)? = null,
    /** 줄 오른쪽(ID 대신)에 보일 글자. null 이면 ID. */
    private val detail: ((Option) -> String?)? = null,
    private val onPick: (String) -> Unit,
) : Screen(title), LightEditor {
    private lateinit var search: EditBox
    private lateinit var list: OptionList
    private var preferredOnly = preferred.isNotEmpty()

    override fun init() {
        val listTop = 52
        search = EditBox(font, width / 2 - 150, 26, 300, 18, Component.literal("검색"))
        search.setHint(Component.literal("이름 또는 ID 로 검색"))
        search.setTextColor(LightTheme.TEXT)
        search.setResponder { refresh() }
        addRenderableWidget(search)

        list = OptionList(minecraft!!, width, height - listTop - 34, listTop)
        addRenderableWidget(list)

        val bottom = height - 28
        if (preferred.isNotEmpty()) {
            // 추천만 보는 중이면 채운 버튼
            addRenderableWidget(LightTheme.button(width / 2 - 154, bottom, 100, 18, toggleLabel(), filled = preferredOnly) {
                preferredOnly = !preferredOnly
                rebuildWidgets()
            })
        }
        addRenderableWidget(LightTheme.button(width / 2 - 50, bottom, 100, 18, "선택", filled = true) { pick(list.selected?.option) })
        addRenderableWidget(LightTheme.button(width / 2 + 54, bottom, 100, 18, "취소") { onClose() })

        setInitialFocus(search)
        refresh()
    }

    private fun toggleLabel() = if (preferredOnly) preferredLabel else "전체 보기"

    private fun refresh() {
        val query = search.value.trim().lowercase()
        val shown = all.asSequence()
            .filter { !preferredOnly || it.id in preferred || it.id.isEmpty() }
            .filter { query.isEmpty() || it.label.lowercase().contains(query) || it.id.lowercase().contains(query) }
            .sortedBy { if (it.id.isEmpty()) 0 else if (it.id in preferred) 1 else 2 }
            .toList()
        list.show(shown)
    }

    private fun pick(option: Option?) {
        if (option == null) return
        onPick(option.id)
        minecraft!!.setScreen(parent)
    }

    override fun onClose() {
        minecraft!!.setScreen(parent)
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        LightTheme.screen(g, width, height)
    }

    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(graphics, mouseX, mouseY, partialTick)
        val t = com.wagyumon.client.pokedex.DexDraw.bold(title.string)
        graphics.drawString(font, t, (width - font.width(t)) / 2, 10, LightTheme.TEXT, false)
    }

    private inner class OptionList(mc: Minecraft, width: Int, height: Int, y: Int) :
        ObjectSelectionList<OptionEntry>(mc, width, height, y, 14) {
        fun show(options: List<Option>) {
            val entries = options.map(::OptionEntry)
            replaceEntries(entries)
            setSelected(entries.firstOrNull { it.option.id == current })
            selected?.let(::ensureVisible) ?: run { scrollAmount = 0.0 }
        }

        override fun getRowWidth() = if (detail != null) 360 else 300

        // 밝은 화면: 바닐라의 어두운 목록 바탕·구분선 대신 옅은 판, 고른 줄은 옅은 파랑
        override fun renderListBackground(g: GuiGraphics) {
            g.fill(rowLeft - 4, y, rowLeft + rowWidth + 4, y + height, 0xC8F4F6F9.toInt())
        }

        override fun renderListSeparators(g: GuiGraphics) {
            g.fill(rowLeft - 4, y, rowLeft + rowWidth + 4, y + 1, LightTheme.DIVIDER)
            g.fill(rowLeft - 4, y + height - 1, rowLeft + rowWidth + 4, y + height, LightTheme.DIVIDER)
        }

        override fun renderSelection(g: GuiGraphics, top: Int, width: Int, height: Int, outerColor: Int, innerColor: Int) {
            val left = x + (this.width - width) / 2
            g.fill(left, top - 2, left + width, top + height + 2, LightTheme.ACCENT_SOFT)
            g.fill(left, top - 2, left + 2, top + height + 2, LightTheme.ACCENT)
        }
    }

    private inner class OptionEntry(val option: Option) : ObjectSelectionList.Entry<OptionEntry>() {
        private var lastClick = 0L

        override fun render(
            graphics: GuiGraphics, index: Int, top: Int, left: Int, width: Int, height: Int,
            mouseX: Int, mouseY: Int, hovering: Boolean, partialTick: Float,
        ) {
            val star = if (option.id in preferred) "§6★ §r" else ""
            val color = if (option.id == current) LightTheme.ACCENT_TEXT else LightTheme.TEXT
            val offset = decorate?.invoke(graphics, option, left + 2, top)?.let { it + 3 } ?: 0
            graphics.drawString(font, star + option.label, left + 2 + offset, top + 2, color, false)
            if (option.id.isNotEmpty()) {
                val idText = detail?.invoke(option) ?: option.id.removePrefix("cobblemon:").removePrefix("minecraft:")
                graphics.drawString(font, idText, left + width - font.width(idText) - 4, top + 2, LightTheme.TEXT_FAINT, false)
            }
        }

        override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
            list.setSelected(this)
            val now = Util.getMillis()
            if (now - lastClick < 250) pick(option)
            lastClick = now
            return true
        }

        override fun getNarration(): Component = Component.literal(option.label)
    }
}
