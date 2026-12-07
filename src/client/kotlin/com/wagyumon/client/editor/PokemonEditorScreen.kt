package com.wagyumon.client.editor

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.editor.EditorApplyPayload
import com.wagyumon.feature.editor.EditorDetailPayload
import com.wagyumon.feature.editor.EditorEntry
import com.wagyumon.feature.editor.EditorOpenPayload
import com.wagyumon.feature.editor.EditorSelectPayload
import com.wagyumon.feature.editor.PokemonSpec
import com.wagyumon.feature.editor.SpecOptions
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.util.UUID
import kotlin.math.sign

/**
 * 관리자용 포켓몬 개체 편집 화면.
 *
 * 왼쪽: 대상 플레이어의 파티 / PC 박스 목록. 오른쪽: 고른 포켓몬의 값 (능력치 / 기술 / 외형 / 기타 탭).
 * 값은 [Draft] 에 모았다가 [적용] 을 누르면 서버로 보낸다. 서버가 검사해 거절하면 입력한 값은 그대로 두고
 * 상태 줄에 이유를 보여 준다.
 */
class PokemonEditorScreen(private var data: EditorOpenPayload) : Screen(Component.literal("포켓몬 편집")), com.wagyumon.client.editor.ThemedEditor {
    private var source = -1 // -1 = 파티, 0.. = PC 박스
    private var scroll = 0
    private var selected: UUID? = null
    private var spec: PokemonSpec? = null
    private var options: SpecOptions? = null
    private var draft: Draft? = null
    private var tab = 0
    private var status = "편집할 포켓몬을 고르세요."
    private var statusOk = true

    private val labels = ArrayList<Triple<String, Int, Int>>()

    val target: UUID get() = data.target

    // ------------------------------------------------------------------ 서버에서 온 데이터

    fun updateList(payload: EditorOpenPayload) {
        data = payload
        if (selected != null && payload.entries.none { it.uuid == selected }) clearSelection("포켓몬이 목록에서 사라졌습니다.")
        rebuildWidgets()
    }

    fun onDetail(payload: EditorDetailPayload) {
        if (payload.pokemon != selected) return
        val newSpec = payload.spec
        if (newSpec == null) {
            clearSelection(payload.message)
        } else {
            spec = newSpec
            options = payload.options
            // 실패했을 때는 관리자가 입력하던 값을 지우지 않는다.
            if (payload.success || draft == null) draft = Draft(newSpec)
            status = payload.message.ifEmpty { "불러왔습니다." }
            statusOk = payload.success
        }
        rebuildWidgets()
    }

    private fun clearSelection(message: String) {
        selected = null
        spec = null
        options = null
        draft = null
        status = message
        statusOk = false
    }

    // ------------------------------------------------------------------ 화면 구성

    private val leftWidth = 150
    private val rightX get() = leftWidth + 14
    private val rightWidth get() = width - rightX - 6
    private val listTop = 46
    private val rowHeight = 20
    private val visibleRows get() = ((height - listTop - 8) / rowHeight).coerceAtLeast(1)

    private fun entries(): List<EditorEntry> = data.entries.filter { it.box == source }.sortedBy { it.slot }

    /** 능력치 탭에서 노력치 합계를 그릴 위치 (능력치 탭이 아니면 null). */
    private var evTotalPos: Pair<Int, Int>? = null

    override fun init() {
        labels.clear()
        evTotalPos = null
        initList()
        initDetail()
    }

    private fun initList() {
        val x = 6
        addRenderableWidget(Button.builder(Component.literal(if (source < 0) "§e파티" else "파티")) { setSource(-1) }
            .bounds(x, 22, 40, 20).build())
        if (data.boxCount > 0) {
            addRenderableWidget(Button.builder(Component.literal("◀")) { setSource(if (source <= 0) data.boxCount - 1 else source - 1) }
                .bounds(x + 44, 22, 18, 20).build())
            val boxLabel = if (source >= 0) "§e박스 ${source + 1}" else "PC 박스"
            addRenderableWidget(Button.builder(Component.literal(boxLabel)) { setSource(source.coerceAtLeast(0)) }
                .bounds(x + 64, 22, 64, 20).build())
            addRenderableWidget(Button.builder(Component.literal("▶")) { setSource(if (source < 0) 0 else (source + 1) % data.boxCount) }
                .bounds(x + 130, 22, 18, 20).build())
        }

        val list = entries()
        scroll = scroll.coerceIn(0, (list.size - visibleRows).coerceAtLeast(0))
        list.drop(scroll).take(visibleRows).forEachIndexed { i, entry ->
            val shiny = if (entry.shiny) " §d✦" else ""
            val prefix = if (entry.uuid == selected) "§e▶ " else ""
            val text = "$prefix${entry.slot + 1}. Lv.${entry.level} ${entry.label}$shiny"
            val button = Button.builder(Component.literal(text)) { select(entry) }
                .bounds(x, listTop + i * rowHeight, leftWidth, rowHeight - 2).build()
            button.setTooltip(Tooltip.create(Component.literal(EditorOptions.speciesName(entry.species))))
            addRenderableWidget(button)
        }
        if (list.isEmpty()) labels += Triple("§7(비어 있음)", x + 4, listTop + 6)
    }

