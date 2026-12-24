package com.wagyumon.client.pokedex

import com.cobblemon.mod.common.api.pokemon.Natures
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.api.pokemon.stats.Stats
import com.wagyumon.client.editor.EditorOptions
import com.wagyumon.client.editor.LightTheme
import com.wagyumon.client.editor.MoveVisuals
import com.wagyumon.feature.editor.StatCalc
import com.wagyumon.feature.samples.DexSample
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

/** Layout is built once per opened sample. Only draw rows intersecting the scroll window. */
internal class DexSampleDetails(private val font: Font, private val width: Int, s: DexSample) {
    private val rows = mutableListOf<(GuiGraphics, Int, Int) -> Unit>()
    val height get() = rows.size * 13

    fun draw(g: GuiGraphics, x: Int, y: Int, top: Int, bottom: Int) {
        val first = ((top - y) / 13).coerceAtLeast(0)
        val end = ((bottom - y + 12) / 13).coerceAtMost(rows.size)
        for (i in first until end) rows[i](g, x, y + i * 13)
    }

    private fun text(value: String, color: Int = LightTheme.TEXT_DIM, bold: Boolean = false) {
        val label = if (bold) DexDraw.bold(value) else Component.literal(value)
        for (line in font.split(label, width - 6)) {
            rows += { g, x, y -> g.drawString(font, line, x + 3, y + 2, color, false) }
        }
    }

    private fun table(values: List<String>, background: Int, tint: Int = LightTheme.TEXT) {
        rows += { g, x, y ->
            g.fill(x, y, x + width, y + 13, background)
            values.forEachIndexed { i, label ->
                val left = if (i == 0) 0 else 32 + (width - 32) * (i - 1) / 4
                val right = if (i == 0) 32 else 32 + (width - 32) * i / 4
                val size = font.width(label).coerceAtLeast(1)
                val scale = minOf(1f, (right - left - 2f) / size)
                val color = if (i == 0 || i == 4) tint else LightTheme.TEXT_DIM
                DexDraw.scaled(g, font, Component.literal(label), x + (left + right - size * scale) / 2,
                    y + 2f + (1 - scale) * 4, scale, color)
            }
        }
    }

    init {
        val species = ResourceLocation.tryParse(s.species)?.let(PokemonSpecies::getByIdentifier)
        val form = species?.forms?.firstOrNull { it.name.equals(s.form, true) }
            ?: species?.standardForm?.takeIf { it.name.equals(s.form, true) }
        val natureId = s.mintedNature.ifBlank { s.nature }
        val nature = ResourceLocation.tryParse(natureId)?.let { Natures.getNature(it) }
        val stats = listOf(Stats.HP, Stats.ATTACK, Stats.DEFENCE, Stats.SPECIAL_ATTACK, Stats.SPECIAL_DEFENCE, Stats.SPEED)
        val names = listOf("HP", "공격", "방어", "특공", "특방", "스피드")
        val up = stats.indexOfFirst { it == nature?.increasedStat }
        val down = stats.indexOfFirst { it == nature?.decreasedStat }
        text("Lv.${s.level} · ${EditorOptions.natureName(s.nature)}" +
            if (s.mintedNature.isBlank()) "" else " → 민트 ${EditorOptions.natureName(s.mintedNature)}", LightTheme.TEXT, true)
        if (up >= 0 && down >= 0 && up != down) text("${names[up]} ↑ 10% · ${names[down]} ↓ 10%", LightTheme.ACCENT_TEXT)
        text("특성  ${EditorOptions.abilityName(s.ability)}")
        text("도구  ${EditorOptions.itemName(s.heldItem)}")
        if (s.teraType.isNotBlank()) text("테라 타입  ${EditorOptions.teraName(s.teraType)}")

        text("능력치 · Lv.${s.level}", LightTheme.ACCENT_TEXT, true)
        val base = stats.map { form?.baseStats?.get(it) }
        val actual = if (nature != null && base.none { it == null })
            StatCalc.stats(base.filterNotNull(), s.ivs, s.evs, s.level, up, down, s.species.substringAfter(':') == "shedinja")
        else null
        table(listOf("능력", "종족", "개체", "노력", "실능"), LightTheme.ACCENT_SOFT, LightTheme.ACCENT_TEXT)
        for (i in stats.indices) {
            val tint = when {
                up == down -> LightTheme.TEXT
                i == up -> LightTheme.RAISED
                i == down -> LightTheme.LOWERED
                else -> LightTheme.TEXT
            }
            table(listOf(names[i], base[i]?.toString() ?: "—", s.ivs[i].toString(), s.evs[i].toString(),
                actual?.get(i)?.toString() ?: "—"), if (i % 2 == 0) LightTheme.PANEL else -1, tint)
        }
        text("노력치 합계  ${s.evs.sum()} / 510")
        if (actual == null) text("폼 또는 성격 정보를 찾을 수 없습니다.", LightTheme.BAD)

        text("기술 배치", LightTheme.ACCENT_TEXT, true)
        s.moves.forEachIndexed { index, id ->
            val slot = index + 1
            val move = MoveVisuals.move(id)
            if (move == null) {
                text("$slot  " + if (id.isBlank()) "빈 슬롯" else "$id · 기술 정보 없음")
                return@forEachIndexed
            }
            val title = font.split(DexDraw.bold("$slot  ${move.displayName.string}"), width - 35)
            title.forEachIndexed { line, label ->
                rows += { g, x, y ->
                    g.fill(x, y, x + width, y + 13, LightTheme.ACCENT_PALE)
                    if (line == 0) {
                        MoveVisuals.typeIcon(g, move, x + 3, y + 2, small = true)
                        MoveVisuals.categoryIcon(g, move, x + 14, y + 1, 11)
                    }
                    g.drawString(font, label, x + 31, y + 2, LightTheme.TEXT, false)
                }
            }
            val priority = if (move.priority > 0) "+${move.priority}" else move.priority.toString()
            text("${DexData.typeName(move.elementalType)} · ${MoveVisuals.categoryName(move)} · 우선도 $priority", LightTheme.ACCENT_TEXT)
            text(MoveVisuals.numbers(move), LightTheme.TEXT)
            val description = move.description.string
            text(if (description.isBlank() || description.startsWith("cobblemon.move.")) "효과 설명이 없습니다." else description)
        }
    }
}
