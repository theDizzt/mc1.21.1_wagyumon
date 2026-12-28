package com.wagyumon.client.economy

import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.client.editor.LightTheme
import com.wagyumon.client.network.WagyumonClientNetwork
import java.util.Locale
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
        val digits = String.format(Locale.ROOT, "%,d", amount)
        val padded = if (amount < 0) digits else amount.toString().padStart(12, '0')
            .reversed().chunked(3).joinToString(",").reversed()
        val prefix = DexDraw.bold(padded.removeSuffix(digits))
        val value = DexDraw.bold(digits)
        val coin = w >= 74
        val total = font.width(prefix) + font.width(value)
        val scale = minOf(.9f, (w - if (coin) 20f else 8f) / total)
        g.pose().pushPose()
        g.pose().translate(0f, 0f, 300f)
        DexDraw.roundRect(g, x, y, w, 15, LightTheme.ACCENT_BORDER, 4f)
        DexDraw.roundRect(g, x + 1, y + 1, w - 2, 13, -1, 3f)
        if (coin) {
            DexDraw.disc(g, x + 8, y + 7, 5, 0xFFFFD255.toInt())
            DexDraw.scaled(g, font, DexDraw.bold("P"), x + 6f, y + 5f, .65f, 0xFF784415.toInt())
        }
        val right = x + w - 4f
        val top = y + 7.5f - 4f * scale
        DexDraw.scaled(g, font, prefix, right - total * scale, top, scale, 0xFFB7C7D8.toInt())
        DexDraw.scaled(g, font, value, right - font.width(value) * scale, top, scale, 0xFF193956.toInt())
        g.pose().popPose()
    }
}
