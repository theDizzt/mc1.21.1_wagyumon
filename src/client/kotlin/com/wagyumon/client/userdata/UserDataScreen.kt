package com.wagyumon.client.userdata

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.userdata.UserDataApplyPayload
import com.wagyumon.feature.userdata.UserDataDetailPayload
import com.wagyumon.feature.userdata.UserDataFlagOp
import com.wagyumon.feature.userdata.UserDataLimits
import com.wagyumon.feature.userdata.UserDataOpenPayload
import com.wagyumon.feature.userdata.UserDataPlayer
import com.wagyumon.feature.userdata.UserDataSelectPayload
import com.wagyumon.feature.userdata.UserDataStatOp
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.sign

/**
 * 관리자용 유저 데이터 편집 화면 (/wm userdata).
 *
 * 왼쪽: 유저 목록 (접속자 먼저, 이름·닉네임 검색). 오른쪽: 닉네임#태그, 통계/플래그 탭.
 * 고친 값은 화면에만 모아 두었다가 [저장] 때 바뀐 항목만 서버로 보낸다.
 * 서버가 거절하면 입력한 값은 그대로 두고 상태 줄에 이유를 보여 준다.
 */
class UserDataScreen(private var data: UserDataOpenPayload) : Screen(Component.literal("유저 데이터")), com.wagyumon.client.editor.ThemedEditor {
    /** 편집 중인 한 줄. original == null 이면 새로 추가한 항목. */
    private class Row(val key: String, val original: String?, var value: String) {
        var deleted = false
        val changed get() = original == null || deleted || value != original
    }

    private var selected: UUID? = null
    private var detail: UserDataDetailPayload? = null
    private var stats = mutableListOf<Row>()
    private var flags = mutableListOf<Row>()
    private var nickname = ""
    private var tag = ""
    private var journey = ""
    private var flagTab = false
    private var search = ""
    private var keyFilter = ""
    private var newKey = ""
    private var newValue = ""
    private var listScroll = 0
    private var rowScroll = 0
    private var status = "편집할 유저를 고르세요."
    private var statusOk = true
    private var discardTarget: UUID? = null

    /** rebuildWidgets 후 다시 포커스를 줄 입력칸 id (입력할 때마다 목록이 바뀌는 검색칸용). */
    private var focusId: String? = null
    private val visibleRows = ArrayList<Pair<Row, Int>>()

    // ------------------------------------------------------------------ 서버에서 온 데이터

    fun updateList(payload: UserDataOpenPayload) {
        data = payload
        val select = payload.select
        if (select != null && select != selected) select(select, force = true) else rebuildWidgets()
    }

    fun onDetail(payload: UserDataDetailPayload) {
        if (payload.uuid != selected) return
        // 실패했을 때는 관리자가 입력하던 값을 지우지 않는다.
        if (!payload.error || detail == null) load(payload)
        else detail = payload
        status = payload.message.ifEmpty { "불러왔습니다." }
        statusOk = !payload.error
        rebuildWidgets()
    }

    private fun load(payload: UserDataDetailPayload) {
        detail = payload
        stats = payload.stats.sortedBy { it.first }.map { Row(it.first, it.second.toString(), it.second.toString()) }.toMutableList()
        flags = payload.flags.sortedBy { it.first }.map { Row(it.first, it.second, it.second) }.toMutableList()
        nickname = payload.nickname
        tag = if (payload.tag == 0) "" else payload.tag.toString()
        journey = journeyText(payload.journeyStart)
    }

    private fun select(uuid: UUID, force: Boolean = false) {
        if (uuid == selected && !force) return
        if (!force && hasChanges() && discardTarget != uuid) {
            discardTarget = uuid
            status = "저장하지 않은 변경이 있습니다. 한 번 더 누르면 버리고 이동합니다."
            statusOk = false
            return
        }
        discardTarget = null
        selected = uuid
        detail = null
        stats = mutableListOf(); flags = mutableListOf()
        rowScroll = 0
        status = "불러오는 중..."
        statusOk = true
        WagyumonClientNetwork.send(UserDataSelectPayload(uuid))
        rebuildWidgets()
    }

