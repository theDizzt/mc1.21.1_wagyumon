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

    /** 분류 마크 바탕색: 도감 흰 바탕·타입 강조색과 겹치지 않게 진한 색으로. */
    fun categoryBadgeColor(move: MoveTemplate) = when (categoryKey(move)) {
        "physical" -> 0xFFD9573B.toInt()
        "special" -> 0xFF3F63C9.toInt()
        else -> 0xFF7E8491.toInt()
    }

    /**
     * 물리·특수·변화 마크 (흰 문양 50×40, textures/gui/move_category) 를 색 배지 위에 그린다.
     * ([x],[y]) = 왼쪽 위, [h] = 배지 높이. 그린 너비를 돌려준다.
     */
    fun categoryIcon(g: GuiGraphics, move: MoveTemplate, x: Int, y: Int, h: Int = 10): Int {
        val gh = h - 2
        val gw = (gh * 1.25f).toInt()
        val w = gw + 4
        val color = categoryBadgeColor(move)
        // 모서리 한 칸을 깎은 배지
        g.fill(x + 1, y, x + w - 1, y + h, color)
        g.fill(x, y + 1, x + w, y + h - 1, color)
        com.mojang.blaze3d.systems.RenderSystem.enableBlend()
        g.blit(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("wagyumon", "textures/gui/move_category/${categoryKey(move)}.png"),
            x + 2, y + 1, gw, gh, 0f, 0f, 50, 40, 50, 40)
        com.mojang.blaze3d.systems.RenderSystem.disableBlend()
        return w
    }

    /** "위력 80 · 명중 100 · PP 15" (위력 0 은 —, 반드시 맞는 기술은 명중 —) */
    fun numbers(move: MoveTemplate): String {
        val power = move.power.toInt().takeIf { it > 0 }?.toString() ?: "—"
        val accuracy = move.accuracy.toInt().takeIf { it > 0 }?.toString() ?: "—"
        return "위력 $power · 명중 $accuracy · PP ${move.pp}"
    }

    /** 분류 마크 + 수치를 한 줄로. 그린 너비를 돌려준다. */
    fun drawInfo(g: GuiGraphics, font: Font, move: MoveTemplate, x: Int, y: Int, maxWidth: Int): Int {
        val tagW = categoryIcon(g, move, x, y - 1)
        val text = font.plainSubstrByWidth(numbers(move), (maxWidth - tagW - 4).coerceAtLeast(0))
        g.drawString(font, text, x + tagW + 4, y, if (LightTheme.active()) LightTheme.TEXT_DIM else 0xFFB8BCC6.toInt(), false)
        return tagW + 4 + font.width(text)
    }
}
