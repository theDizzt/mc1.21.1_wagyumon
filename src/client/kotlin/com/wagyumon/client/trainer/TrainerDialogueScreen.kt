package com.wagyumon.client.trainer

import com.mojang.blaze3d.platform.NativeImage
import com.wagyumon.Wagyumon
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.client.pokedex.DexButton
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.feature.trainer.DialogueLine
import com.wagyumon.feature.trainer.DialogueLines
import com.wagyumon.feature.trainer.PortraitPayload
import com.wagyumon.feature.trainer.PortraitRequest
import com.wagyumon.feature.trainer.TalkView
import com.wagyumon.feature.trainer.TrainerChallengePayload
import com.wagyumon.feature.trainer.TrainerChoiceAnswerPayload
import com.wagyumon.feature.trainer.TrainerChoicePayload
import com.wagyumon.feature.trainer.TrainerEditorUi
import com.wagyumon.feature.trainer.TrainerTalkDonePayload
import com.wagyumon.feature.trainer.TrainerTalkPayload
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.FormattedCharSequence
import net.minecraft.world.entity.LivingEntity
import org.lwjgl.glfw.GLFW
import java.util.UUID
import kotlin.math.min

/** [18] Portrait PNGs from the server (`config/wagyumon/portraits`), downloaded once per hash. */
object PortraitTextures {
    class Tex(val location: ResourceLocation, val width: Int, val height: Int, val hash: String)
    private val loaded = HashMap<String, Tex>()
    private val requested = HashSet<String>()
    /** id → the hash that could not be loaded ("" = the server has no such file). */
    private val missing = HashMap<String, String>()

    /** The texture for [id] at [hash] ("" = any version), requesting it once when absent. */
    fun get(id: String, hash: String): Tex? {
        val tex = loaded[id]
        if (tex != null && (hash.isEmpty() || tex.hash == hash)) return tex
        if (missing[id]?.let { hash.isEmpty() || it == hash } == true) return null
        if (requested.add(id)) WagyumonClientNetwork.send(PortraitRequest(id))
        return null
    }

    fun register() {
        WagyumonClientNetwork.receive(PortraitPayload.TYPE) { payload, client ->
            requested.remove(payload.id)
            if (payload.png.isEmpty()) { missing[payload.id] = ""; return@receive }
            try {
                val image = NativeImage.read(payload.png)
                val location = Wagyumon.id("portrait/${payload.id}")
                client.textureManager.register(location, DynamicTexture(image))
                loaded[payload.id] = Tex(location, image.width, image.height, payload.hash)
                missing.remove(payload.id)
            } catch (e: Exception) {
                missing[payload.id] = payload.hash
                Wagyumon.LOGGER.warn("초상화 {}를 읽을 수 없습니다", payload.id, e)
            }
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, client ->
            client.execute {
                loaded.values.forEach { client.textureManager.release(it.location) }
                loaded.clear(); requested.clear(); missing.clear()
            }
        }
    }
}

/**
 * [18] Visual-novel dialogue: text box at the bottom, speaker name plate, typewriter text (click to finish the line),
 * portrait (image file, else the NPC / player model) on the speaker's side, auto mode, skip, and a backlog (L).
 * challenge: the last page offers 배틀 도전 / 다음에 할게요. talk: closing tells the server to continue the event.
 * replay: history from the quest log (nothing is sent), returns to [parent].
 */
class TrainerTalkScreen(private val view: TalkView, private val parent: Screen? = null) : Screen(Component.literal(view.name)) {
    private class Page(val line: DialogueLine, val index: Int, val text: List<String>)
    private var pages = listOf<Page>()
    private var page = 0
    private var shown = 0f
    private var sent = false
    private var reachedEnd = false
    private var auto = false
    private var autoWait = 0
    private var backlog = false
    private var backlogScroll = 0
    private val animated = HashSet<Int>()
    private var boxX = 0
    private val boxY get() = height - boxH - 10
    private var boxW = 0
    private var rewardLines = emptyList<FormattedCharSequence>()
    private var boxH = 74
    private var infoRows = 1
    private var infoPage = 0
    private val infoPages get() = (rewardLines.size + infoRows - 1) / infoRows
    private val infoY get() = boxY + 10 + 4 * (font.lineHeight + 4)
    private val challengeRow get() = view.mode == "challenge" && last
    private val challengeY get() = boxY + boxH - 25
    private val buttons = mutableListOf<DexButton>()
    private val accent = 0xFF416CA8.toInt()