    // ------------------------------------------------------------------ 편집 상태

    private fun rows() = if (flagTab) flags else stats

    private fun nicknameChanged(): Boolean {
        val d = detail ?: return false
        val originalTag = if (d.tag == 0) "" else d.tag.toString()
        return nickname != d.nickname || tag != originalTag
    }

    private fun journeyChanged() = detail?.let { journey.trim() != journeyText(it.journeyStart) } == true
    /** 빈칸 = 0(시작 전), 파싱 실패 = null */
    private fun journeyMillis(): Long? {
        val text = journey.trim()
        if (text.isEmpty()) return 0L
        return runCatching { LocalDateTime.parse(text, EDIT_FORMAT) }
            .recoverCatching { LocalDate.parse(text, DATE_FORMAT).atStartOfDay() }
            .getOrNull()?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
    }

    private fun hasChanges() = detail != null && (nicknameChanged() || journeyChanged() || stats.any { it.changed } || flags.any { it.changed })

    private fun invalid(row: Row) = !flagTab && !row.deleted && row.value.toLongOrNull() == null
    private fun tagInvalid() = tag.isNotEmpty() && tag.toIntOrNull()?.let { it in 1..9999 } != true

    /** 저장할 수 없는 이유 (없으면 null). */
    private fun problem(): String? = when {
        stats.any { !it.deleted && it.value.toLongOrNull() == null } -> "통계 값은 정수여야 합니다."
        tagInvalid() -> "태그는 비우거나(자동) 1~9999 사이 숫자여야 합니다."
        tag.isNotEmpty() && nickname.isEmpty() -> "닉네임 없이 태그만 지정할 수 없습니다."
        journeyChanged() && journeyMillis() == null -> "여행 시작은 yyyy-MM-dd HH:mm 또는 yyyy-MM-dd 형식입니다. 비우면 시작 전."
        else -> null
    }

    private fun save() {
        val d = detail ?: return
        problem()?.let { status = it; statusOk = false; return }
        val statOps = stats.filter { it.changed }.mapNotNull { row ->
            when {
                row.deleted -> row.original?.let { UserDataStatOp(row.key, null) }
                else -> UserDataStatOp(row.key, row.value.toLong())
            }
        }
        val flagOps = flags.filter { it.changed }.mapNotNull { row ->
            when {
                row.deleted -> row.original?.let { UserDataFlagOp(row.key, null) }
                else -> UserDataFlagOp(row.key, row.value)
            }
        }
        if (statOps.size > UserDataLimits.MAX_OPS || flagOps.size > UserDataLimits.MAX_OPS) {
            status = "한 번에 ${UserDataLimits.MAX_OPS}개까지만 저장할 수 있습니다."; statusOk = false; return
        }
        val payload = UserDataApplyPayload(d.uuid, statOps, flagOps,
            if (nicknameChanged()) nickname.trim() else null, tag.toIntOrNull() ?: 0,
            if (journeyChanged()) journeyMillis() else null)
        if (WagyumonClientNetwork.send(payload)) { status = "저장하는 중..."; statusOk = true }
        else { status = "서버에 보낼 수 없습니다."; statusOk = false }
    }

    private fun addRow() {
        val key = newKey.trim()
        val list = rows()
        when {
            detail == null -> return
            key.isEmpty() -> { status = "키를 입력하세요."; statusOk = false }
            list.any { it.key == key && !it.deleted } -> { status = "이미 있는 키입니다. 목록에서 값을 고치세요."; statusOk = false }
            !flagTab && newValue.trim().toLongOrNull() == null -> { status = "통계 값은 정수여야 합니다."; statusOk = false }
            else -> {
                val existing = list.firstOrNull { it.key == key }
                if (existing != null) { existing.deleted = false; existing.value = newValue.trim() }
                else list += Row(key, null, if (flagTab) newValue else newValue.trim())
                list.sortBy { it.key }
                newKey = ""; newValue = ""
                keyFilter = key
                rowScroll = 0
                status = "추가했습니다. 저장을 눌러야 반영됩니다."; statusOk = true
            }
        }
        rebuildWidgets()
    }

