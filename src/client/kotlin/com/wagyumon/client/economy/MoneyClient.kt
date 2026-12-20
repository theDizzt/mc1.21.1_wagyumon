package com.wagyumon.client.economy

import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.economy.MoneyRules
import com.wagyumon.feature.economy.MoneySyncPayload
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.gui.GuiGraphics

/** 내 포켓달러 잔액을 받아 인벤토리 화면에 표시한다 (서버가 접속할 때와 바뀔 때 보냄). */
object MoneyClient {
    /** null: 아직 받지 못함 (서버에 Wagyumon 이 없거나 접속 직후). */
    var balance: Long? = null
        private set

    fun register() {
        WagyumonClientNetwork.receive(MoneySyncPayload.TYPE) { payload, _ -> balance = payload.balance }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> balance = null }
    }

    internal fun draw(g: GuiGraphics, x: Int, y: Int, w: Int) {
        val amount = balance ?: return
        val font = net.minecraft.client.Minecraft.getInstance().font
        val text = DexDraw.bold(MoneyRules.format(amount))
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
