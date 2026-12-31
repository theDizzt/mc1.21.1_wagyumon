package com.wagyumon.client.editor

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.wagyumon.Wagyumon
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.client.mixin.SignSelectionAccessor
import com.wagyumon.client.pokedex.DexButton
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.feature.editor.BlockForm
import com.wagyumon.feature.editor.BlockForms
import com.wagyumon.feature.editor.BlockFormSubmit
import com.wagyumon.feature.editor.BlockFormSubmitPayload
import com.wagyumon.feature.signboard.*
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.network.chat.Component
import java.util.UUID
import kotlin.math.roundToInt

/** Edit a draft. Only the parent screen's save button writes the block. */
internal class SignLineScreen(
    private val parent: Screen, private val form: BlockForm, private val values: Map<String, String>,
    private val applyDraft: (String, String) -> Unit
) : Screen(Component.literal("줄별 서식")), EditorViewport {
    private val lines = values["text"].orEmpty().split("\\n").toMutableList()
    private val rows = SignBoardData.decode(values["lineStyles"].orEmpty()).toMutableList()
    private var index = 0
    private val style get() = rows[index]
    private val fonts = listOf(Option("", "기본 폰트")) + form.fields.first { it.key == "font" }.options.map { Option(it[0], it[1]) }
    private val alignments = linkedMapOf("left" to "왼쪽", "center" to "가운데", "right" to "오른쪽")
    private val w get() = minOf(width - 12, 492)
    private val left get() = (width - w) / 2
    private val top get() = (height - 228) / 2
    private val controls get() = minOf(248, w * 61 / 100)
    private val x get() = left + w - controls - 8
    private val accent = 0xFF2868BF.toInt()
    private val texture = Wagyumon.id("sign_board_preview")
    private var design: SignDesign? = null
    private var token = ""
    private var delay = 0
    private var status = ""
    private var sizeText = ""
    private var colorText = ""
    private lateinit var words: EditBox
    private var percent = "150"

    private fun selection(): IntRange {
        val text = words.value
        if (text.isEmpty()) return IntRange.EMPTY
        val cursor = words.cursorPosition
        val anchor = (words as SignSelectionAccessor).wagyumonSelectionAnchor()
        val start = text.codePointCount(0, minOf(cursor, anchor))
        val end = text.codePointCount(0, maxOf(cursor, anchor))
        if (start < end) return start until end
        val one = start.coerceAtMost(text.codePointCount(0, text.length) - 1)
        return one..one
    }

    init {
        while (rows.size < lines.size) rows.add(SignLineStyle())
        loadRow()
    }

    private fun loadRow() {
        sizeText = style.size.toString()
        colorText = style.color
    }

    private fun edit(next: SignLineStyle) {
        rows[index] = next
        invalidate()
    }

    private fun invalidate() {
        delay = 6
        token = ""
        status = "미리보기 갱신 중…"
    }

    private fun validateRow(): Boolean {
        val size = sizeText.toIntOrNull()
        if (size == null || size !in 25..300) { status = "크기는 25~300%입니다."; return false }
        val color = colorText.trim().removePrefix("#").uppercase()
        if (color.isNotEmpty() && !color.matches(Regex("[0-9A-F]{6}"))) {
            status = "색상은 #RRGGBB 또는 빈칸입니다."
            return false
        }
        rows[index] = style.copy(size = size, color = if (color.isEmpty()) "" else "#$color")
        return true
    }

    private fun changeRow(next: Int) {
        index = next
        loadRow()
        rebuildWidgets()
    }

    private fun draft(): Map<String, String>? {
        if (!validateRow()) return null
        if (lines.size > 32 || lines.joinToString("\n").length > 256) {
            status = "문구는 최대 32줄, 총 256자입니다."
            return null
        }
        return values + mapOf("text" to lines.joinToString("\\n"), "lineStyles" to SignBoardData.encode(rows))
    }

    override fun init() {
        val c = controls
        fun button(dx: Int, dy: Int, bw: Int, label: String, selected: Boolean = false, action: () -> Unit) =
            addRenderableWidget(DexButton(x + dx, top + dy, bw, 18, label, { accent }, selected) { action() })
        fun input(dx: Int, dy: Int, bw: Int, label: String, initial: String, length: Int, change: (String) -> Unit) {
            addRenderableWidget(EditBox(font, x + dx, top + dy, bw, 18, Component.literal(label)).apply {
                setMaxLength(length)
                value = initial
                setHint(Component.literal(label))
                setResponder { change(it); invalidate() }
            })
        }
        button(0, 7, 20, "◀") { if (validateRow()) changeRow(index - 1) }.active = index > 0
        button(71, 7, 20, "▶") { if (validateRow()) changeRow(index + 1) }.active = index < lines.lastIndex
        val half = (c - 117) / 2
        button(95, 7, half, "줄 추가") {
            if (validateRow()) {
                lines.add(index + 1, "")
                if (index < lines.lastIndex - 1 || rows.size < lines.size) rows.add(index + 1, SignLineStyle())
                if (rows.size > 32) rows.removeAt(32)
                changeRow(index + 1)
            }
        }.active = lines.size < 32
        button(97 + half, 7, half, "줄 삭제") {
            lines.removeAt(index)
            rows.removeAt(index)
            changeRow(index.coerceAtMost(lines.lastIndex))
        }.active = lines.size > 1
        words = addRenderableWidget(EditBox(font, x, top + 30, c, 18, Component.literal("이 줄의 문구")).apply {
            setMaxLength(256)
            value = lines[index]
            setHint(Component.literal("이 줄의 문구"))
            setResponder { text ->
                edit(style.retext(lines[index], text))
                lines[index] = text
            }
        })
        val panelX = left + 6 - x
        val panelWidth = x - left - 20
        input(panelX, 178, 34, "100", percent, 3) { percent = it }
        button(panelX + 37, 178, panelWidth - 37, "크기 적용", true) {
            val range = selection()
            val amount = percent.toIntOrNull()
            when {
                range.isEmpty() -> status = "먼저 문구를 입력하세요."
                amount == null || amount !in 25..300 -> status = "크기는 25~300%입니다."
                else -> edit(style.resizeRange(range, amount))
            }
        }
        button(panelX, 201, panelWidth, "선택 글자 초기화") {
            val range = selection()
            if (!range.isEmpty()) edit(style.resizeRange(range, 100))
        }
        button(0, 53, c, style.font.ifEmpty { "기본 폰트 · " + values["font"] }) {
            val sample = values + ("text" to lines[index])
            minecraft!!.setScreen(SignPickerScreen(this, form, sample, "font", "줄 폰트", fonts, style.font) {
                edit(style.copy(font = it))
            })
        }
        fun resize(amount: Int) {
            sizeText = ((sizeText.toIntOrNull() ?: 100) + amount).coerceIn(25, 300).toString()
            rebuildWidgets()
        }
        button(52, 76, 21, "−") { resize(-5) }
        input(76, 76, c - 143, "100", sizeText, 3) { sizeText = it }
        button(c - 64, 76, 21, "+") { resize(5) }
        button(c - 40, 76, 40, "자동") { sizeText = "100"; rebuildWidgets() }
        input(52, 99, c - 72, "기본 색 / #RRGGBB", colorText, 7) { colorText = it }
        val third = (c + 3) / 3
        alignments.entries.forEachIndexed { i, (key, label) ->
            button(i * third, 122, third - 3, label, style.align == key) {
                edit(style.copy(align = key)); rebuildWidgets()
            }
        }
        button(0, 145, third - 3, "굵게", style.bold) { edit(style.copy(bold = !style.bold)); rebuildWidgets() }
        button(third, 145, third - 3, "기울임", style.italic) { edit(style.copy(italic = !style.italic)); rebuildWidgets() }
        button(2 * third, 145, third - 3, "밑줄", style.underline) { edit(style.copy(underline = !style.underline)); rebuildWidgets() }
        button(0, 168, c / 2 - 2, "이 줄 초기화") { edit(SignLineStyle()); changeRow(index) }
        button(c / 2 + 2, 168, c / 2 - 2, "전체 줄에 적용") {
            if (validateRow()) {
                lines.indices.forEach { rows[it] = style.copy(charSizes = rows[it].charSizes) }
                rebuildWidgets()
            }
        }
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(left + w - 8, top + 8) { onClose() })
        button(c / 2 + 2, 203, c / 2 - 2, "적용", true) {
            draft()?.let {
                applyDraft(it.getValue("text"), it.getValue("lineStyles"))
                onClose()
            }
        }
        invalidate()
    }

    override fun tick() {
        if (delay > 0 && --delay == 0) {
            val data = draft() ?: return
            token = UUID.randomUUID().toString()
            val json = BlockForms.gson.toJson(BlockFormSubmit("sign_preview", form.dimension, form.x, form.y, form.z, data, token))
            if (json.length > 16384 || !WagyumonClientNetwork.send(BlockFormSubmitPayload(json))) {
                status = "미리보기를 요청할 수 없습니다."
                token = ""
            }
        } else if (token.isNotEmpty() && --delay < -120) {
            token = ""
            status = "미리보기 응답 지연"
        }
    }

    fun accept(packet: SignPreview) {
        if (token.isEmpty() || token != packet.token) return
        token = ""
        val result = packet.design
        if (result == null) { status = packet.error; return }
        validateSignPng(result.png)
        val pixels = NativeImage.read(result.png.inputStream())
        minecraft!!.textureManager.register(texture, DynamicTexture(pixels))
        design = result
        status = if (values["image"].isNullOrBlank()) "간판 안에 자동 맞춤 · 25~300%" else "이미지 간판은 문구가 표시되지 않습니다."
    }

    override fun removed() {
        token = ""
        if (design != null) minecraft?.textureManager?.release(texture)
        design = null
    }

    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.renderBackground(g, mx, my, delta)
        val pane = x - left - 8
        val ink = 0xFF233856.toInt()
        g.fill(left, top, left + w, top + 228, 0xFFF3F7FD.toInt())
        g.fill(left, top, left + pane, top + 228, ink)
        g.drawString(font, DexDraw.bold("간판 미리보기"), left + 7, top + 12, -1, false)
        g.drawString(font, "${index + 1} / ${lines.size}", x + 24, top + 12, ink, false)
        g.drawString(font, "줄 크기 (%)", x, top + 81, ink, false)
        g.drawString(font, "글자 색", x, top + 104, ink, false)
        val rgb = colorText.ifBlank { values["color"].orEmpty() }.removePrefix("#").toIntOrNull(16)
        if (rgb != null) g.fill(x + controls - 15, top + 101, x + controls, top + 115, rgb or 0xFF000000.toInt())
        g.drawString(font, font.plainSubstrByWidth(status, controls), x, top + 190, ink, false)
        val range = selection()
        val sizes = range.map { style.charSize(it) }.distinct()
        val target = when {
            range.isEmpty() -> "글자 크기 (%)"
            else -> {
                val part = if (range.first == range.last) "${range.first + 1}번째" else "${range.first + 1}~${range.last + 1}번째"
                "$part · " + (sizes.singleOrNull()?.let { "$it%" } ?: "혼합")
            }
        }
        g.drawString(font, "Shift + ← → 글자 선택", left + 6, top + 149, 0xFFC2DAFF.toInt(), false)
        g.drawString(font, target, left + 6, top + 164, -1, false)
        val d = design ?: return
        val scale = minOf((pane - 12) / d.width, 112f / d.height)
        val pw = (scale * d.width).roundToInt().coerceAtLeast(1)
        val ph = (scale * d.height).roundToInt().coerceAtLeast(1)
        val px = left + (pane - pw) / 2
        val py = top + 28 + (112 - ph) / 2
        g.fill(px, py, px + pw, py + ph, if (d.board) d.boardColor else 0xFF64758B.toInt())
        g.renderOutline(px - 1, py - 1, pw + 2, ph + 2, 0xFF94ABC4.toInt())
        RenderSystem.enableBlend()
        g.blit(texture, px, py, pw, ph, 0f, 0f, pw, ph, pw, ph)
    }

    override fun isPauseScreen() = false
    override fun onClose() { minecraft?.setScreen(parent) }
}
