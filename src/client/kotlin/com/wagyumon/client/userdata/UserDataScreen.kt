package com.wagyumon.client.userdata

import com.wagyumon.client.editor.EditorScroll
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.userdata.UserDataApplyPayload
import com.wagyumon.feature.userdata.UserDataDetailPayload
import com.wagyumon.feature.userdata.UserDataFlagOp
import com.wagyumon.feature.card.CardRole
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

/**
 * 관리자용 유저 데이터 편집 화면 (/wm userdata).
 *
 * 왼쪽: 유저 목록 (접속자 먼저, 이름·닉네임 검색). 오른쪽: 닉네임#태그, 통계/플래그 탭.
 * 고친 값은 화면에만 모아 두었다가 [저장] 때 바뀐 항목만 서버로 보낸다.
 * 서버가 거절하면 입력한 값은 그대로 두고 상태 줄에 이유를 보여 준다.
 */
class UserDataScreen(private var data: UserDataOpenPayload) : Screen(Component.literal("유저 데이터")), com.wagyumon.client.editor.WidgetEditor {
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
    private var money = ""
    private var flagTab = false
    private var search = ""
    private var keyFilter = ""
    private var newKey = ""
    private var newValue = ""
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
        money = payload.money.toString()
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
        content.reset()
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

    private fun moneyChanged() = detail?.let { money.trim() != it.money.toString() } == true
    private fun moneyValue(): Long? = com.wagyumon.feature.economy.MoneyRules.parse(money)

    // 트레이너 카드 심볼 (플래그 card.role): 없음 → 개발자 → 기여자 순서로 바꾼다.
    private fun roleRow() = flags.firstOrNull { it.key == CardRole.KEY }
    private fun role() = roleRow()?.takeUnless { it.deleted }?.value.orEmpty()
    private fun roleChanged() = roleRow()?.changed == true
    private fun cycleRole() {
        val next = CardRole.next(role())
        val row = roleRow()
        when {
            row == null -> if (next.isNotEmpty()) flags.add(Row(CardRole.KEY, null, next))
            next.isEmpty() -> if (row.original == null) flags.remove(row) else row.deleted = true
            else -> { row.deleted = false; row.value = next }
        }
    }

    private fun hasChanges() = detail != null && (nicknameChanged() || journeyChanged() || moneyChanged() || stats.any { it.changed } || flags.any { it.changed })

    private fun invalid(row: Row) = !flagTab && !row.deleted && row.value.toLongOrNull() == null
    private fun tagInvalid() = tag.isNotEmpty() && tag.toIntOrNull()?.let { it in 1..9999 } != true

