package com.wagyumon.client.pokedex

import com.cobblemon.mod.common.api.moves.MoveTemplate
import com.cobblemon.mod.common.api.moves.Moves
import com.wagyumon.client.editor.MoveVisuals
import com.wagyumon.client.tm.matchesTmTags
import com.wagyumon.feature.tm.TechnicalMachines
import com.wagyumon.feature.tm.TmCatalog
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.resources.language.I18n
import net.minecraft.network.chat.Component

internal class MoveDexScreen(parent: Screen) : CatalogDexScreen<MoveTemplate>(
    parent, "기술 도감", "이름·번호·#태그", Moves.all().sortedBy { it.num }
) {
    private val categories = listOf("전체 분류", "물리", "특수", "변화")
    private val sorts = listOf("번호순", "이름순", "위력순", "명중순", "PP순", "우선도순")
    private val types = entries.map { it.elementalType }.distinctBy { it.name }
    private var type = 0
    private var category = 0
    private var sort = 0
    private var catalog = TechnicalMachines.clientEntries
    private var tags = TechnicalMachines.clientTraits
    private var machines = (catalog ?: TmCatalog.defaults).groupBy { it.move }

    override fun tick() {
        if (catalog !== TechnicalMachines.clientEntries || tags !== TechnicalMachines.clientTraits) {
            catalog = TechnicalMachines.clientEntries
            tags = TechnicalMachines.clientTraits
            machines = (catalog ?: TmCatalog.defaults).groupBy { it.move }
            filter()
        }
    }

    // Some add-on language packs supply only the English move name.
    private fun moveName(move: MoveTemplate): String {
        val key = "wagyumon.dex.move.${move.name}"
        return if (I18n.exists(key)) I18n.get(key) else move.displayName.string
    }

    override fun results(): List<MoveTemplate> {
        val terms = query.trim().split(' ').filter { it.isNotBlank() }
        val result = entries.filter { m ->
            (type == 0 || m.elementalType.name == types[type - 1].name) &&
                (category == 0 || MoveVisuals.categoryName(m) == categories[category]) &&
                terms.all { term ->
                    when {
                        term.startsWith("#") -> matchesTmTags(tags[m.name], term)
                        term.toIntOrNull() != null -> m.num == term.toInt()
                        else -> moveName(m).contains(term, true) || m.name.contains(term, true) ||
                            DexData.typeName(m.elementalType).contains(term) || MoveVisuals.categoryName(m).contains(term) ||
                            machines[m.name].orEmpty().any { it.label().contains(term, true) } ||
                            matchesTmTags(tags[m.name], term)
                    }
                }
        }
        return when (sort) {
            1 -> result.sortedBy { moveName(it) }
            2 -> result.sortedByDescending { it.power }
            3 -> result.sortedByDescending { it.accuracy }
            4 -> result.sortedByDescending { it.pp }
            5 -> result.sortedByDescending { it.priority }
            else -> result
        }
    }

    override fun filters() {
        cycle(width - 197, 58, { if (type == 0) "전체 타입" else DexData.typeName(types[type - 1]) }) {
            type = (type + 1) % (types.size + 1)
        }
        cycle(width - 135, 58, { categories[category] }) { category = (category + 1) % categories.size }
        cycle(width - 73, 63, { sorts[sort] }) { sort = (sort + 1) % sorts.size }
    }

    override fun row(g: GuiGraphics, m: MoveTemplate, y: Int, active: Boolean) {
        g.drawString(font, m.num.toString().padStart(3, '0'), 12, y + 5, if (active) -1 else muted, false)
        MoveVisuals.typeIcon(g, m, 38, y + 5, true)
        MoveVisuals.categoryIcon(g, m, split - 25, y + 4)
        val name = DexDraw.bold(moveName(m))
        DexDraw.scaled(g, font, name, 51f, y + 5f, minOf(1f, (split - 79f) / font.width(name)), if (active) -1 else ink)
    }

    override fun detail(g: GuiGraphics, m: MoveTemplate) {
        val x = split + 4
        val w = width - x - 8
        val accent = (TmCatalog.types[m.elementalType.name] ?: 0x387BC6) or 0xFF000000.toInt()
        DexDraw.roundRect(g, x, 56, w, height - 64, -1, 7f)
        DexDraw.roundRect(g, x + 4, 60, w - 8, 42, DexDraw.lighten(accent, .78f), 5f)
        MoveVisuals.typeIcon(g, m, x + 12, 71, false)
        val name = DexDraw.bold(moveName(m))
        DexDraw.scaled(g, font, name, x + 37f, 66f, minOf(1.45f, (w - 48f) / font.width(name)), ink)
        MoveVisuals.categoryIcon(g, m, x + 37, 85)
        val caption = "${DexData.typeName(m.elementalType)} · ${MoveVisuals.categoryName(m)}"
        g.drawString(font, caption, x + 55, 86, ink, false)

        val stats = listOf("위력" to (m.power.toInt().takeIf { it > 0 }?.toString() ?: "—"),
            "명중" to (m.accuracy.toInt().takeIf { it > 0 }?.toString() ?: "—"),
            "PP" to m.pp.toString(), "우선도" to (if (m.priority > 0) "+${m.priority}" else m.priority.toString()))
        val cell = (w - 12) / 4
        stats.forEachIndexed { i, (label, value) ->
            val center = x + w / 2 + (2 * i - 3) * cell / 2
            val number = DexDraw.bold(value)
            g.drawString(font, label, center - font.width(label) / 2, 110, muted, false)
            g.drawString(font, number, center - font.width(number) / 2, 123, ink, false)
        }
        g.fill(x + 9, 138, x + w - 9, 139, 0xFFE0E8F2.toInt())
        val bottom = height - 15
        g.enableScissor(x + 5, 143, x + w - 5, bottom)
        var y = 146 - offset
        fun paragraph(text: String, color: Int) {
            for (line in font.split(Component.literal(text), w - 24)) {
                g.drawString(font, line, x + 10, y, color, false)
                y += 12
            }
            y += 5
        }
        val tms = machines[m.name].orEmpty()
        val description = m.description.string.takeUnless { it.isBlank() || it.startsWith("cobblemon.move.") }
            ?: tms.firstOrNull()?.description?.takeIf { it.isNotBlank() } ?: "효과 설명이 없습니다."
        paragraph(description, ink)
        tags[m.name]?.lines()?.forEach { paragraph(it, if (it.startsWith("성능")) 0xFF664EA3.toInt() else 0xFF2368A6.toInt()) }
        if (tms.isNotEmpty()) paragraph(tms.joinToString(" · ") { "TM" + it.number.toString().padStart(3, '0') }, muted)
        paragraph(m.name, muted)
        finishScroll(g, x, w, 143, y, accent)
    }
}
