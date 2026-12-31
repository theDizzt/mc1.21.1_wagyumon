package com.wagyumon.client.species

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.api.types.ElementalTypes
import com.wagyumon.client.editor.LightTheme
import com.wagyumon.client.editor.EditorOptions
import com.wagyumon.client.editor.Option
import com.wagyumon.client.editor.OptionPickerScreen
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.species.LevelMove
import com.wagyumon.feature.species.SpeciesData
import com.wagyumon.feature.species.SpeciesDeletePayload
import com.wagyumon.feature.species.SpeciesDetailPayload
import com.wagyumon.feature.species.SpeciesOpenPayload
import com.wagyumon.feature.species.SpeciesReloadPayload
import com.wagyumon.feature.species.SpeciesRequestPayload
import com.wagyumon.feature.species.SpeciesSavePayload
import com.wagyumon.feature.species.SpeciesStatus
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import kotlin.math.sign

/**
 * 관리자용 종 데이터 편집 화면. 여기서 바꾼 값은 그 종 전체(모든 플레이어의 모든 개체)에 적용된다.
 *
 * 왼쪽: 종 목록 (검색, 수정된 종만 보기). 오른쪽: [기본] 타입·종족값·특성, [기술] 배우는 기술.
 * 원래 값(Cobblemon·애드온)과 다른 값은 빨간색으로 보인다. [저장] 은 파일에만 쓰고, [반영] 을 눌러야 서버에 적용된다.
 */
class SpeciesEditorScreen(open: SpeciesOpenPayload) : Screen(Component.literal("종 데이터 편집")), com.wagyumon.client.editor.WidgetEditor {
    private var status: SpeciesStatus = open.status
    private var selected: String? = open.focus.ifEmpty { null }
    private var live: SpeciesData? = null
    private var original: SpeciesData? = null
    private var saved: SpeciesData? = null
    private var draft: Draft? = null
    private var tab = 0
    private var moveCategory = 0
    private var listScroll = 0
    private var moveScroll = 0
    private var onlyEdited = false
    private var message = "편집할 포켓몬을 고르세요."
    private var messageOk = true
    private var newMoveLevel = "1"

    private val labels = ArrayList<Triple<String, Int, Int>>()
    private var search: EditBox? = null
    private var searchText = ""

    /** (id, 표시 이름) 회화도감 A → B 번호 순 (A 흰색, B 노란색). 두 도감에 없는 종은 조회되지 않는다. */
    private val allSpecies: List<Pair<String, String>> by lazy {
        com.wagyumon.client.editor.EditorOptions.species().map { it.id to it.label }
    }

    init {
        selected?.let { WagyumonClientNetwork.send(SpeciesRequestPayload(it)) }
    }

    // ------------------------------------------------------------------ 서버에서 온 데이터

    fun updateStatus(payload: SpeciesOpenPayload) {
        status = payload.status
        if (payload.focus.isNotEmpty() && payload.focus != selected) select(payload.focus) else rebuildWidgets()
    }

    fun onDetail(payload: SpeciesDetailPayload) {
        status = payload.status
        if (payload.species != selected) {
            rebuildWidgets()
            return
        }
        live = payload.live
        original = payload.original
        saved = payload.saved
        // 저장 실패면 입력하던 값을 지우지 않는다.
        if (payload.success || draft == null) draft = (payload.saved ?: payload.original)?.let(::Draft)
        message = payload.message.ifEmpty { "불러왔습니다." }
        messageOk = payload.success
        rebuildWidgets()
    }

    private fun select(id: String) {
        selected = id
        live = null
        original = null
        saved = null
        draft = null
        moveScroll = 0
        message = "불러오는 중..."
        messageOk = true
        WagyumonClientNetwork.send(SpeciesRequestPayload(id))
        rebuildWidgets()
    }

    // ------------------------------------------------------------------ 화면 구성

    private val leftWidth = 150
    private val rightX get() = leftWidth + 14
    private val rightWidth get() = width - rightX - 6
    private val listTop = 66
    private val rowHeight = 16
    private val visibleRows get() = ((height - listTop - 6) / rowHeight).coerceAtLeast(1)

