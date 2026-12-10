package com.wagyumon.client.editor

import com.cobblemon.mod.common.api.moves.MoveTemplate
import com.cobblemon.mod.common.api.moves.Moves
import com.cobblemon.mod.common.client.gui.TypeIcon
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics

/** 편집기의 기술 표시: Cobblemon 타입 아이콘, 분류(물리·특수·변화), 위력·명중·PP. */
object MoveVisuals {
    /** 큰 타입 아이콘 크기 (Cobblemon TypeIcon: 36px 텍스처를 0.5배) */
    const val ICON = 18
    /** 작은 타입 아이콘 크기 */
    const val SMALL_ICON = 9

    fun move(id: String): MoveTemplate? = if (id.isEmpty()) null else Moves.getByName(id)

    /** ([x],[y]) = 왼쪽 위. 그리지 못하면 조용히 넘어간다 (목록 한 줄 때문에 화면이 깨지지 않게). */
    fun typeIcon(g: GuiGraphics, move: MoveTemplate, x: Int, y: Int, small: Boolean) {
        runCatching { TypeIcon(x, y, move.elementalType, null, false, small).render(g) }
    }

    private fun categoryKey(move: MoveTemplate) = move.damageCategory.name.lowercase()

    fun categoryName(move: MoveTemplate) = when (categoryKey(move)) {
        "physical" -> "물리"
        "special" -> "특수"
        else -> "변화"
    }

    fun categoryColor(move: MoveTemplate) = when (categoryKey(move)) {
        "physical" -> 0xFFFF9A6B.toInt()
        "special" -> 0xFF8AB8FF.toInt()
        else -> 0xFFC8C8D0.toInt()
    }

    /** "위력 80 · 명중 100 · PP 15" (위력 0 은 —, 반드시 맞는 기술은 명중 —) */
    fun numbers(move: MoveTemplate): String {
        val power = move.power.toInt().takeIf { it > 0 }?.toString() ?: "—"
        val accuracy = move.accuracy.toInt().takeIf { it > 0 }?.toString() ?: "—"
        return "위력 $power · 명중 $accuracy · PP ${move.pp}"
    }

    /** 분류 꼬리표 + 수치를 한 줄로. 그린 너비를 돌려준다. */
    fun drawInfo(g: GuiGraphics, font: Font, move: MoveTemplate, x: Int, y: Int, maxWidth: Int): Int {
        val category = categoryName(move)
        val tagW = font.width(category) + 6
        g.fill(x, y - 1, x + tagW, y + 9, (categoryColor(move) and 0xFFFFFF) or 0x40000000)
        g.renderOutline(x, y - 1, tagW, 10, categoryColor(move))
        g.drawString(font, category, x + 3, y, categoryColor(move), false)
        val text = font.plainSubstrByWidth(numbers(move), (maxWidth - tagW - 4).coerceAtLeast(0))
        g.drawString(font, text, x + tagW + 4, y, 0xFFB8BCC6.toInt(), false)
        return tagW + 4 + font.width(text)
    }
}
