package com.wagyumon.client.trainer

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.wagyumon.Wagyumon
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.trainer.TrainerEditorUi
import com.wagyumon.feature.trainer.TrainerSkinChoice
import com.wagyumon.feature.trainer.TrainerSkinPayload
import com.wagyumon.feature.trainer.TrainerSkinRequest
import com.wagyumon.feature.trainer.TrainerSkinView
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

/** Preview-only textures for the editor, keyed by file hash. NPCs in the world use Cobblemon's synced texture instead. */
object TrainerSkinTextures {
    private const val LIMIT = 48
    private val textures = LinkedHashMap<String, ResourceLocation>()
    operator fun get(hash: String): ResourceLocation? = textures[hash]

    fun put(hash: String, bytes: ByteArray) {
        if (hash in textures || bytes.size > 64 * 1024) return
        val mc = Minecraft.getInstance()
        val pixels = NativeImage.read(java.io.ByteArrayInputStream(bytes))
        var texture: DynamicTexture? = null
        try {
            check(pixels.width == 64 && pixels.height == 64) { "64×64가 아닙니다" }
            texture = DynamicTexture(pixels)
            val id = Wagyumon.id("trainer_skin_preview/$hash")
            mc.textureManager.register(id, texture)
            textures[hash] = id
        } catch (e: Exception) {
            if (texture == null) pixels.close() else texture.close()
            throw e
        }
        while (textures.size > LIMIT) {
            val oldest = textures.keys.first()
            textures.remove(oldest)?.let(mc.textureManager::release)
        }
    }

    fun clear() {
        val mc = Minecraft.getInstance()
        textures.values.forEach(mc.textureManager::release); textures.clear()
    }

    /** Flat front view of a 64×64 player skin (base + overlay layers), 16s wide and 32s tall. */
    fun drawFront(g: GuiGraphics, texture: ResourceLocation, x: Int, y: Int, s: Int, slim: Boolean) {
        val arm = if (slim) 3 else 4
        fun part(dx: Int, dy: Int, w: Int, h: Int, u: Int, v: Int) =
            g.blit(texture, x + dx * s, y + dy * s, w * s, h * s, u.toFloat(), v.toFloat(), w, h, 64, 64)
        RenderSystem.enableBlend()
        for (layer in 0..1) {
            val o = layer == 1
            part(4, 0, 8, 8, if (o) 40 else 8, 8)                       // head / hat
            part(4, 8, 8, 12, 20, if (o) 36 else 20)                    // body / jacket
            part(4 - arm, 8, arm, 12, 44, if (o) 36 else 20)            // right arm (viewer's left)
            part(12, 8, arm, 12, if (o) 52 else 36, 52)                 // left arm
            part(4, 20, 4, 12, 4, if (o) 36 else 20)                    // right leg
            part(8, 20, 4, 12, if (o) 4 else 20, 52)                    // left leg
        }
        RenderSystem.disableBlend()
    }

    fun register() {
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register { _, client -> client.execute(::clear) }
        WagyumonClientNetwork.receive(TrainerSkinPayload.TYPE) { payload, client ->
            val view = TrainerEditorUi.gson.fromJson(payload.json, TrainerSkinView::class.java)
            if (view.preview.isNotEmpty()) {
                runCatching { put(view.previewHash, java.util.Base64.getDecoder().decode(view.preview)) }
                    .onFailure { Wagyumon.LOGGER.warn("트레이너 스킨 미리보기 실패: {}", it.message) }
            }
            (client.screen as? TrainerSkinPicker)?.accept(view)
        }
    }
}

/**
 * Skin file picker. [select] receives (skinFile, skinModel); an empty skinFile means "no file skin"
 * (the trainer then uses skinPlayer, or the NPC class default).
 */