    private val replay get() = view.mode == "replay"
    private val current get() = pages.getOrNull(page)
    private val last get() = page >= pages.lastIndex
    private fun fullLength(p: Page?) = p?.text?.sumOf { it.length } ?: 0
    private fun typing() = shown < fullLength(current)

    override fun init() {
        boxW = min(width - 24, 560).coerceAtLeast(160)
        boxX = (width - boxW) / 2
        val textW = boxW - 28
        rewardLines = font.split(Component.literal(view.status), textW) +
            view.opponentLine()?.let { font.split(it, textW) }.orEmpty()
        if (view.mode == "challenge") {
            // Reserve four dialogue rows and the action buttons on every page. Keep the header on screen.
            val baseHeight = 10 + 4 * (font.lineHeight + 4) + 30
            val available = (height - 30 - baseHeight).coerceAtLeast(0)
            val rowHeight = font.lineHeight + 2
            val needsPaging = rewardLines.size * rowHeight > available
            val pagerHeight = if (needsPaging) 18 else 0
            infoRows = ((available - pagerHeight) / rowHeight).coerceAtLeast(1)
            infoPage = infoPage.coerceIn(0, (infoPages - 1).coerceAtLeast(0))
            boxH = baseHeight + minOf(rewardLines.size, infoRows) * rowHeight + pagerHeight
        }
        val linesPerPage = 4
        // Each line becomes one or more pages of up to 4 wrapped rows; the header stays with every page of the line.
        pages = view.lines.flatMapIndexed { i, raw ->
            val line = DialogueLines.parse(raw)
            val rows = font.splitter.splitLines(line.text, textW, Style.EMPTY).map { it.string }.ifEmpty { listOf("") }
            rows.chunked(linesPerPage).map { Page(line, i, it) }
        }.ifEmpty { listOf(Page(DialogueLine(""), 0, listOf(""))) }
        page = page.coerceIn(0, pages.lastIndex)
        layoutButtons()
        enterPage()
    }

    private fun layoutButtons() {
        buttons.forEach(::removeWidget); buttons.clear()
        fun small(label: String, x: Int, tip: String, action: () -> Unit) {
            val b = DexButton(x, boxY - 16, 34, 14, label, { accent }, onPress = action)
            b.tooltip = net.minecraft.client.gui.components.Tooltip.create(Component.literal(tip))
            buttons += addRenderableWidget(b)
        }
        val right = boxX + boxW
        small("기록", right - 108, "지난 대사 보기 (L)") { backlog = !backlog; backlogScroll = 0 }
        small(if (auto) "자동■" else "자동", right - 72, "다 나오면 잠시 뒤 자동으로 넘깁니다 (A)") { auto = !auto; layoutButtons() }
        small("끝으로", right - 36, "남은 대사를 건너뜁니다") { skipToEnd() }
        if (challengeRow && !typing()) {
            if (infoPages > 1) {
                val pager = DexButton(boxX + 14, challengeY - 17, boxW - 28, 14,
                    "안내 ${infoPage + 1}/$infoPages  ▶", { accent }) {
                    infoPage = (infoPage + 1) % infoPages
                    layoutButtons()
                }
                buttons += addRenderableWidget(pager)
            }
            val w = (boxW - 36) / 2
            val y = challengeY
            val accept = DexButton(boxX + 14, y, w, 18, "배틀 도전", { accent }, filled = true) { answer(true) }
            accept.active = view.canChallenge
            buttons += addRenderableWidget(accept)
            buttons += addRenderableWidget(DexButton(boxX + 22 + w, y, w, 18, "다음에 할게요", { accent }) { answer(false) })
        }
    }

    private fun enterPage() {
        shown = 0f; autoWait = 0
        val p = current ?: return
        if (p.index !in animated) {
            animated += p.index
            // [20] Line animation: played on this player's screen only.
            val anim = p.line.anim
            if (anim.isNotEmpty() && p.line.speaker == "npc")
                (minecraft?.level?.getEntity(view.npc) as? com.cobblemon.mod.common.entity.npc.NPCEntity)?.playAnimation(anim, emptyList())
        }
        if (last) reachedEnd = reachedEnd || !typing()
        layoutButtons()
    }