    private fun filtered(): List<Pair<String, String>> {
        val query = searchText.trim().lowercase()
        return allSpecies.filter { (id, label) ->
            (!onlyEdited || id in status.overridden || id in status.pending) &&
                (query.isEmpty() || label.lowercase().contains(query) || id.contains(query))
        }
    }

    override fun init() {
        labels.clear()
        initList()
        initDetail()
    }

    private fun initList() {
        val x = 6
        val box = EditBox(font, x, 22, leftWidth, 18, Component.empty())
        box.setHint(Component.literal("§7이름·번호 검색"))
        box.value = searchText
        box.setResponder {
            if (it != searchText) {
                searchText = it
                listScroll = 0
                rebuildWidgets()
                search?.let { s -> setFocused(s); s.isFocused = true }
            }
        }
        search = box
        addRenderableWidget(box)
        addRenderableWidget(Button.builder(Component.literal(if (onlyEdited) "§e수정된 종만 (${status.overridden.union(status.pending).size})" else "수정된 종만 보기")) {
            onlyEdited = !onlyEdited
            listScroll = 0
            rebuildWidgets()
        }.bounds(x, 43, leftWidth, 18).build())

        val list = filtered()
        listScroll = listScroll.coerceIn(0, (list.size - visibleRows).coerceAtLeast(0))
        list.drop(listScroll).take(visibleRows).forEachIndexed { i, (id, label) ->
            val mark = when {
                id in status.pending -> "§6◐ "
                id in status.overridden -> "§c● "
                else -> ""
            }
            val text = (if (id == selected) "§e" else "") + mark + label
            val button = Button.builder(Component.literal(text)) { select(id) }
                .bounds(x, listTop + i * rowHeight, leftWidth, rowHeight - 1).build()
            button.setTooltip(Tooltip.create(Component.literal(id + when {
                id in status.pending -> "\n§6저장했지만 아직 반영하지 않음"
                id in status.overridden -> "\n§c서버 전용 값 적용 중"
                else -> ""
            })))
            addRenderableWidget(button)
        }
        if (list.isEmpty()) labels += Triple("§7(없음)", x + 4, listTop + 4)
    }

