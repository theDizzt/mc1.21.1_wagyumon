package com.wagyumon.client.tm

import com.cobblemon.mod.common.client.CobblemonClient
import com.wagyumon.client.editor.Option
import com.wagyumon.client.editor.OptionPickerScreen
import com.wagyumon.client.pokedex.DexButton
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.client.pokedex.DexModels
import com.wagyumon.feature.tm.*
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

class TmCaseScreen(private var view: TmView) : Screen(Component.literal("기술머신 도감")) {
    private var query = ""
    private var type = ""
    private val filters = listOf("전체", "보유", "미보유")
    private var filter = 0
    private var selected = view.selected
    private var waiting = false
    private var ticks = 0
    private var message = view.message
    private val partyMode get() = view.mode == "case_party"
    private var catalog = emptyList<TmDefinition>()
    private var shown = emptyList<TmDefinition>()
    private var scroll = 0
    private var cell = 0
    private var rows = 0
    private val maxScroll get() = ((shown.size + 4) / 5 - rows).coerceAtLeast(0)
    private val split get() = (width * .55f).toInt()
    private val gridX get() = (split - cell * 5) / 2
    private val gridY get() = 46 + (height - 90 - rows * cell) / 2
    private val trackX get() = gridX + 5 * cell + 3
    private val thumbHeight get() = maxOf(8, cell * rows * rows / (maxScroll + rows))
    private var dragOffset: Double? = null
    private val current get() = shown.firstOrNull { it.number == selected }
    private fun color(d: TmDefinition?) = (TmCatalog.types[d?.type] ?: 0x657397) or 0xFF000000.toInt()
    private val accent get() = DexDraw.darken(color(current), .31f)
    private val ink = 0xFF292F40.toInt()
    private fun saved(n: Int) = view.caseCounts[n] ?: 0
    private fun carried(n: Int) = view.inventoryCounts[n] ?: 0
    private fun owned(n: Int) = saved(n) + carried(n) > 0
    private var party = emptyList<com.cobblemon.mod.common.pokemon.Pokemon>()
    private var reasons = emptyList<String>()
    private var hover: String? = null
    private val actions = mutableListOf<Pair<DexButton, () -> Boolean>>()

    private fun select(n: Int) {
        selected = n
        val move = current?.move.orEmpty()
        reasons = party.map { p ->
            if (partyMode) view.party.find { it.uuid == p.uuid.toString() }?.reason ?: "파티 정보 확인 필요"
            else when {
                p.moveSet.getMoves().any { it.name == move } || p.allAccessibleMoves.any { it.name == move } -> "이미 배웠거나 기억 가능한 기술"
                p.form.moves.machineMoves().none { it.name == move } -> "배울 수 없음"
                else -> ""
            }
        }
        actions.forEach { (button, enabled) -> button.active = !waiting && enabled() }
    }

    private fun refresh(reset: Boolean) {
        val term = query.trim()
        shown = catalog.filter { d ->
            (partyMode && d.number == view.selected) || (!partyMode &&
                (filter == 0 || owned(d.number) == (filter == 1)) &&
                (type.isEmpty() || type == d.type) &&
                (d.label().contains(term, true) || d.move.contains(term, true) ||
                    matchesTmTags(TechnicalMachines.clientTraits[d.move], term)))
        }
        if (reset) scroll = 0
        scroll = scroll.coerceIn(0, maxScroll)
        select(if (!reset && current != null) selected else shown.getOrNull(scroll * 5)?.number ?: 0)
    }

    private fun button(label: String, x: Int, y: Int, w: Int, filled: Boolean = false, run: () -> Unit) =
        addRenderableWidget(DexButton(x, y, w, 16, label, { accent }, filled, onPress = run)).also { it.active = !waiting }

