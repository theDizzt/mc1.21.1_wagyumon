package com.wagyumon.client.editor

import com.wagyumon.compat.cobblemon.CaptureRecord
import com.cobblemon.mod.common.api.pokemon.Natures
import com.cobblemon.mod.common.api.pokemon.stats.Stat
import com.cobblemon.mod.common.api.pokemon.stats.Stats
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.editor.EditorAddPayload
import com.wagyumon.feature.editor.EditorApplyPayload
import com.wagyumon.feature.editor.EditorDetailPayload
import com.wagyumon.feature.editor.EditorEntry
import com.wagyumon.feature.editor.ExtraField
import com.wagyumon.feature.editor.EditorOpenPayload
import com.wagyumon.feature.editor.EditorSelectPayload
import com.wagyumon.feature.editor.PokemonEditor
import com.wagyumon.feature.editor.PokemonSpec
import com.wagyumon.feature.editor.SpecOptions
import com.wagyumon.feature.editor.StatCalc
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import java.util.UUID
import kotlin.math.sign

/**
 * 관리자용 포켓몬 개체 편집 화면.
 *
 * 왼쪽: 대상 플레이어의 파티 / PC 박스 목록. 오른쪽: 고른 포켓몬의 값 (능력치 / 기술 / 외형 / 기타 탭).
 * 값은 [Draft] 에 모았다가 [적용] 을 누르면 서버로 보낸다. 서버가 검사해 거절하면 입력한 값은 그대로 두고
 * 상태 줄에 이유를 보여 준다.
 */
class PokemonEditorScreen(private var data: EditorOpenPayload) : Screen(Component.literal("포켓몬 편집")), WidgetEditor {
    private var source = -1 // -1 = 파티, 0.. = PC 박스
    private var scroll = 0
    private var selected: UUID? = null
    private var spec: PokemonSpec? = null
    private var options: SpecOptions? = null
    private var draft: Draft? = null
    private lateinit var capture: CaptureRecord
    private var extras = emptyList<ExtraField>()
    private var group = ""
    private var tab = 0
    private var status = "편집할 포켓몬을 고르세요."
    private var statusOk = true

    private val labels = ArrayList<Triple<String, Int, Int>>()
    /** 추가를 요청한 (박스, 자리). 서버가 목록을 다시 보내면 그 포켓몬을 고른다. */
    private var pendingAdd: Pair<Int, Int>? = null

    val target: UUID get() = data.target

    // ------------------------------------------------------------------ 서버에서 온 데이터

    fun updateList(payload: EditorOpenPayload) {
        data = payload
        // 방금 추가한 포켓몬을 고른 상태로 만든다 (상세 정보는 서버가 바로 이어서 보낸다).
        pendingAdd?.let { (box, slot) ->
            payload.entries.firstOrNull { it.box == box && it.slot == slot }?.let {
                pendingAdd = null
                if (it.uuid != selected) detail.reset()
                selected = it.uuid; spec = null; options = null; draft = null
            }
        }
        if (selected != null && payload.entries.none { it.uuid == selected }) clearSelection("포켓몬이 목록에서 사라졌습니다.")
        rebuildWidgets()
    }

