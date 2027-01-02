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
open class OptionPickerScreen(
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
) : Screen(title), WidgetEditor {
    override val compactEditor get() = EditorViewport.enabled(parent)
    private lateinit var search: EditBox
    private lateinit var list: OptionList
    private var preferredOnly = preferred.isNotEmpty()
    protected open val previewHeight: Int get() = 0
    protected val selectedOption: Option? get() = list.selected?.option

    override fun init() {
        val listTop = 52 + previewHeight
        val previousQuery = if (::search.isInitialized) search.value else ""
        search = EditBox(font, width / 2 - 150, 26, 300, 18, Component.literal("검색"))
        search.value = previousQuery
        search.setHint(Component.literal("이름 또는 ID 로 검색"))
        search.setTextColor(LightTheme.TEXT)
        search.setResponder { refresh() }
        addRenderableWidget(search)

        list = OptionList(minecraft!!, width, height - listTop - 34, listTop)
        addRenderableWidget(list)

        val bottom = height - 28
        if (preferred.isNotEmpty()) {
            // 추천만 보는 중이면 채운 버튼
            addRenderableWidget(LightTheme.button(width - 212, bottom, 100, 18, toggleLabel(), filled = preferredOnly) {
                preferredOnly = !preferredOnly
                rebuildWidgets()
            })
        }
        addRenderableWidget(LightTheme.button(width - 108, bottom, 100, 18, "선택", filled = true) { pick(list.selected?.option) })
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 3) { onClose() })

        setInitialFocus(search)
        refresh()
    }

    private fun toggleLabel() = if (preferredOnly) preferredLabel else "전체 보기"

    protected open fun acceptsOption(option: Option, query: String) =
        query.isEmpty() || option.label.contains(query, true) || option.id.contains(query, true)

    private fun refresh() {
        val query = search.value.trim().lowercase()
        val shown = all.asSequence()
            .filter { !preferredOnly || it.id in preferred || it.id.isEmpty() }
            .filter { acceptsOption(it, query) }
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

    }

    private inner class OptionEntry(val option: Option) : ObjectSelectionList.Entry<OptionEntry>() {
        private var lastClick = 0L

        override fun render(
            graphics: GuiGraphics, index: Int, top: Int, left: Int, width: Int, height: Int,
            mouseX: Int, mouseY: Int, hovering: Boolean, partialTick: Float,
        ) {
            if (compactEditor && list.selected !== this) {
                val tint = LightTheme.statColor(option.label) ?: LightTheme.optionColor("choice", option.label)
                LightTheme.tile(graphics, left - 2, top - 1, width + 4, height + 2, if (hovering) tint else -1,
                    if (hovering) tint else LightTheme.PANEL)
            }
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
