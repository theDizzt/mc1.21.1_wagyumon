package com.wagyumon.client.townmap

import com.mojang.blaze3d.systems.RenderSystem
import com.wagyumon.feature.townmap.TownMapPayload
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import kotlin.math.roundToInt

class TownMapScreen(private val data: TownMapPayload) : Screen(Component.literal(data.config.title)) {
    private var left = 0
    private var top = 0
    private var mapWidth = 0
    private var mapHeight = 0
    private var ticks = 0
    override fun init() {
        val aspect = if (data.imageSize > 0) data.imageWidth.toDouble() / data.imageHeight else 4.0 / 3
        mapWidth = minOf(640, (width - 32).coerceAtLeast(32))
        mapHeight = (mapWidth / aspect).roundToInt().coerceAtLeast(1)
        val available = (height - 100).coerceAtLeast(24)
        if (mapHeight > available) { mapHeight = available; mapWidth = (mapHeight * aspect).roundToInt().coerceAtLeast(1) }
        left = (width - mapWidth) / 2; top = 35
        addRenderableWidget(Button.builder(Component.literal("닫기")) { onClose() }
            .bounds(width / 2 - 35, height - 25, 70, 20).build())
    }
    override fun tick() { ticks++ }
    override fun isPauseScreen() = false
    // super.render 가 배경 블러를 먼저 그리므로 어두운 배경만 배경 단계에서 깔고, 지도·글자는 super.render 뒤에 그린다.
    // (닫기 버튼은 지도 아래 영역이라 겹치지 않는다.)
    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        g.fill(0, 0, width, height, 0xE8122029.toInt())
    }
    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawCenteredString(font, title, width / 2, 10, 0xE2F2E9)
        g.drawCenteredString(font, "방문 ${data.visited.size}/${data.config.places.size} · 초록: 방문 / 회색: 미방문 / 금색: 내 위치", width / 2, 23, 0xA9C4BA)
        g.fill(left - 1, top - 1, left + mapWidth + 1, top + mapHeight + 1, 0xFF94B9AE.toInt())
        g.fill(left, top, left + mapWidth, top + mapHeight, 0xFF243D3D.toInt())
        val texture = TownMapClient.texture(data)
        if (texture != null) {
            RenderSystem.enableBlend()
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
            g.blit(texture, left, top, mapWidth, mapHeight, 0f, 0f, data.imageWidth, data.imageHeight, data.imageWidth, data.imageHeight)
        } else {
            for (i in 1..7) {
                val x = left + mapWidth * i / 8; val y = top + mapHeight * i / 8
                g.fill(x, top, x + 1, top + mapHeight, 0xFF365252.toInt())
                g.fill(left, y, left + mapWidth, y + 1, 0xFF365252.toInt())
            }
        }
        var hover: Component? = null
        data.config.places.forEach { place ->
            val x = left + (place.x * (mapWidth - 1)).roundToInt()
            val y = top + (place.y * (mapHeight - 1)).roundToInt()
            val visited = place.region in data.visited
            g.fill(x - 3, y - 3, x + 4, y + 4, 0xFF102923.toInt())
            g.fill(x - 2, y - 2, x + 3, y + 3, if (visited) 0xFF66DB9B.toInt() else 0xFF929FA7.toInt())
            if (mouseX in x - 5..x + 5 && mouseY in y - 5..y + 5) {
                hover = Component.literal("${place.name.ifBlank { place.region }} · ${if (visited) "방문함" else "미방문"}")
            }
        }
        val player = minecraft?.player
        val config = data.config
        val position = if (player == null) "플레이어 없음" else if (player.level().dimension().location().toString() != config.dimension) "다른 차원에 있습니다." else {
            val px = (player.x - config.minX) / (config.maxX - config.minX)
            val pz = (player.z - config.minZ) / (config.maxZ - config.minZ)
            if (px in 0.0..1.0 && pz in 0.0..1.0) {
                val x = left + (px * (mapWidth - 1)).roundToInt(); val y = top + (pz * (mapHeight - 1)).roundToInt()
                g.fill(x - 4, y - 1, x + 5, y + 2, 0xFFFFD367.toInt())
                g.fill(x - 1, y - 4, x + 2, y + 5, 0xFFFFD367.toInt())
                "현재 위치: X ${player.blockX} / Z ${player.blockZ}"
            } else "지도 범위 밖: X ${player.blockX} / Z ${player.blockZ}"
        }
        g.drawCenteredString(font, position, width / 2, top + mapHeight + 8, 0xFFD367)
        val hint = when {
            TownMapClient.failed(data) -> "이미지를 읽지 못했습니다. 관리자에게 문의하세요."
            data.imageSize > 0 && texture == null && ticks > 600 -> "전송이 지연되었습니다. 지도를 다시 열어 주세요."
            data.imageSize > 0 && texture == null -> "지도 이미지를 받는 중…"
            data.config.places.isEmpty() -> "map.json에 표시할 장소를 등록하세요."
            data.imageSize == 0 -> "지도 이미지 미등록 · 장소에 마우스를 올리면 이름 표시"
            else -> "장소에 마우스를 올리면 이름과 방문 여부를 볼 수 있습니다."
        }
        g.drawCenteredString(font, hint, width / 2, top + mapHeight + 21, 0xA9C4BA)
        hover?.let { g.renderTooltip(font, it, mouseX, mouseY) }
    }
}