    fun onDetail(payload: EditorDetailPayload) {
        if (payload.pokemon == PokemonEditor.ADD_RESULT) {
            pendingAdd = null
            status = payload.message
            statusOk = payload.success
            rebuildWidgets()
            return
        }
        if (payload.pokemon != selected) return
        val newSpec = payload.spec
        if (newSpec == null) {
            clearSelection(payload.message)
        } else {
            spec = newSpec
            capture = payload.capture
            extras = payload.extras
            if (extras.none { it.group == group }) group = extras.firstOrNull()?.group.orEmpty()
            options = payload.options
            // 실패했을 때는 관리자가 입력하던 값을 지우지 않는다.
            if (payload.success || draft == null) draft = Draft(newSpec, capture)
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

    /** 오른쪽 상세 영역: 카테고리별로 한 열에 쌓고 넘치면 스크롤한다. */
    private val detail = EditorScroll()
    private val sections = ArrayList<Triple<String, Int, Int>>()
    /** 실시간으로 다시 그리는 줄: 노력치 합계, 능력치 미리보기 (보이지 않으면 null). */
    private var evTotalPos: Pair<Int, Int>? = null
    private var statColumns: List<Int> = emptyList()
    private val optionTiles = mutableListOf<Triple<Int, Int, Int>>()
    private val statRows = ArrayList<Pair<Int, Int>>()
    private var statSummaryY: Int? = null
    /** 기술 탭: (기술 칸 번호, y) */
    private val moveRows = ArrayList<Pair<Int, Int>>()
    /** 능력치 탭: 막대 그래프 줄 (능력치 번호, y) */
    private val statBars = ArrayList<Pair<Int, Int>>()

    override fun init() {
        labels.clear()
        sections.clear()
        optionTiles.clear()
        statRows.clear()
        moveRows.clear()
        statBars.clear()
        evTotalPos = null
        statSummaryY = null
        initList()
        initDetail()
    }

    private fun initList() {
        val x = 6
        addRenderableWidget(LightTheme.button(x, 22, 40, 18, "파티", filled = source < 0) { setSource(-1) })
        if (data.boxCount > 0) {
            addRenderableWidget(LightTheme.button(x + 44, 22, 18, 18, "◀") { setSource(if (source <= 0) data.boxCount - 1 else source - 1) })
            val boxLabel = if (source >= 0) "박스 ${source + 1}" else "PC 박스"
            addRenderableWidget(LightTheme.button(x + 64, 22, 64, 18, boxLabel, filled = source >= 0) { setSource(source.coerceAtLeast(0)) })
            addRenderableWidget(LightTheme.button(x + 130, 22, 18, 18, "▶") { setSource(if (source < 0) 0 else (source + 1) % data.boxCount) })
        }

        // 모든 자리를 순서대로 보여 준다. 빈 자리를 누르면 포켓몬을 추가한다.
        val bySlot = entries().associateBy { it.slot }
        val capacity = maxOf(if (source < 0) PokemonEditor.PARTY_SLOTS else PokemonEditor.BOX_SLOTS, (bySlot.keys.maxOrNull() ?: -1) + 1)
        scroll = scroll.coerceIn(0, (capacity - visibleRows).coerceAtLeast(0))
        (scroll until minOf(capacity, scroll + visibleRows)).forEachIndexed { i, slot ->
            val entry = bySlot[slot]
            val y = listTop + i * rowHeight
            if (entry == null) {
                val adding = pendingAdd == (source to slot)
                val button = LightTheme.button(x, y, leftWidth, rowHeight - 2, if (adding) "${slot + 1}. 추가하는 중..." else "${slot + 1}. + 빈 자리") { addTo(slot) }
                button.setTooltip(Tooltip.create(Component.literal("눌러서 이 자리에 포켓몬을 추가합니다 (회화 본토·비경 도감 수록 종, Lv.$NEW_LEVEL).")))
                button.active = pendingAdd == null
                addRenderableWidget(button)
                return@forEachIndexed
            }
            if (!com.wagyumon.feature.species.HoehwaDex.allows(entry.species)) {
                // 두 도감에 없는 포켓몬: 자리만 차지한 것으로 보여 주고 조회하지 않는다.
                val button = LightTheme.button(x, y, leftWidth, rowHeight - 2, "${slot + 1}. (도감 외 포켓몬)") {}
                button.setTooltip(Tooltip.create(Component.literal("회화 본토·비경 도감에 없는 포켓몬이라 조회할 수 없습니다.")))
                button.active = false
                addRenderableWidget(button)
                return@forEachIndexed
            }
            val shiny = if (entry.shiny) " ✦" else ""
            // 고른 포켓몬은 채운 버튼
            val text = "${entry.slot + 1}. ${EditorOptions.dexNumber(entry.species)}Lv.${entry.level} ${entry.label}$shiny"
            val button = LightTheme.button(x, y, leftWidth, rowHeight - 2, text, filled = entry.uuid == selected) { select(entry) }
            button.setTooltip(Tooltip.create(Component.literal(EditorOptions.dexNumber(entry.species) + EditorOptions.speciesName(entry.species))))
            addRenderableWidget(button)
        }
    }

    /** 빈 자리에 넣을 종을 고르고 서버에 추가를 요청한다. */
    private fun addTo(slot: Int) {
        val box = source
        minecraft!!.setScreen(OptionPickerScreen(this, Component.literal("${if (box < 0) "파티" else "박스 ${box + 1}"} ${slot + 1}번에 추가할 포켓몬"),
            EditorOptions.species(), "") { picked ->
            if (WagyumonClientNetwork.send(EditorAddPayload(data.target, box, slot, picked, NEW_LEVEL))) {
                pendingAdd = box to slot
                status = "추가하는 중..."; statusOk = true
            } else { status = "서버에 보낼 수 없습니다."; statusOk = false }
        })
    }

    private fun setSource(value: Int) {
        source = value
        scroll = 0
        rebuildWidgets()
    }

    private fun select(entry: EditorEntry) {
        if (entry.uuid != selected) detail.reset()
        selected = entry.uuid
        spec = null
        options = null
        draft = null
        status = "불러오는 중..."
        statusOk = true
        WagyumonClientNetwork.send(EditorSelectPayload(data.target, entry.uuid))
        rebuildWidgets()
    }

    private val contentW get() = rightWidth - 10
    private val fieldX get() = rightX + LABEL_W
    private val fieldW get() = (contentW - LABEL_W).coerceAtLeast(40)

    private fun initDetail() {
        val x = rightX
        val bottom = height - 26
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 3) { onClose() })
        val d = draft ?: return
        val opts = options ?: return

        val tabNames = listOf("능력치", "기술", "외형", "기타", "확장")
        val tabWidth = ((contentW - 8) / tabNames.size).coerceAtMost(80)
        tabNames.forEachIndexed { i, name ->
            addRenderableWidget(LightTheme.button(x + i * (tabWidth + 2), 22, tabWidth, 18, name, filled = i == tab) {
                tab = i
                detail.reset()
                rebuildWidgets()
            })
        }

        detail.begin(x, if (tab == 4) 72 else 48, contentW, height - 46)
        when (tab) {
            0 -> initStatsTab(d, opts)
            1 -> initMovesTab(d, opts)
            2 -> initLooksTab(d, opts)
            4 -> initExtras(d)
            else -> initMiscTab(d)
        }

        addRenderableWidget(LightTheme.button(width - 76, bottom, 70, 18, "적용", filled = true) { applyDraft() })
        addRenderableWidget(LightTheme.button(width - 150, bottom, 70, 18, "되돌리기") {
            spec?.let { draft = Draft(it, capture) }
            status = "서버 값으로 되돌렸습니다."
            statusOk = true
            rebuildWidgets()
        })
        if (detail.finish()) rebuildWidgets()
    }