    override fun init() {
        dragOffset = null
        actions.clear()
        val byNumber = view.machines.associateBy { it.number }
        catalog = (byNumber.keys + view.caseCounts.keys + view.inventoryCounts.keys).sorted().map {
            byNumber[it] ?: TmDefinition(number = it, name = "미등록 기술머신", move = "", type = "normal",
                category = "미등록", power = "-", accuracy = "-", pp = 0)
        }
        party = CobblemonClient.storage.party.filterNotNull().take(6)
        val available = height - 90
        val maxCell = ((split - 20) / 5).coerceIn(24, 62)
        rows = maxOf(3, (available.toFloat() / maxCell + .5f).toInt())
        cell = minOf(maxCell, available / rows).coerceAtLeast(1)
        refresh(false)
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 6) { onClose() })
        if (partyMode) {
            view.party.take(6).forEachIndexed { i, p ->
                val b = button(p.name, 10, 46 + i * ((height - 95) / 6), split - 20) {
                    request(TmRequest("case_learn", number = selected, token = view.token, pokemon = p.uuid))
                }
                b.active = !waiting && p.reason.isEmpty()
                b.setTooltip(Tooltip.create(Component.literal(p.name + " · " + p.reason.ifEmpty { "배우기" })))
            }
            button("케이스로 돌아가기", 10, height - 41, split - 20) { send("case_refresh") }
            return
        }
        val search = addRenderableWidget(EditBox(font, 10, 24, split - 118, 14, Component.literal("기술 검색")))
        search.setMaxLength(64)
        search.value = query
        search.setEditable(!waiting)
        search.setHint(Component.literal("번호·이름·#태그"))
        search.setResponder { query = it; refresh(true) }
        val ownership = button(filters[filter], split - 103, 23, 40) {
            filter = (filter + 1) % filters.size
            refresh(true)
        }
        ownership.setTooltip(Tooltip.create(Component.literal("전체 → 보유 → 미보유")))
        filterButton = ownership
        button(if (type.isEmpty()) "모든 타입" else typeName(type), split - 59, 23, 52) {
            minecraft?.setScreen(OptionPickerScreen(this, Component.literal("타입 필터"),
                listOf(Option("", "모든 타입")) + TmCatalog.types.keys.map { Option(it, typeName(it)) }, type) {
                type = it
                refresh(true)
            })
        }
        val bw = (split - 24) / 4
        fun transfer(label: String, i: Int, action: String, amount: Int, enabled: () -> Boolean) {
            val b = button(label, 8 + i * (bw + 3), height - 40, bw) { send(action, amount) }
            actions.add(b to enabled)
        }
        transfer("넣기 1", 0, "case_deposit", 1) { selected in byNumber && carried(selected) > 0 && saved(selected) < 9999 }
        transfer("넣기 64", 1, "case_deposit", 64) { selected in byNumber && carried(selected) >= 64 && saved(selected) <= 9935 }
        val withdraw = if (bw < 48) "꺼냄" else "꺼내기"
        transfer("$withdraw 1", 2, "case_withdraw", 1) { saved(selected) > 0 }
        transfer("$withdraw 64", 3, "case_withdraw", 64) { saved(selected) >= 64 }
        val rw = (width - split - 20) / 2
        val all = button("일괄 보관", split + 8, height - 40, rw) { send("case_deposit_all") }
        all.active = !waiting && view.inventoryCounts.values.any { it > 0 }
        val learn = button("배우기", split + 12 + rw, height - 40, rw, true) { send("case_use") }
        actions.add(learn to { selected in byNumber && saved(selected) > 0 })
        button("새로고침", width - 82, 5, 56) { send("case_refresh") }
        select(selected)
    }

    private lateinit var filterButton: DexButton
    private fun typeName(id: String) = Component.translatable("cobblemon.type.$id").string
    private fun send(action: String, amount: Int = 1) =
        request(TmRequest(action, number = selected, token = view.token, amount = amount))

    private fun at(x: Int, y: Int): TmDefinition? {
        if (partyMode || x !in gridX until gridX + 5 * cell || y !in gridY until gridY + rows * cell) return null
        return shown.getOrNull((scroll + (y - gridY) / cell) * 5 + (x - gridX) / cell)
    }

    override fun mouseClicked(x: Double, y: Double, button: Int): Boolean {
        if (!waiting && !partyMode && button == 0 && maxScroll > 0 &&
            x.toInt() in trackX - 2..trackX + 5 && y.toInt() in gridY until gridY + rows * cell) {
            val top = gridY + scroll * (rows * cell - thumbHeight) / maxScroll
            dragOffset = if (y >= top && y < top + thumbHeight) y - top else thumbHeight / 2.0
            return dragTo(y)
        }
        val d = at(x.toInt(), y.toInt())
        if (!waiting && button == 0 && d != null) {
            select(d.number)
            setFocused(null)
            com.wagyumon.client.editor.UiSounds.select()
            return true
        }
        return super.mouseClicked(x, y, button)
    }

    private fun dragTo(y: Double): Boolean {
        val offset = dragOffset ?: return false
        val fraction = ((y - gridY - offset) / (rows * cell - thumbHeight)).coerceIn(0.0, 1.0)
        scroll = (fraction * maxScroll + .5).toInt()
        return true
    }

    override fun mouseDragged(x: Double, y: Double, button: Int, dx: Double, dy: Double) =
        (button == 0 && dragTo(y)) || super.mouseDragged(x, y, button, dx, dy)

    override fun mouseReleased(x: Double, y: Double, button: Int): Boolean {
        if (button == 0) dragOffset = null
        return super.mouseReleased(x, y, button)
    }

    override fun mouseScrolled(x: Double, y: Double, dx: Double, dy: Double): Boolean {
        if (!partyMode && !waiting && x < split && dy != 0.0) {
            scroll = (scroll + if (dy > 0) -1 else 1).coerceIn(0, maxScroll)
            return true
        }
        return super.mouseScrolled(x, y, dx, dy)
    }
    private fun request(r: TmRequest) {
        if (TmClient.send(r)) { waiting = true; ticks = 0; message = "처리 중…"; rebuildWidgets() }
        else message = "서버에 요청을 보낼 수 없습니다."
    }
    fun accept(next: TmView) {
        view = next; waiting = false; message = next.message
        if (next.selected != 0) selected = next.selected
        rebuildWidgets()
    }
    override fun tick() {
        ticks++
        if (waiting && ticks >= 200) { waiting = false; message = "응답 시간 초과. 새로고침으로 수량을 확인하세요."; rebuildWidgets() }
    }
    override fun onClose() { if (!waiting) super.onClose() }
    override fun isPauseScreen() = false

    private fun disc(g: GuiGraphics, d: TmDefinition, x: Int, y: Int, size: Int) {
        val tex = ResourceLocation.fromNamespaceAndPath("cobblemon", "textures/item/tms/${d.type}_tm.png")
        g.blit(tex, x, y, size, size, 0f, 0f, 16, 16, 16, 16)
    }

    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        g.fill(0, 0, width, height, 0xFFF4F5F8.toInt())
        val base = color(current)
        val pose = g.pose()
        pose.pushPose()
        pose.translate((split + (width - split) * .56f), height / 2f, 0f)
        pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(15f))
        val half = (width - split) / 3
        g.fill(-half - 7, -height, half + 7, height, ink)
        g.fill(-half - 3, -height, half + 3, height, -1)
        g.fillGradient(-half, -height, half, height, DexDraw.lighten(base, .48f), accent)
        pose.popPose()
        g.fill(0, 0, split, height, 0xFFF4F5F8.toInt())
        g.fill(0, height - 20, width, height, 0xFFE6E9EF.toInt())
    }

    private fun grid(g: GuiGraphics, mx: Int, my: Int) {
        val hovered = at(mx, my)
        for (i in 0 until rows * 5) {
            val d = shown.getOrNull(scroll * 5 + i) ?: break
            val x = gridX + i % 5 * cell
            val y = gridY + i / 5 * cell
            val n = d.number
            val base = color(d)
            val c = if (owned(n)) base else DexDraw.mix(base, 0xFFDDE0E7.toInt(), .72f)
            g.fillGradient(x, y, x + cell, y + cell, DexDraw.lighten(c, .23f), DexDraw.darken(c, .13f))
            DexDraw.disc(g, x + cell / 2, y + cell / 2, cell * 2 / 5, 0x26FFFFFF)
            val size = cell * 2 / 3
            disc(g, d, x + (cell - size) / 2, y + (cell - size) / 2, size)
            if (!owned(n)) g.fill(x, y, x + cell, y + cell, 0x88EEF0F5.toInt())
            val scale = minOf(.86f, cell / 43f)
            DexDraw.outlined(g, font, "TM" + n.toString().padStart(3, '0'), x + 3f, y + cell - 10f,
                scale, -1, ink, number = true)
            if (owned(n)) {
                val count = DexDraw.bold("×${saved(n) + carried(n)}")
                val k = minOf(.78f, (cell - 7f) / font.width(count))
                val w = (font.width(count) * k).toInt() + 4
                g.fill(x + cell - w - 2, y + 2, x + cell - 2, y + 11, 0xB5222939.toInt())
                DexDraw.scaled(g, font, count, x + cell - w.toFloat(), y + 3f, k, -1)
            }
            if (n == selected || d == hovered) {
                g.renderOutline(x, y, cell, cell, if (n == selected) ink else -1)
                if (n == selected) g.renderOutline(x + 1, y + 1, cell - 2, cell - 2, -1)
            }
        }
        if (shown.isEmpty()) g.drawCenteredString(font, "검색 결과가 없습니다", split / 2, height / 2, ink)
        if (maxScroll > 0) {
            val h = rows * cell
            val thumb = thumbHeight
            val y = gridY + scroll * (h - thumb) / maxScroll
            val x = trackX
            g.fill(x, gridY, x + 3, gridY + h, 0xFFDBDFE6.toInt())
            g.fill(x, y, x + 3, y + thumb, accent)
        }
        if (hovered != null) hover = "${hovered.label()} · 케이스 ${saved(hovered.number)} / 가방 ${carried(hovered.number)}" +
            TechnicalMachines.clientTraits[hovered.move]?.let { "\n$it" }.orEmpty()
    }

    private fun detail(g: GuiGraphics, d: TmDefinition, mx: Int, my: Int, delta: Float) {
        val x = split + 8
        val w = width - split - 16
        val tags = TechnicalMachines.clientTraits[d.move]
        val rows = tags?.lines().orEmpty().flatMap { line ->
            val words = line.split(" ")
            val cut = (2 until words.size).minByOrNull { i ->
                kotlin.math.abs(font.width(DexDraw.bold(words.take(i).joinToString(" "))) -
                    font.width(DexDraw.bold(words.drop(i).joinToString(" "))))
            }
            val parts = if (cut != null && font.width(DexDraw.bold(line)) * .75f > w - 20)
                listOf(words.take(cut).joinToString(" "), words.drop(cut).joinToString(" ")) else listOf(line)
            parts.map { it to line.startsWith("성능") }
        }
        val extra = rows.size * 13
        val y = height - 154 - extra
        val size = minOf(y - 28, w / 2, 108)
        val cx = x + w / 2
        DexDraw.disc(g, cx, y - size / 2 - 3, size / 2, 0x44FFFFFF)
        disc(g, d, cx - size / 2, y - size - 3, size)
        DexDraw.roundRect(g, x, y, w, 110 + extra, 0xFAFFFFFF.toInt(), 4f)
        val name = d.label()
        val k = minOf(1.28f, (w - 14f) / font.width(DexDraw.bold(name)))
        DexDraw.outlined(g, font, name, x + 7f, y + 6f, k, -1, ink)
        com.wagyumon.client.TypeMarks.icon(g, d.type, x + 6, y + 20, 11)
        g.drawString(font, DexDraw.bold("${typeName(d.type)} · ${d.category}"), x + 20, y + 21, accent, false)
        val stats = DexDraw.bold("위력 ${d.power}   명중 ${d.accuracy}   PP ${d.pp}")
        DexDraw.scaled(g, font, stats, x + 6f, y + 34f, minOf(1f, (w - 12f) / font.width(stats)), ink)
        rows.forEachIndexed { index, (line, effect) ->
            val top = y + 45 + index * 13
            val text = DexDraw.bold(line)
            val scale = minOf(.9f, (w - 20f) / font.width(text))
            val color = when {
                "#선공" in line -> 0xFF137553
                "#후공" in line -> 0xFFAB5016
                effect -> 0xFF5846A1
                else -> 0xFF2964A0
            }
            DexDraw.roundRect(g, x + 5, top, w - 10, 12, (if (effect) 0xFFF1EEFF else 0xFFE5F1FF).toInt(), 4f)
            DexDraw.scaled(g, font, text, x + 10f, top + 6f - 4f * scale, scale, color.toInt())
            if (mx in x + 5 until x + w - 5 && my in top until top + 12) hover = tags
        }
        val desc = Component.literal(d.description.ifBlank { "등록된 설명이 없습니다." })
        val lines = font.split(desc, w - 12)
        lines.take(3).forEachIndexed { i, line -> g.drawString(font, line, x + 6, y + extra + 46 + i * 9, ink, false) }
        if (mx in x until x + w && my in y + extra + 45 until y + extra + 74) hover = desc.string
        val counts = DexDraw.bold("케이스 ${saved(selected)}   가방 ${carried(selected)}")
        DexDraw.scaled(g, font, counts, x + 6f, y + extra + 75f, minOf(.92f, (w - 12f) / font.width(counts)), accent)
        val slot = minOf(23, (w - 8) / 6)
        if (party.isEmpty()) g.drawString(font, "파티가 비어 있습니다", x + 6, y + extra + 91, ink, false)
        party.forEachIndexed { i, p ->
            val px = cx - slot * 3 + i * slot
            val py = y + extra + 86
            val ok = reasons[i].isEmpty()
            g.fill(px, py, px + slot - 1, py + slot - 1, if (ok) 0xFFD2F6E6.toInt() else 0xFFE3E6EB.toInt())
            g.enableScissor(px, py, px + slot - 1, py + slot - 1)
            DexModels.portrait(g, p.species, p.aspects, px + slot / 2f, py.toFloat(), slot.toFloat(), !ok, ticks + delta)
            g.disableScissor()
            if (!ok) g.fill(px, py, px + slot - 1, py + slot - 1, 0x889CA3AF.toInt())
            if (mx in px until px + slot && my in py until py + slot)
                hover = p.getDisplayName().string + " · " + reasons[i].ifEmpty { "배울 수 있음" }
        }
    }

    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        hover = null
        if (!partyMode && filterButton.label != filters[filter]) filterButton.label = filters[filter]
        super.render(g, mx, my, delta)
        g.drawString(font, DexDraw.bold(if (partyMode) "배울 포켓몬 선택" else "기술머신 도감"), 9, 8, ink, false)
        if (partyMode) {
            g.drawString(font, if (view.party.isEmpty()) "파티에 포켓몬이 없습니다." else "습득 성공 시 CD 1개 소모", 10, 26, ink, false)
        } else {
            val count = "보유 ${view.machines.count { owned(it.number) }} / ${view.machines.size}"
            g.drawString(font, count, split - 9 - font.width(count), 8, accent, false)
            grid(g, mx, my)
        }
        current?.let { detail(g, it, mx, my, delta) }
        val status = message.ifBlank { "휠로 목록 이동 · 파티 아이콘에 마우스를 올려 습득 여부 확인" }
        g.drawString(font, font.plainSubstrByWidth(status, width - 20), 10, height - 14, ink, false)
        if (my >= height - 20) hover = status
        hover?.let { g.renderTooltip(font, font.split(Component.literal(it), minOf(250, width - 20)), mx, my) }
    }
}

internal fun matchesTmTags(tags: String?, query: String): Boolean {
    if (tags.isNullOrEmpty() || query.isBlank()) return false
    val names = tags.split(' ', '\n').filter { it.startsWith("#") }.map { it.drop(1) }
    return query.split(' ').filter { it.isNotEmpty() }.all { token ->
        val key = token.removePrefix("#")
        when (key) {
            "탄환", "구슬", "폭탄" -> "구슬·폭탄" in names
            "선공기", "후공기" -> names.any { it.startsWith(key.dropLast(1)) }
            else -> key.isNotEmpty() && names.any { it.startsWith(key) }
        }
    }
}