    private fun setSource(value: Int) {
        source = value
        scroll = 0
        rebuildWidgets()
    }

    private fun select(entry: EditorEntry) {
        selected = entry.uuid
        spec = null
        options = null
        draft = null
        status = "불러오는 중..."
        statusOk = true
        WagyumonClientNetwork.send(EditorSelectPayload(data.target, entry.uuid))
        rebuildWidgets()
    }

    private fun initDetail() {
        val x = rightX
        val bottom = height - 26
        addRenderableWidget(Button.builder(Component.literal("닫기")) { onClose() }
            .bounds(width - 66, bottom, 60, 20).build())
        val d = draft ?: return
        val opts = options ?: return

        val tabNames = listOf("능력치", "기술", "외형", "기타")
        val tabWidth = ((rightWidth - 6) / tabNames.size).coerceAtMost(80)
        tabNames.forEachIndexed { i, name ->
            addRenderableWidget(Button.builder(Component.literal(if (i == tab) "§e$name" else name)) {
                tab = i
                rebuildWidgets()
            }.bounds(x + i * (tabWidth + 2), 22, tabWidth, 20).build())
        }

        val top = 50
        when (tab) {
            0 -> initStatsTab(d, opts, x, top)
            1 -> initMovesTab(d, opts, x, top)
            2 -> initLooksTab(d, opts, x, top)
            else -> initMiscTab(d, x, top)
        }

        addRenderableWidget(Button.builder(Component.literal("적용")) { applyDraft() }
            .bounds(x, bottom, 70, 20).build())
        addRenderableWidget(Button.builder(Component.literal("되돌리기")) {
            spec?.let { draft = Draft(it) }
            status = "서버 값으로 되돌렸습니다."
            statusOk = true
            rebuildWidgets()
        }.bounds(x + 74, bottom, 70, 20).build())
    }

    // --- 탭: 능력치
    private fun initStatsTab(d: Draft, opts: SpecOptions, x: Int, top: Int) {
        val labelW = 56
        var y = top
        label("레벨", x, y)
        numberBox(x + labelW, y, 40, d.level) { d.level = it }
        y += 24
        label("성격", x, y)
        picker(x + labelW, y, 160, EditorOptions.natureName(d.nature)) {
            open("성격", EditorOptions.natures, d.nature) { d.nature = it }
        }
        y += 24
        label("민트 성격", x, y)
        picker(x + labelW, y, 160, EditorOptions.natureName(d.mintedNature)) {
            open("민트 성격 (능력치 보정만 바꿈)", listOf(EditorOptions.NONE) + EditorOptions.natures, d.mintedNature) { d.mintedNature = it }
        }
        y += 24
        label("특성", x, y)
        val hidden = if (d.ability in opts.hiddenAbilities) " §7(숨겨진 특성)" else ""
        val foreign = if (d.ability !in opts.abilities) " §c(이 종 특성 아님)" else ""
        picker(x + labelW, y, 220, EditorOptions.abilityName(d.ability) + hidden + foreign) {
            open("특성", EditorOptions.abilities(), d.ability, opts.abilities.toSet(), "이 종의 특성만") { d.ability = it }
        }
        y += 30

        val statNames = listOf("HP", "공격", "방어", "특공", "특방", "스피드")
        val boxW = 34
        statNames.forEachIndexed { i, name -> label(name, x + labelW + i * (boxW + 4) + 2, y) }
        y += 12
        label("개체값", x, y)
        statNames.indices.forEach { i -> numberBox(x + labelW + i * (boxW + 4), y, boxW, d.ivs[i]) { d.ivs[i] = it } }
        y += 24
        label("노력치", x, y)
        statNames.indices.forEach { i -> numberBox(x + labelW + i * (boxW + 4), y, boxW, d.evs[i]) { d.evs[i] = it } }
        addRenderableWidget(Button.builder(Component.literal("개체값 최대")) {
            d.ivs.indices.forEach { d.ivs[it] = "31" }
            rebuildWidgets()
        }.bounds(x + labelW, y + 24, 80, 18).build())
        evTotalPos = (x + labelW + 90) to (y + 29)
    }