    private fun section(title: String) {
        detail.space(4)
        detail.row(12, 3)?.let { sections += Triple(title, rightX, it + 2) }
    }

    /** 왼쪽에 이름표가 붙는 한 줄. 보이지 않으면 [content] 를 부르지 않는다. */
    private fun line(label: String, content: (y: Int) -> Unit) {
        val y = detail.row(20) ?: return
        val type = when (label) {
            "레벨", "친밀도", "장소 번호", "개체값", "노력치" -> "number"
            "색이 다름" -> "toggle"
            "별명", "어버이", "잡은 날짜" -> "text"
            else -> "choice"
        }
        val before = children().size
        content(y)
        val end = children().drop(before).filterIsInstance<net.minecraft.client.gui.components.AbstractWidget>()
            .maxOfOrNull { it.x + it.width } ?: fieldX
        optionTiles += Triple(y, end - rightX + 6, LightTheme.optionColor(type, label))
        label(label, rightX, y)
    }

    private fun boxWidth() = (fieldW / 6 - 4).coerceIn(22, 40)
    private fun column(i: Int) = fieldX + i * (boxWidth() + 4)

    // --- 탭: 능력치
    private fun initStatsTab(d: Draft, opts: SpecOptions) {
        section("기본")
        line("레벨") { y -> numberBox(fieldX, y, 40, d.level) { d.level = it } }
        line("성격") { y ->
            picker(fieldX, y, minOf(160, fieldW), EditorOptions.natureName(d.nature)) {
                open("성격", EditorOptions.natures, d.nature) { d.nature = it }
            }
        }
        line("민트 성격") { y ->
            picker(fieldX, y, minOf(160, fieldW), EditorOptions.natureName(d.mintedNature)) {
                open("민트 성격 (능력치 보정만 바꿈)", listOf(EditorOptions.NONE) + EditorOptions.natures, d.mintedNature) { d.mintedNature = it }
            }
        }
        line("특성") { y ->
            val hidden = if (d.ability in opts.hiddenAbilities) " §7(숨겨진 특성)" else ""
            val foreign = if (d.ability !in opts.abilities) " §c(이 종 특성 아님)" else ""
            picker(fieldX, y, minOf(240, fieldW), EditorOptions.abilityName(d.ability) + hidden + foreign) {
                open("특성", EditorOptions.abilities(), d.ability, opts.abilities.toSet(), "이 종의 특성만") { d.ability = it }
            }
        }

        section("개체값 · 노력치")
        val boxW = boxWidth()
        detail.row(10, 2)?.let { y -> STAT_NAMES.forEachIndexed { i, name -> labels += Triple(name, column(i) + 2, y) } }
        line("개체값") { y -> d.ivs.indices.forEach { i -> numberBox(column(i), y, boxW, d.ivs[i], STAT_NAMES[i]) { d.ivs[i] = it } } }
        line("노력치") { y -> d.evs.indices.forEach { i -> numberBox(column(i), y, boxW, d.evs[i], STAT_NAMES[i]) { d.evs[i] = it } } }
        detail.row(18)?.let { y ->
            addRenderableWidget(LightTheme.button(fieldX, y, 80, 18, "개체값 최대") {
                d.ivs.indices.forEach { d.ivs[it] = "31" }
                rebuildWidgets()
            })
            evTotalPos = (fieldX + 88) to (y + 5)
        }

        // 숫자는 render 에서 초안 값으로 매번 다시 계산한다 (입력하는 동안 바로 반영).
        section("능력치 미리보기")
        statColumns = (0 until 6).map(::column)
        detail.row(10, 2)?.let { y -> STAT_NAMES.forEachIndexed { i, name -> labels += Triple(name, column(i) + 2, y) } }
        listOf("종족값", "실능치", "Lv.50").forEachIndexed { kind, name ->
            detail.row(10, 3)?.let { y -> label(name, rightX, y - 6); statRows += kind to y }
        }
        detail.row(10, 4)?.let { statSummaryY = it }

        section("능력치 그래프")
        STAT_NAMES.indices.forEach { i -> detail.row(10, 3)?.let { y -> statBars += i to y } }
        detail.row(10, 4)
    }

