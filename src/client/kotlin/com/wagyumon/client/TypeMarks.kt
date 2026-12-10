package com.wagyumon.client

import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.resources.ResourceLocation

/**
 * 포켓몬 타입 문양 (흰색 128×128, textures/gui/type/<타입>.png). 색은 [draw] 의 argb 로 입힌다.
 * 원본: partywhale/pokemon-type-icons (MIT, © 2022 James Watkins) — 색 원 배경을 빼고 문양만 PNG 로 변환.
 */
object TypeMarks {
    /** CardStyle.TYPES 와 같은 순서 */
    val NAMES = listOf("normal", "fire", "water", "grass", "electric", "ice", "fighting", "poison", "ground",
        "flying", "psychic", "bug", "rock", "ghost", "dragon", "dark", "steel", "fairy")

    private const val SIZE = 128
    private const val ICON = 64

    fun texture(type: String): ResourceLocation? =
        type.lowercase().takeIf { it in NAMES }?.let { ResourceLocation.fromNamespaceAndPath("wagyumon", "textures/gui/type/$it.png") }

    /** 색 원 + 흰 문양 아이콘 (textures/gui/type_icon, 64×64 원본 그대로). */
    fun icon(g: GuiGraphics, type: String, x: Int, y: Int, size: Int) {
        val name = type.lowercase().takeIf { it in NAMES } ?: return
        RenderSystem.enableBlend()
        g.blit(ResourceLocation.fromNamespaceAndPath("wagyumon", "textures/gui/type_icon/$name.png"), x, y, size, size, 0f, 0f, ICON, ICON, ICON, ICON)
        RenderSystem.disableBlend()
    }

    /** (x, y) 왼쪽 위에서 size×size 로 그린다. 모르는 타입이면 아무것도 안 그린다. */
    fun draw(g: GuiGraphics, type: String, x: Int, y: Int, size: Int, argb: Int) {
        val tex = texture(type) ?: return
        RenderSystem.enableBlend()
        g.setColor((argb shr 16 and 255) / 255f, (argb shr 8 and 255) / 255f, (argb and 255) / 255f, (argb ushr 24) / 255f)
        g.blit(tex, x, y, size, size, 0f, 0f, SIZE, SIZE, SIZE, SIZE)
        g.setColor(1f, 1f, 1f, 1f)
        RenderSystem.disableBlend()
    }
}