    private fun initDetail() {
        val x = rightX
        val bottom = height - 26
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 3) { onClose() })
        addRenderableWidget(Button.builder(Component.literal("§6반영")) { reload() }
            .tooltip(Tooltip.create(Component.literal("저장한 종 스펙을 서버에 적용하고 접속 중인 플레이어의 도감을 즉시 갱신합니다.")))
            .bounds(width - 110, bottom, 50, 20).build())
        val d = draft ?: return
        val base = original ?: return

        listOf("기본 (타입·종족값·특성)", "배우는 기술").forEachIndexed { i, name ->
            addRenderableWidget(Button.builder(Component.literal(if (i == tab) "§e$name" else name)) {
                tab = i
                rebuildWidgets()
            }.bounds(x + i * 132, 22, 130, 20).build())
        }
        if (tab == 0) initBasicTab(d, base, x, 52) else initMovesTab(d, base, x, 48)

        addRenderableWidget(Button.builder(Component.literal("저장")) { save() }
            .tooltip(Tooltip.create(Component.literal("파일에 저장합니다. [반영]을 눌러야 서버에 적용됩니다.")))
            .bounds(width - 56, bottom, 50, 20).build())
        addRenderableWidget(Button.builder(Component.literal("되돌리기")) {
            draft = (saved ?: original)?.let(::Draft)
            message = "저장된 값으로 되돌렸습니다."
            messageOk = true
            rebuildWidgets()
        }.tooltip(Tooltip.create(Component.literal("저장하지 않은 입력을 버립니다.")))
            .bounds(width - 174, bottom, 60, 20).build())
        addRenderableWidget(Button.builder(Component.literal("§c원래대로")) {
            selected?.let { WagyumonClientNetwork.send(SpeciesDeletePayload(it)) }
        }.tooltip(Tooltip.create(Component.literal("이 종의 서버 전용 수정을 모두 지웁니다 (Cobblemon·애드온 값으로).")))
            .bounds(width - 238, bottom, 60, 20).build())
    }

    // --- 기본 탭
    private fun initBasicTab(d: Draft, base: SpeciesData, x: Int, top: Int) {
        val labelW = 62
        var y = top
        val types = ElementalTypes.all().map { Option(it.name, it.displayName.string) }
        label(red(d.primaryType != base.primaryType || d.secondaryType != base.secondaryType) + "타입", x, y)
        picker(x + labelW, y, 80, typeName(d.primaryType)) { open("타입 1", types, d.primaryType) { d.primaryType = it } }
        picker(x + labelW + 84, y, 80, typeName(d.secondaryType)) {
            open("타입 2", listOf(EditorOptions.NONE) + types, d.secondaryType) { d.secondaryType = it }
        }
        y += 28

        val statNames = LightTheme.statNames
        val boxW = 34
        statNames.forEachIndexed { i, name -> label(name, x + labelW + i * (boxW + 4) + 2, y) }
        y += 12
        label(red(d.stats.map { it.toIntOrNull() } != base.baseStats) + "종족값", x, y)
        statNames.indices.forEach { i ->
            val box = numberBox(x + labelW + i * (boxW + 4), y, boxW, d.stats[i], statNames[i]) { d.stats[i] = it }
            if (d.stats[i].toIntOrNull() != base.baseStats.getOrNull(i)) {
                box.setTextColor(0xFF5555)
                box.setTooltip(Tooltip.create(Component.literal("원래 값: ${base.baseStats.getOrNull(i)}")))
            }
        }
        statTotalY = y + 22
        y += 40

        val abilities = EditorOptions.abilities()
        fun abilityRow(title: String, value: String, originalValue: String, optional: Boolean, set: (String) -> Unit) {
            label(red(value != originalValue) + title, x, y)
            val shown = if (value.isEmpty()) "없음" else EditorOptions.abilityName(value)
            val button = Button.builder(Component.literal(shown)) {
                open(title, (if (optional) listOf(EditorOptions.NONE) else emptyList()) + abilities, value) { set(it) }
            }.bounds(x + labelW, y - 4, 180, 20).build()
            if (value != originalValue) {
                button.setTooltip(Tooltip.create(Component.literal("원래: " + if (originalValue.isEmpty()) "없음" else EditorOptions.abilityName(originalValue))))
            }
            addRenderableWidget(button)
            y += 24
        }
        abilityRow("특성 1", d.ability1, base.abilities.getOrElse(0) { "" }, false) { d.ability1 = it }
        abilityRow("특성 2", d.ability2, base.abilities.getOrElse(1) { "" }, true) { d.ability2 = it }
        abilityRow("숨겨진 특성", d.hidden, base.hiddenAbilities.firstOrNull() ?: "", true) { d.hidden = it }
    }

    private var statTotalY = -1

    // --- 기술 탭
    private val categories = listOf("레벨업", "기술머신", "알", "가르침", "레거시")

    private fun initMovesTab(d: Draft, base: SpeciesData, x: Int, top: Int) {
        categories.forEachIndexed { i, name ->
            val count = d.category(i).size
            addRenderableWidget(Button.builder(Component.literal((if (i == moveCategory) "§e" else "") + "$name $count")) {
                moveCategory = i
                moveScroll = 0
                rebuildWidgets()
            }.bounds(x + i * 66, top, 64, 18).build())
        }

        // 추가 줄
        var y = top + 24
        if (moveCategory == 0) {
            label("레벨", x, y)
            numberBox(x + 28, y, 30, newMoveLevel) { newMoveLevel = it }
        }
        val addX = if (moveCategory == 0) x + 62 else x
        addRenderableWidget(Button.builder(Component.literal("+ 기술 추가")) {
            val level = newMoveLevel.toIntOrNull()
            if (moveCategory == 0 && level == null) {
                message = "레벨을 입력하세요."
                messageOk = false
                rebuildWidgets()
                return@builder
            }
            open("${categories[moveCategory]} 기술 추가", EditorOptions.moves(), "") { move ->
                if (move.isNotEmpty()) d.add(moveCategory, move, level ?: 0)
            }
        }.bounds(addX, y - 4, 90, 18).build())
        y += 20

        // 목록: 지금 값 + (원래 있었는데 지운 기술)
        val current = d.rows(moveCategory)
        val originalRows = Draft(base).rows(moveCategory)
        val removed = originalRows.filter { it !in current }
        val rows = current.map { it to true } + removed.map { it to false }
        val visible = ((height - 44 - y) / 18).coerceAtLeast(1)
        moveScroll = moveScroll.coerceIn(0, (rows.size - visible).coerceAtLeast(0))
        movesTop = y
        rows.drop(moveScroll).take(visible).forEachIndexed { i, (row, present) ->
            val rowY = y + i * 18
            val name = EditorOptions.moveName(row.move)
            val levelText = if (moveCategory == 0) "Lv.${row.level} " else ""
            val text = when {
                !present -> "§c§m$levelText$name§r §7(지움)"
                row !in originalRows -> "§a+ $levelText$name"
                else -> "$levelText$name"
            }
            labels += Triple(text, x + 4, rowY + 4)
            val action = if (present) "삭제" else "복구"
            addRenderableWidget(Button.builder(Component.literal(action)) {
                if (present) d.remove(moveCategory, row) else d.add(moveCategory, row.move, row.level)
                rebuildWidgets()
            }.bounds(x + 230, rowY, 40, 16).build())
        }
        if (rows.isEmpty()) labels += Triple("§7(없음)", x + 4, y + 4)
    }

    private var movesTop = -1

    // ------------------------------------------------------------------ 도우미

    private fun red(changed: Boolean) = if (changed) "§c" else ""

    private fun typeName(id: String): String =
        if (id.isEmpty()) "없음" else ElementalTypes.get(id)?.displayName?.string ?: id

    private fun label(text: String, x: Int, y: Int) {
        labels += Triple(text, x, y + 4)
    }

    private fun picker(x: Int, y: Int, w: Int, text: String, onPress: () -> Unit) {
        addRenderableWidget(Button.builder(Component.literal(text)) { onPress() }.bounds(x, y - 4, w, 20).build())
    }

    private fun numberBox(x: Int, y: Int, w: Int, value: String, stat: String = "", onChange: (String) -> Unit): EditBox {
        val box = EditBox(font, x, y - 3, w, 18, Component.literal(stat))
        box.setMaxLength(4)
        box.setFilter { it.all(Char::isDigit) }
        box.value = value
        box.setResponder(onChange)
        addRenderableWidget(box)
        return box
    }

    private fun open(title: String, all: List<Option>, current: String, onPick: (String) -> Unit) {
        minecraft!!.setScreen(OptionPickerScreen(this, Component.literal(title), all, current, onPick = onPick))
    }

    private fun save() {
        val id = selected ?: return
        val data = draft?.toData()
        if (data == null) {
            message = "종족값 칸이 비어 있거나 올바르지 않습니다."
            messageOk = false
            return
        }
        message = "저장하는 중..."
        messageOk = true
        WagyumonClientNetwork.send(SpeciesSavePayload(id, data))
    }

    private fun reload() {
        val unsaved = draft?.toData()?.let { d -> (saved ?: original)?.let { !it.sameAs(d) } } ?: false
        message = if (unsaved) "반영하는 중... (저장하지 않은 입력은 반영되지 않습니다)" else "반영하는 중..."
        messageOk = true
        WagyumonClientNetwork.send(SpeciesReloadPayload(selected ?: ""))
    }

    // ------------------------------------------------------------------ 그리기·입력

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        com.wagyumon.client.editor.EditorTheme.split(g, width, height, leftWidth + 9)
    }

    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(graphics, mouseX, mouseY, partialTick)
        graphics.drawString(font, "§l종 데이터 편집§r §7(그 종 전체에 적용)", 8, 8, 0xFFFFFF)
        val id = selected
        if (id != null) {
            val state = when {
                id in status.pending -> "  §6◐ 저장됨, 반영 대기"
                id in status.overridden -> "  §c● 서버 전용 값 적용 중"
                else -> "  §7원래 값"
            }
            graphics.drawString(font, EditorOptions.speciesName(id) + state, rightX, 8, 0xFFFFFF)
        }
        val d = draft
        val base = original
        if (d != null && base != null && tab == 0 && statTotalY >= 0) {
            val total = d.stats.sumOf { it.toIntOrNull() ?: 0 }
            val originalTotal = base.baseStats.sum()
            val color = if (total != originalTotal) "§c" else "§7"
            graphics.drawString(font, "${color}합계 $total §7(원래 $originalTotal)", rightX + 62, statTotalY, 0xFFFFFF)
        }
        labels.forEach { (text, x, y) ->
            LightTheme.statLabel(graphics, text, x, y)
            graphics.drawString(font, text, x, y, LightTheme.TEXT, false)
        }
        if (d != null) {
            val current = d.toData()
            val reference = saved ?: original
            if (current == null || (reference != null && !reference.sameAs(current))) {
                graphics.drawString(font, font.plainSubstrByWidth("§6● 저장하지 않은 변경", (width - 242 - rightX).coerceAtLeast(0)), rightX, height - 20, 0xFFFFFF)
            }
        }
        graphics.drawString(font, (if (messageOk) "§a" else "§c") + message, rightX, height - 40, 0xFFFFFF)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        val step = scrollY.sign.toInt() * 3
        if (mouseX < leftWidth + 10) {
            listScroll = (listScroll - step).coerceAtLeast(0)
            rebuildWidgets()
            return true
        }
        if (tab == 1 && movesTop >= 0 && mouseY >= movesTop) {
            moveScroll = (moveScroll - step).coerceAtLeast(0)
            rebuildWidgets()
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun isPauseScreen() = false

    /** 화면에서 고치는 중인 값. */
    private class Draft(data: SpeciesData) {
        var primaryType = data.primaryType
        var secondaryType = data.secondaryType
        val stats = data.baseStats.map { it.toString() }.toTypedArray()
        var ability1 = data.abilities.getOrElse(0) { "" }
        var ability2 = data.abilities.getOrElse(1) { "" }
        var hidden = data.hiddenAbilities.firstOrNull() ?: ""
        private val extraAbilities = data.abilities.drop(2)
        private val extraHidden = data.hiddenAbilities.drop(1)
        val levelUp = data.levelUp.toMutableList()
        private val lists = listOf(data.tm, data.egg, data.tutor, data.legacy).map { it.toMutableList() }
        private val other = data.other

        fun category(i: Int): List<Any> = if (i == 0) levelUp else lists[i - 1]

        /** 목록 줄 (레벨업이 아니면 level = 0). */
        fun rows(i: Int): List<LevelMove> =
            if (i == 0) levelUp.sortedWith(compareBy({ it.level }, { it.move }))
            else lists[i - 1].sortedBy { EditorOptions.moveName(it) }.map { LevelMove(0, it) }

        fun add(i: Int, move: String, level: Int) {
            if (i == 0) {
                val row = LevelMove(level, move)
                if (row !in levelUp) levelUp += row
            } else if (move !in lists[i - 1]) {
                lists[i - 1] += move
            }
        }

        fun remove(i: Int, row: LevelMove) {
            if (i == 0) levelUp.remove(row) else lists[i - 1].remove(row.move)
        }

        fun toData(): SpeciesData? {
            val statValues = stats.map { it.toIntOrNull() ?: return null }
            return SpeciesData(
                primaryType = primaryType,
                secondaryType = secondaryType,
                baseStats = statValues,
                abilities = listOf(ability1, ability2).filter { it.isNotEmpty() } + extraAbilities,
                hiddenAbilities = listOfNotNull(hidden.ifEmpty { null }) + extraHidden,
                levelUp = levelUp.toList(),
                tm = lists[0].toList(),
                egg = lists[1].toList(),
                tutor = lists[2].toList(),
                legacy = lists[3].toList(),
                other = other,
            )
        }
    }
}
