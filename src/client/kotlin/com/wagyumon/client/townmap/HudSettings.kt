package com.wagyumon.client.townmap

import com.google.gson.GsonBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.client.editor.UiAccent
import net.minecraft.client.gui.components.Tooltip
import com.wagyumon.client.pokedex.DexButton
import com.wagyumon.client.pokedex.DexDraw
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.nio.file.Files

internal data class HudSettings(
    var enabled: Boolean = true, var scale: Int = 100, var clock: Boolean = true,
    var heading: Boolean = true, var xp: Boolean = true, var players: Boolean = true,
    var pokemon: Boolean = true, var accent: String = "BLUE"
) {
    val palette get() = UiAccent.entries.firstOrNull { it.name == accent } ?: UiAccent.BLUE

    companion object {
        private val file = FabricLoader.getInstance().configDir.resolve("wagyumon/minimap.json")
        private val gson = GsonBuilder().setPrettyPrinting().create()
        var current = runCatching {
            if (Files.exists(file)) gson.fromJson(Files.readString(file), HudSettings::class.java) else null
        }.onFailure { Wagyumon.LOGGER.warn("미니맵 설정 읽기 실패", it) }
            .getOrNull()?.apply { scale = scale.coerceIn(50, 150) } ?: HudSettings()
            private set

        fun save(value: HudSettings): Boolean = runCatching {
            Files.createDirectories(file.parent)
            Files.writeString(file, gson.toJson(value))
            current = value.copy()
        }.onFailure { Wagyumon.LOGGER.warn("미니맵 설정 저장 실패", it) }.isSuccess
    }
}

internal class HudSettingsScreen(private val parent: Screen) : Screen(Component.literal("UI 설정")) {
    private var draft = HudSettings.current.copy()
    private var failed = false
    private val accent get() = draft.palette.text
    override fun init() {
        val x = width / 2 - 100
        val y = height / 2 - 111
        fun button(dx: Int, dy: Int, w: Int, text: String, filled: Boolean = false, action: () -> Unit) {
            addRenderableWidget(DexButton(x + dx, y + dy, w, 18, text, { accent }, filled) { action() })
        }
        fun toggle(i: Int, name: String, on: Boolean, set: (Boolean) -> Unit) {
            button(i % 2 * 102, 62 + i / 2 * 22, 98, name + if (on) "  켜짐" else "  꺼짐", on) {
                set(!on)
                rebuildWidgets()
            }
        }
        button(0, 36, 28, "−") { draft.scale = maxOf(50, draft.scale - 10); rebuildWidgets() }
        button(172, 36, 28, "+") { draft.scale = minOf(150, draft.scale + 10); rebuildWidgets() }
        toggle(0, "미니맵", draft.enabled) { draft.enabled = it }
        toggle(1, "시계", draft.clock) { draft.clock = it }
        toggle(2, "방위각", draft.heading) { draft.heading = it }
        toggle(3, "경험치·레벨", draft.xp) { draft.xp = it }
        toggle(4, "플레이어", draft.players) { draft.players = it }
        toggle(5, "포켓몬", draft.pokemon) { draft.pokemon = it }
        UiAccent.entries.forEachIndexed { i, color ->
            val swatch = DexButton(x + i % 8 * 25 + 1, y + 146 + i / 8 * 20, 23, 17, "", { color.main }, true) {
                draft.accent = color.name
            }
            swatch.message = Component.literal(color.label)
            swatch.tooltip = Tooltip.create(swatch.message)
            addRenderableWidget(swatch)
        }
        button(0, 194, 62, "기본값") { draft = HudSettings(); rebuildWidgets() }
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(x + 200, y + 2) { onClose() })
        button(138, 194, 62, "저장", true) {
            if (HudSettings.save(draft)) onClose() else failed = true
        }
    }

    override fun onClose() { minecraft?.setScreen(parent) }
    override fun isPauseScreen() = false
    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        g.fill(0, 0, width, height, 0x80213854.toInt())
        DexDraw.roundRect(g, width / 2 - 110, height / 2 - 111, 220, 222, draft.palette.pale, 7f)
    }
    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.render(g, mx, my, delta)
        fun center(text: String, dy: Int, color: Int) {
            val label = DexDraw.bold(text)
            g.drawString(font, label, (width - font.width(label)) / 2, height / 2 - 111 + dy, color, false)
        }
        center("UI · 미니맵 설정", 13, 0xFF203954.toInt())
        center("미니맵 크기  ${draft.scale}%", 41, accent)
        if (failed) center("설정을 저장하지 못했습니다.", 131, 0xFFAF3636.toInt())
        else center("UI 강조색  ·  ${draft.palette.label}", 131, accent)
        val i = draft.palette.ordinal
        val cx = width / 2 - 88 + i % 8 * 25
        val cy = height / 2 + 43 + i / 8 * 20
        DexDraw.disc(g, cx, cy, 5, -1)
        DexDraw.disc(g, cx, cy, 3, accent)
    }
}
