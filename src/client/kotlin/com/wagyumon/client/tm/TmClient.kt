package com.wagyumon.client.tm

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.tm.*
import net.minecraft.client.renderer.item.ItemProperties
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.item.CreativeModeTabs
import com.wagyumon.Wagyumon

object TmClient {
    // Stable model indices, matching models/item/tm/*.json. Values stay within the clamped 0..1 range.
    private val spriteTypes = listOf("normal", "fire", "water", "electric", "grass", "ice", "fighting",
        "poison", "ground", "flying", "psychic", "bug", "rock", "ghost", "dragon", "dark", "steel", "fairy")
    fun send(r: TmRequest) = WagyumonClientNetwork.send(TmRequestPayload(TmCatalog.gson.toJson(r)))
    fun register() {
        ItemProperties.register(TechnicalMachines.ITEM, Wagyumon.id("tm_type")) { stack, _, _, _ ->
            spriteTypes.indexOf(TechnicalMachines.spriteType(stack)).coerceAtLeast(0) / 32f
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            TechnicalMachines.clientEntries = null
            TechnicalMachines.clientTraits = emptyMap()
        }
        TmSummary.register()
        WagyumonClientNetwork.receive(TmViewPayload.TYPE) { packet, client ->
            if (client.player == null || client.level == null) return@receive
            val view = TmCatalog.gson.fromJson(packet.json, TmView::class.java)
            val catalog = view.mode in listOf("sync", "editor", "case_open", "case", "case_party")
            if (view.mode == "sync") TechnicalMachines.clientTraits = view.traits
            else if (catalog && TechnicalMachines.clientTraits.isEmpty()) TechnicalMachines.clientTraits = view.traits
            if (catalog && TechnicalMachines.clientEntries != view.machines) {
                TechnicalMachines.clientEntries = view.machines
                val level = client.level ?: return@receive
                val parameters = CreativeModeTab.ItemDisplayParameters(level.enabledFeatures(), client.player!!.canUseGameMasterBlocks(), level.registryAccess())
                BuiltInRegistries.CREATIVE_MODE_TAB.get(Wagyumon.id("main"))?.buildContents(parameters)
                CreativeModeTabs.searchTab().buildContents(parameters)
            }
            when (view.mode) {
                "case_open" -> client.setScreen(TmCaseScreen(view))
                "case", "case_party" -> (client.screen as? TmCaseScreen)?.accept(view)
                "editor" -> {
                    val current = client.screen
                    if (current is TmEditorScreen) current.accept(view) else client.setScreen(TmEditorScreen(view))
                }
                "use" -> client.setScreen(TmUseScreen(view))
                "owned", "summary_learned" -> TmSummary.accept(view)
                "learned" -> {
                    (client.screen as? TmUseScreen)?.result(view)
                    client.player?.displayClientMessage(Component.literal(view.message), false)
                }
            }
        }
    }
}

private class TmUseScreen(private val view: TmView) : Screen(Component.literal(view.machines.first().label())) {
    private var waiting = false
    private var complete = false
    private var ticks = 0
    private var message = "배울 포켓몬 선택 · 성공 시 1개 소모"
    private var page = 0
    private var w = 0; private var h = 0; private var x = 0; private var y = 0
    override fun init() {
        w = minOf(400, width - 20); h = minOf(310, height - 20); x = (width - w) / 2; y = (height - h) / 2
        val rows = ((h - 100) / 26).coerceAtLeast(1)
        val pages = ((view.party.size + rows - 1) / rows).coerceAtLeast(1)
        page = page.coerceIn(0, pages - 1)
        view.party.drop(page * rows).take(rows).forEachIndexed { i, p ->
            val label = p.name + if (p.reason.isNotEmpty()) " · ${p.reason}" else " · 배우기"
            addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(label, w - 36))) {
                if (TmClient.send(TmRequest("learn", token = view.token, pokemon = p.uuid))) {
                    waiting = true; ticks = 0; rebuildWidgets()
                } else { message = "서버에 요청을 보낼 수 없습니다." }
            }.bounds(x + 12, y + 50 + i * 26, w - 24, 22).tooltip(Tooltip.create(Component.literal(label))).build())
                .active = p.reason.isEmpty() && !waiting && !complete
        }
        addRenderableWidget(Button.builder(Component.literal("<")) { page--; rebuildWidgets() }.bounds(x + 12, y + h - 28, 30, 20).build()).active = page > 0 && !waiting
        addRenderableWidget(Button.builder(Component.literal(">")) { page++; rebuildWidgets() }.bounds(x + w - 42, y + h - 28, 30, 20).build()).active = page < pages - 1 && !waiting
        addRenderableWidget(Button.builder(Component.literal("닫기")) { onClose() }.bounds(x + w / 2 - 28, y + h - 28, 56, 20).build()).active = !waiting
    }
    fun result(next: TmView) {
        if (next.token != view.token) return
        waiting = false; complete = next.success; message = next.message; rebuildWidgets()
    }
    override fun tick() { if (waiting && ++ticks >= 200) { waiting = false; message = "응답 시간 초과. 닫고 다시 사용하세요."; rebuildWidgets() } }
    override fun onClose() { if (!waiting) super.onClose() }
    override fun isPauseScreen() = false
    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.renderBackground(g, mx, my, delta)
        g.fill(x, y, x + w, y + h, 0xF018202B.toInt())
        g.fill(x, y, x + 3, y + h, (TmCatalog.types[view.machines.first().type] ?: 0x53CF97) or 0xFF000000.toInt())
    }
    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.render(g, mx, my, delta)
        val tags = view.traits[view.machines.first().move]
        g.drawString(font, font.plainSubstrByWidth(title.string, w - 28), x + 14, y + if (tags == null) 12 else 7, 0xFFFFFF, false)
        tags?.lines()?.forEachIndexed { i, line ->
            val text = Component.literal(line)
            com.wagyumon.client.pokedex.DexDraw.scaled(g, font, text, x + 14f, y + 17f + i * 10f,
                minOf(.95f, (w - 28f) / font.width(text)), (if (line.startsWith("성능")) 0xFFD4C5FF else 0xFF94DEFF).toInt())
        }
        g.drawString(font, font.plainSubstrByWidth(message, w - 28), x + 14, y + 38, 0xE7C48C, false)
        if (my in y + 37..y + 48) g.renderTooltip(font, font.split(Component.literal(message), w - 28), mx, my)
    }
}
