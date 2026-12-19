package com.wagyumon.client.economy

import com.wagyumon.client.mixin.ContainerScreenAccessor
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.economy.MoneyRules
import com.wagyumon.feature.economy.MoneySyncPayload
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen
import net.minecraft.client.gui.screens.inventory.InventoryScreen

/** 내 포켓달러 잔액을 받아 인벤토리 화면에 표시한다 (서버가 접속할 때와 바뀔 때 보냄). */
object MoneyClient {
    /** null: 아직 받지 못함 (서버에 Wagyumon 이 없거나 접속 직후). */
    var balance: Long? = null
        private set

    fun register() {
        WagyumonClientNetwork.receive(MoneySyncPayload.TYPE) { payload, _ -> balance = payload.balance }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> balance = null }
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is InventoryScreen && screen !is CreativeModeInventoryScreen) return@register
            ScreenEvents.afterRender(screen).register { s, g, _, _, _ -> draw(g, s as ContainerScreenAccessor, s is CreativeModeInventoryScreen) }
        }
    }

    private fun draw(g: GuiGraphics, panel: ContainerScreenAccessor, creative: Boolean) {
        val amount = balance ?: return
        val font = net.minecraft.client.Minecraft.getInstance().font
        val text = DexDraw.bold(MoneyRules.format(amount))
        val left = panel.`wagyumon$getLeftPos`()
        val top = panel.`wagyumon$getTopPos`()
        val right = left + panel.`wagyumon$getImageWidth`()
        val room = g.guiWidth() - right - 2
        val beside = room >= 42
        val w = if (beside) minOf(86, room - 1) else font.width(text) + 24
        val x = if (beside) right + 2 else (right - w).coerceIn(0, (g.guiWidth() - w).coerceAtLeast(0))
        val y = if (beside) top else (top + panel.`wagyumon$getImageHeight`() + if (creative) 30 else 2)
            .coerceAtMost(g.guiHeight() - 18)
        val coin = w >= 57
        val inset = if (coin) 18 else 4
        val scale = minOf(1f, (w - inset - 4f) / font.width(text))
        g.pose().pushPose()
        g.pose().translate(0f, 0f, 300f)
        DexDraw.roundRect(g, x, y, w, 18, 0xFF111827.toInt(), 4f)
        DexDraw.roundRect(g, x + 1, y + 1, w - 2, 16, 0xFF283950.toInt(), 3f, 0xFF192436.toInt())
        if (coin) {
            DexDraw.disc(g, x + 10, y + 9, 6, 0xFFAA6720.toInt())
            DexDraw.disc(g, x + 10, y + 9, 5, 0xFFFFD255.toInt())
            DexDraw.scaled(g, font, DexDraw.bold("P"), x + 8f, y + 6f, .7f, 0xFF784415.toInt())
        }
        DexDraw.scaled(g, font, text, x + w - 4f - font.width(text) * scale, y + 9f - 4f * scale,
            scale, 0xFFFFE7A0.toInt())
        g.pose().popPose()
    }
}
