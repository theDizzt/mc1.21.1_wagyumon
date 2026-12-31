package com.wagyumon.client.badges

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.badges.BadgeEntry
import com.wagyumon.feature.badges.BadgeView
import com.wagyumon.feature.badges.BadgeViewRequest
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractButton
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.gui.screens.Screen
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Read-only personal/public display. Ownership always comes from the server DB. */
class BadgeCaseScreen(private var view: BadgeView) : Screen(Component.literal("배지 케이스")) {
    private var selected = ""
    private var page = 0
    private var ownedOnly = false
    private var cooldown = 0
    private var status = ""
    private val columns get() = ((width - 24) / 82).coerceIn(2, 6)
    private val rows get() = ((height - 116) / 62).coerceIn(1, 4)
    private val perPage get() = columns * rows
    private val cardWidth get() = ((width - 24) / columns).coerceAtMost(105)
    private val gridLeft get() = (width - cardWidth * columns) / 2
    private fun shown() = view.entries.filter { !ownedOnly || it.earnedAt > 0 }
    private fun pages() = ((shown().size + perPage - 1) / perPage).coerceAtLeast(1)
    fun update(next: BadgeView) {
        view = next; status = "최신 획득 기록을 불러왔습니다."; cooldown = 0; rebuildWidgets()
    }
    private fun button(label: String, x: Int, y: Int, w: Int, action: () -> Unit) =
        addRenderableWidget(Button.builder(Component.literal(label)) { action() }.bounds(x, y, w, 18).build())
    override fun init() {
        page = page.coerceIn(0, pages() - 1)
        button(if (ownedOnly) "획득 배지만" else "전체 배지", 10, 26, 88) { ownedOnly = !ownedOnly; page = 0; rebuildWidgets() }
        button("새로고침", width - 92, 26, 82) {
            if (cooldown <= 0) {
                if (WagyumonClientNetwork.send(BadgeViewRequest(view.owner))) {
                    cooldown = 20; status = "획득 기록을 요청했습니다."
                } else status = "서버가 배지 화면을 지원하지 않습니다."
            }
        }
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 10, 7) { onClose() })
        shown().drop(page * perPage).take(perPage).forEachIndexed { i, badge ->
            addRenderableWidget(BadgeButton(badge, gridLeft + i % columns * cardWidth, 50 + i / columns * 62))
        }
        button("<", 10, height - 27, 30) { page--; rebuildWidgets() }.active = page > 0
        button(">", 44, height - 27, 30) { page++; rebuildWidgets() }.active = page + 1 < pages()
    }
    private fun details(b: BadgeEntry): String = if (b.earnedAt <= 0) "미획득 · ${b.description}" else {
        val date = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(b.earnedAt))
        "${b.description}\n획득: $date\n경로: ${b.source}"
    }
    private inner class BadgeButton(private val badge: BadgeEntry, x: Int, y: Int) :
        AbstractButton(x, y, cardWidth - 4, 58, Component.literal(badge.name)) {
        init { tooltip = Tooltip.create(Component.literal("${badge.name}\n${details(badge)}")) }
        override fun onPress() { selected = badge.id; status = "" }
        override fun updateWidgetNarration(output: NarrationElementOutput) { defaultButtonNarrationText(output) }
        override fun renderWidget(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
            val earned = badge.earnedAt > 0
            val border = if (selected == badge.id || isHoveredOrFocused()) 0xFFFFDE8A.toInt() else 0xFF705B47.toInt()
            g.fill(x, y, x + width, y + height, border)
            g.fill(x + 1, y + 1, x + width - 1, y + height - 1, 0xFF302D39.toInt())
            val cx = x + width / 2
            val color = if (earned) badge.color or 0xFF000000.toInt() else 0xFF5A5964.toInt()
            for (dy in 0..25) {
                val half = if (dy < 5) 8 + dy else if (dy > 20) 33 - dy else 13
                g.fill(cx - half, y + 5 + dy, cx + half, y + 6 + dy, color)
            }
            if (earned) {
                val id = ResourceLocation.tryParse(badge.icon)
                val item = if (id != null && BuiltInRegistries.ITEM.containsKey(id)) BuiltInRegistries.ITEM.get(id) else Items.GOLD_NUGGET
                g.renderItem(ItemStack(item), cx - 8, y + 10)
            } else g.drawCenteredString(font, "?", cx, y + 14, 0x9B99A5)
            g.drawCenteredString(font, font.plainSubstrByWidth(badge.name, width - 8), cx, y + 35, if (earned) 0xFFF0C9 else 0xB9B5C5)
            g.drawCenteredString(font, if (earned) "획득" else "미획득", cx, y + 46, if (earned) 0x9EE3BD else 0x807C8D)
        }
    }
    override fun tick() { if (cooldown > 0) cooldown-- }
    override fun isPauseScreen() = false
    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.renderBackground(g, mx, my, delta)
        g.fill(4, 4, width - 4, height - 4, 0xF0252230.toInt())
        g.fill(4, 4, width - 4, 6, 0xFFCCAC6A.toInt())
        g.fill(8, height - 63, width - 8, height - 33, 0xFF403745.toInt())
    }
    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.render(g, mx, my, delta)
        g.drawString(font, font.plainSubstrByWidth("${view.name} · 배지 케이스", width - 110), 11, 12, 0xFFE9B0, false)
        g.drawString(font, "획득 ${view.totalEarned}개", width - 96, 12, 0xB3E6CE, false)
        if (shown().isEmpty()) g.drawCenteredString(font, "표시할 배지가 없습니다.", width / 2, 79, 0xC2BCCF)
        val selectedBadge = view.entries.firstOrNull { it.id == selected }
        val line = selectedBadge?.let { "${it.name} · ${details(it).replace('\n', ' ')}" }
            ?: "배지를 선택하거나 마우스를 올려 획득 정보를 확인하세요."
        g.drawString(font, font.plainSubstrByWidth(line, width - 28), 14, height - 53, 0xE5DCCB, false)
        if (selectedBadge != null && my in height - 63 until height - 33)
            g.renderTooltip(font, font.split(Component.literal(details(selectedBadge)), (width - 32).coerceAtLeast(100)), mx, my)
        val footer = status.ifEmpty { "${page + 1}/${pages()} · ${if (view.owner == minecraft?.player?.uuid) "내 배지" else "공개 전시 · 읽기 전용"}" }
        g.drawString(font, font.plainSubstrByWidth(footer, width - 94), 84, height - 22, 0xB9B3C7, false)
    }
    companion object {
        fun register() {
            WagyumonClientNetwork.receive(BadgeView.TYPE) { view, client ->
                val screen = client.screen as? BadgeCaseScreen
                if (screen != null && screen.view.owner == view.owner) screen.update(view) else client.setScreen(BadgeCaseScreen(view))
            }
        }
    }
}
