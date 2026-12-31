package com.wagyumon.client.spawn

import com.cobblemon.mod.common.client.CobblemonClient
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.client.pokedex.DexButton
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.client.pokedex.DexModels
import com.wagyumon.feature.evpoints.EvPoints
import com.wagyumon.feature.spawn.BottleCaps
import com.wagyumon.feature.spawn.CapUse
import com.wagyumon.feature.spawn.CapKind
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack

class CapScreen(private val hand: InteractionHand, private val kind: CapKind) : Screen(Component.literal("대단한 특훈")) {
    private val gold = kind.all
    private val cap = ItemStack(BottleCaps.item(kind))
    private val party = CobblemonClient.storage.party.filterNotNull().take(6)
    private var selected = 0
    private var stat = -1
    private val x get() = (width - 304) / 2
    private val y get() = (height - 218) / 2
    private val accent = when (kind) {
        CapKind.GOLD -> 0xFFAC6808.toInt()
        CapKind.SILVER -> 0xFF3265AC.toInt()
        CapKind.BRASS -> 0xFF946126.toInt()
    }
    private val ink = 0xFF19304B.toInt()

    override fun init() {
        fun button(dx: Int, dy: Int, w: Int, text: String, filled: Boolean, action: () -> Unit) =
            addRenderableWidget(DexButton(x + dx, y + dy, w, 19, text, { accent }, filled) { action() })
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(x + 296, y + 6) { onClose() })
        party.forEachIndexed { i, p ->
            button(33, 36 + i * 25, 91, p.getDisplayName().string, i == selected) {
                selected = i
                stat = -1
                rebuildWidgets()
            }
        }
        val mon = party.getOrNull(selected) ?: return
        val available = EvPoints.STATS.indices.filter { BottleCaps.effective(mon, it) < kind.target }
        EvPoints.STATS.indices.forEach { i ->
            val value = BottleCaps.effective(mon, i)
            val chosen = if (gold) i in available else i == stat
            val label = EvPoints.NAMES[i] + "   " + if (chosen) "$value → ${kind.target}" else "$value / 31"
            val b = button(138, 36 + i * 25, 156, label, chosen) {
                if (!gold) { stat = i; rebuildWidgets() }
            }
            b.active = i in available
        }
        button(138, 190, 156, if (available.isEmpty()) "특훈 완료" else "특훈하기", true) {
            val target = if (gold) "모든 능력치" else EvPoints.NAMES[stat]
            val text = Component.literal("${mon.getDisplayName().string} · $target → ${kind.target} 특훈에 ").append(cap.hoverName).append(" 1개를 사용할까요?")
            minecraft!!.setScreen(ConfirmScreen({ yes ->
                if (!yes) minecraft!!.setScreen(this)
                else {
                    val sent = WagyumonClientNetwork.send(CapUse(hand, kind, mon.uuid, stat))
                    if (!sent) minecraft?.player?.displayClientMessage(Component.literal("서버가 특훈을 지원하지 않습니다."), false)
                    onClose()
                }
            }, title, text))
        }.active = if (gold) available.isNotEmpty() else stat in available
    }

    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.renderBackground(g, mx, my, delta)
        DexDraw.roundRect(g, x, y, 304, 218, 0xFFF6F9FF.toInt(), 5f)
        g.fill(x + 8, y + 28, x + 296, y + 29, accent)
        g.renderItem(cap, x + 8, y + 6)
        g.drawString(font, DexDraw.bold("대단한 특훈 · " + cap.hoverName.string), x + 29, y + 11, ink, false)
        if (party.isEmpty()) {
            g.drawString(font, "파티에 포켓몬이 없습니다.", x + 90, y + 105, ink, false)
            return
        }
        party.forEachIndexed { i, p ->
            DexModels.portrait(g, p.species, p.aspects, x + 19f, y + 34f + i * 25, 22f, false,
                (minecraft?.player?.tickCount ?: 0) + delta)
        }
        g.drawString(font, if (gold) "전체 능력치 특훈" else "능력치 하나 → ${kind.target}", x + 12, y + 190, accent, false)
        g.drawString(font, "원래 개체값 유지", x + 12, y + 202, ink, false)
    }

    override fun isPauseScreen() = false

    companion object {
        fun register() {
            ColorProviderRegistry.ITEM.register({ _, _ -> 0xFFE4AB54.toInt() }, BottleCaps.brass)
            BottleCaps.openScreen = { hand, kind -> Minecraft.getInstance().setScreen(CapScreen(hand, kind)) }
        }
    }
}