    // ------------------------------------------------------------------ 화면 구성

    private val leftWidth = 150
    private val rightX get() = leftWidth + 14
    private val rightWidth get() = width - rightX - 8
    private val listTop = 44
    private val rowHeight = 20
    private val listRows get() = ((height - listTop - 8) / rowHeight).coerceAtLeast(1)
    private val entryTop = 98
    private val entryHeight = 22
    private val entryRows get() = ((height - 90 - entryTop) / entryHeight).coerceAtLeast(1)

    private fun players(): List<UserDataPlayer> {
        val q = search.trim().lowercase()
        if (q.isEmpty()) return data.players
        return data.players.filter { q in it.name.lowercase() || q in it.nickname.lowercase() || it.uuid.toString().startsWith(q) }
    }

    private fun filteredRows(): List<Row> {
        val q = keyFilter.trim().lowercase()
        return rows().filter { q.isEmpty() || q in it.key.lowercase() || q in it.value.lowercase() }
    }

    override fun init() {
        visibleRows.clear()
        initList()
        initDetail()
        focusId = null
    }

    private fun box(id: String, x: Int, y: Int, w: Int, value: String, max: Int, hint: String, onChange: (String) -> Unit): EditBox {
        val box = EditBox(font, x, y, w, 18, Component.literal(hint))
        box.setMaxLength(max)
        box.value = value
        box.setHint(Component.literal("§7$hint"))
        box.setResponder(onChange)
        addRenderableWidget(box)
        if (focusId == id) { setFocused(box); box.isFocused = true }
        return box
    }

    private fun initList() {
        val x = 6
        box("search", x, 22, leftWidth, search, 64, "이름·닉네임 검색") { search = it; listScroll = 0; focusId = "search"; rebuildWidgets() }
        val list = players()
        listScroll = listScroll.coerceIn(0, (list.size - listRows).coerceAtLeast(0))
        list.drop(listScroll).take(listRows).forEachIndexed { i, p ->
            val dot = if (p.online) "§a● " else "§8● "
            val mark = if (p.uuid == selected) "§e" else ""
            val label = mark + dot + (if (p.uuid == selected) "§e" else "§f") + (p.nickname.ifEmpty { p.name.ifEmpty { p.uuid.toString().take(8) } })
            val button = Button.builder(Component.literal(font.plainSubstrByWidth(label, leftWidth - 8))) { select(p.uuid) }
                .bounds(x, listTop + i * rowHeight, leftWidth, rowHeight - 2).build()
            val tip = buildString {
                append(p.name.ifEmpty { "(이름 기록 없음)" })
                if (p.nickname.isNotEmpty()) append("\n닉네임: ").append(p.nickname)
                append("\n").append(if (p.online) "접속 중" else "최근 접속: " + time(p.lastSeen))
                append("\n").append(p.uuid)
            }
            button.setTooltip(Tooltip.create(Component.literal(tip)))
            addRenderableWidget(button)
        }
    }

