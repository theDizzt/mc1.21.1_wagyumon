package com.wagyumon.client.pokedex

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.pokemon.Species
import com.wagyumon.client.editor.EditorScroll
import com.wagyumon.client.editor.EditorTheme
import com.wagyumon.client.editor.ThemedEditor
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.pokedex.PokedexPayload
import com.wagyumon.feature.pokedex.PokedexRow
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.locale.Language
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

/**
 * 회화도감 화면. 왼쪽: A/B 탭·표시 필터·검색과 번호순 목록, 오른쪽: 고른 포켓몬의 정보.
 *
 * - 미발견: 번호와 ??? 만 보인다.
 * - 발견: 이름·타입·등장 지역.
 * - 포획: 키·몸무게·도감 설명까지.
 * 번호는 A 흰색, B 노란색. 이름·타입·설명은 클라이언트에 동기화된 Cobblemon 데이터에서 읽는다.
 */
class PokedexScreen(private val data: PokedexPayload) : Screen(Component.literal("회화도감")), ThemedEditor {
    private class Item(val row: PokedexRow, val species: Species?) {
        val seen get() = row.progress >= 1
        val owned get() = row.progress >= 2
        val numberText get() = (if (row.dex == 0) "§f" else "§e") + "%03d".format(row.number)
        val name get() = if (seen) species?.translatedName?.string ?: row.species else "???"
    }

    private val items = data.rows.map { Item(it, ResourceLocation.tryParse(it.species)?.let(PokemonSpecies::getByIdentifier)) }
    /** 0 = A, 1 = B, 2 = 전체 */
    private var tab = 0
    /** 0 = 전체, 1 = 포획, 2 = 발견만, 3 = 미발견 */
    private var filter = 0
    private var query = ""
    private var selected: Item? = items.firstOrNull { it.row.dex == 0 }
    private var searchFocused = false

    private val list = EditorScroll(14)
    private val visible = ArrayList<Pair<Item, Int>>()

    private var panelW = 0
    private var panelH = 0
    private var left = 0
    private var top = 0
    private val listW get() = (panelW * 0.4).toInt().coerceIn(140, 220)
    private val bodyTop get() = top + EditorTheme.HEADER_HEIGHT + 6

    private fun shown(): List<Item> {
        val q = query.trim().lowercase()
        return items.filter { item ->
            (tab == 2 || item.row.dex == tab) &&
                when (filter) { 1 -> item.owned; 2 -> item.seen && !item.owned; 3 -> !item.seen; else -> true } &&
                (q.isEmpty() || item.row.number.toString() == q.trimStart('0').ifEmpty { "0" } || "%03d".format(item.row.number).contains(q) ||
                    (item.seen && item.name.lowercase().contains(q)))
        }
    }

    override fun init() {
        panelW = minOf(600, width - 16).coerceAtLeast(300)
        panelH = minOf(340, height - 16).coerceAtLeast(180)
        left = (width - panelW) / 2
        top = (height - panelH) / 2
        visible.clear()
        addRenderableWidget(Button.builder(Component.literal("닫기")) { onClose() }
            .bounds(left + panelW - 38, top + 2, 34, 14).build())

        val x = left + 6
        val w = listW
        val tabW = (w - 4) / 3
        listOf("A 도감", "B 도감", "전체").forEachIndexed { i, label ->
            addRenderableWidget(Button.builder(Component.literal(if (tab == i) "§e$label" else label)) {
                tab = i; list.reset(); rebuildWidgets()
            }.bounds(x + i * (tabW + 2), bodyTop, tabW, 16).build())
        }
        val filters = listOf("표시: 전체", "표시: 포획", "표시: 발견만", "표시: 미발견")
        addRenderableWidget(Button.builder(Component.literal(filters[filter])) {
            filter = (filter + 1) % filters.size; list.reset(); rebuildWidgets()
        }.bounds(x, bodyTop + 18, w / 2 - 1, 16).build())
        val search = EditBox(font, x + w / 2 + 1, bodyTop + 18, w - w / 2 - 1, 16, Component.literal("검색"))
        search.setHint(Component.literal("§7번호·이름"))
        search.value = query
        search.setMaxLength(32)
        search.setResponder { query = it; list.reset(); searchFocused = true; rebuildWidgets() }
        addRenderableWidget(search)
        if (searchFocused) { setFocused(search); search.isFocused = true; searchFocused = false }

        list.begin(x, bodyTop + 38, w - 8, top + panelH - 6)
        shown().forEach { item -> list.row(14, 0)?.let { visible += item to it } }
        if (list.finish()) rebuildWidgets()
    }

    override fun isPauseScreen() = false

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        g.fill(0, 0, width, height, 0x66000000)
        EditorTheme.frame(g, left, top, left + panelW, top + panelH)
        g.fill(left + 4, bodyTop + 36, left + 6 + listW, top + panelH - 4, EditorTheme.PANEL)
        g.fill(left + 10 + listW, bodyTop, left + panelW - 4, top + panelH - 4, EditorTheme.PANEL_LIGHT)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawString(font, title, left + 8, top + 5, EditorTheme.TEXT, false)
        val summary = (0..1).joinToString("   ") { dex ->
            val inDex = items.filter { it.row.dex == dex }
            "${if (dex == 0) "§fA" else "§eB"}§r 발견 ${inDex.count { it.seen }} · 포획 ${inDex.count { it.owned }} / ${inDex.size}"
        }
        val owner = font.plainSubstrByWidth(data.owner, 90)
        g.drawString(font, "§7$owner", left + 14 + font.width(title), top + 5, EditorTheme.TEXT_FAINT, false)
        val sx = left + panelW - 44 - font.width(summary)
        if (sx > left + 24 + font.width(title) + font.width(owner)) g.drawString(font, summary, sx, top + 5, EditorTheme.TEXT_DIM, false)