    // --- 탭: 기술
    private fun initMovesTab(d: Draft, opts: SpecOptions, x: Int, top: Int) {
        val legal = opts.legalMoves.toSet()
        d.moves.indices.forEach { i ->
            val y = top + i * 26
            label("기술 ${i + 1}", x, y)
            val name = d.moves[i]
            val mark = when {
                name.isEmpty() -> ""
                name in legal -> " §7(배울 수 있음)"
                else -> " §6(이 종이 배우지 않는 기술)"
            }
            picker(x + 56, y, 240, EditorOptions.moveName(name) + mark) {
                open("기술 ${i + 1}", listOf(EditorOptions.NONE) + EditorOptions.moves(), name, legal, "배울 수 있는 기술만") { d.moves[i] = it }
            }
        }
        // 배울 수 있는 기술 중에서 겹치지 않게 무작위로 채운다 (적용 전까지는 초안만 바뀜).
        addRenderableWidget(Button.builder(Component.literal("랜덤 배치")) {
            val picks = opts.legalMoves.distinct().shuffled()
            if (picks.isEmpty()) {
                status = "이 종이 배울 수 있는 기술이 없습니다."
                statusOk = false
            } else {
                d.moves.indices.forEach { d.moves[it] = picks.getOrElse(it) { "" } }
                status = "배울 수 있는 기술로 무작위 배치했습니다. 적용을 눌러 저장하세요."
                statusOk = true
            }
            rebuildWidgets()
        }.bounds(x + 56, top + d.moves.size * 26, 80, 20).build())
    }

    // --- 탭: 외형·정체성
    private fun initLooksTab(d: Draft, opts: SpecOptions, x: Int, top: Int) {
        val labelW = 56
        var y = top
        label("색이 다름", x, y)
        addRenderableWidget(Button.builder(Component.literal(if (d.shiny) "§d예 ✦" else "아니오")) {
            d.shiny = !d.shiny
            rebuildWidgets()
        }.bounds(x + labelW, y - 4, 80, 20).build())
        y += 24
        label("성별", x, y)
        picker(x + labelW, y, 120, EditorOptions.genderName(d.gender)) {
            open("성별", opts.genders.map { Option(it, EditorOptions.genderName(it)) }, d.gender) { d.gender = it }
        }
        y += 24
        label("폼", x, y)
        picker(x + labelW, y, 160, d.form) {
            open("폼", opts.forms.map { Option(it, it) }, d.form) { d.form = it }
        }
        y += 24
        label("별명", x, y)
        textBox(x + labelW, y, 160, d.nickname, 32, "비우면 별명 없음") { d.nickname = it }
        y += 24
        label("볼", x, y)
        picker(x + labelW, y, 160, EditorOptions.ballName(d.ball)) {
            open("포획한 볼", EditorOptions.balls(), d.ball) { d.ball = it }
        }
    }

    // --- 탭: 기타
    private fun initMiscTab(d: Draft, x: Int, top: Int) {
        val labelW = 56
        var y = top
        label("지닌 물건", x, y)
        picker(x + labelW, y, 200, EditorOptions.itemName(d.heldItem)) {
            open("지닌 물건", listOf(EditorOptions.NONE) + EditorOptions.items(), d.heldItem) { d.heldItem = it }
        }
        y += 24
        label("친밀도", x, y)
        numberBox(x + labelW, y, 40, d.friendship) { d.friendship = it }
        y += 24
        label("테라 타입", x, y)
        picker(x + labelW, y, 120, EditorOptions.teraName(d.teraType)) {
            open("테라 타입", EditorOptions.teraTypes(), d.teraType) { d.teraType = it }
        }
        y += 24
        label("어버이", x, y)
        textBox(x + labelW, y, 160, d.originalTrainer, 32, "접속 중인 플레이어 이름 또는 임의 이름") { d.originalTrainer = it }
    }

    // ------------------------------------------------------------------ 위젯 도우미

    private fun label(text: String, x: Int, y: Int) {
        labels += Triple(text, x, y + 4)
    }

    private fun picker(x: Int, y: Int, w: Int, text: String, onPress: () -> Unit) {
        addRenderableWidget(Button.builder(Component.literal(text)) { onPress() }.bounds(x, y - 4, w, 20).build())
    }

    private fun numberBox(x: Int, y: Int, w: Int, value: String, onChange: (String) -> Unit) {
        val box = EditBox(font, x, y - 3, w, 18, Component.empty())
        box.setMaxLength(4)
        box.setFilter { it.all(Char::isDigit) }
        box.value = value
        box.setResponder(onChange)
        addRenderableWidget(box)
    }