    private fun initDetail() {
        val d = detail ?: return
        val x = rightX
        val editable = !d.readOnly

        box("nickname", x + 40, 40, 140, nickname, 32, "없음") { nickname = it }.active = editable
        val tagBox = box("tag", x + 196, 40, 48, tag, 4, "자동") { tag = it }
        tagBox.setFilter { it.all(Char::isDigit) }
        tagBox.active = editable
        box("journey", x + 306, 40, 104, journey, 16, "시작 전") { journey = it }.active = editable

        addRenderableWidget(Button.builder(Component.literal((if (!flagTab) "§e" else "") + "통계 (${stats.count { !it.deleted }})")) {
            flagTab = false; rowScroll = 0; rebuildWidgets()
        }.bounds(x, 66, 80, 20).build())
        addRenderableWidget(Button.builder(Component.literal((if (flagTab) "§e" else "") + "플래그 (${flags.count { !it.deleted }})")) {
            flagTab = true; rowScroll = 0; rebuildWidgets()
        }.bounds(x + 84, 66, 90, 20).build())
        box("filter", x + 180, 67, (rightWidth - 180).coerceIn(60, 200), keyFilter, 128, "키·값 검색") {
            keyFilter = it; rowScroll = 0; focusId = "filter"; rebuildWidgets()
        }

        // 항목 목록: 키 | 값 입력칸 | 삭제/되살리기
        val keyWidth = (rightWidth * 0.42).toInt().coerceIn(90, 240)
        val valueX = x + keyWidth + 6
        val valueWidth = (rightWidth - keyWidth - 6 - 26).coerceAtLeast(60)
        val list = filteredRows()
        rowScroll = rowScroll.coerceIn(0, (list.size - entryRows).coerceAtLeast(0))
        list.drop(rowScroll).take(entryRows).forEachIndexed { i, row ->
            val y = entryTop + i * entryHeight
            visibleRows += row to y
            val input = box("row:${row.key}", valueX, y, valueWidth, row.value,
                if (flagTab) UserDataLimits.VALUE else 20, if (flagTab) "값" else "0") { row.value = it }
            input.active = editable && !row.deleted
            input.setTextColor(if (invalid(row)) 0xFF6666 else 0xE0E0E0)
            input.setResponder { row.value = it; input.setTextColor(if (invalid(row)) 0xFF6666 else 0xE0E0E0) }
            val toggle = Button.builder(Component.literal(if (row.deleted) "↺" else "✕")) {
                if (row.original == null) rows().remove(row) else row.deleted = !row.deleted
                rebuildWidgets()
            }.bounds(valueX + valueWidth + 4, y - 1, 20, 20).build()
            toggle.setTooltip(Tooltip.create(Component.literal(if (row.deleted) "삭제 취소" else "삭제")))
            toggle.active = editable
            addRenderableWidget(toggle)
        }

        // 새 항목
        val addY = height - 72
        box("newKey", x, addY, keyWidth, newKey, UserDataLimits.KEY, "새 키 (영문·숫자·_.:/-)") { newKey = it }.active = editable
        box("newValue", valueX, addY, valueWidth - 26, newValue, if (flagTab) UserDataLimits.VALUE else 20, "값") { newValue = it }.active = editable
        addRenderableWidget(Button.builder(Component.literal("추가")) { addRow() }
            .bounds(valueX + valueWidth - 22, addY - 1, 46, 20).build()).active = editable

        val buttonY = height - 26
        addRenderableWidget(Button.builder(Component.literal("저장")) { save() }
            .bounds(x, buttonY, 70, 20).build()).active = editable
        addRenderableWidget(Button.builder(Component.literal("되돌리기")) {
            discardTarget = null
            selected?.let { select(it, force = true) }
        }.bounds(x + 74, buttonY, 70, 20).build())
        addRenderableWidget(Button.builder(Component.literal("닫기")) { onClose() }
            .bounds(x + 148, buttonY, 70, 20).build())
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        com.wagyumon.client.editor.EditorTheme.screen(g, width, height)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawString(font, "§l유저 데이터§r §7(${data.players.size}명)", 8, 8, 0xFFFFFF)
        g.fill(leftWidth + 9, 20, leftWidth + 10, height - 6, 0x40FFFFFF)
        val x = rightX
        val d = detail
        if (d == null) {
            if (selected != null) g.drawString(font, "§7불러오는 중...", x, 8, 0xFFFFFF)
            else g.drawString(font, "§7왼쪽에서 유저를 고르세요.", x, 8, 0xFFFFFF)
            drawStatus(g)
            return
        }
        val state = if (d.online) "§a접속 중" else "§7오프라인"
        val title = "§l${d.name.ifEmpty { "(이름 기록 없음)" }}§r  $state" + if (d.readOnly) "  §c읽기 전용" else ""
        g.drawString(font, font.plainSubstrByWidth(title, rightWidth), x, 8, 0xFFFFFF)
        g.drawString(font, font.plainSubstrByWidth("§7${d.uuid} · 첫 접속 ${time(d.firstJoin)} · 여행 시작 ${time(d.journeyStart)} · 최근 ${time(d.lastSeen)}", rightWidth), x, 22, 0xFFFFFF)
        g.drawString(font, (if (nickname != d.nickname) "§6" else "§f") + "닉네임", x, 45, 0xFFFFFF)
        g.drawString(font, "#", x + 186, 45, 0xA0A0A0)
        g.drawString(font, (if (tagInvalid()) "§c" else "§7") + "(빈칸=자동)", x + 248, 38, 0xFFFFFF)
        g.drawString(font, (if (journeyChanged()) "§6" else "§f") + "여행 시작", x + 252, 49, 0xFFFFFF)

        val keyWidth = (rightWidth * 0.42).toInt().coerceIn(90, 240)
        visibleRows.forEach { (row, y) ->
            val color = when {
                row.deleted -> "§c§m"
                row.original == null -> "§a"
                row.changed -> "§6"
                else -> "§f"
            }
            val label = statLabel(row.key)?.let { "${row.key} §7$it" } ?: row.key
            g.drawString(font, font.plainSubstrByWidth(color + label, keyWidth), x, y + 5, 0xFFFFFF)
        }
        val total = filteredRows().size
        if (total == 0) g.drawString(font, "§7(항목 없음)", x, entryTop + 5, 0xFFFFFF)
        else if (total > entryRows) {
            val end = (rowScroll + entryRows).coerceAtMost(total)
            g.drawString(font, "§7${rowScroll + 1}–$end / $total (휠로 스크롤)", x, height - 86, 0xFFFFFF)
        }
        if (!flagTab && keyFilter.isEmpty()) {
            stats.firstOrNull { it.key == "play_seconds" && !it.deleted }?.value?.toLongOrNull()?.let { s ->
                g.drawString(font, "§7플레이 시간 = ${s / 3600}시간 ${s % 3600 / 60}분", x + 230, height - 20, 0xFFFFFF)
            }
        }
        if (hasChanges()) g.drawString(font, "§6● 저장하지 않은 변경이 있습니다", x, height - 51, 0xFFFFFF)
        drawStatus(g)
    }