        renderList(g, mouseX, mouseY)
        renderDetail(g, left + 10 + listW, bodyTop, left + panelW - 4, top + panelH - 4)
    }

    private fun renderList(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        val x = list.x
        val w = list.width
        visible.forEach { (item, y) ->
            val hovered = mouseX in x until x + w && mouseY in y until y + 14
            if (item === selected) g.fill(x, y, x + w, y + 14, EditorTheme.ACCENT_DARK)
            else if (hovered) g.fill(x, y, x + w, y + 14, EditorTheme.ROW_HIGHLIGHT)
            val mark = when { item.owned -> "§a●"; item.seen -> "§7○"; else -> "§8·" }
            g.drawString(font, mark, x + 3, y + 3, EditorTheme.TEXT, false)
            g.drawString(font, item.numberText, x + 12, y + 3, EditorTheme.TEXT, false)
            val name = font.plainSubstrByWidth(item.name, w - 40)
            g.drawString(font, name, x + 36, y + 3, if (item.seen) EditorTheme.TEXT else EditorTheme.TEXT_FAINT, false)
        }
        if (visible.isEmpty()) g.drawString(font, "§7(없음)", x + 4, list.top + 4, EditorTheme.TEXT, false)
        list.renderBar(g)
    }

    private fun renderDetail(g: GuiGraphics, x1: Int, y0: Int, x2: Int, bottom: Int) {
        val item = selected ?: return
        val pad = 8
        val x = x1 + pad
        val w = x2 - x1 - pad * 2
        var y = y0 + 8
        g.enableScissor(x1, y0, x2, bottom)

        // 번호 + 이름 (크게)
        g.pose().pushPose()
        g.pose().translate(x.toFloat(), y.toFloat(), 0f)
        g.pose().scale(1.5f, 1.5f, 1f)
        g.drawString(font, "${item.numberText} §r${item.name}", 0, 0, EditorTheme.TEXT, false)
        g.pose().popPose()
        val badge = when { item.owned -> "§a포획"; item.seen -> "§e발견"; else -> "§8미발견" }
        g.drawString(font, badge, x2 - pad - font.width(badge), y + 2, EditorTheme.TEXT, false)
        y += 18
        g.drawString(font, "회화도감 ${if (item.row.dex == 0) "A" else "B"} No.${"%03d".format(item.row.number)}", x, y, EditorTheme.TEXT_FAINT, false)
        y += 12
        g.fill(x, y, x + w, y + 1, EditorTheme.DIVIDER)
        y += 6

        val species = item.species
        if (!item.seen || species == null) {
            g.drawString(font, if (species == null) "§7이 포켓몬의 정보를 찾을 수 없습니다." else "§7아직 발견하지 못한 포켓몬입니다.", x, y, EditorTheme.TEXT, false)
            g.disableScissor()
            return
        }

        // 타입
        var tx = x
        listOfNotNull(species.primaryType, species.secondaryType).forEach { type ->
            val label = type.displayName.string
            val tw = font.width(label) + 10
            g.fill(tx, y, tx + tw, y + 12, 0xFF000000.toInt() or type.hue)
            g.drawString(font, label, tx + 5, y + 2, 0xFFFFFFFF.toInt(), true)
            tx += tw + 4
        }
        y += 18

        if (item.owned) {
            g.drawString(font, "키 ${"%.1f".format(species.height / 10f)}m · 몸무게 ${"%.1f".format(species.weight / 10f)}kg", x, y, EditorTheme.TEXT_DIM, false)
            y += 14
            val key = "cobblemon.species.${species.name.lowercase()}.desc"
            if (Language.getInstance().has(key)) {
                font.split(Component.translatable(key), w).forEach { line ->
                    g.drawString(font, line, x, y, EditorTheme.TEXT, false); y += 10
                }
                y += 6
            }
        } else {
            g.drawString(font, "§7포획하면 키·몸무게·도감 설명이 기록됩니다.", x, y, EditorTheme.TEXT, false)
            y += 16
        }

        g.drawString(font, "등장 지역", x, y, EditorTheme.TEXT_FAINT, false)
        y += 12
        val regions = item.row.regions.mapNotNull { data.regions.getOrNull(it) }
        if (regions.isEmpty()) g.drawString(font, "§7알려진 야생 등장 지역이 없습니다.", x, y, EditorTheme.TEXT, false)
        else font.split(Component.literal(regions.joinToString(", ")), w).forEach { line ->
            g.drawString(font, line, x, y, EditorTheme.ACCENT, false); y += 10
        }
        g.disableScissor()
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        if (button == 0 && mouseX >= list.x && mouseX < list.x + list.width) {
            visible.firstOrNull { (_, y) -> mouseY >= y && mouseY < y + 14 }?.let { (item, _) -> selected = item; return true }
        }
        return false
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY != 0.0 && list.contains(mouseX, mouseY)) {
            if (list.scroll(scrollY)) rebuildWidgets()
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        // 위/아래 화살표로 목록 이동 (검색칸에 입력 중이 아닐 때).
        if (focused !is EditBox && (keyCode == 264 || keyCode == 265)) {
            val all = shown()
            if (all.isNotEmpty()) {
                val index = all.indexOf(selected).let { if (keyCode == 264) it + 1 else it - 1 }.coerceIn(0, all.lastIndex)
                selected = all[index]
                return true
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }
}

object PokedexClient {
    fun register() {
        WagyumonClientNetwork.receive(PokedexPayload.TYPE) { payload, client ->
            if (client.player != null && client.level != null) client.setScreen(PokedexScreen(payload))
        }
    }
}
