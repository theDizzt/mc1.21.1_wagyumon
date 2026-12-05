package com.wagyumon.client.title

import com.mojang.blaze3d.systems.RenderSystem
import com.wagyumon.Wagyumon
import com.wagyumon.client.font.WagyumonFonts
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 시작 화면 로고: Minecraft 로고 자리에 와규몬스터 로고(asset/logo/logo.png 를 1024px·256색으로 줄인 것)와
 * 업데이트 번호를 그린다. 번호는 모드 버전(<업데이트>.<yyMMdd>)의 앞자리.
 */
object WagyumonLogo {
    private val TEXTURE = Wagyumon.id("textures/gui/logo.png")
    private const val TEX_W = 1024
    private const val TEX_H = 329
    private const val MAX_H = 88

    private val update: String by lazy {
        FabricLoader.getInstance().getModContainer(Wagyumon.MOD_ID)
            .map { it.metadata.version.friendlyString.substringBefore('.') }
            .orElse("?")
    }

    private val label: Component by lazy {
        Component.literal("UPDATE $update").withStyle { it.withFont(WagyumonFonts.BOLD) }
    }

    /** [height] 는 바닐라 로고의 위쪽 y (보통 30). */
    fun render(g: GuiGraphics, screenWidth: Int, alpha: Float, height: Int) {
        val mc = Minecraft.getInstance()
        val font = mc.font
        // 바닐라보다 크게 그리되, 시작 화면 버튼(화면 높이/4 + 48)과 번호 줄을 침범하지 않게 줄인다.
        val top = (height - 22).coerceAtLeast(4)
        val room = g.guiHeight() / 4 + 48 - 4 - top - (font.lineHeight + 3)
        var logoH = min(MAX_H, room).coerceAtLeast(24)
        var logoW = (logoH * TEX_W.toFloat() / TEX_H).roundToInt()
        if (logoW > screenWidth - 16) {
            logoW = screenWidth - 16
            logoH = (logoW * TEX_H.toFloat() / TEX_W).roundToInt()
        }
        val left = (screenWidth - logoW) / 2

        mc.textureManager.getTexture(TEXTURE).setFilter(true, false)
        RenderSystem.enableBlend()
        g.setColor(1f, 1f, 1f, alpha)
        g.blit(TEXTURE, left, top, logoW, logoH, 0f, 0f, TEX_W, TEX_H, TEX_W, TEX_H)
        g.setColor(1f, 1f, 1f, 1f)

        // 업데이트 번호: SUITE(Wagyumon Sans Bold), 흰색 단색
        val a = (alpha.coerceIn(0f, 1f) * 255).roundToInt()
        if (a > 4) {
            val textW = font.width(label)
            // 로고 그림 아래쪽 여백에 살짝 겹치게 올려 로고에 붙어 보이게 한다.
            g.drawString(font, label, (screenWidth - textW) / 2, top + logoH - 3, (a shl 24) or 0xFFFFFF, true)
        }
    }
}