    // --- 탭: 기술
    private fun movePickerW() = minOf(200, fieldW - MoveVisuals.ICON - 4)

    private fun initMovesTab(d: Draft, opts: SpecOptions) {
        val legal = opts.legalMoves.toSet()
        d.moves.indices.forEach { i ->
            line("기술 ${i + 1}") { y ->
                val name = d.moves[i]
                val mark = if (name.isEmpty() || name in legal) "" else " §6(배우지 않음)"
                // 타입 아이콘과 분류·수치는 render 에서 그린다.
                moveRows += i to y
                picker(fieldX + MoveVisuals.ICON + 4, y, movePickerW(), EditorOptions.moveName(name) + mark) {
                    openMove("기술 ${i + 1}", name, legal) { d.moves[i] = it }
                }
            }
        }
        // 배울 수 있는 기술 중에서 겹치지 않게 무작위로 채운다 (적용 전까지는 초안만 바뀜).
        detail.row(20)?.let { y ->
            addRenderableWidget(LightTheme.button(fieldX, y, 80, 18, "랜덤 배치") {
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
            })
        }
    }

    // --- 탭: 외형·정체성
    private fun initLooksTab(d: Draft, opts: SpecOptions) {
        line("색이 다름") { y ->
            addRenderableWidget(LightTheme.button(fieldX, y, 80, 18, if (d.shiny) "예 ✦" else "아니오", filled = d.shiny) {
                d.shiny = !d.shiny
                rebuildWidgets()
            })
        }
        line("성별") { y ->
            picker(fieldX, y, minOf(120, fieldW), EditorOptions.genderName(d.gender)) {
                open("성별", opts.genders.map { Option(it, EditorOptions.genderName(it)) }, d.gender) { d.gender = it }
            }
        }
        line("폼") { y ->
            picker(fieldX, y, minOf(160, fieldW), d.form) {
                open("폼", opts.forms.map { Option(it, it) }, d.form) { d.form = it }
            }
        }
        line("별명") { y -> textBox(fieldX, y, minOf(160, fieldW), d.nickname, 32, "비우면 별명 없음") { d.nickname = it } }
        line("볼") { y ->
            picker(fieldX, y, minOf(160, fieldW), EditorOptions.ballName(d.ball)) {
                open("포획한 볼", EditorOptions.balls(), d.ball) { d.ball = it }
            }
        }
    }