    /** 저장할 수 없는 이유 (없으면 null). */
    private fun problem(): String? = when {
        stats.any { !it.deleted && it.value.toLongOrNull() == null } -> "통계 값은 정수여야 합니다."
        tagInvalid() -> "태그는 비우거나(자동) 1~9999 사이 숫자여야 합니다."
        tag.isNotEmpty() && nickname.isEmpty() -> "닉네임 없이 태그만 지정할 수 없습니다."
        moneyChanged() && moneyValue() == null -> "포켓달러는 0~999,999,999 사이 숫자입니다."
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
            if (journeyChanged()) journeyMillis() else null,
            if (moneyChanged()) moneyValue() else null, d.money)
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
                status = "추가했습니다. 저장을 눌러야 반영됩니다."; statusOk = true
            }
        }
        rebuildWidgets()
    }

    // ------------------------------------------------------------------ 화면 구성
    // 위치는 모두 창 크기에서 계산한다. 오른쪽 내용은 한 열로 쌓고 넘치면 스크롤한다 (작은 창·큰 GUI 배율에서도 화면 안).

    private val leftWidth get() = (width / 3).coerceIn(90, 150)
    private val rightX get() = leftWidth + 14
    /** 오른쪽 내용 너비 (스크롤 막대 자리 제외). */
    private val rightWidth get() = (width - rightX - 14).coerceAtLeast(80)
    private val contentTop = 36
    private val footerTop get() = height - 50
    private val labelWidth = 56
    private val list = EditorScroll()
    private val content = EditorScroll()

    /** 입력칸 옆 글자. 입력할 때마다 색이 바뀌므로 그릴 때 계산한다. */
    private class Label(val x: Int, val y: Int, val width: Int, val text: () -> String)
    private val labels = ArrayList<Label>()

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
        labels.clear()
        initList()
        initDetail()
        initFooter()
        // 내용이 줄어 스크롤 위치가 끝을 넘었으면 한 번 더 배치한다 (포커스 정보는 그때까지 유지).
        val clamped = list.finish() or content.finish()
        if (clamped) rebuildWidgets() else focusId = null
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

    private fun button(text: String, x: Int, y: Int, w: Int, tip: String? = null, active: Boolean = true, action: () -> Unit): Button {
        val b = Button.builder(Component.literal(font.plainSubstrByWidth(text, w - 6))) { action() }.bounds(x, y, w, 20).build()
        if (tip != null) b.setTooltip(Tooltip.create(Component.literal(tip)))
        else if (font.width(text) > w - 6) b.setTooltip(Tooltip.create(Component.literal(text)))
        b.active = active
        return addRenderableWidget(b)
    }

    private fun initList() {
        val x = 6
        box("search", x, 22, leftWidth, search, 64, "이름·닉네임 검색") { search = it; list.reset(); focusId = "search"; rebuildWidgets() }
        list.begin(x, 44, leftWidth - 8, height - 8)
        players().forEach { p ->
            val y = list.row(18, 2) ?: return@forEach
            val dot = if (p.online) "§a● " else "§8● "
            val label = dot + (if (p.uuid == selected) "§e" else "§f") + (p.nickname.ifEmpty { p.name.ifEmpty { p.uuid.toString().take(8) } })
            val tip = buildString {
                append(p.name.ifEmpty { "(이름 기록 없음)" })
                if (p.nickname.isNotEmpty()) append("\n닉네임: ").append(p.nickname)
                append("\n").append(if (p.online) "접속 중" else "최근 접속: " + time(p.lastSeen))
                append("\n").append(p.uuid)
            }
            val b = Button.builder(Component.literal(font.plainSubstrByWidth(label, leftWidth - 14))) { select(p.uuid) }
                .bounds(x, y, leftWidth - 8, 18).build()
            b.setTooltip(Tooltip.create(Component.literal(tip)))
            addRenderableWidget(b)
        }
    }

    /** 이름표 + 입력칸 한 줄. */
    private fun field(id: String, value: String, max: Int, hint: String, w: Int, editable: Boolean, tip: String? = null,
                      label: () -> String, onChange: (String) -> Unit): EditBox? {
        val y = content.row(18) ?: return null
        labels += Label(rightX, y + 5, labelWidth - 4, label)
        val box = box(id, rightX + labelWidth, y, w, value, max, hint, onChange)
        box.active = editable
        if (tip != null) box.setTooltip(Tooltip.create(Component.literal(tip)))
        return box
    }

    private fun initDetail() {
        val x = rightX
        val w = rightWidth
        content.begin(x, contentTop, w, footerTop - 4)
        val d = detail ?: return
        val editable = !d.readOnly

        val fieldW = (w - labelWidth).coerceIn(40, 180)
        field("nickname", nickname, 32, "없음", fieldW, editable,
            label = { (if (nickname != d.nickname) "§6" else "§f") + "닉네임" }) { nickname = it }
        field("tag", tag, 4, "자동", fieldW.coerceAtMost(80), editable, "빈칸: 자동 배정, 직접 지정은 1~9999",
            label = { (if (tagInvalid()) "§c" else if (tag != (if (d.tag == 0) "" else d.tag.toString())) "§6" else "§f") + "태그 #" }) { tag = it }
            ?.setFilter { it.all(Char::isDigit) }
        field("journey", journey, 16, "시작 전", fieldW, editable, "yyyy-MM-dd HH:mm 또는 yyyy-MM-dd, 빈칸: 시작 전",
            label = { (if (journeyChanged()) "§6" else "§f") + "여행 시작" }) { journey = it }
        field("money", money, 10, "0", fieldW, editable, "포켓달러 잔액 (0~999,999,999). 저장 시 편집하는 동안 잔액이 바뀌었으면 거절합니다.",
            label = { (if (moneyChanged() && moneyValue() == null) "§c" else if (moneyChanged()) "§6" else "§f") + "포켓달러 P" }) { money = it }
            ?.setFilter { it.all(Char::isDigit) }
        content.row(20)?.let { y ->
            labels += Label(rightX, y + 6, labelWidth - 4) { (if (roleChanged()) "§6" else "§f") + "카드 심볼" }
            button(CardRole.label(role()), rightX + labelWidth, y, fieldW.coerceAtMost(120),
                "트레이너 카드 앞면에 개발자/기여자 심볼을 그립니다. 누를 때마다 없음 → 개발자 → 기여자 (플래그 ${CardRole.KEY}, 저장해야 적용)", editable) {
                cycleRole(); rebuildWidgets()
            }
        }

        content.space(4)
        content.row(20)?.let { y ->
            val bw = ((w - 4) / 2).coerceAtMost(100)
            button((if (!flagTab) "§e" else "") + "통계 (${stats.count { !it.deleted }})", x, y, bw) {
                flagTab = false; content.reset(); rebuildWidgets()
            }
            button((if (flagTab) "§e" else "") + "플래그 (${flags.count { !it.deleted }})", x + bw + 4, y, bw) {
                flagTab = true; content.reset(); rebuildWidgets()
            }
        }
        content.row(18)?.let { y ->
            box("filter", x, y, w, keyFilter, 128, "키·값 검색") { keyFilter = it; focusId = "filter"; rebuildWidgets() }
        }
        if (!flagTab && keyFilter.isEmpty()) {
            stats.firstOrNull { it.key == "play_seconds" && !it.deleted }?.value?.toLongOrNull()?.let { sec ->
                content.row(10)?.let { y -> labels += Label(x, y + 1, w) { "§7플레이 시간 = ${sec / 3600}시간 ${sec % 3600 / 60}분" } }
            }
        }

        // 항목 목록: 키 | 값 입력칸 | 삭제/되살리기
        val keyWidth = (w * 0.42).toInt().coerceIn(50, 240)
        val valueX = x + keyWidth + 6
        val valueWidth = (w - keyWidth - 6 - 24).coerceAtLeast(30)
        val entries = filteredRows()
        if (entries.isEmpty()) content.row(12)?.let { y -> labels += Label(x, y + 2, w) { "§7(항목 없음)" } }
        entries.forEach { row ->
            val y = content.row(18, 4) ?: return@forEach
            visibleRows += row to y
            val input = box("row:${row.key}", valueX, y, valueWidth, row.value,
                if (flagTab) UserDataLimits.VALUE else 20, if (flagTab) "값" else "0") { row.value = it }
            input.active = editable && !row.deleted
            input.setTextColor(if (invalid(row)) 0xFF6666 else 0xE0E0E0)
            input.setResponder { row.value = it; input.setTextColor(if (invalid(row)) 0xFF6666 else 0xE0E0E0) }
            button(if (row.deleted) "↺" else "✕", x + w - 20, y - 1, 20, if (row.deleted) "삭제 취소" else "삭제", editable) {
                if (row.original == null) rows().remove(row) else row.deleted = !row.deleted
                rebuildWidgets()
            }
        }

        // 새 항목
        content.space(4)
        content.row(10, 2)?.let { y -> labels += Label(x, y + 1, w) { "§7새 ${if (flagTab) "플래그" else "통계"} 추가" } }
        content.row(18)?.let { y ->
            box("newKey", x, y, keyWidth, newKey, UserDataLimits.KEY, "키") { newKey = it }.also {
                it.active = editable
                it.setTooltip(Tooltip.create(Component.literal("새 키 (영문·숫자·_.:/-)")))
            }
            box("newValue", valueX, y, (w - keyWidth - 6 - 44).coerceAtLeast(20), newValue,
                if (flagTab) UserDataLimits.VALUE else 20, "값") { newValue = it }.active = editable
            button("추가", x + w - 40, y - 1, 40, active = editable) { addRow() }
        }
    }

    private fun initFooter() {
        val bw = ((rightWidth - 8) / 3).coerceAtMost(70)
        val y = height - 24
        button("저장", width - 6 - bw, y, bw, active = detail?.readOnly == false) { save() }
        button("되돌리기", width - 10 - 2 * bw, y, bw, active = detail != null) {
            discardTarget = null
            selected?.let { select(it, force = true) }
        }
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 3) { onClose() })
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        com.wagyumon.client.editor.EditorTheme.split(g, width, height, leftWidth + 9)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawString(font, font.plainSubstrByWidth("§l유저 데이터§r §7(${data.players.size}명)", leftWidth), 8, 8, 0xFFFFFF)
        list.renderBar(g)
        val x = rightX
        val d = detail
        if (d == null) {
            g.drawString(font, if (selected != null) "§7불러오는 중..." else "§7왼쪽에서 유저를 고르세요.", x, 8, 0xFFFFFF)
            drawStatus(g)
            return
        }
        val state = if (d.online) "§a접속 중" else "§7오프라인"
        val title = "§l${d.name.ifEmpty { "(이름 기록 없음)" }}§r  $state" + if (d.readOnly) "  §c읽기 전용" else ""
        g.drawString(font, font.plainSubstrByWidth(title, rightWidth - 14), x, 8, 0xFFFFFF)
        val info = "§7첫 접속 ${time(d.firstJoin)} · 여행 시작 ${time(d.journeyStart)} · 최근 ${time(d.lastSeen)} · ${d.uuid}"
        g.drawString(font, font.plainSubstrByWidth(info, rightWidth), x, 21, 0xFFFFFF)
        if (font.width(info) > rightWidth && mouseX >= x && mouseX < x + rightWidth && mouseY in 19..30)
            g.renderTooltip(font, Component.literal(info.removePrefix("§7").replace(" · ", "\n")), mouseX, mouseY)

        labels.forEach { g.drawString(font, font.plainSubstrByWidth(it.text(), it.width), it.x, it.y, 0xFFFFFF) }
        val keyWidth = (rightWidth * 0.42).toInt().coerceIn(50, 240)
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
        content.renderBar(g)
        if (hasChanges()) g.drawString(font, font.plainSubstrByWidth("§6● 저장하지 않은 변경이 있습니다", rightWidth), x, footerTop + 2, 0xFFFFFF)
        drawStatus(g)
    }

    private fun drawStatus(g: GuiGraphics) {
        val text = (if (statusOk) "§a" else "§c") + status
        g.drawString(font, font.plainSubstrByWidth(text, rightWidth), rightX, footerTop + 13, 0xFFFFFF)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        val target = when {
            scrollY == 0.0 -> null
            list.contains(mouseX, mouseY) -> list
            content.contains(mouseX, mouseY) -> content
            else -> null
        } ?: return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        if (target.scroll(scrollY)) rebuildWidgets()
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
