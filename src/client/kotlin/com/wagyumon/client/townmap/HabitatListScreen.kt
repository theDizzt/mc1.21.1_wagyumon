package com.wagyumon.client.townmap

import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress
import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.wagyumon.client.pokedex.*
import com.wagyumon.client.spawn.OutbreakClient
import com.wagyumon.feature.spawn.DexHabitats
import com.wagyumon.feature.townmap.MapPlace
import com.wagyumon.feature.weather.WeatherType
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import kotlin.math.roundToInt

internal class HabitatListScreen(
    private val map: TownMapScreen, private val place: MapPlace, private val selected: String,
    private val highlight: (String) -> Unit
) : Screen(Component.literal("출현 목록")) {
    private val green = 0xFF087B69.toInt()
    private val ink = 0xFF20374B.toInt()
    private val muted = 0xFF516679.toInt()
    private val rowHeight = 42
    private val panelWidth get() = minOf(width - 24, 390)
    private val left get() = (width - panelWidth) / 2
    private val top get() = (height - visible * rowHeight - 76) / 2
    private val firstY get() = top + 45
    private val visible get() = ((height - 90) / rowHeight).coerceIn(1, 9)
    private var offset = 0
    private var ticks = 0
    private val known = DexData.dexes().flatMap { DexData.rows(it) }
        .filter { it.knowledge() != PokedexEntryProgress.UNREGISTERED }
        .mapTo(hashSetOf()) { it.species.resourceIdentifier.path }
    private var index = DexHabitatClient.index
    private var rows = emptyList<DexHabitats.Entry>()
    private var discovery = ""

    private fun refreshRows() {
        index = DexHabitatClient.index
        rows = index.byRegion[place.region].orEmpty().sortedByDescending { it.species == selected }
        val total = index.speciesByRegion[place.region].orEmpty()
        discovery = "발견 ${total.count { it in known }} / ${total.size}종"
        offset = offset.coerceIn(0, limit)
    }
    private val aspects = mutableMapOf<Pair<String, String>, Set<String>>()
    private val limit get() = (rows.size - visible).coerceAtLeast(0)

    override fun init() {
        refreshRows()
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(left + panelWidth - 9, top + 8) { onClose() })
        val y = firstY + visible * rowHeight + 5
        addRenderableWidget(DexButton(left + panelWidth - 50, y, 19, 16, "▲", { green }) { scroll(-1) })
        addRenderableWidget(DexButton(left + panelWidth - 28, y, 19, 16, "▼", { green }) { scroll(1) })
    }

    private fun scroll(delta: Int) { offset = (offset + delta).coerceIn(0, limit) }
    override fun tick() {
        ticks++
        if (index !== DexHabitatClient.index) refreshRows()
    }
    override fun isPauseScreen() = false
    override fun onClose() { minecraft?.setScreen(map) }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        val entry = entryAt(mouseX.toDouble(), mouseY.toDouble()) ?: return
        val full = conditions(entry)
        if (font.width(full) > panelWidth - 68) {
            g.renderTooltip(font, font.split(Component.literal(full), panelWidth - 36), mouseX, mouseY)
        }
    }

    private fun entryAt(x: Double, y: Double): DexHabitats.Entry? {
        if (x < left + 7 || x >= left + panelWidth - 7 || y < firstY || y >= firstY + visible * rowHeight) return null
        return rows.getOrNull(offset + ((y - firstY) / rowHeight).toInt())
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        val entry = entryAt(mouseX, mouseY) ?: return false
        if (button != 0 || entry.species !in known) return false
        highlight(entry.species)
        onClose()
        return true
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        if (verticalAmount == 0.0) return false
        scroll(if (verticalAmount > 0) -1 else 1)
        return true
    }

    private fun conditions(e: DexHabitats.Entry) = buildList {
        add(DexDetailScreen.HABITAT[e.habitat]?.first ?: e.habitat)
        add(DexDetailScreen.TIME[e.time] ?: e.time.ifBlank { "하루 종일" })
        add(e.weather.split(',').filter { it.isNotBlank() }.joinToString("/") {
            WeatherType.byId(it)?.label ?: it
        }.ifBlank { "모든 날씨" })
        if (e.species in known && e.form.isNotBlank()) add(e.form)
    }.joinToString(" · ")

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        if (map.width == width && map.height == height) map.render(g, -1000, -1000, partialTick)
        g.fill(0, 0, width, height, 0x98122235.toInt())
        val w = panelWidth
        val x = left
        val y = top
        val end = firstY + visible * rowHeight
        DexDraw.roundRect(g, x, y, w, end - y + 31, 0xFFF1F6F9.toInt(), 7f)
        val titleText = place.name.ifBlank { place.region } + " · 출현 목록"
        g.drawString(font, DexDraw.bold(font.plainSubstrByWidth(titleText, w - 80)), x + 12, y + 11, ink, false)
        val event = OutbreakClient.active(place.region)
        val status = discovery +
            (event?.let { "    대량발생 · " + OutbreakClient.description(it) } ?: "")
        g.drawString(font, font.plainSubstrByWidth(status, w - 24), x + 12, y + 28, green, false)
        val over = entryAt(mouseX.toDouble(), mouseY.toDouble())
        if (rows.isEmpty()) g.drawCenteredString(font, "등록된 출현 정보가 없습니다.", width / 2, (firstY + end) / 2, muted)
        for (i in 0 until visible) {
            val e = rows.getOrNull(i + offset) ?: break
            val ry = firstY + i * rowHeight
            val seen = e.species in known
            val mon = PokemonSpecies.getByName(e.species)
            val bg = if (seen && (e == over || e.species == selected)) 0xFFD6F4EB.toInt() else -1
            DexDraw.roundRect(g, x + 7, ry, w - 16, rowHeight - 3, bg, 4f)
            if (mon != null) {
                val form = aspects.getOrPut(e.species to e.form) {
                    runCatching { PokemonProperties.parse(e.species + " " + e.form).aspects }.getOrDefault(emptySet())
                }
                DexModels.portrait(g, mon, form, x + 28f, ry + 2f, 34f, !seen, ticks + partialTick)
            }
            val bucket = e.bucket.substringBefore(':')
            val rarity = DexDetailScreen.RARITY[bucket] ?: (bucket to muted)
            val chip = when {
                bucket == "boss" -> "우두머리"
                event?.species == e.species -> "대량발생"
                else -> rarity.first
            }
            val chipX = x + w - 28 - font.width(DexDraw.bold(chip))
            DexDraw.softChip(g, font, chip, chipX, ry + 6, if (chip == "대량발생") 0xFFDE762B.toInt() else rarity.second)
            val name = if (seen) mon?.translatedName?.string ?: e.species else "미발견"
            val level = if (e.level.isBlank()) "" else "   Lv." + e.level.replace("-", "~")
            g.drawString(font, DexDraw.bold(font.plainSubstrByWidth(name + level, chipX - x - 55)), x + 50, ry + 8, if (seen) ink else muted, false)
            g.drawString(font, font.plainSubstrByWidth(conditions(e), w - 68), x + 50, ry + 23, muted, false)
        }
        if (limit > 0) {
            val track = end - firstY
            val thumb = (track * visible / rows.size).coerceAtLeast(8)
            val sy = firstY + ((track - thumb) * offset.toDouble() / limit).roundToInt()
            g.fill(x + w - 6, sy, x + w - 4, sy + thumb, green)
        }
        val hint = if (over == null) "발견한 포켓몬을 선택하면 서식지를 표시합니다." else conditions(over)
        g.drawString(font, font.plainSubstrByWidth(hint, w - 70), x + 11, end + 9, muted, false)
    }
}
