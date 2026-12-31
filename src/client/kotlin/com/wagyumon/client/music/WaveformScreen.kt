package com.wagyumon.client.music

import com.wagyumon.client.editor.LightTheme
import com.wagyumon.client.editor.WidgetEditor
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.music.LoopTimeline
import com.wagyumon.feature.music.MusicTrack
import com.wagyumon.feature.region.MusicEditorPreviewPayload
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundSource
import java.util.Locale
import kotlin.math.*

internal class WaveformScreen(
    private val parent: Screen, private val file: String, private val name: String,
    private val initialA: Double, private val initialB: Double, private val volume: Float,
    private val applyLoop: (String, String) -> Unit
) : Screen(Component.literal("파형 · 루프 편집")), WidgetEditor {
    private val audio = WaveAudio()
    private var waitTicks = 0
    private var requested = false
    private var hash = ""
    private var decoding = false
    private var ready = false
    private var a = 0L
    private var b = 0L
    private var view = 0L
    private var span = 1L
    private var mode = 0
    private var drag = -1
    private var resume = false
    private var step = 10
    private var status = "서버에 음원 요청 중…"
    private lateinit var play: Button
    private val w get() = minOf(576, width - 32)
    private val x get() = (width - w) / 2
    private val y get() = maxOf(12, (height - 364) / 2)
    private val top get() = y + 44
    private val bottom get() = minOf(height - y - 158, top + 162)
    private val cardW get() = (w - 8) / 2
    private fun cardX(index: Int) = x + index * (cardW + 8)
    private val transportW get() = minOf(84, (w - 18) / 4)
    private val transportX get() = x + (w - 4 * transportW - 18) / 2
    private val wave get() = audio.wave!!
    private val rate get() = wave.rate
    private val mint = 0xFF007E69.toInt()
    private val gold = 0xFFAD5809.toInt()
    private var bars = IntArray(0)

    fun receive(track: MusicTrack?) {
        if (track == null) status = "파일을 열 수 없습니다. OGG 이름과 용량을 확인하세요."
        else if (track.title == file) hash = track.file
    }

    override fun init() {
        if (!requested) {
            requested = true
            WagyumonClientNetwork.send(MusicEditorPreviewPayload(""))
            if (!WagyumonClientNetwork.send(MusicEditorPreviewPayload(":$file"))) status = "서버 연결 실패"
        }
        bars = IntArray(0)
        fun button(left: Int, row: Int, size: Int, label: String, action: (Button) -> Unit): Button =
            addRenderableWidget(Button.builder(Component.literal(label)) { action(it) }
                .bounds(left, row, size, 18).build()).also { it.active = ready }
        val row = bottom + 21
        val unit = transportW
        play = button(transportX, row, unit, "재생") {
            if (audio.playing) audio.stop() else start(audio.position)
        }
        button(transportX + unit + 6, row, unit, "정지") { audio.stop(); audio.position = 0; mode = 0; reveal(0) }
        button(transportX + 2 * (unit + 6), row, unit, "연결 듣기") {
            mode = 1
            val seam = LoopTimeline.seam(a, b, rate)
            reveal(seam.from)
            audio.play(seam)
        }
        button(transportX + 3 * (unit + 6), row, unit, "전체 보기") { if (ready) zoom(0, wave.frames) }
        for (i in 0..1) {
            val line = bottom + 69
            val key = i + 1
            val right = cardX(i) + (cardW + 170) / 2
            button(right - 170, line, 34, "−") { adjust(key, -step) }
            button(right - 134, line, 34, "+") { adjust(key, step) }
            button(right - 98, line, 56, "현재 위치") { setPoint(key, audio.position) }
            button(right - 40, line, 40, "확대") {
                zoom(if (i == 0) a else b, minOf(wave.frames, rate * 2L))
            }
        }
        button(x, bottom + 101, 64, "${step} ms") {
            step = when (step) { 1 -> 10; 10 -> 100; 100 -> 1000; else -> 1 }
            it.message = Component.literal("${step} ms")
        }
        button(x + 67, bottom + 101, 54, "곡 전체") { audio.stop(); a = 0; b = wave.frames; mode = 0; status = "" }
        button(x + w - 82, bottom + 101, 82, "§e구간 적용") {
            fun seconds(frame: Long) = String.format(Locale.ROOT, "%.6f", frame.toDouble() / rate).trimEnd('0').trimEnd('.')
            applyLoop(seconds(a), if (a == 0L && b == wave.frames) "0" else seconds(b))
            onClose()
        }
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(x + w, y - 4) { onClose() })
    }

    override fun tick() {
        val options = minecraft!!.options
        audio.gain = volume * options.getSoundSourceVolume(SoundSource.MASTER) * options.getSoundSourceVolume(SoundSource.MUSIC)
        if (!decoding && hash.isEmpty() && ++waitTicks == 400 && status.startsWith("서버에"))
            status = "응답이 없습니다. 취소한 뒤 다시 열어 주세요."
        if (!decoding && hash.isNotEmpty()) {
            status = ClientAudioCache.progress(hash)
            ClientAudioCache.ensure(hash)?.let { decoding = true; status = "파형 분석 중…"; audio.decode(it) }
        }
        if (!ready && audio.wave != null) {
            span = wave.frames
            a = (initialA * rate).roundToLong().coerceIn(0, span - 1)
            b = if (initialB == 0.0) span else (initialB * rate).roundToLong().coerceIn(a + 1, span)
            ready = true
            status = if (initialB * rate > span + 0.5 || initialA >= initialB && initialA > 0) "입력 구간을 음원 범위로 조정했습니다." else ""
            rebuildWidgets()
        }
        if (ready) {
            play.message = Component.literal(if (audio.playing) "일시정지" else "재생")
            if (audio.playing && drag < 0) reveal(audio.position)
        }
    }

    private fun start(frame: Long) {
        val end = if (mode == 1) b else wave.frames
        val begin = if (mode == 1) a else 0L
        audio.play(LoopTimeline(begin, end, if (frame >= end) begin else frame, mode == 1))
    }

    private fun adjust(key: Int, ms: Int) {
        val time = if (key == 1) a else b
        val targetMs = (time * 1000.0 / rate).roundToLong() + ms
        setPoint(key, (targetMs * rate.toDouble() / 1000).roundToLong())
        reveal(if (key == 1) a else b)
    }

    private fun setPoint(key: Int, frame: Long) {
        audio.stop()
        status = ""
        mode = 0
        when (key) {
            1 -> a = frame.coerceIn(0, b - 1)
            2 -> b = frame.coerceIn(a + 1, wave.frames)
            else -> audio.position = frame
        }
    }

    private fun reveal(frame: Long) {
        if (frame !in view..view + span) zoom(frame, span)
    }

    private fun zoom(center: Long, length: Long) {
        span = length.coerceIn(minOf(wave.frames, rate / 10L), wave.frames)
        view = (center - span / 2).coerceIn(0, wave.frames - span)
        bars = IntArray(0)
    }

    private fun pixel(frame: Long) = x + ((frame - view) * (w - 1).toDouble() / span).roundToInt()
    private fun frame(mx: Double) = view + (((mx - x) / (w - 1)).coerceIn(0.0, 1.0) * span).roundToLong()
    private fun inside(mx: Double, my: Double) = ready && mx >= x && mx < x + w && my >= top && my < bottom

    override fun keyPressed(key: Int, scanCode: Int, modifiers: Int): Boolean {
        if (ready && key == org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE) {
            play.onPress()
            return true
        }
        return super.keyPressed(key, scanCode, modifiers)
    }

    override fun mouseClicked(mx: Double, my: Double, button: Int): Boolean {
        if (ready && button == 0 && mx >= x && mx < x + w && my >= top - 7 && my < top) {
            val point = ((mx - x) / w * wave.frames).roundToLong()
            val playing = audio.playing
            setPoint(0, point)
            zoom(point, span)
            if (playing) start(point)
            return true
        }
        if (!inside(mx, my) || button !in 0..1) return super.mouseClicked(mx, my, button)
        drag = when {
            button == 1 -> 2
            hasShiftDown() -> 1
            abs(mx - pixel(a)) < 5 -> 1
            abs(mx - pixel(b)) < 5 -> 2
            else -> 0
        }
        resume = drag == 0 && audio.playing
        setPoint(drag, frame(mx))
        return true
    }

    override fun mouseDragged(mx: Double, my: Double, button: Int, dx: Double, dy: Double): Boolean {
        if (drag < 0) return super.mouseDragged(mx, my, button, dx, dy)
        setPoint(drag, frame(mx))
        return true
    }

    override fun mouseReleased(mx: Double, my: Double, button: Int): Boolean {
        if (drag < 0) return super.mouseReleased(mx, my, button)
        drag = -1
        if (resume) start(audio.position)
        return true
    }

    override fun mouseScrolled(mx: Double, my: Double, dx: Double, dy: Double): Boolean {
        if (!inside(mx, my) || dy == 0.0) return false
        zoom(frame(mx), if (dy > 0) span / 2 else span * 2)
        return true
    }

    private fun time(frame: Long): String {
        val ms = (frame * 1000.0 / rate).roundToLong()
        return String.format(Locale.ROOT, "%02d:%02d.%03d", ms / 60000, ms / 1000 % 60, ms % 1000)
    }

    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        LightTheme.screen(g, width, height)
        LightTheme.banner(g, x - 8, y - 7, w + 16, 23)
        LightTheme.tile(g, x - 8, y + 19, w + 16, bottom - y + 25)
        for (i in 0..1) {
            val tint = if (i == 0) 0xFFD1F6EB.toInt() else 0xFFFFE7C8.toInt()
            LightTheme.tile(g, cardX(i), bottom + 48, cardW, 45, tint, -1)
        }
        LightTheme.tile(g, x - 8, bottom + 97, w + 16, 26)
    }

    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.render(g, mx, my, delta)
        fun text(value: String, left: Int, line: Int, color: Int = LightTheme.TEXT) =
            g.drawString(font, value, left, line, color, false)
        text(font.plainSubstrByWidth(name.ifBlank { file }, w - 120), x, y)
        text("파형 · 루프 편집", x + w - 104, y, LightTheme.ACCENT_TEXT)
        g.fill(x, top, x + w, bottom, 0xFFF2F6FC.toInt())
        if (!ready) {
            text(font.plainSubstrByWidth(audio.message.ifBlank { status }, w - 12), x + 6, (top + bottom) / 2)
            return
        }
        val now = audio.position
        val cursor = pixel(now)
        val left = maxOf(x, pixel(a))
        val right = minOf(x + w, pixel(b))
        if (left < right) g.fill(left, top, right, bottom, 0xFFD6F5EB.toInt())
        val mid = (top + bottom) / 2
        if (bars.size != w) bars = IntArray(w) { i ->
            val first = ((view + span * i / w) / 64).toInt()
            val last = ((view + span * (i + 1) / w + 63) / 64).toInt()
            var peak = 0
            for (p in first until minOf(wave.peaks.size, maxOf(first + 1, last))) peak = maxOf(peak, wave.peaks[p])
            maxOf(1, peak * (mid - top - 5) / 32768)
        }
        bars.forEachIndexed { i, h ->
            val px = x + i
            g.fill(px, mid - h, px + 1, mid + h, when {
                px < cursor -> 0xFF43B8A2.toInt()
                px in left until right -> 0xFF528CD4.toInt()
                else -> 0xFFA5BBD5.toInt()
            })
        }
        fun marker(px: Int, color: Int) {
            if (px in x until x + w) {
                g.fill(px, top, px + 1, bottom, color)
                g.fill(maxOf(x, px - 3), top, minOf(x + w, px + 4), top + 5, color)
            }
        }
        // Keep the full-song timeline visible when the detail view follows a loop jump.
        fun overview(frame: Long) = x + (frame * (w - 1) / wave.frames).toInt()
        g.fill(x, top - 6, x + w, top - 2, 0xFFE6ECF5.toInt())
        g.fill(overview(view), top - 6, overview(view + span) + 1, top - 2, 0xFFA6BEDA.toInt())
        g.fill(x, top - 5, overview(now) + 1, top - 3, mint)
        g.fill(overview(now), top - 7, overview(now) + 1, top - 1, LightTheme.TEXT)
        marker(pixel(a), mint); marker(pixel(b), gold); marker(cursor, LightTheme.TEXT)
        text("${time(now)} / ${time(wave.frames)}   ${now * 100 / wave.frames}%", x, y + 23)
        text(if (mode == 1) "루프 반복" else "본곡", x + w - 52, y + 23, mint)
        text(time(view), x, bottom + 4)
        val end = time(view + span)
        text(end, x + w - font.width(end), bottom + 4)
        val center = if (inside(mx.toDouble(), my.toDouble())) time(frame(mx.toDouble())) else "구간 ${time(b - a)}"
        text(center, x + (w - font.width(center)) / 2, bottom + 4, gold)
        for (i in 0..1) {
            val color = if (i == 0) mint else gold
            val title = if (i == 0) "A  시작" else "B  종료"
            val value = time(if (i == 0) a else b)
            val start = cardX(i) + (cardW - 170) / 2
            text(title, start, bottom + 55, color)
            text(value, start + 170 - font.width(value), bottom + 55, color)
        }
        val note = audio.message.ifBlank { status }.ifBlank {
            if (audio.gain == 0f) "음량이 0입니다. 곡 또는 게임 음량을 확인하세요."
            else "클릭 이동 · Shift+클릭 A · 우클릭 B · 휠 확대"
        }
        text(font.plainSubstrByWidth(note, w), x, bottom + 129, LightTheme.TEXT_DIM)
        if (w > 340) text("연결 듣기  B 직전 2초 → A 반복   |   구간 적용 후 편집기에서 저장", x, bottom + 142, LightTheme.TEXT_DIM)
    }

    override fun onClose() { minecraft!!.setScreen(parent) }
    override fun removed() { audio.close() }
    override fun isPauseScreen() = false
}
