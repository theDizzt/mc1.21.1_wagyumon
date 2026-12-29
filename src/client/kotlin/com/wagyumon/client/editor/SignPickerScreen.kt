package com.wagyumon.client.editor

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.wagyumon.Wagyumon
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.editor.*
import com.wagyumon.feature.signboard.SignDesign
import com.wagyumon.feature.signboard.SignPreview
import com.wagyumon.feature.signboard.validateSignPng
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.network.chat.Component
import java.util.UUID
import kotlin.math.roundToInt

/** Preview a candidate with the server's renderer without committing the form. */
internal class SignPickerScreen(
    parent: Screen, private val form: BlockForm, private val draft: Map<String, String>,
    private val key: String, label: String, options: List<Option>, current: String, picked: (String) -> Unit
) : OptionPickerScreen(parent, Component.literal(label), options, current, detail = { "" }, onPick = picked) {
    override val previewHeight get() = (height / 3).coerceIn(48, 112)
    private val texture = Wagyumon.id("sign_picker_preview")
    private var candidate: String? = null
    private var result: SignDesign? = null
    private var token = ""
    private var delay = 0
    private var status = "목록에서 항목을 선택하세요."

    private fun previewValues(id: String): Map<String, String> {
        if (key != "font") return draft + (key to id)
        // Compare fonts at the same aspect ratio even for vertical and image signs.
        val sample = draft["text"].orEmpty().replace("\\n", " ").trim().ifBlank { "와규몬" }
        val end = sample.offsetByCodePoints(0, minOf(12, sample.codePointCount(0, sample.length)))
        return draft + mapOf(
            "font" to id.ifEmpty { draft["font"].orEmpty() },
            "text" to sample.substring(0, end) + "  Aa 123", "image" to "", "lineStyles" to "",
            "width" to "6", "height" to "1", "vertical" to "false", "orientation" to "auto",
            "color" to "#FFFFFF", "keyColor" to "", "blockBoard" to "off"
        )
    }

    override fun tick() {
        val id = selectedOption?.id
        if (id != candidate) {
            candidate = id
            token = ""
            result = null
            delay = 5
            status = if (id == null) "목록에서 항목을 선택하세요." else "미리보기 불러오는 중…"
        }
        if (id == null) return
        if (--delay == 0) {
            token = UUID.randomUUID().toString()
            val request = BlockFormSubmit("sign_preview", form.dimension, form.x, form.y, form.z, previewValues(id), token)
            val json = BlockForms.gson.toJson(request)
            if (json.length > 16384 || !WagyumonClientNetwork.send(BlockFormSubmitPayload(json))) {
                token = ""
                status = "미리보기를 요청할 수 없습니다."
            }
        } else if (token.isNotEmpty() && delay < -120) {
            token = ""
            status = "미리보기 응답 지연"
        }
    }

    fun accept(packet: SignPreview) {
        if (token.isEmpty() || token != packet.token || selectedOption?.id != candidate) return
        token = ""
        val design = packet.design
        if (design == null) { status = packet.error; return }
        validateSignPng(design.png)
        minecraft!!.textureManager.register(texture, DynamicTexture(NativeImage.read(design.png.inputStream())))
        result = design
    }

    override fun removed() {
        token = ""
        minecraft?.textureManager?.release(texture)
        super.removed()
    }

    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(graphics, mouseX, mouseY, partialTick)
        val center = width / 2
        val mid = 48 + previewHeight / 2
        graphics.fill(center - 150, 48, center + 150, 48 + previewHeight, 0xFF263B54.toInt())
        val design = result
        if (design == null || selectedOption?.id != candidate) {
            graphics.drawCenteredString(font, font.plainSubstrByWidth(status, 288), center, mid - 4, -1)
            return
        }
        val scale = minOf(284f / design.width, (previewHeight - 10f) / design.height)
        val w = (design.width * scale).roundToInt().coerceAtLeast(1)
        val h = (design.height * scale).roundToInt().coerceAtLeast(1)
        val x = center - w / 2
        val y = mid - h / 2
        if (design.board) graphics.fill(x, y, x + w, y + h, design.boardColor)
        RenderSystem.enableBlend()
        graphics.blit(texture, x, y, w, h, 0f, 0f, w, h, w, h)
    }
}