    private fun textBox(x: Int, y: Int, w: Int, value: String, max: Int, hint: String, onChange: (String) -> Unit) {
        val box = EditBox(font, x, y - 3, w, 18, Component.empty())
        box.setMaxLength(max)
        box.value = value
        box.setHint(Component.literal("§7$hint"))
        box.setResponder(onChange)
        addRenderableWidget(box)
    }

    private fun open(
        title: String, all: List<Option>, current: String,
        preferred: Set<String> = emptySet(), preferredLabel: String = "추천만", onPick: (String) -> Unit,
    ) {
        minecraft!!.setScreen(OptionPickerScreen(this, Component.literal(title), all, current, preferred, preferredLabel, onPick))
    }

    private fun applyDraft() {
        val d = draft ?: return
        val base = spec ?: return
        val next = d.toSpec(base.species)
        if (next == null) {
            status = "숫자 칸이 비어 있거나 올바르지 않습니다."
            statusOk = false
            return
        }
        status = "적용하는 중..."
        statusOk = true
        WagyumonClientNetwork.send(EditorApplyPayload(data.target, selected ?: return, next))
    }

    // ------------------------------------------------------------------ 그리기·입력

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        com.wagyumon.client.editor.EditorTheme.screen(g, width, height)
    }

    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(graphics, mouseX, mouseY, partialTick)
        graphics.drawString(font, "§l${data.targetName}§r 의 포켓몬", 8, 8, 0xFFFFFF)
        graphics.fill(leftWidth + 9, 20, leftWidth + 10, height - 6, 0x40FFFFFF)

        val s = spec
        if (s != null) {
            val d = draft
            val header = "${EditorOptions.speciesName(s.species)} §7(${s.form})"
            graphics.drawString(font, header, rightX, 8, 0xFFFFFF)
            val totalPos = evTotalPos
            if (d != null && tab == 0 && totalPos != null) {
                val total = d.evs.sumOf { it.toIntOrNull() ?: 0 }
                val color = if (total > 510) "§c" else "§7"
                graphics.drawString(font, "${color}노력치 합계 $total / 510", totalPos.first, totalPos.second, 0xFFFFFF)
            }
            if (d != null && d.toSpec(s.species) != s) {
                graphics.drawString(font, "§6● 적용하지 않은 변경이 있습니다", rightX + 150, height - 20, 0xFFFFFF)
            }
        }
        labels.forEach { (text, x, y) -> graphics.drawString(font, text, x, y, 0xD0D0D0) }
        graphics.drawString(font, (if (statusOk) "§a" else "§c") + status, rightX, height - 40, 0xFFFFFF)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (mouseX < leftWidth + 10 && scrollY != 0.0) {
            scroll -= scrollY.sign.toInt()
            rebuildWidgets()
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun isPauseScreen() = false

    /** 화면에서 고치는 중인 값. 숫자 칸은 입력 중 빈 칸을 허용하려고 문자열로 들고 있다. */
    private class Draft(spec: PokemonSpec) {
        var form = spec.form
        var level = spec.level.toString()
        val ivs = spec.ivs.map { it.toString() }.toTypedArray()
        val evs = spec.evs.map { it.toString() }.toTypedArray()
        var nature = spec.nature
        var mintedNature = spec.mintedNature
        var ability = spec.ability
        val moves = spec.moves.toTypedArray()
        var shiny = spec.shiny
        var gender = spec.gender
        var nickname = spec.nickname
        var ball = spec.ball
        var heldItem = spec.heldItem
        var friendship = spec.friendship.toString()
        var teraType = spec.teraType
        var originalTrainer = spec.originalTrainer

        /** 숫자 칸 중 하나라도 비었거나 숫자가 아니면 null. */
        fun toSpec(species: String): PokemonSpec? {
            val levelValue = level.toIntOrNull() ?: return null
            val ivValues = ivs.map { it.toIntOrNull() ?: return null }
            val evValues = evs.map { it.toIntOrNull() ?: return null }
            val friendshipValue = friendship.toIntOrNull() ?: return null
            return PokemonSpec(
                species = species,
                form = form,
                level = levelValue,
                ivs = ivValues,
                evs = evValues,
                nature = nature,
                mintedNature = mintedNature,
                ability = ability,
                moves = moves.toList(),
                shiny = shiny,
                gender = gender,
                nickname = nickname,
                ball = ball,
                heldItem = heldItem,
                friendship = friendshipValue,
                teraType = teraType,
                originalTrainer = originalTrainer,
            )
        }
    }
}