    private fun drawStatus(g: GuiGraphics) {
        val text = (if (statusOk) "§a" else "§c") + status
        g.drawString(font, font.plainSubstrByWidth(text, rightWidth), rightX, height - 40, 0xFFFFFF)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        if (mouseX < leftWidth + 10) listScroll -= scrollY.sign.toInt()
        else if (mouseY >= entryTop && mouseY < entryTop + entryRows * entryHeight) rowScroll -= scrollY.sign.toInt() * 3
        else return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        rebuildWidgets()
        return true
    }

    override fun isPauseScreen() = false

    companion object {
        private val FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())
        private fun time(millis: Long) = if (millis <= 0) "-" else FORMAT.format(Instant.ofEpochMilli(millis))
        private val EDIT_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        private fun journeyText(millis: Long) = if (millis <= 0) "" else FORMAT.format(Instant.ofEpochMilli(millis))

        private val STAT_LABELS = mapOf(
            "captures" to "포획", "shiny_captures" to "이로치 포획", "battles_won" to "배틀 승리",
            "wild_battles_won" to "야생 승리", "pvp_battles_won" to "PvP 승리", "trainer_battles_won" to "트레이너 승리",
            "battles_lost" to "배틀 패배", "evolutions" to "진화", "play_seconds" to "플레이 시간(초)",
        )
        private fun statLabel(key: String) = STAT_LABELS[key]
    }
}

object UserDataClient {
    private var screen: UserDataScreen? = null

    fun register() {
        WagyumonClientNetwork.receive(UserDataOpenPayload.TYPE) { payload, client ->
            val existing = screen
            if (existing != null && client.screen === existing) existing.updateList(payload)
            else {
                val created = UserDataScreen(payload)
                screen = created
                client.setScreen(created)
                payload.select?.let { created.updateList(payload) }
            }
        }
        WagyumonClientNetwork.receive(UserDataDetailPayload.TYPE) { payload, client ->
            screen?.takeIf { client.screen === it }?.onDetail(payload)
        }
    }
}
