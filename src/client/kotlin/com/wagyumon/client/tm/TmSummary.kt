package com.wagyumon.client.tm

import com.cobblemon.mod.common.api.moves.Moves
import com.cobblemon.mod.common.client.CobblemonClient
import com.cobblemon.mod.common.client.gui.summary.Summary
import com.cobblemon.mod.common.client.gui.summary.widgets.screens.moves.MoveSwapScreen
import com.cobblemon.mod.common.pokemon.Pokemon
import com.wagyumon.client.mixin.SelectionListInvoker
import com.wagyumon.feature.tm.TechnicalMachines
import com.wagyumon.feature.tm.TmDefinition
import com.wagyumon.feature.tm.machineMoves
import com.wagyumon.feature.tm.TmRequest
import com.wagyumon.feature.tm.TmView
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import java.lang.ref.WeakReference
import java.util.IdentityHashMap

/**
 * Pokémon summary → move swap list: adds the TM moves the player owns (inventory + personal case) that the selected
 * party Pokémon can learn but does not know yet, with a "TM" badge. Clicking one arms it; a second click within three
 * seconds asks the server to spend one CD and learn it in place of the move being replaced.
 */
object TmSummary {
    private class Attached(val screen: WeakReference<MoveSwapScreen>, val pokemon: Pokemon) {
        val slots = IdentityHashMap<Any, TmDefinition>()
        var filled = false
    }
    private var attached: Attached? = null
    private var caseCounts: Map<Int, Int> = emptyMap()
    private var inventoryCounts: Map<Int, Int> = emptyMap()
    private var armed: Any? = null
    private var armedUntil = 0L
    private var waiting = false

    fun register() {
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is Summary) return@register
            attached = null
            ScreenEvents.afterRender(screen).register { s, g, mx, my, _ -> runCatching { render(s as Summary, g, mx, my) } }
            ScreenMouseEvents.allowMouseClick(screen).register { s, mx, my, button ->
                runCatching { button != 0 || !click(s as Summary, mx, my) }.getOrDefault(true)
            }
            ScreenEvents.remove(screen).register { attached = null; armed = null; waiting = false }
        }
    }

    /** Server reply to "owned" / "summary_learned". */
    fun accept(view: TmView) {
        caseCounts = view.caseCounts; inventoryCounts = view.inventoryCounts
        if (view.mode == "owned") { attached?.let { fill(it) }; return }
        waiting = false; armed = null
        val mc = Minecraft.getInstance()
        mc.player?.displayClientMessage(Component.literal(view.message), false)
        if (view.success) {
            com.wagyumon.client.editor.UiSounds.chime()
            // Back to the party side screen, as Cobblemon does after a swap; the moves refresh from the server sync.
            (mc.screen as? Summary)?.displaySideScreen(0, null)
            attached = null
        }
    }

    private fun owned(number: Int) = (caseCounts[number] ?: 0) + (inventoryCounts[number] ?: 0)

    private fun current(summary: Summary): Attached? {
        val side = summary.sideScreen as? MoveSwapScreen
        if (side == null) { attached = null; return null }
        val existing = attached
        if (existing != null && existing.screen.get() === side) return existing
        val pokemon = SummaryAccess.pokemon(summary) ?: return null
        // Only party Pokémon: the server teaches party members only.
        if (CobblemonClient.storage.party.none { it?.uuid == pokemon.uuid }) return null
        return Attached(WeakReference(side), pokemon).also {
            attached = it; armed = null
            TmClient.send(TmRequest("owned"))
        }
    }

    private fun fill(a: Attached) {
        val side = a.screen.get() ?: return
        if (a.filled) return
        a.filled = true
        val pokemon = a.pokemon
        val known = (pokemon.moveSet.getMoves().map { it.name } + pokemon.relearnableMoves.map { it.name } +
            pokemon.benchedMoves.map { it.moveTemplate.name }).toSet()
        val learnable = pokemon.form.moves.machineMoves().map { it.name }.toSet()
        for (d in (TechnicalMachines.clientEntries ?: return).sortedBy { it.number }) {
            if (owned(d.number) <= 0 || d.move in known || d.move !in learnable) continue
            val template = Moves.getByName(d.move) ?: continue
            val slot = MoveSwapScreen.MoveSlot(side, template, 0, pokemon)
            side.addEntry(slot)
            a.slots[slot] = d
        }
    }

    private fun render(summary: Summary, g: GuiGraphics, mx: Int, my: Int) {
        val a = current(summary) ?: return
        if (a.slots.isEmpty()) return
        val side = a.screen.get() ?: return
        val list = (side as Any) as SelectionListInvoker
        val font = Minecraft.getInstance().font
        val pose = g.pose()
        pose.pushPose()
        pose.translate(0f, 0f, 400f)
        var hoverText: List<Component>? = null
        side.children().forEachIndexed { index, entry ->
            val d = a.slots[entry] ?: return@forEachIndexed
            val top = list.`wagyumon$getRowTop`(index)
            if (top < side.y - 2 || top + 8 > side.bottom) return@forEachIndexed
            val now = System.currentTimeMillis()
            val isArmed = armed === entry && now < armedUntil
            val label = if (waiting && armed === entry) "…" else if (isArmed) "다시 클릭" else "TM"
            val w = font.width(label) + 6
            val x = side.rowRight - w - 2
            val y = top + 1
            g.fill(x, y, x + w, y + 9, if (isArmed) 0xE0E0603A.toInt() else 0xE02F8F6F.toInt())
            g.drawString(font, label, x + 3, y + 1, 0xFFFFFF, false)
            if (mx in side.rowLeft..side.rowRight && my in top..top + 26 && side.isMouseOver(mx.toDouble(), my.toDouble())) {
                val count = owned(d.number)
                hoverText = listOfNotNull(
                    Component.literal(d.label()),
                    *TechnicalMachines.clientTraits[d.move]?.lines().orEmpty().map { Component.literal(it).withStyle(net.minecraft.ChatFormatting.AQUA) }.toTypedArray(),
                    Component.literal("보유 ${count}개 (가방 ${inventoryCounts[d.number] ?: 0} · 케이스 ${caseCounts[d.number] ?: 0})"),
                    Component.literal(if (isArmed) "한 번 더 클릭하면 1개를 사용해 배웁니다" else "클릭: 기술머신 1개를 사용해 배우기"),
                )
            }
        }
        pose.popPose()
        hoverText?.let { g.renderComponentTooltip(Minecraft.getInstance().font, it, mx, my) }
    }

    /** True when the click hit a TM row (handled here, Cobblemon must not see it). */
    private fun click(summary: Summary, mx: Double, my: Double): Boolean {
        val a = current(summary) ?: return false
        val side = a.screen.get() ?: return false
        if (!side.isMouseOver(mx, my)) return false
        val entry = ((side as Any) as SelectionListInvoker).`wagyumon$getEntryAtPosition`(mx, my) ?: return false
        val d = a.slots[entry] ?: return false
        val now = System.currentTimeMillis()
        if (waiting && now < armedUntil) return true
        waiting = false // No reply in time: allow another try.
        if (armed === entry && now < armedUntil) {
            val sent = TmClient.send(TmRequest("summary_learn", number = d.number, pokemon = a.pokemon.uuid.toString(),
                replace = side.replacedMove?.name.orEmpty()))
            waiting = sent; armedUntil = now + 10_000
            if (!sent) Minecraft.getInstance().player?.displayClientMessage(Component.literal("서버에 요청을 보낼 수 없습니다."), false)
        } else {
            armed = entry; armedUntil = now + 3000
            com.wagyumon.client.editor.UiSounds.select()
        }
        return true
    }
}
