package com.wagyumon.client.pokedex

import com.cobblemon.mod.common.api.abilities.Abilities
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.pokemon.abilities.HiddenAbility
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.resources.language.I18n
import net.minecraft.network.chat.Component

internal class AbilityEntry(val id: String, val name: String, val effect: String) {
    class Holder(val number: Int, val label: String, val hidden: Boolean)
    val holders = mutableListOf<Holder>()
}

private fun abilityIndex(): List<AbilityEntry> {
    val byId = Abilities.all().associate { ability ->
        val key = "cobblemon.ability.${ability.name}"
        val name = if (I18n.exists(key)) I18n.get(key) else Component.translatable(ability.displayName).string
        val effect = if (I18n.exists("$key.desc")) I18n.get("$key.desc") else Component.translatable(ability.description).string
        ability.name to AbilityEntry(ability.name,
            name.takeUnless { it.isBlank() || it == ability.displayName } ?: ability.name,
            effect.takeUnless { it.isBlank() || it == ability.description }.orEmpty())
    }
    for (species in PokemonSpecies.implemented.sortedBy { it.nationalPokedexNumber }) {
        val base = species.standardForm
        val name = species.translatedName.string
        for (form in (listOf(base) + species.forms).distinctBy { it.name }) {
            val label = if (form == base) name else "$name · ${DexData.formName(form.name)}"
            val abilities = form.abilities.distinctBy { it.template.name to (it is HiddenAbility) }
            for (slot in abilities) {
                byId[slot.template.name]?.holders?.add(
                    AbilityEntry.Holder(species.nationalPokedexNumber, label, slot is HiddenAbility))
            }
        }
    }
    return byId.values.sortedBy { it.name }
}

internal class AbilityDexScreen(parent: Screen) : CatalogDexScreen<AbilityEntry>(
    parent, "특성 도감", "특성·효과·포켓몬", abilityIndex()
) {
    private val slots = listOf("전체 특성", "일반 특성", "숨겨진 특성")
    private val searches = listOf("통합 검색", "특성명", "효과", "포켓몬")
    private val sorts = listOf("이름순", "보유 폼순", "영문순")
    private val purple = 0xFF7651AC.toInt()
    private var slot = 0
    private var search = 0
    private var sort = 0
    private var filtered = emptyMap<AbilityEntry, List<AbilityEntry.Holder>>()

    override fun filters() {
        cycle(width - 197, 63, { slots[slot] }) { slot = (slot + 1) % slots.size }
        cycle(width - 130, 57, { searches[search] }) { search = (search + 1) % searches.size }
        cycle(width - 69, 59, { sorts[sort] }) { sort = (sort + 1) % sorts.size }
    }

    private fun holders(m: AbilityEntry) = filtered[m] ?: m.holders

    override fun results(): List<AbilityEntry> {
        val terms = query.split(' ').filter { it.isNotBlank() }
        val matches = mutableMapOf<AbilityEntry, List<AbilityEntry.Holder>>()
        for (m in entries) {
            val remaining = terms.filterNot { term ->
                ((search == 0 || search == 1) && (m.name.contains(term, true) || m.id.contains(term, true))) ||
                    ((search == 0 || search == 2) && m.effect.contains(term, true))
            }
            if (remaining.isNotEmpty() && search in 1..2) continue
            val list = m.holders.filter { h ->
                (slot == 0 || h.hidden == (slot == 2)) &&
                    remaining.all { h.label.contains(it, true) || h.number == it.removePrefix("#").toIntOrNull() }
            }
            if (list.isNotEmpty() || (slot == 0 && remaining.isEmpty())) matches[m] = list
        }
        filtered = matches
        return when (sort) {
            1 -> matches.keys.sortedByDescending { holders(it).size }
            2 -> matches.keys.sortedBy { it.id }
            else -> matches.keys.toList()
        }
    }

    override fun row(g: GuiGraphics, m: AbilityEntry, y: Int, active: Boolean) {
        val count = holders(m).size.toString()
        val name = DexDraw.bold(m.name)
        val color = if (active) -1 else ink
        DexDraw.scaled(g, font, name, 15f, y + 5f, minOf(1f, (split - 54f) / font.width(name)), color)
        g.drawString(font, count, split - 13 - font.width(count), y + 5, if (active) -1 else muted, false)
    }

    override fun detail(g: GuiGraphics, m: AbilityEntry) {
        val x = split + 4
        val w = width - x - 8
        val list = holders(m)
        DexDraw.roundRect(g, x, 56, w, height - 64, -1, 7f)
        DexDraw.roundRect(g, x + 4, 60, w - 8, 38, 0xFFE5EFFF.toInt(), 5f)
        val name = DexDraw.bold(m.name)
        DexDraw.scaled(g, font, name, x + 12f, 66f, minOf(1.45f, (w - 24f) / font.width(name)), ink)
        g.drawString(font, font.plainSubstrByWidth(m.id, w - 24), x + 12, 84, muted, false)

        val bottom = height - 15
        g.enableScissor(x + 5, 102, x + w - 5, bottom)
        var y = 106 - offset
        for (line in font.split(Component.literal(m.effect.ifBlank { "효과 설명이 없습니다." }), w - 24)) {
            g.drawString(font, line, x + 11, y, ink, false)
            y += 12
        }
        y += 6
        g.fill(x + 10, y, x + w - 10, y + 1, 0xFFE0E8F2.toInt())
        g.drawString(font, DexDraw.bold("보유 포켓몬 · ${list.size}폼"), x + 11, y + 7, ink, false)
        y += 23
        if (list.isEmpty()) {
            g.drawString(font, "등록된 포켓몬이 없습니다.", x + 11, y, muted, false)
            y += 14
        }
        val first = ((102 - y) / 18).coerceAtLeast(0)
        val last = ((bottom - y) / 18 + 1).coerceAtMost(list.size)
        for (i in first until last) {
            val h = list[i]
            val top = y + i * 18
            val color = if (h.hidden) purple else blue
            val bg = if (h.hidden) 0xFFF2EBFF.toInt() else 0xFFE8F3FF.toInt()
            DexDraw.roundRect(g, x + 9, top, 34, 15, bg, 4f)
            val slotName = if (h.hidden) "숨겨진" else "일반"
            g.drawString(font, slotName, x + 26 - font.width(slotName) / 2, top + 3, color, false)
            val label = Component.literal("${DexData.pad(h.number)}  ${h.label}")
            DexDraw.scaled(g, font, label, x + 48f, top + 3f, minOf(1f, (w - 60f) / font.width(label)), ink)
        }
        finishScroll(g, x, w, 102, y + list.size * 18, blue)
    }
}
