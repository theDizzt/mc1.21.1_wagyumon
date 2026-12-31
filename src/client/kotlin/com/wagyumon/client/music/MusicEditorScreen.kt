package com.wagyumon.client.music

import com.wagyumon.client.editor.LightTheme
import com.wagyumon.client.editor.Option
import com.wagyumon.client.editor.OptionPickerScreen
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.music.BattleMusicConfig
import com.wagyumon.feature.music.MusicTrack
import com.wagyumon.feature.region.MusicEditorDataPayload
import com.wagyumon.feature.region.MusicEditorPreviewPayload
import com.wagyumon.feature.region.MusicEditorSavePayload
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * 관리자용 음악 편집 화면. [곡] 곡 정보, [지역 음악] 지역마다 틀 곡, [배틀 음악] 야생 배틀·승리 곡.
 * 모든 탭의 수정을 모아 두었다가 [저장] 한 번에 서버로 보낸다. 서버가 검사 후 파일에 쓰고 바로 다시 불러온다.
 */
class MusicEditorScreen(private var data: MusicEditorDataPayload) : Screen(Component.literal("음악 편집")), com.wagyumon.client.editor.WidgetEditor {
    private var draft = Draft(data)
    private var tab = 0
    private var selected: Int = if (data.tracks.isEmpty()) -1 else 0
    private var listScroll = 0
    private var regionScroll = 0
    private var message = data.message
    private var messageOk = data.success
    private val labels = ArrayList<Triple<String, Int, Int>>()

    fun onData(payload: MusicEditorDataPayload) {
        data = payload
        // 저장이 실패하면 입력 중인 값을 지우지 않는다.
        if (payload.success) {
            val id = draft.tracks.getOrNull(selected)?.id
            draft = Draft(payload)
            selected = draft.tracks.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: if (draft.tracks.isEmpty()) -1 else 0
        }
        message = payload.message
        messageOk = payload.success
        rebuildWidgets()
    }

    // ------------------------------------------------------------------ 화면 구성

    private val leftWidth = 150
    private val rowHeight = 16