    private fun initExtras(d: Draft) {
        val groups = extras.map { it.group }.distinct()
        picker(rightX, 45, contentW, "$group  ▾") {
            open("확장 설정", groups.map { Option(it, it) }, group) {
                group = it
                detail.reset()
            }
        }
        for (field in extras.filter { it.group == group }) {
            val key = field.key
            val value = d.edits[key] ?: field.value
            fun change(next: String) {
                if (next == field.value) d.edits.remove(key) else d.edits[key] = next
            }
            if (key.startsWith("up:")) section(EditorOptions.moveName(key.substringAfter(':')))
            val title = field.label + if (field.hint.isEmpty()) "" else "  ·  ${field.hint}"
            val y = detail.row(33, 6) ?: continue
            val prefix = if (key in d.edits) "§6● " else ""
            labels += Triple(prefix + font.plainSubstrByWidth(title, contentW - 12), rightX, y)
            fun display(id: String): String = when {
                id.isEmpty() -> "없음"
                key.startsWith("marking:") -> if (id == "0") "없음" else "색상 $id"
                key == "status" -> when (id) {
                    "brn" -> "화상"
                    "slp" -> "잠듦"
                    "frz" -> "얼음"
                    "par" -> "마비"
                    "psn" -> "독"
                    "tox" -> "맹독"
                    else -> id
                }
                key == "mark" || key == "removeMark" -> ResourceLocation.tryParse(id)?.let {
                    com.cobblemon.mod.common.api.mark.Marks.getByIdentifier(it)?.getName()?.string
                } ?: id
                else -> id
            }
            when {
                field.choices == listOf("false", "true") -> {
                    val enabled = value == "true"
                    addRenderableWidget(LightTheme.button(rightX, y + 13, minOf(110, contentW), 18,
                        if (enabled) "켜짐" else "꺼짐", filled = enabled) {
                        change((!enabled).toString())
                        rebuildWidgets()
                    })
                }
                key == "cosmetic" -> picker(rightX, y + 12, contentW, EditorOptions.itemName(value)) {
                    open(field.label, listOf(EditorOptions.NONE) + EditorOptions.items(), value, onPick = ::change)
                }
                field.choices.isNotEmpty() -> picker(rightX, y + 12, contentW, display(value) + "  ▾") {
                    open(field.label, field.choices.map { Option(it, display(it)) }, value, onPick = ::change)
                }
                else -> textBox(rightX, y + 12, minOf(180, contentW), value, 24, field.hint, ::change)
            }
        }
    }

    // --- 탭: 기타
    private fun initMiscTab(d: Draft) {
        line("지닌 물건") { y ->
            picker(fieldX, y, minOf(200, fieldW), EditorOptions.itemName(d.heldItem)) {
                open("지닌 물건", listOf(EditorOptions.NONE) + EditorOptions.items(), d.heldItem) { d.heldItem = it }
            }
        }
        line("친밀도") { y -> numberBox(fieldX, y, 40, d.friendship) { d.friendship = it } }
        line("테라 타입") { y ->
            picker(fieldX, y, minOf(120, fieldW), EditorOptions.teraName(d.teraType)) {
                open("테라 타입", EditorOptions.teraTypes(), d.teraType) { d.teraType = it }
            }
        }
        line("어버이") { y -> textBox(fieldX, y, minOf(160, fieldW), d.originalTrainer, 32, "접속 중인 플레이어 이름 또는 임의 이름") { d.originalTrainer = it } }
        section("포획 기록")
        line("장소 번호") { y -> textBox(fieldX, y, minOf(140, fieldW), d.record.place, 10, "예: 39 · 비우면 알 수 없는 장소") { d.record = d.record.copy(place = it) } }
        line("잡은 날짜") { y -> textBox(fieldX, y, minOf(140, fieldW), d.record.date, 10, "YYYY-MM-DD") { d.record = d.record.copy(date = it) } }
    }

    // ------------------------------------------------------------------ 위젯 도우미

    private fun label(text: String, x: Int, y: Int) {
        labels += Triple(text, x, y + 6)
    }

    private fun picker(x: Int, y: Int, w: Int, text: String, onPress: () -> Unit) {
        val button = LightTheme.button(x, y + 1, w, 18, text) { onPress() }
        if (font.width(text) > w - 8) button.setTooltip(Tooltip.create(Component.literal(text)))
        addRenderableWidget(button)
    }

    private fun numberBox(x: Int, y: Int, w: Int, value: String, stat: String = "", onChange: (String) -> Unit) {
        val box = EditBox(font, x, y + 1, w, 18, Component.literal(stat))
        box.setMaxLength(4)
        box.setFilter { it.all(Char::isDigit) }
        box.setTextColor(LightTheme.TEXT)
        box.value = value
        box.setResponder(onChange)
        addRenderableWidget(box)
    }

    private fun textBox(x: Int, y: Int, w: Int, value: String, max: Int, hint: String, onChange: (String) -> Unit) {
        val box = EditBox(font, x, y + 1, w, 18, Component.empty())
        box.setMaxLength(max)
        box.setTextColor(LightTheme.TEXT)
        box.value = value
        box.setHint(Component.literal("§7$hint"))
        box.setResponder(onChange)
        addRenderableWidget(box)
    }

