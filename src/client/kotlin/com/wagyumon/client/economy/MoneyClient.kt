package com.wagyumon.client.economy

import com.wagyumon.client.mixin.ContainerScreenAccessor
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
        val text = MoneyRules.format(amount)
        val w = font.width(text) + 8
        val left = panel.`wagyumon$getLeftPos`()
        val top = panel.`wagyumon$getTopPos`()
        val right = left + panel.`wagyumon$getImageWidth`()
        // Survival: right under the panel. Creative: tabs sit above and below, so beside the panel's top-right.
        val x = if (creative) right + 2 else right - w
        val y = if (creative) top + 4 else top + panel.`wagyumon$getImageHeight`() + 2
        g.pose().pushPose()
        g.pose().translate(0f, 0f, 300f)
        g.fill(x, y, x + w, y + 12, 0xC0101820.toInt())
        g.fill(x, y + 11, x + w, y + 12, 0xFFE0B040.toInt())
        g.drawString(font, text, x + 4, y + 2, 0xFFF4D35E.toInt(), false)
        g.pose().popPose()
    }
}