    override fun init() {
        labels.clear()
        listOf("곡 (${draft.tracks.size})", "지역 음악 (${draft.regions.size})", "배틀 음악").forEachIndexed { i, name ->
            addRenderableWidget(Button.builder(Component.literal(if (i == tab) "§e$name" else name)) {
                tab = i
                rebuildWidgets()
            }.bounds(6 + i * 104, 22, 100, 20).build())
        }
        when (tab) {
            0 -> initTracksTab()
            1 -> initRegionsTab()
            else -> initBattleTab()
        }

        val bottom = height - 26
        addRenderableWidget(Button.builder(Component.literal("§a저장")) { save() }
            .tooltip(Tooltip.create(Component.literal("모든 탭의 수정을 저장하고 바로 적용합니다.")))
            .bounds(width - 66, bottom, 60, 20).build())
        addRenderableWidget(Button.builder(Component.literal("되돌리기")) {
            draft = Draft(data)
            selected = selected.coerceAtMost(draft.tracks.size - 1)
            message = "저장된 값으로 되돌렸습니다."
            messageOk = true
            rebuildWidgets()
        }.bounds(width - 130, bottom, 60, 20).build())
        addRenderableWidget(Button.builder(Component.literal("■ 미리듣기 정지")) {
            WagyumonClientNetwork.send(MusicEditorPreviewPayload(""))
        }.bounds(width - 224, bottom, 90, 20).build())
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 3) { onClose() })
    }

    // --- 곡 탭
    private fun initTracksTab() {
        val x = 6
        val top = 48
        addRenderableWidget(Button.builder(Component.literal("+ 새 곡")) {
            val file = data.files.firstOrNull { name -> draft.tracks.none { it.file == name || it.introFile == name } }
                ?: data.files.firstOrNull().orEmpty()
            draft.tracks += EditTrack(MusicTrack(id = draft.newId(file), file = file), isNew = true)
            selected = draft.tracks.size - 1
            listScroll = Int.MAX_VALUE
            rebuildWidgets()
        }.bounds(x, top, 58, 18).build())
        val song = draft.tracks.getOrNull(selected)
        addRenderableWidget(Button.builder(Component.literal("파형 · 루프 편집")) {
            val track = song ?: return@builder
            minecraft!!.setScreen(WaveformScreen(this, track.file, track.title,
                track.loopStart.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0,
                track.loopEnd.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0,
                (track.volume.toFloatOrNull() ?: 30f).coerceIn(0f, 100f) / 100f) { start, end ->
                track.loopStart = start
                track.loopEnd = end
                track.loop = true
                message = "루프 구간을 반영했습니다. 저장을 눌러 서버에 적용하세요."
                messageOk = true
            })
        }.bounds(x + 60, top, leftWidth - 60, 18)
            .tooltip(Tooltip.create(Component.literal("OGG 본곡의 파형을 보고 저장 전 연결을 들어봅니다.")))
            .build().apply { active = !song?.file.isNullOrEmpty() })
        val listTop = top + 22
        val visible = ((height - 36 - listTop) / rowHeight).coerceAtLeast(1)
        listScroll = listScroll.coerceIn(0, (draft.tracks.size - visible).coerceAtLeast(0))
        draft.tracks.withIndex().drop(listScroll).take(visible).forEachIndexed { row, (i, t) ->
            val mark = if (t.isNew) "§a" else if (t.changed()) "§6" else ""
            val text = (if (i == selected) "§e▶ " else "") + mark + t.id + " §7" + t.title
            addRenderableWidget(Button.builder(Component.literal(text)) {
                selected = i
                rebuildWidgets()
            }.bounds(x, listTop + row * rowHeight, leftWidth, rowHeight - 1).build())
        }

        val t = draft.tracks.getOrNull(selected) ?: return
        val rx = leftWidth + 16
        val labelW = 70
        var y = top + 4
        label("ID", rx, y)
        if (t.isNew) {
            textBox(rx + labelW, y, 120, t.id, 64, "영문 소문자·숫자") { t.id = it.lowercase() }
        } else {
            label("§7${t.id} (지역·배틀이 이 ID로 참조)", rx + labelW, y)
        }
        y += 22
        label("곡명", rx, y)
        textBox(rx + labelW, y, 200, t.title, 256, "지역 진입 연출에 표시") { t.title = it }
        y += 22
        label("게임", rx, y)
        textBox(rx + labelW, y, 200, t.gameTitle, 256, "예: 신오지방") { t.gameTitle = it }
        y += 22
        label("음원 파일", rx, y)
        val fileOptions = data.files.map { Option(it, it) }
        if (t.sound.isNotEmpty() && t.file.isEmpty()) {
            label("§7사운드 이벤트: ${t.sound}", rx + labelW, y)
        } else {
            picker(rx + labelW, y, 200, t.file.ifEmpty { "§c(선택)" } + if (t.file.isNotEmpty() && t.file !in data.files) " §c(없음)" else "") {
                open("음원 파일", fileOptions, t.file) { file ->
                    if (t.isNew && t.id == draft.newId(t.file, t)) t.id = draft.newId(file, t)
                    t.file = file
                }
            }
        }
        y += 22
        label("인트로", rx, y)
        picker(rx + labelW, y, 200, t.introFile.ifEmpty { "없음" }) {
            open("인트로 (한 번 재생 후 본곡)", listOf(Option("", "없음")) + fileOptions, t.introFile) { t.introFile = it }
        }
        y += 22
        label("볼륨 %", rx, y)
        numberBox(rx + labelW, y, 40, t.volume, decimal = false) { t.volume = it }
        label("페이드(틱)", rx + labelW + 50, y)
        numberBox(rx + labelW + 110, y, 40, t.fade, decimal = false) { t.fade = it }
        y += 22
        label("반복", rx, y)
        addRenderableWidget(Button.builder(Component.literal(if (t.loop) "§a반복함" else "한 번만")) {
            t.loop = !t.loop
            rebuildWidgets()
        }.bounds(rx + labelW, y - 4, 70, 18).build())
        y += 22
        label("반복 구간(초)", rx, y)
        numberBox(rx + labelW, y, 50, t.loopStart, decimal = true) { t.loopStart = it }
        label("~", rx + labelW + 55, y)
        numberBox(rx + labelW + 64, y, 50, t.loopEnd, decimal = true) { t.loopEnd = it }
        label("§7둘 다 0 = 곡 전체", rx + labelW + 120, y)
        y = if (height < 300) top + 4 + 6 * 22 - 4 else y + 26
        val actionX = if (height < 300) rx + labelW + 74 else rx

        addRenderableWidget(Button.builder(Component.literal("▶ 미리듣기")) {
            if (t.isNew || t.changed()) {
                message = "저장된 곡을 재생합니다. 수정 중인 본곡은 [파형 · 루프 편집]에서 들을 수 있습니다."
                messageOk = false
            }
            WagyumonClientNetwork.send(MusicEditorPreviewPayload(t.original?.id ?: ""))
            rebuildWidgets()
        }.tooltip(Tooltip.create(Component.literal("내 클라이언트에서만 재생됩니다. 영역 음악으로 돌아가려면 [정지].")))
            .bounds(actionX, y, 70, 18).build())
        addRenderableWidget(Button.builder(Component.literal("§c곡 삭제")) { deleteSelected() }
            .bounds(actionX + 73, y, 54, 18).build())
    }

    private fun deleteSelected() {
        val t = draft.tracks.getOrNull(selected) ?: return
        val users = draft.regions.filter { it.music == t.id }.map { it.name } +
            listOfNotNull("야생 배틀".takeIf { draft.wild == t.id }, "승리".takeIf { draft.victory == t.id }, "트레이너".takeIf { draft.trainer == t.id })
        if (users.isNotEmpty()) {
            message = "쓰는 곳이 있어 지울 수 없습니다: ${users.take(5).joinToString()}${if (users.size > 5) " 외 ${users.size - 5}곳" else ""}"
            messageOk = false
        } else {
            draft.tracks.removeAt(selected)
            selected = selected.coerceAtMost(draft.tracks.size - 1)
            message = "${t.id} 을(를) 지웠습니다. [저장]해야 적용됩니다."
            messageOk = true
        }
        rebuildWidgets()
    }

    // --- 지역 탭
    private fun initRegionsTab() {
        val x = 6
        val top = 50
        val visible = ((height - 36 - top) / 20).coerceAtLeast(1)
        regionScroll = regionScroll.coerceIn(0, (draft.regions.size - visible).coerceAtLeast(0))
        draft.regions.drop(regionScroll).take(visible).forEachIndexed { i, region ->
            val y = top + i * 20
            val changed = region.music != region.originalMusic
            labels += Triple((if (changed) "§6" else "") + region.name + " §7" + region.id, x + 2, y + 5)
            picker(x + 200, y + 4, 220, trackLabel(region.music, "상위 영역 음악 따름")) {
                open("${region.name} 음악", listOf(Option("", "(상위 영역 음악 따름)")) + trackOptions(), region.music) { region.music = it }
            }
        }
        if (draft.regions.isEmpty()) labels += Triple("§7(지역 없음)", x, top + 4)
    }

    // --- 배틀 탭
    private fun initBattleTab() {
        val x = 6
        var y = 54
        label("야생 배틀", x, y)
        picker(x + 90, y, 240, trackLabel(draft.wild, "Cobblemon 기본")) {
            open("야생 배틀 음악", listOf(Option("", "(Cobblemon 기본)")) + trackOptions(), draft.wild) { draft.wild = it }
        }
        y += 26
        label("트레이너", x, y)
        picker(x + 90, y, 240, trackLabel(draft.trainer, "Cobblemon 기본")) {
            open("트레이너 공통 배틀 음악", listOf(Option("", "(Cobblemon 기본)")) + trackOptions(), draft.trainer) { draft.trainer = it }
        }
        y += 26
        label("승리", x, y)
        picker(x + 90, y, 240, trackLabel(draft.victory, "없음")) {
            open("배틀 승리 음악", listOf(Option("", "(없음)")) + trackOptions(), draft.victory) { draft.victory = it }
        }
        y += 26
        label("포획 시에도", x, y)
        addRenderableWidget(Button.builder(Component.literal(if (draft.victoryOnCapture) "§a승리 음악 재생" else "재생 안 함")) {
            draft.victoryOnCapture = !draft.victoryOnCapture
            rebuildWidgets()
        }.bounds(x + 90, y - 4, 120, 20).build())
    }

    // ------------------------------------------------------------------ 도우미

    private fun trackOptions() = draft.tracks.map { Option(it.id, "${it.id} ${it.title}".trim()) }

    private fun trackLabel(id: String, empty: String): String {
        if (id.isEmpty()) return "§7($empty)"
        val t = draft.tracks.firstOrNull { it.id == id } ?: return "§c$id (없는 곡)"
        return "${t.id} ${t.title}".trim()
    }

    private fun label(text: String, x: Int, y: Int) {
        labels += Triple(text, x, y + 4)
    }

    private fun picker(x: Int, y: Int, w: Int, text: String, onPress: () -> Unit) {
        addRenderableWidget(Button.builder(Component.literal(text)) { onPress() }.bounds(x, y - 4, w, 20).build())
    }

    private fun textBox(x: Int, y: Int, w: Int, value: String, max: Int, hint: String, onChange: (String) -> Unit) {
        val box = EditBox(font, x, y - 3, w, 18, Component.empty())
        box.setMaxLength(max)
        box.value = value
        box.setHint(Component.literal("§7$hint"))
        box.setResponder(onChange)
        addRenderableWidget(box)
    }

    private fun numberBox(x: Int, y: Int, w: Int, value: String, decimal: Boolean, onChange: (String) -> Unit) {
        val box = EditBox(font, x, y - 3, w, 18, Component.empty())
        box.setMaxLength(if (decimal) 16 else 8)
        box.setFilter { text -> text.all { it.isDigit() || (decimal && it == '.') } }
        box.value = value
        box.setResponder(onChange)
        addRenderableWidget(box)
    }

    private fun open(title: String, all: List<Option>, current: String, onPick: (String) -> Unit) {
        minecraft!!.setScreen(OptionPickerScreen(this, Component.literal(title), all, current, onPick = onPick))
    }

    private fun save() {
        val tracks = ArrayList<MusicTrack>()
        for (t in draft.tracks) {
            val track = t.toTrack()
            if (track == null) {
                message = "${t.id}: 숫자 칸(볼륨·페이드·반복 구간)이 비었거나 올바르지 않습니다."
                messageOk = false
                return
            }
            tracks += track
        }
        message = "저장하는 중..."
        messageOk = true
        WagyumonClientNetwork.send(MusicEditorSavePayload(
            tracks,
            BattleMusicConfig(draft.wild, draft.victory, draft.victoryOnCapture, draft.trainer),
            draft.regions.associate { it.id to it.music },
        ))
    }

    // ------------------------------------------------------------------ 그리기·입력

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        com.wagyumon.client.editor.EditorTheme.screen(g, width, height)
    }

    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(graphics, mouseX, mouseY, partialTick)
        graphics.drawString(font, "§l음악 편집", 8, 8, 0xFFFFFF)
        if (!data.enabled) graphics.drawString(font, "§c영역/음악 시스템이 꺼져 있어 저장해도 들리지 않습니다 (regions.json enabled·musicEnabled)", 80, 8, 0xFFFFFF)
        if (tab == 0) graphics.fill(leftWidth + 9, 46, leftWidth + 10, height - 32, LightTheme.DIVIDER)
        labels.forEach { (text, x, y) -> graphics.drawString(font, text, x, y, 0xD0D0D0) }
        if (tab == 0 && data.badFiles.isNotEmpty()) {
            graphics.drawString(font, "§7이름 규칙(영문·숫자·_-)에 맞지 않아 쓸 수 없는 파일 ${data.badFiles.size}개", leftWidth + 16, height - 52, 0xFFFFFF)
        }
        if (draft.changed()) graphics.drawString(font, "§6● 저장하지 않은 변경", 6, height - 20, 0xFFFFFF)
        graphics.drawString(font, (if (messageOk) "§a" else "§c") + message, 8, height - 40, 0xFFFFFF)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        val step = scrollY.sign.toInt() * 3
        when {
            tab == 0 && mouseX < leftWidth + 10 -> listScroll = (listScroll - step).coerceAtLeast(0)
            tab == 1 -> regionScroll = (regionScroll - step).coerceAtLeast(0)
            else -> return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        }
        rebuildWidgets()
        return true
    }

    override fun isPauseScreen() = false

    // ------------------------------------------------------------------ 초안

    /** 고치는 중인 곡. 숫자 칸은 입력 중 빈 칸을 허용하려고 문자열로 들고 있다. */
    private class EditTrack(base: MusicTrack, val isNew: Boolean = false) {
        /** 저장된 값 (새 곡이면 null). */
        val original: MusicTrack? = if (isNew) null else base
        var id = base.id
        var title = base.title
        var gameTitle = base.gameTitle
        val sound = base.sound
        val introSound = base.introSound
        var file = base.file
        var introFile = base.introFile
        var volume = (base.volume * 100).roundToInt().toString()
        var fade = base.fadeTicks.toString()
        var loop = base.loop
        var loopStart = seconds(base.loopStartSeconds)
        var loopEnd = seconds(base.loopEndSeconds)

        fun toTrack(): MusicTrack? {
            val volumeValue = volume.toIntOrNull() ?: return null
            val fadeValue = fade.toIntOrNull() ?: return null
            val start = loopStart.toDoubleOrNull() ?: return null
            val end = loopEnd.toDoubleOrNull() ?: return null
            return MusicTrack(
                id = id, title = title, gameTitle = gameTitle, sound = sound, introSound = introSound,
                file = file, introFile = introFile,
                volume = volumeValue / 100f, fadeTicks = fadeValue, loop = loop,
                loopStartSeconds = start, loopEndSeconds = end,
            )
        }

        fun changed(): Boolean = original == null || toTrack()?.let { it != original } ?: true

        companion object {
            fun seconds(value: Double): String = if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
        }
    }

    private class EditRegion(val id: String, val name: String, val originalMusic: String) {
        var music = originalMusic
    }

    private class Draft(data: MusicEditorDataPayload) {
        val tracks = data.tracks.map { EditTrack(it) }.toMutableList()
        val regions = data.regions.map { EditRegion(it.id, it.name, it.music) }
        private val originalIds = data.tracks.map { it.id }
        private val originalBattle = data.battle
        var wild = data.battle.wild
        var victory = data.battle.victory
        var victoryOnCapture = data.battle.victoryOnCapture
        var trainer = data.battle.trainer

        fun newId(file: String, current: EditTrack? = null): String {
            val used = tracks.filterNot { it === current }.map { it.id }.toSet()
            val stem = file.removeSuffix(".ogg").lowercase()
            if (stem.matches(Regex("bgm_[abc][0-9]{2,3}")) && stem !in used) return stem
            val prefix = stem.takeIf { it.matches(Regex("bgm_[abc][0-9]{2,3}")) }?.take(5) ?: "bgm_a"
            return generateSequence(1) { it + 1 }.map { prefix + it.toString().padStart(2, '0') }.first { it !in used }
        }

        fun changed(): Boolean =
            tracks.map { it.id } != originalIds || tracks.any { it.changed() } ||
                regions.any { it.music != it.originalMusic } ||
                BattleMusicConfig(wild, victory, victoryOnCapture, trainer) != originalBattle
    }
}