    private fun advance() {
        if (backlog) { backlog = false; return }
        if (typing()) { shown = fullLength(current).toFloat(); onLineShown(); return }
        if (!last) { page++; enterPage(); return }
        // Last page: challenge waits for a button; talk / replay close.
        if (view.mode != "challenge") finish()
    }
    private fun onLineShown() {
        if (last) { reachedEnd = true; layoutButtons() }
    }
    private fun skipToEnd() {
        page = pages.lastIndex; enterPage()
        shown = fullLength(current).toFloat(); onLineShown()
    }

    override fun tick() {
        val p = current ?: return
        if (typing()) {
            shown += 1.6f
            if (!typing()) onLineShown()
        } else if (auto && !(view.mode == "challenge" && last)) {
            // Longer lines stay a little longer.
            if (++autoWait > 30 + fullLength(p) / 3) advance()
        }
    }

    private fun sendDone() {
        if (sent || replay) return
        sent = true
        runCatching { UUID.fromString(view.token) }.getOrNull()?.let { WagyumonClientNetwork.send(TrainerTalkDonePayload(it, reachedEnd)) }
    }
    private fun finish() {
        sendDone()
        minecraft?.setScreen(parent)
    }
    private fun answer(accept: Boolean) {
        if (sent) return
        sendDone()
        val token = UUID.fromString(view.token)
        if (accept && view.selectionCount > 0) {
            minecraft?.setScreen(TrainerTeamScreen(view, token))
        } else {
            WagyumonClientNetwork.send(TrainerChallengePayload(token, accept))
            minecraft?.setScreen(null)
        }
    }
    override fun onClose() { if (view.mode == "challenge") answer(false) else finish() }
    override fun isPauseScreen() = false

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        if (button == 0) { advance(); return true }
        return false
    }
    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY > 0 && !backlog) { backlog = true; backlogScroll = 0; return true }
        if (backlog) { backlogScroll = (backlogScroll + if (scrollY > 0) 1 else -1).coerceAtLeast(0); if (backlogScroll == 0 && scrollY < 0) backlog = false; return true }
        if (scrollY < 0) { advance(); return true }
        return false
    }
    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        when (keyCode) {
            GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (view.mode == "challenge" && last && !typing() && !backlog) return super.keyPressed(keyCode, scanCode, modifiers)
                advance(); return true
            }
            GLFW.GLFW_KEY_L -> { backlog = !backlog; backlogScroll = 0; return true }
            GLFW.GLFW_KEY_A -> { auto = !auto; layoutButtons(); return true }
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    // ------------------------------------------------------------------ drawing

    /** No blur: the world (and the NPC) stays visible behind the text box. */
    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        g.fillGradient(0, height / 2, width, height, 0x00000000, 0xA0000000.toInt())
        DexDraw.roundRect(g, boxX, boxY, boxW, boxH, 0xFFB4C9E1.toInt())
        DexDraw.roundRect(g, boxX + 1, boxY + 1, boxW - 2, boxH - 2, 0xFFF6F9FD.toInt())
    }

    private fun speakerName(line: DialogueLine): String = when (line.speaker) {
        "narrator" -> ""
        "player" -> line.name.ifEmpty { minecraft?.player?.displayName?.string.orEmpty() }
        else -> line.name.ifEmpty { view.name }
    }
    private fun side(line: DialogueLine) = line.side.ifEmpty { if (line.speaker == "player") "right" else "left" }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick) // background gradient + buttons above the box
        val p = current
        if (!backlog && p != null) portrait(g, p.line, mouseX, mouseY)
        // Text box.
        if (p != null) {
            val pageLabel = if (pages.size > 1) "${page + 1}/${pages.size}" else ""
            val headerRight = boxX + boxW - 112
            val pageX = headerRight - font.width(pageLabel)
            val name = font.plainSubstrByWidth(speakerName(p.line), (pageX - boxX - 28).coerceAtLeast(0))
            if (name.isNotEmpty()) {
                val w = font.width(name) + 16
                val x = if (side(p.line) == "right") pageX - 4 - w else boxX + 8
                DexDraw.roundRect(g, x, boxY - 14, w, 14, accent)
                g.drawString(font, name, x + 8, boxY - 11, -1, false)
            }
            if (pageLabel.isNotEmpty()) g.drawString(font, pageLabel, pageX, boxY - 12, 0xFFFFFFFF.toInt(), false)
            var left = shown.toInt()
            var y = boxY + 10
            for (row in p.text) {
                if (left <= 0) break
                val visible = if (left >= row.length) row else row.substring(0, left)
                g.drawString(font, visible, boxX + 14, y, if (p.line.speaker == "narrator") 0xFF50657B.toInt() else 0xFF253449.toInt(), false)
                left -= row.length
                y += font.lineHeight + 4
            }
            if (!typing()) {
                if (view.mode == "challenge" && last) {
                    val start = infoPage * infoRows
                    for (index in start until minOf(start + infoRows, rewardLines.size)) {
                        g.drawString(font, rewardLines[index], boxX + 14, infoY + (index - start) * (font.lineHeight + 2), if (view.canChallenge) accent else 0xFF944622.toInt(), false)
                    }
                } else if ((System.currentTimeMillis() / 400) % 2 == 0L) {
                    g.drawString(font, if (last) "■" else "▼", boxX + boxW - 16, boxY + boxH - 14, 0xFFEDC36A.toInt(), false)
                }
            }
        }
        if (backlog) { g.fill(0, 0, width, height, 0xE0101418.toInt()); renderBacklog(g) }
    }

    /** Image portrait when one fits the line, else the NPC (or the player) model; narrators have none. */
    private fun portrait(g: GuiGraphics, line: DialogueLine, mouseX: Int, mouseY: Int) {
        if (line.speaker == "narrator") return
        val right = side(line) == "right"
        val base = line.portrait.ifEmpty { if (line.speaker == "npc") view.portrait else "" }
        val ids = if (base.isEmpty()) emptyList() else listOfNotNull(if (line.face.isNotEmpty()) "${base}_${line.face}" else null, base)
        val tex = ids.firstNotNullOfOrNull { id ->
            val hash = view.portraits[id]
            if (hash != null || replay) PortraitTextures.get(id, hash.orEmpty()) else null
        }
        val bottom = boxY - 20
        val maxH = (bottom - 4).coerceAtMost(200)
        if (maxH <= 0) return
        if (tex != null) {
            val scale = minOf(2.0, maxH.toDouble() / tex.height, (boxW - 8).toDouble() / tex.width)
            val h = (tex.height * scale).toInt().coerceAtLeast(1)
            val w = (tex.width * scale).toInt().coerceAtLeast(1)
            val x = if (right) boxX + boxW - w - 4 else boxX + 4
            g.blit(tex.location, x, bottom - h, w, h, 0f, 0f, tex.width, tex.height, tex.width, tex.height)
            return
        }
        val entity: LivingEntity? = when (line.speaker) {
            "player" -> minecraft?.player
            else -> minecraft?.level?.getEntity(view.npc) as? LivingEntity
        }
        if (entity == null) return
        val size = 130.coerceAtMost(maxH)
        val x1 = if (right) boxX + boxW - size else boxX
        val modelExtent = maxOf(entity.bbHeight, entity.bbWidth, 0.5f)
        val scale = (size * 0.80f / modelExtent).toInt().coerceIn(1, 160)
        InventoryScreen.renderEntityInInventoryFollowsMouse(g, x1, bottom - size, x1 + size, bottom, scale, 0f,
            mouseX.toFloat(), mouseY.toFloat(), entity)
    }

    private fun renderBacklog(g: GuiGraphics) {
        val w = min(width - 40, 560)
        val x = (width - w) / 2
        g.drawCenteredString(font, "지난 대사 (휠·L로 닫기)", width / 2, 12, 0xFFEDC36A.toInt())
        // Lines read so far (including this page), newest at the bottom.
        val rows = ArrayList<Pair<FormattedCharSequence, Int>>()
        var lastIndex = -1
        for (p in pages.take(page + 1)) {
            if (p.index != lastIndex) {
                lastIndex = p.index
                val name = speakerName(p.line)
                if (name.isNotEmpty()) rows += Component.literal(name).visualOrderText to 0xFFEDC36A.toInt()
            }
            p.text.forEach { rows += Component.literal(it).visualOrderText to 0xFFE9EEF5.toInt() }
        }
        val lineH = font.lineHeight + 3
        val visible = ((height - 50) / lineH).coerceAtLeast(1)
        val maxScroll = (rows.size - visible).coerceAtLeast(0)
        backlogScroll = backlogScroll.coerceAtMost(maxScroll)
        val start = (rows.size - visible - backlogScroll).coerceAtLeast(0)
        var y = 30
        for ((text, color) in rows.subList(start, min(rows.size, start + visible))) {
            g.drawString(font, text, x, y, color, false); y += lineH
        }
    }
}