    private fun open(
        title: String, all: List<Option>, current: String,
        preferred: Set<String> = emptySet(), preferredLabel: String = "추천만", onPick: (String) -> Unit,
    ) {
        minecraft!!.setScreen(OptionPickerScreen(this, Component.literal(title), all, current, preferred, preferredLabel, onPick = onPick))
    }

    /** 기술 고르기: 줄마다 타입 아이콘 + 분류·위력·명중·PP. */
    private fun openMove(title: String, current: String, legal: Set<String>, onPick: (String) -> Unit) {
        minecraft!!.setScreen(OptionPickerScreen(this, Component.literal(title), listOf(EditorOptions.NONE) + EditorOptions.moves(), current,
            legal, "배울 수 있는 기술만",
            decorate = { g, option, x, y ->
                val move = MoveVisuals.move(option.id)
                if (move == null) MoveVisuals.SMALL_ICON else {
                    MoveVisuals.typeIcon(g, move, x, y + 2, small = true)
                    MoveVisuals.SMALL_ICON + 2 + MoveVisuals.categoryIcon(g, move, x + MoveVisuals.SMALL_ICON + 2, y + 1, 10)
                }
            },
            detail = { option -> MoveVisuals.move(option.id)?.let { "${MoveVisuals.categoryName(it)} · ${MoveVisuals.numbers(it)}" } },
            onPick = onPick))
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
        val invalidEv = next.evs.indexOfFirst { it !in 0..PokemonEditor.MAX_EV }
        val invalidPoint = next.evs.indices.firstOrNull { i ->
            val value = d.edits["ev:$i"] ?: return@firstOrNull false
            value.toIntOrNull() !in 0..PokemonEditor.MAX_EV
        }
        val error = when {
            invalidEv >= 0 -> "${STAT_NAMES[invalidEv]} 노력치는 0~${PokemonEditor.MAX_EV} 사이로 입력하세요."
            next.evs.sum() > PokemonEditor.MAX_EV_TOTAL -> "노력치 합계가 ${next.evs.sum() - PokemonEditor.MAX_EV_TOTAL} 초과했습니다."
            invalidPoint != null -> "${STAT_NAMES[invalidPoint]} 미사용 포인트는 0~${PokemonEditor.MAX_EV} 사이로 입력하세요."
            else -> null
        }
        if (error != null) {
            status = error
            statusOk = false
            return
        }
        val edit = d.record.takeIf { it != capture }
        edit?.error()?.let {
            status = it
            statusOk = false
            return
        }
        status = "적용하는 중..."
        statusOk = true
        WagyumonClientNetwork.send(EditorApplyPayload(data.target, selected ?: return, next, edit, d.edits.toMap()))
    }