class TrainerSkinPicker(private val parent: Screen, private var current: String, private var model: String,
    private val select: (String, String) -> Unit) : Screen(Component.literal("트레이너 스킨 선택")), com.wagyumon.client.editor.WidgetEditor {
    private var skins: List<TrainerSkinChoice> = emptyList()
    private var loaded = false
    private var requested = false
    private var query = ""
    private var firstRow = 0
    private var maxFirstRow = 0
    private var wheelRemainder = 0.0
    private val visibleRows get() = ((height - 55) / 23).coerceAtLeast(1)
    private var focused = current
    private val legacy get() = skins.firstOrNull { it.id == focused }?.legacy == true
    private var message = "스킨 목록을 불러오는 중…"
    private val resultButtons = mutableListOf<Button>()
    private val panelW get() = minOf(width - 24, 460)
    private val panelX get() = (width - panelW) / 2
    private val listW get() = panelW - 120

    override fun init() {
        if (!requested) {
            requested = true
            if (!WagyumonClientNetwork.send(TrainerSkinRequest("list"))) message = "서버가 스킨 목록을 지원하지 않습니다."
        }
        val search = addRenderableWidget(EditBox(font, panelX, 30, listW, 20, Component.literal("스킨 ID 검색")))
        search.setMaxLength(48); search.value = query; search.setHint(Component.literal("스킨 ID 검색"))
        search.setResponder { query = it; firstRow = 0; wheelRemainder = 0.0; results() }
        val px = panelX + listW + 8
        val pw = panelW - listW - 8
        button(if (legacy) "레거시 (4px 팔)" else if (model == "slim") "모델: 슬림 (3px 팔)" else "모델: 기본 (4px 팔)", px, height - 114, pw) {
            model = if (model == "slim") "default" else "slim"; rebuildWidgets()
        }.active = !legacy
        button("이 스킨 사용", px, height - 22, pw) { choose(focused) }.active = skins.any { it.id == focused }
        button("파일 스킨 사용 안 함", px, height - 68, pw) { choose("") }
        button("폴더 새로고침", px, height - 45, pw) {
            if (WagyumonClientNetwork.send(TrainerSkinRequest("reload"))) message = "서버에서 trainer_skins 폴더를 다시 읽는 중…"
        }
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(px + pw, 6) { onClose() })
        results()
    }

    private fun button(text: String, x: Int, y: Int, w: Int, action: () -> Unit): Button =
        addRenderableWidget(Button.builder(Component.literal(text)) { action() }.bounds(x, y, w, 20).build())

    private fun results() {
        resultButtons.forEach { removeWidget(it) }; resultButtons.clear()
        fun choice(label: String, y: Int, action: () -> Unit): Button {
            val b = Button.builder(Component.literal(font.plainSubstrByWidth(label, listW - 12))) { action() }.bounds(panelX, y, listW, 20).build()
            resultButtons.add(addRenderableWidget(b)); return b
        }
        val matches = skins.filter { it.id.contains(query, true) }
        maxFirstRow = (matches.size - visibleRows).coerceAtLeast(0)
        firstRow = firstRow.coerceIn(0, maxFirstRow)
        matches.drop(firstRow).take(visibleRows).forEachIndexed { i, skin ->
            val mark = when (skin.id) { focused -> "▶ "; current -> "✓ "; else -> "" }
            choice("$mark${skin.id} · ${(skin.size + 1023) / 1024} KB", 55 + i * 23) { focus(skin.id) }
        }
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (mouseX < panelX || mouseX >= panelX + listW + 6 || mouseY < 55 || mouseY >= height || maxFirstRow == 0) {
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        }
        wheelRemainder += scrollY
        val steps = wheelRemainder.toInt()
        wheelRemainder -= steps
        val next = (firstRow - steps).coerceIn(0, maxFirstRow)
        if (next != firstRow) {
            firstRow = next
            results()
        }
        return true
    }

    private fun focus(id: String) {
        focused = id
        val skin = skins.firstOrNull { it.id == id }
        if (skin != null && TrainerSkinTextures[skin.hash] == null) WagyumonClientNetwork.send(TrainerSkinRequest("preview", id))
        rebuildWidgets()
    }

    private fun choose(id: String) {
        select(id, if (id.isNotEmpty() && legacy) "default" else model)
        minecraft!!.setScreen(parent)
    }

    fun accept(view: TrainerSkinView) {
        val first = !loaded
        loaded = true
        skins = view.skins
        message = view.message.ifEmpty {
            if (skins.isEmpty()) "스킨이 없습니다. config/wagyumon/trainer_skins/에 64×32 또는 64×64 PNG를 넣고 새로고침하세요."
            else "스킨 ${skins.size}개 · 목록을 눌러 미리보기"
        }
        // First list (or a rescan) may carry a new hash for the focused file: fetch its preview.
        val skin = skins.firstOrNull { it.id == focused }
        if (skin != null && TrainerSkinTextures[skin.hash] == null && view.previewId != focused) {
            WagyumonClientNetwork.send(TrainerSkinRequest("preview", focused))
        }
        if (first || view.previewId.isEmpty()) rebuildWidgets()
    }

    override fun onClose() { minecraft!!.setScreen(parent) }
    override fun isPauseScreen() = false
    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.renderBackground(g, mx, my, delta)
        com.wagyumon.client.editor.EditorTheme.frame(g, panelX - 6, 4, panelX + panelW + 6, height - 1)
    }
    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.render(g, mx, my, delta)
        if (maxFirstRow > 0) {
            val track = visibleRows * 23 - 3
            val thumb = (track * visibleRows / (maxFirstRow + visibleRows)).coerceAtLeast(4)
            val top = 55 + (track - thumb) * firstRow / maxFirstRow
            val left = panelX + listW + 2
            g.fill(left, 55, left + 3, 55 + track, 0xFFD4D9DF.toInt())
            g.fill(left, top, left + 3, top + thumb, 0xFF609FE8.toInt())
        }
        g.drawCenteredString(font, title, width / 2, 12, 0xFFFFFF)
        val px = panelX + listW + 8
        val pw = panelW - listW - 8
        val skin = skins.firstOrNull { it.id == focused }
        val texture = skin?.let { TrainerSkinTextures[it.hash] }
        val scale = ((height - 190) / 32).coerceIn(2, 4)
        val previewX = px + (pw - 16 * scale) / 2
        if (texture != null) TrainerSkinTextures.drawFront(g, texture, previewX, 36, scale, !legacy && model == "slim")
        else g.drawCenteredString(font, if (skin == null) "미리보기 없음" else "불러오는 중…", px + pw / 2, 36 + 16 * scale, 0x9AA8B4)
        g.drawCenteredString(font, font.plainSubstrByWidth(focused.ifEmpty { "파일 스킨 없음" }, pw), px + pw / 2, 40 + 32 * scale, 0xE7C48C)
        val lines = font.split(Component.literal(message), pw)
        lines.take(3).forEachIndexed { i, line -> g.drawString(font, line, px, 54 + 32 * scale + i * 10, 0xBBD0DE, false) }
    }
}