/** [17] NPC 대화 선택지: 질문과 보기 버튼 2~4개. 닫으면(ESC) 취소로 알린다. */
class TrainerChoiceScreen(private val choice: TrainerChoicePayload) : Screen(Component.literal(choice.name)) {
    private var lines = listOf<FormattedCharSequence>()
    private var sent = false
    private var panelWidth = 0
    private var panelHeight = 0
    private var left = 0
    private var top = 0

    override fun init() {
        panelWidth = min(width - 24, 480).coerceAtLeast(120)
        lines = font.split(Component.literal(choice.question), panelWidth - 32)
        val questionHeight = lines.size.coerceAtMost(8) * (font.lineHeight + 3)
        panelHeight = min(height - 20, 54 + questionHeight + choice.options.size * 24).coerceAtLeast(100)
        left = (width - panelWidth) / 2; top = (height - panelHeight) / 2
        val first = top + panelHeight - 10 - choice.options.size * 24
        choice.options.forEachIndexed { i, option ->
            addRenderableWidget(Button.builder(Component.literal("${i + 1}. $option")) { answer(i) }
                .bounds(left + 16, first + i * 24, panelWidth - 32, 20).build())
        }
    }
    private fun answer(index: Int) {
        if (sent) return
        sent = true
        WagyumonClientNetwork.send(TrainerChoiceAnswerPayload(choice.token, index))
        minecraft?.setScreen(null)
    }
    override fun onClose() { answer(-1) }
    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        // 숫자 키 1~4 로 바로 고르기.
        val index = keyCode - GLFW.GLFW_KEY_1
        if (index in choice.options.indices) { answer(index); return true }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }
    override fun isPauseScreen() = false
    override fun renderBackground(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick)
        graphics.fill(0, 0, width, height, 0x88000000.toInt())
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xF018202B.toInt())
        graphics.fill(left, top, left + 3, top + panelHeight, 0xFFEDC36A.toInt())
    }
    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(graphics, mouseX, mouseY, partialTick)
        graphics.drawString(font, font.plainSubstrByWidth(choice.name, panelWidth - 32), left + 16, top + 15, 0xFFEDC36A.toInt(), false)
        var y = top + 33
        lines.take(8).forEach { line ->
            graphics.drawString(font, line, left + 16, y, 0xFFE9EEF5.toInt(), false)
            y += font.lineHeight + 3
        }
    }
}

object TrainerClient {
    fun register() {
        WagyumonClientNetwork.receive(TrainerTalkPayload.TYPE) { payload, client ->
            if (client.player == null || client.level == null) return@receive
            client.setScreen(TrainerTalkScreen(TrainerEditorUi.gson.fromJson(payload.json, TalkView::class.java)))
        }
        WagyumonClientNetwork.receive(TrainerChoicePayload.TYPE) { payload, client ->
            if (client.player != null && client.level != null) client.setScreen(TrainerChoiceScreen(payload))
        }
        PortraitTextures.register()
    }
    /** Opens a conversation from the quest log or the editor preview (nothing is sent to the server). */
    fun replay(name: String, lines: List<String>, parent: Screen?, portrait: String = "", npc: Int = -1) {
        Minecraft.getInstance().setScreen(TrainerTalkScreen(TalkView("", "replay", name, npc, portrait, lines), parent))
    }
}