    // ------------------------------------------------------------------ 그리기·입력

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        LightTheme.split(g, width, height, leftWidth + 9)
        for ((y, w, tint) in optionTiles) {
            val hover = mouseX in rightX - 3 until rightX - 3 + w && mouseY in y until y + 20
            LightTheme.tile(g, rightX - 3, y, w, 20, tint, if (hover) tint else -1)
        }
    }

    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(graphics, mouseX, mouseY, partialTick)
        graphics.drawString(font, com.wagyumon.client.pokedex.DexDraw.bold(data.targetName + " 의 포켓몬"), 8, 8, LightTheme.TEXT, false)

        val s = spec
        if (s != null) {
            val d = draft
            val header = "${EditorOptions.dexNumber(s.species)}${EditorOptions.speciesName(s.species)} §7(${s.form})"
            graphics.drawString(font, font.plainSubstrByWidth(header, (contentW - 16).coerceAtLeast(0)), rightX, 8, LightTheme.TEXT, false)
            val totalPos = evTotalPos
            if (d != null && tab == 0 && totalPos != null) {
                val total = d.evs.sumOf { it.toIntOrNull() ?: 0 }
                val invalid = total > PokemonEditor.MAX_EV_TOTAL || d.evs.any { it.toIntOrNull() !in 0..PokemonEditor.MAX_EV }
                graphics.drawString(font, "노력치 합계 $total / ${PokemonEditor.MAX_EV_TOTAL}", totalPos.first, totalPos.second,
                    if (invalid) LightTheme.BAD else LightTheme.TEXT_DIM, false)
            }
            if (d != null && tab == 0) renderStats(graphics, s, d)
            if (d != null && tab == 1) renderMoves(graphics, d)
            if (d != null && (d.toSpec(s.species) != s || d.record != capture || d.edits.isNotEmpty())) {
                val x = rightX
                graphics.drawString(font, font.plainSubstrByWidth("● 적용하지 않은 변경이 있습니다", (width - 154 - x).coerceAtLeast(0)), x, height - 20, 0xFFE08A1E.toInt(), false)
            }
        }
        sections.forEach { (title, x, y) ->
            LightTheme.accentMark(graphics, x, y - 1, 9)
            graphics.drawString(font, com.wagyumon.client.pokedex.DexDraw.bold(title), x + 5, y, LightTheme.TEXT, false)
            graphics.fill(x + 9 + font.width(com.wagyumon.client.pokedex.DexDraw.bold(title)), y + 4, x + contentW, y + 5, LightTheme.DIVIDER)
        }
        labels.forEach { (text, x, y) ->
            LightTheme.statLabel(graphics, text, x, y)
            graphics.drawString(font, text, x, y, LightTheme.TEXT, false)
        }
        detail.renderBar(graphics)
        graphics.drawString(font, font.plainSubstrByWidth(status, contentW), rightX, height - 40,
            if (statusOk) LightTheme.GOOD else LightTheme.BAD, false)
        if (mouseX >= rightX && mouseY in height - 43..height - 30 && font.width(status) > contentW)
            graphics.renderTooltip(font, font.split(Component.literal(status), width - 28), mouseX, mouseY)
    }

    /** 종족값 / 현재 레벨 실능치 / 50레벨 기준 능력치. 초안의 레벨·개체값·노력치·성격(민트 우선)·폼으로 계산한다. */
    private fun renderStats(g: GuiGraphics, s: PokemonSpec, d: Draft) {
        if (statRows.isEmpty() && statSummaryY == null && statBars.isEmpty()) return
        val base = options?.let { o -> o.formStats.getOrNull(o.forms.indexOf(d.form)) ?: o.formStats.getOrNull(o.forms.indexOf(s.form)) }
        if (base == null || base.size != 6) {
            statSummaryY?.let { g.drawString(font, "이 폼의 종족값 정보가 없습니다 (서버와 모드 버전을 맞춰 주세요).", rightX, it, LightTheme.TEXT_FAINT, false) }
            return
        }
        val nature = (d.mintedNature.ifEmpty { d.nature }).let { id -> ResourceLocation.tryParse(id)?.let { Natures.getNature(it) } }
        val raised = nature?.increasedStat?.let { STATS.indexOf(it) }?.takeIf { it >= 0 }
        val lowered = nature?.decreasedStat?.let { STATS.indexOf(it) }?.takeIf { it >= 0 }
        val ivs = d.ivs.mapIndexed { i, original ->
            val key = "hyper:$i"
            val trained = d.edits[key] ?: extras.firstOrNull { it.key == key }?.value
            trained?.toIntOrNull()?.takeIf { it in 0..31 } ?: original.toIntOrNull() ?: 0
        }
        val evs = d.evs.map { it.toIntOrNull() ?: 0 }
        val level = (d.level.toIntOrNull() ?: 1).coerceIn(1, 100)
        val single = s.species.substringAfter(':') == "shedinja"
        val values = listOf(
            base,
            StatCalc.stats(base, ivs, evs, level, raised, lowered, single),
            StatCalc.stats(base, ivs, evs, 50, raised, lowered, single),
        )
        renderStatBars(g, base, values[1], ivs, evs, raised, lowered, level)
        statRows.forEach { (kind, y) ->
            values[kind].forEachIndexed { i, value ->
                val color = when {
                    kind == 0 || raised == lowered -> LightTheme.TEXT
                    i == raised -> LightTheme.RAISED
                    i == lowered -> LightTheme.LOWERED
                    else -> LightTheme.TEXT
                }
                g.drawString(font, value.toString(), statColumns[i] + 2, y, color, false)
            }
        }
        statSummaryY?.let { y ->
            val effect = if (raised == null || raised == lowered) "무보정"
                else "${STAT_NAMES[raised]}↑ ${lowered?.let { STAT_NAMES[it] } ?: ""}↓"
            val text = "종족값 합계 ${base.sum()} · 실능치는 Lv.$level · 성격 $effect${if (d.mintedNature.isNotEmpty()) " (민트)" else ""}"
            g.drawString(font, font.plainSubstrByWidth(text, contentW), rightX, y, LightTheme.TEXT_DIM, false)
        }
    }

    /** 기술 칸마다 왼쪽에 타입 아이콘, 오른쪽에 분류·위력·명중·PP. */
    private fun renderMoves(g: GuiGraphics, d: Draft) {
        val infoX = fieldX + MoveVisuals.ICON + 4 + movePickerW() + 6
        val room = rightX + contentW - infoX
        moveRows.forEach { (i, y) ->
            val move = MoveVisuals.move(d.moves.getOrElse(i) { "" }) ?: return@forEach
            MoveVisuals.typeIcon(g, move, fieldX, y + 1, small = false)
            if (room > 40) MoveVisuals.drawInfo(g, font, move, infoX, y + 6, room)
        }
    }

    /**
     * 능력치 막대: 종족값(255 기준, 낮으면 빨강 → 초록 → 높으면 하늘색), 오른쪽에 지금 레벨 실능치,
     * 개체값(31, 최대면 금색)·노력치(252) 작은 막대. 성격 보정은 이름 색(↑ 빨강, ↓ 파랑).
     */
    private fun renderStatBars(g: GuiGraphics, base: List<Int>, actual: List<Int>, ivs: List<Int>, evs: List<Int>,
                               raised: Int?, lowered: Int?, level: Int) {
        if (statBars.isEmpty()) return
        val nameW = 36
        val miniW = 34
        val lvW = font.width("Lv.100 999")
        val miniTotal = 2 * (font.width("IV") + 2 + miniW + 6)
        val barX = rightX + nameW
        val barW = (contentW - nameW - 4 - lvW - 6 - miniTotal).coerceAtLeast(40)
        statBars.forEach { (i, y) ->
            val nameColor = when {
                raised == lowered -> LightTheme.TEXT_DIM
                i == raised -> LightTheme.RAISED
                i == lowered -> LightTheme.LOWERED
                else -> LightTheme.TEXT_DIM
            }
            g.drawString(font, STAT_NAMES[i], rightX, y + 1, nameColor, false)
            val value = base.getOrElse(i) { 0 }
            // 도감과 같은 파스텔 막대 (반듯한 직사각형)
            g.fill(barX, y, barX + barW, y + 9, LightTheme.TRACK)
            val filled = (barW * (value.coerceIn(0, 255) / 255f)).toInt()
            g.fill(barX, y, barX + filled, y + 9, LightTheme.STAT_COLORS[i])
            g.drawString(font, value.toString(), barX + 3, y + 1, LightTheme.TEXT, false)
            g.drawString(font, "Lv.$level ${actual.getOrElse(i) { 0 }}", barX + barW + 4, y + 1, LightTheme.TEXT, false)

            var x = barX + barW + 4 + lvW + 6
            fun mini(label: String, v: Int, max: Int, fill: Int) {
                g.drawString(font, label, x, y + 1, LightTheme.TEXT_FAINT, false)
                val bx = x + font.width(label) + 2
                g.fill(bx, y + 2, bx + miniW, y + 7, LightTheme.TRACK)
                g.fill(bx, y + 2, bx + (miniW * v.coerceIn(0, max) / max.toFloat()).toInt(), y + 7, fill)
                x = bx + miniW + 6
            }
            val iv = ivs.getOrElse(i) { 0 }
            mini("IV", iv, 31, if (iv >= 31) 0xFFF2C94C.toInt() else LightTheme.STAT_COLORS[i])
            mini("EV", evs.getOrElse(i) { 0 }, 252, LightTheme.STAT_COLORS[i])
        }
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (mouseX < leftWidth + 10 && scrollY != 0.0) {
            scroll -= scrollY.sign.toInt()
            rebuildWidgets()
            return true
        }
        if (detail.contains(mouseX, mouseY)) {
            if (detail.scroll(scrollY)) rebuildWidgets()
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun isPauseScreen() = false

    private companion object {
        const val LABEL_W = 60
        /** 빈 자리에 새로 넣는 포켓몬의 레벨 (추가한 뒤 능력치 탭에서 바꾼다). */
        const val NEW_LEVEL = 5
        val STAT_NAMES = LightTheme.statNames
        val STATS: List<Stat> = listOf(Stats.HP, Stats.ATTACK, Stats.DEFENCE, Stats.SPECIAL_ATTACK, Stats.SPECIAL_DEFENCE, Stats.SPEED)
    }

    /** 화면에서 고치는 중인 값. 숫자 칸은 입력 중 빈 칸을 허용하려고 문자열로 들고 있다. */
    private class Draft(spec: PokemonSpec, var record: CaptureRecord) {
        val edits = mutableMapOf<String, String>()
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
