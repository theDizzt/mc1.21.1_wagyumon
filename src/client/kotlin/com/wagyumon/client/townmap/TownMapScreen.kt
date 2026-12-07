package com.wagyumon.client.townmap

import com.mojang.blaze3d.systems.RenderSystem
import com.wagyumon.feature.townmap.MapKind
import com.wagyumon.feature.townmap.MapPlace
import com.wagyumon.feature.townmap.TownMapPayload
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractButton
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.ConfirmScreen
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.townmap.TownFlyRequest
import com.wagyumon.feature.townmap.TownFlyResult
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import kotlin.math.roundToInt

private const val LABEL_SCALE = 0.7f
private val WILD_NUMBER = Regex("와일드\\s*존\\s*(\\d+)")

class TownMapScreen(private val data: TownMapPayload) : Screen(Component.literal(data.config.title)) {
    private val device = ResourceLocation.fromNamespaceAndPath("cobblemon", "textures/gui/pokedex/pokedex_base_black.png")
    private val display = ResourceLocation.fromNamespaceAndPath("cobblemon", "textures/gui/pokedex/pokedex_screen.png")
    private var fx = 0; private var fy = 0; private var fw = 0; private var fh = 0
    private var ix = 0; private var iy = 0; private var right = 0; private var bottom = 0; private var side = 0
    private var left = 0; private var top = 0; private var mapWidth = 0; private var mapHeight = 0
    private var ticks = 0; private var page = 0; private var selected = -1; private var rows = 1
    private var flying = false
    private var flightTicks = 0
    private var flightMessage = ""
    private var labels: List<MapLabel> = emptyList()
    private val pageCount get() = ((data.config.places.size + rows - 1) / rows).coerceAtLeast(1)
    override fun init() {
        fw = minOf(740, width - 12, ((height - 12) * 345.0 / 207).toInt()).coerceAtLeast(1)
        fh = (fw * 207.0 / 345).roundToInt()
        fx = (width - fw) / 2; fy = (height - fh) / 2
        ix = fx + fw * 18 / 345; iy = fy + fh * 25 / 207
        right = fx + fw * 327 / 345; bottom = fy + fh * 195 / 207
        side = right - ((right - ix) / 3).coerceAtMost(150)
        val availableW = (side - ix - 8).coerceAtLeast(1)
        val availableH = (bottom - iy - 70).coerceAtLeast(1)
        val aspect = if (data.imageSize > 0 && data.imageHeight > 0) data.imageWidth.toDouble() / data.imageHeight else 4.0 / 3
        mapWidth = availableW; mapHeight = (mapWidth / aspect).roundToInt().coerceAtLeast(1)
        if (mapHeight > availableH) { mapHeight = availableH; mapWidth = (mapHeight * aspect).roundToInt().coerceIn(1, availableW) }
        left = ix + (availableW - mapWidth) / 2 + 2
        top = iy + 15 + (availableH - mapHeight) / 2
        labels = mapLabels()
        rows = ((bottom - iy - 69) / 20).coerceAtLeast(1)
        page = page.coerceIn(0, pageCount - 1)
        data.config.places.drop(page * rows).take(rows).forEachIndexed { i, place ->
            val index = page * rows + i
            val label = (if (place.region in data.visited) "● " else "○ ") + place.name.ifBlank { place.region }
            addRenderableWidget(TealButton(label, side + 3, iy + 15 + i * 20, right - side - 6) { selected = index; rebuildWidgets() })
                .setTooltip(Tooltip.create(Component.literal("${place.name.ifBlank { place.region }} · ${if (place.region in data.visited) "방문함" else "미방문"}")))
        }
        addRenderableWidget(TealButton("<", side + 3, bottom - 51, 23) { page--; rebuildWidgets() }).active = page > 0
        addRenderableWidget(TealButton(">", right - 26, bottom - 51, 23) { page++; rebuildWidgets() }).active = page < pageCount - 1
        addRenderableWidget(TealButton("닫기", right - 46, bottom - 23, 43) { onClose() })
        val place = data.config.places.getOrNull(selected)
        val reason = when {
            place == null -> "이동할 장소를 선택하세요."
            place.region !in data.flyTargets -> "공중날기 도착 지점이 없는 장소입니다."
            place.region !in data.visited -> "먼저 직접 방문해야 합니다."
            place.region in data.flyLocks -> data.flyLocks.getValue(place.region)
            else -> data.flyReason
        }
        addRenderableWidget(TealButton(if (flying) "이동 중" else "공중날기", right - 111, bottom - 23, 62) {
            val target = place ?: return@TealButton
            minecraft?.setScreen(ConfirmScreen({ yes ->
                minecraft?.setScreen(this)
                if (yes) {
                    if (WagyumonClientNetwork.send(TownFlyRequest(data.token, target.region))) {
                        flying = true; flightTicks = 0; flightMessage = "서버에서 이동 조건을 확인하고 있습니다."
                    } else flightMessage = "서버가 공중날기를 지원하지 않습니다."
                    rebuildWidgets()
                }
            }, Component.literal("공중날기"), Component.literal("${target.name.ifBlank { target.region }}(으)로 이동할까요?")))
        }).also { it.active = reason.isEmpty() && !flying; it.setTooltip(Tooltip.create(Component.literal(reason.ifEmpty { "방문한 장소로 이동합니다." }))) }
    }
    private inner class TealButton(label: String, x: Int, y: Int, w: Int, val click: () -> Unit) : AbstractButton(x, y, w, 18, Component.literal(label)) {
        override fun onPress() = click()
        override fun updateWidgetNarration(output: NarrationElementOutput) { defaultButtonNarrationText(output) }
        override fun renderWidget(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
            g.fill(x, y, x + width, y + height, if (isHoveredOrFocused() && active) 0xFF246C8C.toInt() else 0xFF3998B1.toInt())
            g.drawCenteredString(font, font.plainSubstrByWidth(message.string, width - 6), x + width / 2, y + 5, if (active) 0xEFFFFF else 0x7BB7C8)
        }
    }
    override fun tick() {
        ticks++
        if (flying && ++flightTicks > 200) { flying = false; flightMessage = "응답 지연. 지도를 다시 열어 확인하세요."; rebuildWidgets() }
    }
    fun flightResult(result: TownFlyResult) {
        if (result.token != data.token) return
        flying = false; flightMessage = result.message
        if (result.success) { minecraft?.player?.displayClientMessage(Component.literal(result.message), false); onClose() }
        else rebuildWidgets()
    }
    override fun onClose() { if (!flying) super.onClose() }
    override fun isPauseScreen() = false
    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        RenderSystem.enableBlend()
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
        g.blit(display, fx, fy, fw, fh, 0f, 0f, 345, 207, 345, 207)
        g.fill(ix, iy, right, bottom, 0xFF59CDD5.toInt())
        g.fill(ix + 1, iy + 1, side - 3, bottom - 31, 0xFF4ABAC9.toInt())
        g.fill(side, iy, right, bottom - 31, 0xFF8BE6EA.toInt())
        g.fill(ix + 1, iy + 1, side - 3, iy + 13, 0xFF3998B1.toInt())
        g.fill(side + 1, iy + 1, right - 1, iy + 13, 0xFF3998B1.toInt())
        g.fill(ix + 1, bottom - 28, right - 114, bottom - 2, 0xFFEFFCFF.toInt())
        g.blit(device, fx, fy, fw, fh, 0f, 0f, 345, 207, 345, 207)
    }
    private fun text(g: GuiGraphics, value: String, x: Int, y: Int, maxWidth: Int, color: Int = 0xFFFFFF) {
        g.drawString(font, font.plainSubstrByWidth(value, maxWidth.coerceAtLeast(1)), x, y, color, false)
    }
    private data class MapLabel(val index: Int, val text: String, val x: Int, val y: Int, val w: Int, val h: Int) {
        fun overlap(other: MapLabel): Int =
            (minOf(x + w, other.x + other.w) - maxOf(x, other.x)).coerceAtLeast(0) *
                (minOf(y + h, other.y + other.h) - maxOf(y, other.y)).coerceAtLeast(0)
    }
    private fun kindOf(place: MapPlace) = MapKind.of(place.kind) ?: MapKind.guess(place.name)
    private fun markerX(place: MapPlace) = left + (place.x * (mapWidth - 1)).roundToInt()
    private fun markerY(place: MapPlace) = top + (place.y * (mapHeight - 1)).roundToInt()
    private val labelRank = listOf(MapKind.TOWN, MapKind.ISLAND, MapKind.LANDMARK, MapKind.MOUNTAIN, MapKind.FOREST,
        MapKind.ROUTE, MapKind.BEACH, MapKind.SEA)

    /**
     * Towns get their names first, then landmarks, then routes. A name that would still cover another
     * name is left out (the marker tooltip and the list still show it); the selected place always shows.
     */
    private fun mapLabels(): List<MapLabel> {
        val labels = mutableListOf<MapLabel>()
        val places = data.config.places
        val markers = places.mapIndexed { index, place -> MapLabel(index, "", markerX(place) - 4, markerY(place) - 4, 9, 9) }
        val order = places.indices.sortedWith(compareBy({ it != selected }, { labelRank.indexOf(kindOf(places[it])) }))
        order.forEach { index ->
            val place = places[index]
            // Only wild zones are named on the map, by number alone; other names are in the list and tooltips.
            val number = WILD_NUMBER.find(place.name)?.groupValues?.get(1) ?: return@forEach
            val label = number
            val w = (font.width(label) * LABEL_SCALE).roundToInt() + 3
            val h = (font.lineHeight * LABEL_SCALE).roundToInt() + 1
            val x = markerX(place); val y = markerY(place)
            val candidates = listOf(x - w / 2 to y + 6, x - w / 2 to y - h - 5,
                x + 7 to y - h / 2, x - w - 6 to y - h / 2)
            val best = candidates.map { (lx, ly) ->
                MapLabel(index, label, lx.coerceIn(left, (left + mapWidth - w).coerceAtLeast(left)),
                    ly.coerceIn(top, (top + mapHeight - h).coerceAtLeast(top)), w, h)
            }.minBy { candidate -> labels.sumOf { candidate.overlap(it) } * 4 + markers.sumOf { candidate.overlap(it) } }
            if (index == selected || labels.none { best.overlap(it) > 0 }) labels += best
        }
        return labels
    }
    private fun outlined(g: GuiGraphics, value: String, x: Int, y: Int, color: Int) {
        for ((dx, dy) in listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)) g.drawString(font, value, x + dx, y + dy, 0x1D3A4A, false)
        g.drawString(font, value, x, y, color, false)
    }
    private fun marker(g: GuiGraphics, place: MapPlace, selectedNow: Boolean) {
        val x = markerX(place); val y = markerY(place)
        val visited = place.region in data.visited
        val kind = kindOf(place)
        val dim = 0xFF9AA8B0.toInt()
        if (selectedNow) {
            val ring = if ((ticks / 6) % 2 == 0) 0xFFFFE45C.toInt() else 0xFFFFFFFF.toInt()
            g.fill(x - 6, y - 6, x + 7, y + 7, ring)
        }
        when (kind) {
            MapKind.TOWN, MapKind.ISLAND -> {
                g.fill(x - 4, y - 4, x + 5, y + 5, 0xFF1D3A4A.toInt())
                g.fill(x - 3, y - 3, x + 4, y + 4, 0xFFFFFFFF.toInt())
                val core = if (kind == MapKind.TOWN) 0xFFE8473C.toInt() else 0xFF3E9A3E.toInt()
                g.fill(x - 2, y - 2, x + 3, y + 3, if (visited) core else dim)
            }
            MapKind.ROUTE, MapKind.BEACH, MapKind.SEA -> {
                val (rim, core) = when (kind) {
                    MapKind.SEA -> 0xFF1F5E8C to 0xFF4FA6DA
                    MapKind.BEACH -> 0xFF8A5A1E to 0xFFF2D27A
                    else -> 0xFF8A5A1E to 0xFFF29B4B
                }
                g.fill(x - 3, y - 3, x + 4, y + 4, rim.toInt())
                g.fill(x - 2, y - 2, x + 3, y + 3, if (visited) core.toInt() else dim)
            }
            else -> {
                g.fill(x - 3, y - 3, x + 4, y + 4, 0xFF1D3A4A.toInt())
                g.fill(x - 2, y - 2, x + 3, y + 3, 0xFFFFFFFF.toInt())
                g.fill(x - 1, y - 1, x + 2, y + 2, if (visited) kind.color or 0xFF000000.toInt() else dim)
            }
        }
    }
    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        text(g, title.string, ix + 3, iy - 12, side - ix - 6)
        text(g, "방문 ${data.config.places.count { it.region in data.visited }}/${data.config.places.size}", side + 3, iy - 12, right - side - 6)
        text(g, "타운맵", ix + 5, iy + 3, side - ix - 10)
        text(g, "장소 목록", side + 5, iy + 3, right - side - 10)
        g.fill(left - 2, top - 2, left + mapWidth + 2, top + mapHeight + 2, 0xFF1D3A4A.toInt())
        g.fill(left, top, left + mapWidth, top + mapHeight, 0xFF7CC6E6.toInt())
        val texture = TownMapClient.texture(data)
        if (texture != null) {
            RenderSystem.enableBlend()
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
            g.blit(texture, left, top, mapWidth, mapHeight, 0f, 0f, data.imageWidth, data.imageHeight, data.imageWidth, data.imageHeight)
        } else {
            for (x in left until left + mapWidth step 6) g.fill(x, top, x + 1, top + mapHeight, 0xFF8FD0EC.toInt())
            for (y in top until top + mapHeight step 6) g.fill(left, y, left + mapWidth, y + 1, 0xFF8FD0EC.toInt())
            val hint = when {
                TownMapClient.failed(data) -> "지도 이미지 오류"
                data.imageSize > 0 && ticks > 600 -> "전송 지연 · 다시 열어 주세요"
                data.imageSize > 0 -> "지도를 불러오는 중…"
                else -> "지역 안내 지도"
            }
            text(g, hint, left + 4, top + 5, mapWidth - 8, 0x1D3A4A)
        }
        MapKind.entries.forEachIndexed { index, kind ->
            val cell = (side - ix - 8) / 4
            val x = ix + 4 + index % 4 * cell
            val y = bottom - 51 + index / 4 * 10
            g.fill(x - 1, y, x + 7, y + 8, 0xFF1D3A4A.toInt())
            g.fill(x, y + 1, x + 6, y + 7, kind.color or 0xFF000000.toInt())
            text(g, kind.label, x + 9, y, cell - 11, 0x173F50)
        }
        var hover: Component? = null
        fun describe(place: MapPlace) = Component.literal("${place.name.ifBlank { place.region }} · ${if (place.region in data.visited) "방문함" else "미방문"}")
        g.enableScissor(left, top, left + mapWidth, top + mapHeight)
        // Markers under the names, the selected marker on top of its neighbours.
        data.config.places.indices.sortedBy { it == selected }.forEach { index ->
            val place = data.config.places[index]
            marker(g, place, index == selected)
            val x = markerX(place); val y = markerY(place)
            if (mouseX in x - 5..x + 5 && mouseY in y - 5..y + 5) hover = describe(place)
        }
        labels.sortedBy { it.index == selected }.forEach { label ->
            val place = data.config.places[label.index]
            val color = when {
                label.index == selected -> 0xFFE45C
                place.region in data.visited -> 0xFFFFFF
                else -> 0xC9D3D9
            }
            g.pose().pushPose()
            g.pose().translate((label.x + 1).toFloat(), (label.y + 1).toFloat(), 0f)
            g.pose().scale(LABEL_SCALE, LABEL_SCALE, 1f)
            outlined(g, label.text, 0, 0, color)
            g.pose().popPose()
            if (hover == null && mouseX >= label.x && mouseX < label.x + label.w && mouseY >= label.y && mouseY < label.y + label.h)
                hover = describe(place)
        }
        g.disableScissor()
        val player = minecraft?.player
        val c = data.config
        val position = if (player == null) "플레이어 없음" else if (player.level().dimension().location().toString() != c.dimension) "다른 차원에 있습니다." else {
            val px = (player.x - c.minX) / (c.maxX - c.minX); val pz = (player.z - c.minZ) / (c.maxZ - c.minZ)
            if (px in 0.0..1.0 && pz in 0.0..1.0) {
                val x = left + (px * (mapWidth - 1)).roundToInt(); val y = top + (pz * (mapHeight - 1)).roundToInt()
                g.fill(x - 5, y - 2, x + 6, y + 3, 0xFF1D3A4A.toInt())
                g.fill(x - 2, y - 5, x + 3, y + 6, 0xFF1D3A4A.toInt())
                val gold = if ((ticks / 10) % 2 == 0) 0xFFFFD367.toInt() else 0xFFFFF4C2.toInt()
                g.fill(x - 4, y - 1, x + 5, y + 2, gold)
                g.fill(x - 1, y - 4, x + 2, y + 5, gold)
                "내 위치: X ${player.blockX} / Z ${player.blockZ}"
            } else "지도 밖: X ${player.blockX} / Z ${player.blockZ}"
        }
        val chosen = data.config.places.getOrNull(selected)
        val summary = flightMessage.takeIf { it.isNotEmpty() } ?: chosen?.let { "${it.name.ifBlank { it.region }} · ${if (it.region in data.visited) "방문함" else "미방문"}" }
            ?: "색 표시: 방문 / 회색: 미방문 / 금색 십자: 내 위치"
        text(g, summary, ix + 5, bottom - 25, right - ix - 124, 0x245167)
        text(g, position, ix + 5, bottom - 13, right - ix - 124, 0x245167)
        g.drawCenteredString(font, "${page + 1}/$pageCount", (side + right) / 2, bottom - 46, 0x245167)
        if (data.config.places.isEmpty()) text(g, "장소 없음", side + 5, iy + 18, right - side - 10, 0x245167)
        if (mouseX in ix..right - 114 && mouseY in bottom - 28..bottom - 2) hover = Component.literal("$summary\n$position")
        hover?.let { g.renderTooltip(font, font.split(it, minOf(300, width - 20)), mouseX, mouseY) }
    }
    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        if (button == 0) data.config.places.forEachIndexed { index, place ->
            val x = left + (place.x * (mapWidth - 1)).roundToInt(); val y = top + (place.y * (mapHeight - 1)).roundToInt()
            if (mouseX >= x - 5 && mouseX <= x + 5 && mouseY >= y - 5 && mouseY <= y + 5) {
                selected = index; page = index / rows; rebuildWidgets(); return true
            }
        }
        if (button == 0 && mouseX >= left && mouseX < left + mapWidth && mouseY >= top && mouseY < top + mapHeight) {
            val label = labels.sortedBy { it.index == selected }.lastOrNull {
                mouseX >= it.x && mouseX < it.x + it.w && mouseY >= it.y && mouseY < it.y + it.h
            }
            if (label != null) {
                selected = label.index; page = selected / rows; rebuildWidgets(); return true
            }
        }
        return false
    }
    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        if (mouseX >= side && mouseX <= right && mouseY >= iy && mouseY <= bottom - 31 && verticalAmount != 0.0) {
            page = (page + if (verticalAmount > 0) -1 else 1).coerceIn(0, pageCount - 1); rebuildWidgets(); return true
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
    }
}
