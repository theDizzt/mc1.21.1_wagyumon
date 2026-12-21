package com.wagyumon.client.trainer

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.wagyumon.client.editor.EditorScroll
import com.wagyumon.client.editor.EditorTheme
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.trainer.*
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * Trainer editor: trainer list on the left, categories along the top and one scrolling column of sections per
 * category. The panel follows the window size (never larger than the screen); rows that do not fit scroll.
 */
class TrainerEditorScreen(private var view: TrainerEditorView) : Screen(Component.literal("트레이너 편집기")), com.wagyumon.client.editor.LightEditor {
    private val gson = TrainerEditorUi.gson
    private var draft = gson.toJsonTree(view.draft).asJsonObject
    private var baseline = draft.toString()
    private var tab = 0
    private var message = "같은 ID로 배치된 모든 NPC의 설정을 편집합니다."
    private var waiting = false
    private var waitTicks = 0
    private var left = 0
    private var top = 0
    private var panelW = 0
    private val editorScale = 0.90f
    private fun localX(x: Double) = (x - width / 2.0) / editorScale + width / 2.0
    private fun localY(y: Double) = (y - height / 2.0) / editorScale + height / 2.0
    private var panelH = 0
    private var sidebar = 0
    private var cx = 0
    private var cw = 0
    private val content = EditorScroll()
    private val list = EditorScroll(22)
    private data class Label(val text: String, val x: Int, val y: Int, val width: Int, val header: Boolean = false)
    private val labels = mutableListOf<Label>()
    /** The 배치 tab exists only when the editor was opened from a placed NPC (wand right-click). */
    private val tabs get() = listOf("기본", "대사", "파티", "배틀", "이동", "보상", "이벤트") + if (view.npc != null) listOf("배치") else emptyList()
    /** 배치 tab text fields (not part of the trainer draft). */
    private val placementInput = JsonObject()

    private val levelLabels = mapOf("fixed" to "레벨: 고정", "equal" to "레벨: 플레이어 +0", "common" to "레벨: 플레이어 +5",
        "uncommon" to "레벨: 플레이어 +10", "rare" to "레벨: 플레이어 +20", "haunted" to "레벨: 플레이어 +25",
        "epic" to "레벨: 플레이어 +30", "legendary" to "레벨: 플레이어 +40", "ultimate" to "레벨: 플레이어 +50", "drowned" to "레벨: 플레이어 +75")
    private val aiLabels = mapOf("default" to "AI: 기본 (난이도 적용)", "random" to "AI: 무작위", "aggressive" to "AI: 공격형",
        "tactical" to "AI: 전술형 (변화기·교체)",
        "predictive" to "AI: 예측형 (상대 교체 대비)", "boss" to "AI: 보스형 (광역기·회복)",
        "story_leader" to "AI: 관장형 (교체 안 함)", "noop" to "AI: 테스트 (첫 기술만)")
    private val gimmickTips = mapOf(
        "mega" to "메가스톤을 지닌 포켓몬이 나오면 바로 메가진화합니다 (울트라버스트 포함).\n파티 예: charizard held_item=mega_showdown:charizardite_x",
        "zmove" to "Z크리스탈을 지닌 포켓몬이 Z기술로 바꿀 수 있는 공격기를 고르면 Z기술로 씁니다.",
        "max" to "에이스(파티 마지막 포켓몬) 또는 마지막 남은 포켓몬이 공격할 때 다이맥스합니다.\ndmax_level=0~10, gmax_factor=true 로 거다이맥스.",
        "terastal" to "에이스(파티 마지막 포켓몬) 또는 마지막 남은 포켓몬이 테라스탈합니다.\ntera_type=fire 처럼 테라 타입 지정. 테라스탈 금지 규칙이면 쓰지 않습니다.",
    )
    private val clauseTips = mapOf(
        "species" to "같은 종류(도감 번호)의 포켓몬을 2마리 이상 데리고 도전할 수 없습니다.",
        "item" to "같은 지닌 물건을 2마리 이상에게 지니게 할 수 없습니다.",
        "legendary" to "전설·환상의 포켓몬은 참가할 수 없습니다.",
        "monotype" to "참가하는 포켓몬이 모두 공통 타입을 하나 이상 가져야 합니다.",
        "ohko" to "땅가르기·가위자르기·뿔드릴·절대영도를 배운 포켓몬은 참가할 수 없습니다.",
        "evasion" to "그림자분신·작아지기를 배운 포켓몬은 참가할 수 없습니다.",
        "batonpass" to "배턴터치를 배운 포켓몬은 참가할 수 없습니다.",
        "sleep" to "배틀 중 상대 포켓몬을 한 번에 1마리까지만 잠들게 할 수 있습니다 (양쪽 모두 적용).",
        "bag" to "배틀 중 가방 아이템(상처약·볼 등)을 쓸 수 없습니다.",
        "no_tera" to "배틀 중 테라스탈을 쓸 수 없습니다 (테라스탈을 추가하는 모드를 쓸 때).",
    )
    private val conditionLabels = mapOf("badge" to "배지 보유", "badge_count" to "배지 개수", "trainer" to "트레이너 승리",
        "flag" to "플래그", "item" to "아이템 소지", "money" to "포켓달러", "level" to "트레이너 레벨", "quest" to "퀘스트 상태",
        "pokemon" to "포켓몬 보유", "story" to "스토리 단계")
    private val actionLabels = mapOf("message" to "대사", "item" to "아이템 지급", "command" to "명령어", "flag" to "플래그 설정",
        "heal" to "파티 회복", "money" to "포켓달러", "shop" to "상점 열기",
        "quest_start" to "퀘스트 시작", "quest_complete" to "퀘스트 완료(보고)",
        "pokemon" to "포켓몬 지급", "teach_move" to "기술 가르치기", "trade" to "포켓몬 교환", "story" to "스토리 단계 설정", "hall_of_fame" to "전당 등록",
        "choice" to "대화 선택지", "animation" to "NPC 동작")
    private val triggerLabels = mapOf("interact" to "말 걸 때", "detect" to "플레이어 감지", "battle_start" to "배틀 시작",
        "dialogue_end" to "대화 종료(도전 안 함)", "win" to "플레이어 승리", "lose" to "플레이어 패배",
        "choice" to "선택지를 고른 뒤")
    private val formatLabels = mapOf("singles" to "형식: 싱글", "doubles" to "형식: 더블", "triples" to "형식: 트리플")
    private val rematchLabels = mapOf("cooldown" to "재도전: 쿨타임", "once" to "재도전: 1회 (승리 후 사라짐)",
        "once_per_player" to "재도전: 플레이어당 1회", "game_day" to "재도전: 게임 하루 1회", "real_day" to "재도전: 현실 하루 1회")

    private fun rules(): JsonObject = draft.getAsJsonObject("rules")
        ?: gson.toJsonTree(TrainerBattleRules()).asJsonObject.also { draft.add("rules", it) }
    private fun behavior(): JsonObject = draft.getAsJsonObject("behavior")
        ?: gson.toJsonTree(TrainerBehavior()).asJsonObject.also { draft.add("behavior", it) }
    private fun appearance(): JsonObject = draft.getAsJsonObject("appearance")
        ?: gson.toJsonTree(TrainerAppearance()).asJsonObject.also { draft.add("appearance", it) }
    private fun patrol(): JsonObject = draft.getAsJsonObject("patrol")
        ?: gson.toJsonTree(TrainerPatrolConfig()).asJsonObject.also { draft.add("patrol", it) }
    /** Older drafts (e.g. from a preset written before these fields) may lack a list: create it on demand. */
    private fun array(owner: JsonObject, key: String): JsonArray =
        owner.getAsJsonArray(key) ?: JsonArray().also { owner.add(key, it) }
    private fun flag(owner: JsonObject, key: String) = owner.get(key)?.takeIf { it.isJsonPrimitive }?.asString == "true"

    // ------------------------------------------------------------------ widgets

    private fun button(text: String, x: Int, y: Int, w: Int, tip: String? = null, active: Boolean = true, action: () -> Unit): Button {
        val b = addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(text, w - 8))) { action() }.bounds(x, y, w, 20).build())
        if (tip != null) b.tooltip = Tooltip.create(Component.literal(tip))
        else if (font.width(text) > w - 8) b.tooltip = Tooltip.create(Component.literal(text))
        b.active = active && !waiting
        return b
    }

    private class Btn(val text: String, val tip: String? = null, val active: Boolean = true, val action: () -> Unit)

    /** One row of evenly sized buttons. */
    private fun buttons(vararg specs: Btn) {
        val y = content.row(20) ?: return
        val w = cw / specs.size
        specs.forEachIndexed { i, s -> button(s.text, cx + i * w, y, (if (i == specs.lastIndex) cw - i * w else w) - 2, s.tip, s.active, s.action) }
    }

    private fun section(title: String) {
        content.space(4)
        val y = content.row(12, 3) ?: return
        labels += Label(title, cx, y + 2, cw, header = true)
    }

    private fun note(text: String) {
        val y = content.row(10, 4) ?: return
        labels += Label(text, cx, y, cw)
    }

    private fun box(x: Int, y: Int, w: Int, owner: JsonObject, key: String, limit: Int, editable: Boolean = true, hint: String? = null): EditBox {
        val box = addRenderableWidget(EditBox(font, x, y, w, 18, Component.literal(key)))
        box.setMaxLength(limit)
        box.value = owner.get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        box.setEditable(editable && !waiting)
        if (hint != null) box.setHint(Component.literal(hint))
        box.setResponder { owner.addProperty(key, it) }
        return box
    }

    /** Full-width labelled text field. */
    private fun text(label: String, owner: JsonObject, key: String, limit: Int = 512, editable: Boolean = true) {
        val y = content.row(30) ?: return
        labels += Label(label, cx, y, cw)
        box(cx, y + 10, cw, owner, key, limit, editable)
    }

    private class Cell(val label: String, val owner: JsonObject, val key: String, val limit: Int = 16)

    /** Several short labelled fields side by side; [remove] adds a delete button at the end of the row. */
    private fun cells(vararg cells: Cell, remove: (() -> Unit)? = null) {
        val y = content.row(30) ?: return
        val usable = cw - (if (remove != null) 24 else 0)
        val w = usable / cells.size
        cells.forEachIndexed { i, c ->
            val cellW = (if (i == cells.lastIndex) usable - i * w else w) - 3
            labels += Label(c.label, cx + i * w, y, cellW)
            box(cx + i * w, y + 10, cellW, c.owner, c.key, c.limit)
        }
        if (remove != null) button("×", cx + cw - 20, y + 9, 20, "이 항목 삭제", action = remove)
    }

    /** A string list element with a delete button. */
    private fun listItem(label: String, values: JsonArray, index: Int, limit: Int, removable: Boolean) {
        val y = content.row(30) ?: return
        labels += Label(label, cx, y, cw)
        val box = addRenderableWidget(EditBox(font, cx, y + 10, cw - 24, 18, Component.literal(label)))
        box.setMaxLength(limit)
        box.value = values[index].takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        box.setEditable(!waiting)
        box.setResponder { if (index < values.size()) values.set(index, JsonPrimitive(it)) }
        button("×", cx + cw - 20, y + 9, 20, "이 줄 삭제", removable) { values.remove(index); rebuildWidgets() }
    }

    // ------------------------------------------------------------------ layout

    override fun init() {
        labels.clear()
        // Keep the full footer row inside the scaled viewport even at the minimum GUI width.
        panelW = (width - 8).coerceIn(348, 760)
        panelH = height - 8
        left = (width - panelW) / 2; top = (height - panelH) / 2
        sidebar = (panelW * 0.22).toInt().coerceIn(78, 130)
        val footer = top + panelH - 24
        val bodyTop = top + EditorTheme.HEADER_HEIGHT + 8
        cx = left + sidebar + 14
        cw = left + panelW - 14 - cx

        // Sidebar: new, trainer list (wheel scroll), duplicate / preset.
        val sx = left + 6
        button("새로 만들기", sx, bodyTop, sidebar) { request("") }
        list.begin(sx, bodyTop + 24, sidebar - 8, footer - 28)
        view.trainers.forEach { trainer ->
            val y = list.row(20, 2) ?: return@forEach
            val current = trainer.id == view.originalId
            button((if (current) "▶ " else "") + trainer.name, sx, y, sidebar - 8, "${trainer.name} · ${trainer.id}", !current) { request(trainer.id) }
        }
        val half = sidebar / 2
        button("복제", sx, footer - 24, half - 1, "현재 초안을 새 ID의 트레이너로 복제합니다 (저장 전까지 반영 안 됨)") { duplicate() }
        button("프리셋", sx + half + 1, footer - 24, sidebar - half - 1) {
            minecraft!!.setScreen(TrainerPresetScreen(this, { draft.deepCopy() }, ::applyPreset))
        }

        // Categories.
        if (tab >= tabs.size) tab = 0
        val tabW = cw / tabs.size
        tabs.forEachIndexed { i, label ->
            button(label, cx + i * tabW, bodyTop, (if (i == tabs.lastIndex) cw - i * tabW else tabW) - 2, active = i != tab) {
                tab = i; content.reset(); rebuildWidgets()
            }
        }

        content.begin(cx, bodyTop + 26, cw, footer - 6)
        when (tab) {
            0 -> basicTab()
            1 -> dialogueTab()
            2 -> partyTab()
            3 -> battleTab()
            4 -> movementTab()
            5 -> rewardTab()
            7 -> placementTab()
            else -> eventTab()
        }

        // Footer.
        button("닫기", left + panelW - 58, footer, 52) { onClose() }.active = true
        button(if (waiting) "대기 중…" else "저장", left + panelW - 114, footer, 52) { save() }
        button("불러오기", left + panelW - 184, footer, 66, "서버에 저장된 값으로 다시 불러옵니다") { request(view.originalId) }
        button("JSON 붙여넣기", left + panelW - 270, footer, 84,
            "클립보드의 JSON을 지금 초안에 덮어씁니다 (ID는 유지, 저장 전까지 반영 안 됨).\n" +
            "트레이너 설정 전체·프리셋 파일·일부 항목만 담은 JSON 모두 됩니다.\n예: {\"dialogue\": [\"안녕!\"]} 는 대사만 바꿉니다.") { pasteJson() }
        button("JSON 복사", left + panelW - 336, footer, 64, "지금 초안(저장하지 않은 변경 포함, ID 제외)을 JSON으로 클립보드에 복사합니다.") { copyJson() }

        if (content.finish() or list.finish()) rebuildWidgets()
    }

    private fun basicTab() {
        section("기본 정보")
        text("ID (소문자·숫자·_·-, 저장 후 변경 불가)", draft, "id", 48, editable = view.originalId.isEmpty())
        text("이름 (유저 닉네임 규칙)", draft, "name", 64)
        if (view.originalId.isEmpty()) note("네 자리 태그는 트레이너를 저장한 뒤 지정할 수 있습니다.")
        else if (view.nameTag == null) note("네 자리 태그를 사용하려면 닉네임 모듈을 활성화하세요.")
        else {
            if (!placementInput.has("basicTag")) placementInput.addProperty("basicTag", view.nameTag)
            text("네 자리 태그 (현재 #${view.nameTag})", placementInput, "basicTag", 4)
            buttons(Btn("태그 적용") {
                val digits = placementInput.get("basicTag").asString
                if (WagyumonClientNetwork.send(TrainerEditorRequest(view.originalId, "name_tag", digits))) {
                    waiting = true; waitTicks = 0; rebuildWidgets()
                }
            })
        }
        buttons(Btn("프리셋 제거") {
            minecraft!!.setScreen(TrainerPresetScreen(this, { draft.deepCopy() }, ::applyPreset, removeOnSelect = true))
        })
        text("NPC 클래스", draft, "npcClass", 128)
        val talkOnly = flag(draft, "talkOnly")
        buttons(Btn(if (talkOnly) "대화 전용 NPC: 켬 (배틀 없음)" else "대화 전용 NPC: 끔 (트레이너)",
            "켬: 말 걸면 배틀 대화창 대신 이벤트 탭의 '말 걸 때' 이벤트만 실행합니다.\n실행된 이벤트가 없으면 대사 탭의 대사를 채팅으로 보여 줍니다.\n퀘스트 의뢰·상점·안내 NPC용. 시선 감지로 다가오지 않습니다.") {
            draft.addProperty("talkOnly", !talkOnly); rebuildWidgets()
        })
        section("외형")
        val skinFile = draft.get("skinFile")?.asString.orEmpty()
        val slim = draft.get("skinModel")?.asString == "slim"
        buttons(Btn(if (skinFile.isEmpty()) "스킨 파일: 없음" else "스킨 파일: $skinFile${if (slim) " (슬림)" else ""}",
            "trainer_skins 폴더의 스킨을 고릅니다. 파일 스킨이 플레이어 스킨보다 우선합니다.") {
            minecraft!!.setScreen(TrainerSkinPicker(this, skinFile, if (slim) "slim" else "default") { id, model ->
                draft.addProperty("skinFile", id); draft.addProperty("skinModel", model)
                message = if (id.isEmpty()) "파일 스킨을 해제했습니다. 저장을 눌러 반영하세요."
                    else "스킨 파일을 선택했습니다. 저장을 눌러 반영하세요. (파일 스킨이 플레이어 스킨보다 우선)"
            })
        })
        text("스킨 플레이어 이름 (파일 스킨이 없을 때 사용, 빈칸: 기본)", draft, "skinPlayer", 16)
        text("대화 초상화 ID (portraits/<ID>.png, 표정 <ID>_<표정>.png · 빈칸: NPC 모델)", draft, "portrait", 48)
        appearanceSection()
        section("배틀 음악")
        musicButton()
    }

    /** [01] 이름표·크기·히트박스·밀림 방지. 무적은 항상 켜져 있다. */
    private fun appearanceSection() {
        val a = appearance()
        section("이름표·크기·물리")
        val nameTag = flag(a, "nameTag")
        val pushable = flag(a, "pushable")
        buttons(
            Btn(if (nameTag) "이름표: 보임" else "이름표: 숨김", "숨김: 머리 위 이름을 표시하지 않습니다 (대화창·채팅에는 이름이 나옵니다).") {
                a.addProperty("nameTag", !nameTag); rebuildWidgets()
            },
            Btn(if (pushable) "밀림: 밀림" else "밀림: 밀리지 않음", "밀리지 않음: 플레이어나 몹이 부딪혀도 제자리를 지킵니다 (벽처럼 막음).\n경로 이동·배회·다가오기는 그대로 동작합니다.") {
                a.addProperty("pushable", !pushable); rebuildWidgets()
            },
        )
        cells(Cell("크기 배율 (${TrainerAppearance.MIN_SCALE}~${TrainerAppearance.MAX_SCALE}, 모델+히트박스)", a, "scale", 5),
            Cell("히트박스 폭 (0: 기본)", a, "hitboxWidth", 5), Cell("히트박스 높이 (0: 기본)", a, "hitboxHeight", 5))
        buttons(
            Btn("어린이 크기 (×${TrainerAppearance.CHILD_SCALE})", "크기 배율을 ${TrainerAppearance.CHILD_SCALE}로 맞춥니다. 어린이 전용 모델이 아니라 같은 모델을 줄인 것입니다.") {
                a.addProperty("scale", TrainerAppearance.CHILD_SCALE); rebuildWidgets()
            },
            Btn("기본 크기 (×1)") { a.addProperty("scale", 1.0); rebuildWidgets() },
            Btn("히트박스 기본으로") { a.addProperty("hitboxWidth", 0.0); a.addProperty("hitboxHeight", 0.0); rebuildWidgets() },
        )
        note("§7히트박스를 지정하면 크기 배율이 곱해집니다 (폭·높이를 함께 지정). NPC는 항상 무적입니다.")
        modelSection(a)
    }

    private val modelKindLabels = mapOf("player" to "모델: 플레이어형 (스킨)", "pokemon" to "모델: 포켓몬", "mob" to "모델: 다른 몹")
    /** [01] Pokémon / mob body instead of the player-shaped NPC (symbol encounters, animal NPCs). */
    private fun modelSection(a: JsonObject) {
        section("NPC 모델")
        val kind = a.get("modelKind")?.asString?.takeIf { it in modelKindLabels } ?: "player"
        buttons(*modelKindLabels.map { (key, label) ->
            Btn(label.removePrefix("모델: "), when (key) {
                "player" -> "플레이어 모양 NPC. 위의 스킨 설정을 씁니다."
                "pokemon" -> "포켓몬 모델로 보입니다 (심볼 인카운터 등). 이동하면 걷는 동작을 합니다."
                else -> "주민·동물 등 다른 몹 모델로 보입니다. 몹의 AI·소리는 없고 모습만 바뀝니다."
            }, key != kind) {
                a.addProperty("modelKind", key)
                if (key == "player") { a.addProperty("model", ""); a.addProperty("modelAspects", "") }
                else if (key != kind) { a.addProperty("model", if (key == "pokemon") "pikachu" else "villager"); a.addProperty("modelAspects", "") }
                rebuildWidgets()
            }
        }.toTypedArray())
        if (kind == "player") {
            // [20] Held pose of the player-shaped NPC.
            val order = listOf("") + NpcPoses.NAMES
            val current = a.get("npcPose")?.asString?.takeIf { it in order } ?: ""
            buttons(Btn("자세: ${NpcPoses.LABELS[current] ?: "서 있기"}",
                "누를 때마다 바뀝니다. 제자리에 서 있을 때(시간대 지점에 도착했을 때 포함)만 이 자세를 하고,\n" +
                    "걷는 중·배틀 중에는 서 있습니다. 앉기는 반 블록·계단 위에 배치하면 자연스럽습니다.") {
                a.addProperty("npcPose", order[(order.indexOf(current) + 1) % order.size]); rebuildWidgets()
            })
            return
        }
        if (kind == "pokemon") {
            cells(Cell("포켓몬 종 (예: pikachu)", a, "model", 96), Cell("aspects (쉼표 구분, 예: shiny,alolan)", a, "modelAspects", 128))
        } else {
            cells(Cell("몹 엔티티 ID (예: villager, cobblemon:…)", a, "model", 96))
        }
        val poseLabels = mapOf("stand" to "서기", "sleep" to "잠자기", "hover" to "떠 있기", "fly" to "날기", "swim" to "헤엄", "float" to "물에 뜨기")
        val pose = a.get("pose")?.asString?.takeIf { it in poseLabels } ?: "stand"
        buttons(
            Btn(if (kind == "pokemon") "포켓몬 고르기" else "몹 고르기") { pickModel(a, kind) },
            Btn("자세: ${poseLabels[pose]}", "포켓몬 모델이 멈춰 있을 때 자세 (그 포켓몬에 없는 자세면 서기). 움직이면 걷기.", kind == "pokemon") {
                val keys = poseLabels.keys.toList()
                a.addProperty("pose", keys[(keys.indexOf(pose) + 1) % keys.size]); rebuildWidgets()
            },
        )
        note("§7히트박스가 0이면 모델 크기를 따릅니다. 크기 배율도 함께 적용됩니다. 스킨 설정은 쓰지 않습니다.")
    }
    private fun pickModel(a: JsonObject, kind: String) {
        val options = if (kind == "pokemon") {
            com.cobblemon.mod.common.api.pokemon.PokemonSpecies.implemented.sortedBy { it.nationalPokedexNumber }
                .map { com.wagyumon.client.editor.Option(it.resourceIdentifier.path, "#${it.nationalPokedexNumber} ${it.translatedName.string}") }
        } else {
            net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.entrySet()
                .filter { (key, type) ->
                    val id = key.location().toString()
                    id !in TrainerAppearance.BLOCKED_MOBS && (type.category != net.minecraft.world.entity.MobCategory.MISC || id in MISC_MOBS)
                }
                .sortedBy { it.key.location().toString() }
                .map { (key, type) -> com.wagyumon.client.editor.Option(key.location().toString().removePrefix("minecraft:"), type.description.string) }
        }
        minecraft!!.setScreen(com.wagyumon.client.editor.OptionPickerScreen(this, Component.literal(if (kind == "pokemon") "NPC 모델: 포켓몬" else "NPC 모델: 몹"),
            options, a.get("model")?.asString.orEmpty()) { picked -> a.addProperty("model", picked) })
    }
    private val MISC_MOBS = setOf("minecraft:villager", "minecraft:wandering_trader", "minecraft:iron_golem", "minecraft:snow_golem",
        "minecraft:armor_stand", "minecraft:allay")

    private fun musicButton() {
        val id = draft.get("battleMusic")?.asString.orEmpty()
        val name = view.music.firstOrNull { it.id == id }?.title ?: id.ifEmpty { "공통 곡" }
        buttons(Btn("배틀 BGM: $name") { minecraft!!.setScreen(MusicPicker()) })
    }

    private fun dialogueTab() {
        for ((key, title) in listOf("dialogue" to "기본 대사", "clearedDialogue" to "클리어 후 대사 (비우면 기본 대사 사용)")) {
            val values = array(draft, key)
            section("$title · ${values.size()}/12줄")
            for (i in 0 until values.size()) listItem("${i + 1}번째 줄", values, i, 512, key != "dialogue" || values.size() > 1)
            buttons(
                Btn("+ 줄 추가", active = values.size() < 12) { values.add("새 대사"); rebuildWidgets() },
                Btn("▶ 대화창 미리보기", "저장하지 않은 대사로 대화창을 미리 봅니다 (초상화 이미지·NPC 모델은 실제 대화에서 보입니다).", values.size() > 0) {
                    val lines = (0 until values.size()).mapNotNull { values[it].takeIf { e -> e.isJsonPrimitive }?.asString }
                    TrainerClient.replay(draft.get("name")?.asString.orEmpty(), lines, this, draft.get("portrait")?.asString.orEmpty())
                },
            )
        }
        section("대화창 머리말 (선택)")
        note("§7줄 앞에 {…}를 붙이면 화자·초상화를 정합니다. 예: {speaker=player} 좋아!")
        note("§7speaker=npc|player|narrator · name=표시 이름 · face=표정(초상화 <ID>_<표정>.png)")
        note("§7side=left|right · portrait=다른 초상화 ID · anim=win|lose|send_out|recall|punch_left|punch_right")
    }

    private fun battleDrawSection(party: JsonArray) {
        val options = draft.getAsJsonObject("battleDraw")
            ?: gson.toJsonTree(TrainerBattleDraw()).asJsonObject.also { draft.add("battleDraw", it) }
        val draw = gson.fromJson(options, TrainerBattleDraw::class.java)
        val pool = array(options, "pool")
        val slots = party.size() - draw.fixed.size
        val count = draw.candidates(party.map { it.asString }).size
        section("배틀마다 파티 추첨")
        buttons(Btn(if (draw.enabled) "매번 추첨: 켬" else "매번 추첨: 끔",
            "배틀마다 한 번 추첨합니다. 미리보기와 실제 출전 순서가 같으며 2분 이내 재대화 시 명단을 유지합니다.") {
            options.addProperty("enabled", !draw.enabled); rebuildWidgets()
        }, Btn(if (draw.duplicates) "중복 허용" else "중복 금지",
            "같은 샘플 ID나 동일한 속성 문장을 한 후보로 봅니다. 크기만 다르면 같은 후보입니다.") {
            options.addProperty("duplicates", !draw.duplicates); rebuildWidgets()
        })
        if (!draw.enabled && pool.size() == 0) return
        note("출전 ${party.size()} · 고정 ${draw.fixed.size} · 추첨 $slots · 후보 $count (추첨 칸 + 추가 후보)")
        if (draw.enabled && (slots < 1 || count < (if (draw.duplicates) 1 else slots)))
            note("§c추첨 칸과 후보 수를 확인하세요. 중복 금지 시 칸마다 다른 후보가 필요합니다.")
        (1..party.size()).chunked(3).forEach { group ->
            buttons(*group.map { n ->
                Btn("${n}번 " + if (n in draw.fixed) "고정" else "추첨", "고정은 번호에 적용됩니다. 순서를 바꾸면 해당 칸의 새 포켓몬이 고정됩니다.") {
                    val next = if (n in draw.fixed) draw.fixed - n else draw.fixed + n
                    options.add("fixed", gson.toJsonTree(next.sorted())); rebuildWidgets()
                }
            }.toTypedArray())
        }
        buttons(Btn("+ 후보 샘플 (${pool.size()}/24)", active = pool.size() < 24) {
            com.wagyumon.client.samples.PokemonSampleScreen.pick(this) { id ->
                val value = TrainerParty.SAMPLE_PREFIX + id
                if (pool.none { it.asString == value }) pool.add(value)
                else message = "이미 등록한 후보입니다."
                rebuildWidgets()
            }
        })
        for (i in 0 until pool.size()) {
            val value = pool[i].asString
            buttons(Btn("${i + 1}. ${value.removePrefix(TrainerParty.SAMPLE_PREFIX)} · 후보에서 제외", value) {
                pool.remove(i); rebuildWidgets()
            })
        }
    }

    private fun partyTab() {
        val party = draft.getAsJsonArray("party") ?: JsonArray().also { draft.add("party", it) }
        buttons(
            Btn("+ 샘플", "저장된 포켓몬 샘플을 파티에 추가합니다", party.size() < 6) { pickSample(null) },
            Btn("+ 직접", "속성 문자열로 직접 입력할 칸을 추가합니다", party.size() < 6) { changeParty { it.add("pidgey level=5") } },
            Btn("무작위", "타입과 마릿수를 골라 기본 파티를 만듭니다. 매번 추첨을 켜면 고정하지 않은 칸이 후보에 포함됩니다.") {
                minecraft!!.setScreen(TrainerPartyDrawScreen(this) { ids ->
                    changeParty { list -> while (list.size() > 0) list.remove(0); ids.forEach { list.add(TrainerParty.SAMPLE_PREFIX + it) } }
                    message = "무작위 샘플 ${ids.size}마리로 파티 초안을 바꿨습니다. 저장을 눌러 반영하세요."
                })
            },
            Btn("초기화") {
                minecraft!!.setScreen(ConfirmScreen({ yes ->
                    minecraft!!.setScreen(this)
                    if (yes) {
                        draft.remove("battleDraw")
                        changeParty { list -> while (list.size() > 0) list.remove(0); list.add("pidgey level=5") }
                        message = "파티 초안을 초기화했습니다 (구구 5레벨 1마리). 저장 전까지는 반영되지 않습니다."
                    }
                }, Component.literal("파티 초기화"), Component.literal("파티를 구구 5레벨 1마리로 초기화할까요? 저장하기 전에는 불러오기로 되돌릴 수 있습니다.")))
            },
            Btn("샘플 관리") { com.wagyumon.client.samples.PokemonSampleScreen.open(this) },
        )
        if (party.size() == 0) { note("샘플 또는 직접 입력으로 포켓몬을 추가하세요."); return }
        battleDrawSection(party)
        for (index in 0 until party.size()) {
            val value = party[index].asString
            section("파티 ${index + 1}/${party.size()} · ${if (value.startsWith(TrainerParty.SAMPLE_PREFIX)) "샘플 참조" else "속성 직접 입력"}")
            // The entry and its size suffix are edited separately; each responder re-joins with the other's current value.
            val (base, scale) = TrainerParty.split(value)
            content.row(18)?.let { y ->
                val entry = addRenderableWidget(EditBox(font, cx, y, cw, 18, Component.literal("포켓몬 속성 또는 @sample:ID")))
                entry.setMaxLength(2000); entry.value = base; entry.setEditable(!waiting)
                entry.setHint(Component.literal("예: pikachu level=20 moves=thunderbolt"))
                entry.setResponder { party.set(index, JsonPrimitive(TrainerParty.join(it, TrainerParty.split(party[index].asString).second))) }
            }
            content.row(20)?.let { y ->
                val scaleW = (cw / 4).coerceAtLeast(50)
                labels += Label("크기", cx, y + 6, 24)
                val scaleBox = addRenderableWidget(EditBox(font, cx + 26, y + 1, scaleW - 28, 18, Component.literal("크기 배율")))
                scaleBox.setMaxLength(8); scaleBox.value = scale.orEmpty(); scaleBox.setEditable(!waiting)
                scaleBox.setHint(Component.literal("1.0"))
                scaleBox.tooltip = Tooltip.create(Component.literal("크기 배율 ${TrainerParty.MIN_SCALE}~${TrainerParty.MAX_SCALE}, 빈칸: 기본 크기"))
                scaleBox.setResponder { party.set(index, JsonPrimitive(TrainerParty.join(TrainerParty.split(party[index].asString).first, it))) }
                val rest = cw - scaleW
                val q = rest / 4
                button("샘플 선택", cx + scaleW, y, q - 2, "샘플로 교체합니다 (크기 설정 유지)") { pickSample(index) }
                button("▲ 앞으로", cx + scaleW + q, y, q - 2, active = index > 0) {
                    changeParty { val s = it[index]; it.set(index, it[index - 1]); it.set(index - 1, s) }
                }
                button("▼ 뒤로", cx + scaleW + q * 2, y, q - 2, active = index + 1 < party.size()) {
                    changeParty { val s = it[index]; it.set(index, it[index + 1]); it.set(index + 1, s) }
                }
                button("제거", cx + scaleW + q * 3, y, rest - q * 3 - 2, active = party.size() > 1) { changeParty { it.remove(index) } }
            }
        }
    }

    private fun battleTab() {
        section("진행")
        musicButton()
        val modes = TrainerDefinition.REMATCH_MODES
        val current = draft.get("rematch")?.asString?.takeIf { it in modes } ?: "cooldown"
        buttons(Btn(rematchLabels.getValue(current),
            "쿨타임: 승리 후 대기시간이 지나면 다시 도전\n1회: 승리한 플레이어에게 NPC가 보이지 않음 (OP는 보임)\n" +
            "플레이어당 1회: NPC는 보이지만 다시 도전 불가\n게임/현실 하루 1회: 하루에 한 번 승리까지\n패배·도주는 횟수에 포함되지 않습니다.") {
            draft.addProperty("rematch", modes[(modes.indexOf(current) + 1) % modes.size]); rebuildWidgets()
        })
        val ais = TrainerBattleAi.MODES
        val ai = draft.get("ai")?.asString?.takeIf { it in ais } ?: "default"
        buttons(Btn(aiLabels.getValue(ai),
            "기본: Cobblemon AI. 난이도(0~5)가 높을수록 교체·상성 판단을 자주 합니다.\n무작위: 기술·교체를 무작위로 고릅니다.\n" +
            "공격형: 매 턴 기대 피해가 가장 큰 기술만 쓰고 스스로 교체하지 않습니다.\n" +
            "전술형: 처치·상태이상·능력 상승·회복·함정을 따져 고르고, 불리하면 교체합니다. 난이도가 낮을수록 실수가 잦습니다.\n" +
            "예측형: 한 번 나온 상대가 다시 나올 가능성을 고려합니다.\n보스형: 자발적 교체 없이 광역 피해와 아군 피해, 회복을 따집니다.\n" +
            "관장형: 기본 AI로 판단하되 스스로 교체하지 않고, 쓰러지면 파티 순서대로 내보냅니다.\n테스트: 항상 첫 번째로 쓸 수 있는 기술 (점검용).") {
            draft.addProperty("ai", ais[(ais.indexOf(ai) + 1) % ais.size]); rebuildWidgets()
        })
        val gimmicks = array(draft, "gimmicks").mapNotNull { runCatching { it.asString }.getOrNull() }.toSet()
        TrainerBattleAi.GIMMICKS.chunked(2).forEach { pair ->
            buttons(*pair.map { key ->
                Btn("${TrainerBattleAi.GIMMICK_LABELS.getValue(key)}: ${if (key in gimmicks) "사용" else "안 씀"}", gimmickTips.getValue(key)) {
                    val next = if (key in gimmicks) gimmicks - key else gimmicks + key
                    val list = JsonArray()
                    TrainerBattleAi.GIMMICKS.filter { it in next }.forEach { list.add(it) }
                    draft.add("gimmicks", list); rebuildWidgets()
                }
            }.toTypedArray())
        }
        note("§7특수 배틀 기능은 조건을 갖춘 포켓몬만 씁니다: held_item=(메가스톤·Z크리스탈), tera_type=, dmax_level=, gmax_factor=true. 배틀당 각 1회.")
        cells(Cell("배틀 난이도 (0~5, 기본·공격형·전술형·관장형)", draft, "skill", 1), Cell("재도전 대기 (초, 쿨타임 방식)", draft, "cooldownSeconds", 10))
        cells(Cell("회복 아이템 사용 횟수 (0~10, 0: 안 씀)", draft, "healItems", 2), Cell("회복 아이템 ID", draft, "healItem", 128))
        note("§7HP가 ${(TrainerBattleAi.HEAL_BELOW * 100).toInt()}% 이하가 되면 배틀 중인 포켓몬에게 씁니다. 가방 아이템 금지 규칙이면 쓰지 않습니다.")

        section("레벨·배틀 규칙")
        val r = rules()
        val levels = TrainerBattleRules.LEVEL_OFFSETS.keys.toList()
        val level = r.get("levelMode")?.asString?.takeIf { it in levels } ?: "fixed"
        val formats = TrainerBattleRules.FORMATS
        val format = r.get("format")?.asString?.takeIf { it in formats } ?: "singles"
        buttons(
            Btn(levelLabels.getValue(level),
                "고정: 파티에 적은 레벨 그대로\n플레이어 +N: 도전자 파티 최고 레벨 + N에 맞춰 상대 파티 전체를 올리거나 내림 (멤버 간 레벨 차는 유지, 1~100)\n" +
                "moves=를 적지 않은 포켓몬은 바뀐 레벨에 맞는 기술로 다시 배웁니다. 샘플 포켓몬은 기술을 유지합니다.") {
                r.addProperty("levelMode", levels[(levels.indexOf(level) + 1) % levels.size]); rebuildWidgets()
            },
            Btn(formatLabels.getValue(format)) { r.addProperty("format", formats[(formats.indexOf(format) + 1) % formats.size]); rebuildWidgets() },
        )
        val heal = flag(r, "fullHeal")
        val raise = flag(r, "raiseToCap")
        val preview = flag(r, "teamPreview")
        val exitable = !r.has("exitable") || flag(r, "exitable")
        buttons(Btn("도중 이탈 허용: ${if (exitable) "켬" else "끔"}", "끄면 도전자는 배틀 도중 기권하거나 도망칠 수 없습니다. 시간 초과 시에는 기권패합니다.") {
            r.addProperty("exitable", !exitable); rebuildWidgets()
        })
        buttons(Btn("상대 파티 공개: ${if (preview) "켬" else "끔"}", "도전자가 배틀 전에 상대 포켓몬의 종류를 확인합니다.") {
            r.addProperty("teamPreview", !preview); rebuildWidgets()
        })
        buttons(
            Btn(if (heal) "시작 시 회복: 켬" else "시작 시 회복: 끔",
                "켬: 배틀 시작 시 도전자의 포켓몬을 완전 회복합니다.\n참가 수·레벨 상한이 없으면 실제 파티가 회복됩니다.") {
                r.addProperty("fullHeal", !heal); rebuildWidgets()
            },
            Btn(if (raise) "상한까지 올리기: 켬" else "상한까지 올리기: 끔", "켬: 레벨 상한보다 낮은 포켓몬도 상한 레벨로 배틀합니다 (레벨 상한 필요)") {
                r.addProperty("raiseToCap", !raise); rebuildWidgets()
            },
        )
        cells(Cell("참가 수 (0: 제한 없음, 1~6)", r, "partySize", 1), Cell("도전자 레벨 상한 (0: 없음)", r, "levelCap", 3))
        cells(Cell("턴 제한 시간 (초, 0: 무제한)", r, "turnTime", 3))
        note("§7행동·교체 선택마다 1~${TrainerBattleRules.MAX_TURN_SECONDS}초를 부여합니다. 시간 초과 시 기권패합니다.")
        note("§7참가 수·레벨 상한을 쓰면 복사본으로 배틀합니다 (경험치·HP 변화 없음).")

        section("제한 규칙")
        val clauses = array(r, "clauses")
        val on = clauses.mapNotNull { runCatching { it.asString }.getOrNull() }.toSet()
        TrainerBattleRules.CLAUSES.chunked(2).forEach { pair ->
            buttons(*pair.map { key ->
                Btn("${TrainerBattleRules.CLAUSE_LABELS.getValue(key)}: ${if (key in on) "켬" else "끔"}", clauseTips.getValue(key)) {
                    val next = if (key in on) on - key else on + key
                    val list = JsonArray()
                    TrainerBattleRules.CLAUSES.filter { it in next }.forEach { list.add(it) }
                    r.add("clauses", list); rebuildWidgets()
                }
            }.toTypedArray())
        }
        note("§7도전자 파티(참가하는 포켓몬)만 검사합니다. 어기면 대화창에 이유가 표시되고 도전할 수 없습니다.")

        section("대사")
        text("배틀 시작 시 대사 (빈칸: 없음)", draft, "battleStartMessage")
        text("플레이어 승리 시 대사", draft, "winMessage")
        text("재승리 시 대사 (빈칸: 승리 대사 사용)", draft, "rematchWinMessage")
        text("플레이어 패배 시 대사", draft, "loseMessage")
        text("대기 중 안내 ({time}=남은 시간, 빈칸: 기본 문구)", draft, "waitMessage", 200)
        text("더 이상 도전할 수 없을 때 대사 (빈칸: 기본 문구)", draft, "doneMessage")
    }

    // ------------------------------------------------------------------ [12]·[13]·[14] 조건·이벤트

    private fun eventTab() {
        section("도전 조건")
        note("§7모두 맞아야 도전할 수 있습니다. 맞지 않으면 대화창에 아래 대사(빈칸이면 맞지 않은 조건 목록)가 나옵니다.")
        conditionList(array(draft, "requirements"))
        text("조건 미충족 시 대사 (빈칸: 조건 목록 표시)", draft, "requirementMessage")

        val variants = array(draft, "variants")
        for (i in 0 until variants.size()) {
            val v = variants[i].asJsonObject
            val bypass = flag(v, "bypassRematch")
            section("조건부 분기 ${i + 1}")
            buttons(
                Btn(if (bypass) "재도전 제한 무시: 켬" else "재도전 제한 무시: 끔", "켬: 이 분기가 적용되면 쿨타임·1회·하루 1회 제한 없이 도전할 수 있습니다.\n(rematch once 는 이긴 플레이어에게 NPC 가 숨겨지므로 once_per_player 를 쓰세요)") {
                    v.addProperty("bypassRematch", !bypass); rebuildWidgets()
                },
                Btn("▲", "앞으로 옮기기 (위에 있는 분기가 먼저 적용)", i > 0) { val prev = variants[i - 1]; variants.set(i - 1, variants[i]); variants.set(i, prev); rebuildWidgets() },
                Btn("× 분기 삭제") { variants.remove(i); rebuildWidgets() },
            )
            conditionList(array(v, "conditions"))
            val lines = array(v, "dialogue")
            for (j in 0 until lines.size()) listItem("대사 ${j + 1}번째 줄 (기본·클리어 후 대사 대신)", lines, j, 512, true)
            text("승리 대사 (빈칸: 기본)", v, "winMessage")
            text("패배 대사 (빈칸: 기본)", v, "loseMessage")
            cells(Cell("추가 트레이너 경험치 (0~10000)", v, "experience", 10))
            val items = array(v, "rewards")
            for (j in 0 until items.size()) {
                val reward = items[j].asJsonObject
                cells(Cell("추가 아이템 ${j + 1} · ID", reward, "item", 128), Cell("수량 (1~64)", reward, "count", 2)) { items.remove(j); rebuildWidgets() }
            }
            val commands = array(v, "rewardCommands")
            for (j in 0 until commands.size()) listItem("추가 명령어 ${j + 1} ({player}, {uuid}, {x:N})", commands, j, 256, true)
            buttons(
                Btn("+ 대사 줄 (${lines.size()}/12)", active = lines.size() < 12) { lines.add("새 대사"); rebuildWidgets() },
                Btn("+ 아이템 (${items.size()}/16)", active = items.size() < 16) { items.add(gson.toJsonTree(TrainerReward())); rebuildWidgets() },
                Btn("+ 명령어 (${commands.size()}/8)", active = commands.size() < 8) { commands.add("give {player} minecraft:emerald 1"); rebuildWidgets() },
            )
        }
        buttons(Btn("+ 조건부 분기 추가 (${variants.size()}/${TrainerEvents.MAX_VARIANTS})", active = variants.size() < TrainerEvents.MAX_VARIANTS) {
            variants.add(gson.toJsonTree(TrainerVariant())); rebuildWidgets()
        })
        note("§7위에서부터 조건이 모두 맞는 첫 분기 하나만 적용합니다. 빈 대사는 기본값, 보상은 기본 보상에 더해 승리마다 지급(보상 배율 적용).")

        val events = array(draft, "events")
        for (i in 0 until events.size()) {
            val e = events[i].asJsonObject
            val trigger = e.get("trigger")?.asString?.takeIf { it in TrainerEvents.TRIGGERS } ?: "interact"
            val once = flag(e, "once")
            section("이벤트 ${i + 1}")
            buttons(
                Btn("시점: ${triggerLabels.getValue(trigger)}", "말 걸 때: 우클릭으로 대화를 시작할 때 (도전 가능 여부보다 먼저)\n플레이어 감지: 이동 탭의 감지가 켜져 있을 때 플레이어를 발견한 순간 (\"!\")\n" +
                    "  대화 전용 NPC는 이 시점의 이벤트가 실행될 때만 감지합니다\n배틀 시작: 도전을 수락해 배틀이 시작된 직후\n" +
                    "대화 종료: 도전 대화창을 도전하지 않고 닫았을 때\n플레이어 승리/패배: 이 트레이너와의 배틀이 끝났을 때\n" +
                    "선택지를 고른 뒤: 이 NPC의 '대화 선택지' 결과에서 보기를 골랐을 때 (조건에 선택지 키의 플래그·번호 필요)") {
                    val all = TrainerEvents.TRIGGERS
                    e.addProperty("trigger", all[(all.indexOf(trigger) + 1) % all.size]); rebuildWidgets()
                },
                Btn(if (once) "플레이어당 1회" else "매번 실행", "플레이어당 1회: 한 번 실행되면 그 플레이어에게는 다시 실행되지 않습니다.\n이벤트 순서를 바꾸면 실행 기록이 다른 이벤트로 옮겨 갑니다.") {
                    e.addProperty("once", !once); rebuildWidgets()
                },
                Btn("▲", "앞으로 옮기기", i > 0) { val prev = events[i - 1]; events.set(i - 1, events[i]); events.set(i, prev); rebuildWidgets() },
                Btn("× 이벤트 삭제") { events.remove(i); rebuildWidgets() },
            )
            conditionList(array(e, "conditions"))
            actionList(array(e, "actions"), events)
        }
        buttons(Btn("+ 이벤트 추가 (${events.size()}/${TrainerEvents.MAX_EVENTS})", active = events.size() < TrainerEvents.MAX_EVENTS) {
            events.add(gson.toJsonTree(NpcEvent())); rebuildWidgets()
        })
        note("§7이벤트는 위에서부터 차례로 실행합니다. 조건이 없으면 항상 실행합니다. 플래그는 다른 트레이너의 조건에서도 쓸 수 있습니다.")
    }

    private fun conditionList(conditions: JsonArray) {
        for (i in 0 until conditions.size()) {
            val c = conditions[i].asJsonObject
            val type = c.get("type")?.asString?.takeIf { it in TrainerEvents.CONDITION_TYPES } ?: "badge"
            val negate = flag(c, "negate")
            buttons(
                Btn("조건 ${i + 1}: ${conditionLabels.getValue(type)}", "누를 때마다 종류가 바뀝니다") {
                    val all = TrainerEvents.CONDITION_TYPES
                    c.addProperty("type", all[(all.indexOf(type) + 1) % all.size]); rebuildWidgets()
                },
                Btn(if (negate) "반대: 켬" else "반대: 끔", "켬: 이 조건이 맞지 않아야 통과합니다 (예: 배지가 없을 때만)") {
                    c.addProperty("negate", !negate); rebuildWidgets()
                },
                Btn("× 조건 삭제") { conditions.remove(i); rebuildWidgets() },
            )
            when (type) {
                "badge" -> cells(Cell("배지 ID (badges.json)", c, "id", 48))
                "badge_count" -> cells(Cell("가진 배지 수 (이상)", c, "count", 5))
                "trainer" -> cells(Cell("트레이너 ID", c, "id", 48), Cell("승리 횟수 (이상)", c, "count", 5))
                "flag" -> cells(Cell("플래그 키 (소문자·숫자·_.:-)", c, "id", 64), Cell("값 (빈칸: 켜져 있음)", c, "value", 64))
                "money" -> cells(Cell("보유 포켓달러 (이상, P)", c, "count", 9))
                "level" -> cells(Cell("트레이너 레벨 (이상, 1~100)", c, "count", 3))
                "story" -> cells(Cell("스토리 단계 (이상, 0~10000)", c, "count", 5))
                "pokemon" -> {
                    cells(Cell("포켓몬 속성 (빈칸: 아무 포켓몬, 예 pikachu shiny=yes)", c, "value", 256), Cell("마리 수 (이상)", c, "count", 4))
                    val partyOnly = c.get("id")?.takeIf { it.isJsonPrimitive }?.asString == "party"
                    buttons(Btn(if (partyOnly) "범위: 파티만" else "범위: 파티 + PC", "누를 때마다 바뀝니다") {
                        c.addProperty("id", if (partyOnly) "" else "party"); rebuildWidgets()
                    })
                }
                "quest" -> {
                    cells(Cell("퀘스트 ID (quests.json, /wm quest list)", c, "id", 48))
                    val state = c.get("value")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it in TrainerEvents.QUEST_STATE_LABELS } ?: "done"
                    buttons(Btn("상태: ${TrainerEvents.QUEST_STATE_LABELS.getValue(state)}",
                        "누를 때마다 바뀝니다\n완료: 한 번 이상 완료 · 진행 중: 받아서 진행 중 · 보고 가능: 진행 중이고 목표를 모두 채움\n받을 수 있음: 선행 퀘스트 완료·진행 중 아님 · 받지 않음: 아직 받은 적 없음") {
                        val all = TrainerEvents.QUEST_STATE_LABELS.keys.toList()
                        c.addProperty("value", all[(all.indexOf(state) + 1) % all.size]); rebuildWidgets()
                    })
                }
                else -> cells(Cell("아이템 ID", c, "id", 128), Cell("개수 (이상)", c, "count", 5))
            }
        }
        buttons(Btn("+ 조건 추가 (${conditions.size()}/${TrainerEvents.MAX_CONDITIONS})", active = conditions.size() < TrainerEvents.MAX_CONDITIONS) {
            conditions.add(gson.toJsonTree(NpcCondition())); rebuildWidgets()
        })
    }

    private fun actionList(actions: JsonArray, events: JsonArray) {
        for (i in 0 until actions.size()) {
            val a = actions[i].asJsonObject
            val type = a.get("type")?.asString?.takeIf { it in TrainerEvents.ACTION_TYPES } ?: "message"
            buttons(
                Btn("결과 ${i + 1}: ${actionLabels.getValue(type)}", "누를 때마다 종류가 바뀝니다") {
                    val all = TrainerEvents.ACTION_TYPES
                    val next = all[(all.indexOf(type) + 1) % all.size]
                    a.addProperty("type", next)
                    if (next == "teach_move" || next == "story") a.addProperty("count", 0)
                    if (next == "animation" && a.get("value")?.asString !in NpcAnimations.NAMES) a.addProperty("value", NpcAnimations.NAMES.first())
                    if (next == "choice") {
                        if (a.get("id")?.asString.isNullOrBlank()) a.addProperty("id", "answer")
                        val options = array(a, "options")
                        if (options.size() == 0) { options.add("예"); options.add("아니요") }
                    }
                    rebuildWidgets()
                },
                Btn("× 결과 삭제") { actions.remove(i); rebuildWidgets() },
            )
            when (type) {
                "message" -> text("대사 ({player}=플레이어 이름, 머리말 {speaker=…} 가능, 이어진 대사는 한 대화창)", a, "value")
                "animation" -> {
                    val anim = a.get("value")?.asString?.takeIf { it in NpcAnimations.NAMES } ?: NpcAnimations.NAMES.first()
                    buttons(Btn("동작: ${NpcAnimations.LABELS[anim]}", "누를 때마다 바뀝니다. 가장 가까운 이 NPC가 모두에게 보이게 재생합니다.") {
                        a.addProperty("value", NpcAnimations.NAMES[(NpcAnimations.NAMES.indexOf(anim) + 1) % NpcAnimations.NAMES.size]); rebuildWidgets()
                    })
                }
                "item" -> cells(Cell("아이템 ID", a, "id", 128), Cell("수량 (1~64)", a, "count", 2))
                "command" -> text("명령어 ({player}, {uuid}, 서버 권한 실행)", a, "value", 256)
                "flag" -> cells(Cell("플래그 키", a, "id", 64), Cell("값 (빈칸: true, -: 지움)", a, "value", 64))
                "money" -> cells(Cell("금액 P (음수: 차감, 모자라면 남은 결과 중단)", a, "count", 10))
                "story" -> {
                    cells(Cell("스토리 단계로 설정 (0~10000)", a, "count", 5))
                    note("§7그 값으로 바꿉니다 (낮추기도 함). 조건 '스토리 단계'와 함께 쓰세요.")
                }
                "pokemon" -> {
                    text("지급할 포켓몬 (속성 문자열, 예 eevee level=5 shiny=yes · @sample:<샘플 ID>)", a, "value", 512)
                    note("§7파티가 차면 PC로 보냅니다. 둘 다 가득 차면 알리고 남은 결과를 멈춥니다.")
                }
                "teach_move" -> {
                    cells(Cell("기술 ID (예 thunderbolt)", a, "id", 48), Cell("가격 P (0: 무료)", a, "count", 10))
                    val any = a.get("value")?.takeIf { it.isJsonPrimitive }?.asString == "any"
                    buttons(Btn(if (any) "대상: 아무 포켓몬" else "대상: 배울 수 있는 포켓몬만", "배울 수 있는 포켓몬: 레벨업·기술머신·가르침·알 기술 목록에 있는 포켓몬") {
                        a.addProperty("value", if (any) "" else "any"); rebuildWidgets()
                    })
                    note("§7Cobblemon 파티 선택 화면을 엽니다. 기술이 4개면 잊을 기술을 고릅니다. 다 고르면 가격을 받고 남은 결과를 이어서 실행합니다.")
                }
                "trade" -> {
                    cells(Cell("받을 포켓몬 종 (빈칸: 아무 포켓몬)", a, "id", 64))
                    text("줄 포켓몬 (속성 문자열 · @sample:<샘플 ID>)", a, "value", 512)
                    note("§7파티에서 받을 포켓몬을 고르면 줄 포켓몬으로 바꿉니다. 교환이 끝나야 남은 결과를 이어서 실행합니다 (취소하면 멈춤).")
                }
                "quest_start" -> {
                    cells(Cell("퀘스트 ID (quests.json)", a, "id", 48))
                    note("§7받을 수 없으면(진행 중·완료·선행 퀘스트 미완료) 알리고 남은 결과를 멈춥니다.")
                }
                "quest_complete" -> {
                    cells(Cell("퀘스트 ID (quests.json)", a, "id", 48))
                    note("§7목표를 모두 채웠으면 전달 아이템을 가져가고 보상 지급. 아니면 진행도를 알리고 남은 결과를 멈춥니다.")
                }
                "shop" -> {
                    cells(Cell("상점 ID (shops.json, /wm shop list)", a, "id", 48))
                    note("§7말 걸 때 시점이면 도전 대화창 대신 상점이 열립니다 (상점 NPC).")
                }
                "hall_of_fame" -> note("§7트레이너 카드에 첫 전당 등록 날짜를 남깁니다 (처음 한 번만, 이후에는 횟수만 늘어남).")
                "choice" -> choiceAction(a, events)
                else -> note("§7플레이어 파티를 모두 회복합니다.")
            }
        }
        buttons(Btn("+ 결과 추가 (${actions.size()}/${TrainerEvents.MAX_ACTIONS})", active = actions.size() < TrainerEvents.MAX_ACTIONS) {
            actions.add(gson.toJsonTree(NpcAction())); rebuildWidgets()
        })
    }

    /** [17] 대화 선택지: 키·질문·보기, 그리고 보기마다 '선택지를 고른 뒤' 이벤트를 만드는 버튼. */
    private fun choiceAction(a: JsonObject, events: JsonArray) {
        cells(Cell("선택지 키 (고른 번호 1~${TrainerChoices.MAX_OPTIONS}가 플래그 custom.<키>에 저장)", a, "id", 64))
        text("질문 ({player}=플레이어 이름)", a, "value", 512)
        val options = array(a, "options")
        for (j in 0 until options.size()) listItem("보기 ${j + 1} (최대 ${TrainerChoices.MAX_OPTION_LENGTH}자)", options, j,
            TrainerChoices.MAX_OPTION_LENGTH, options.size() > TrainerChoices.MIN_OPTIONS)
        val key = a.get("id")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        fun answered(n: Int) = (0 until events.size()).any { k ->
            val e = events[k].asJsonObject
            e.get("trigger")?.asString == "choice" && array(e, "conditions").any { c ->
                val o = c.asJsonObject
                o.get("type")?.asString == "flag" && o.get("id")?.asString == key && o.get("value")?.asString == n.toString()
            }
        }
        val missing = (1..options.size()).filterNot(::answered)
        buttons(
            Btn("+ 보기 (${options.size()}/${TrainerChoices.MAX_OPTIONS})", active = options.size() < TrainerChoices.MAX_OPTIONS) {
                options.add("새 보기"); rebuildWidgets()
            },
            Btn("+ 답 이벤트 만들기 (${missing.size})", "아직 없는 보기마다 '선택지를 고른 뒤' 이벤트를 아래에 만듭니다\n(조건: 플래그 $key = 보기 번호, 결과: 대사 1줄)",
                key.isNotBlank() && missing.isNotEmpty() && events.size() + missing.size <= TrainerEvents.MAX_EVENTS) {
                missing.forEach { n ->
                    val label = options[n - 1].takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                    events.add(gson.toJsonTree(NpcEvent("choice",
                        conditions = mutableListOf(NpcCondition("flag", key, n.toString())),
                        actions = mutableListOf(NpcAction("message", value = "'$label'(이)라고 했구나.")))))
                }
                message = "답 이벤트 ${missing.size}개를 아래에 만들었습니다. 대사와 결과를 고치세요."
                rebuildWidgets()
            },
        )
        note("§7보기를 고르면 번호를 저장하고, 그 번호 조건의 '선택지를 고른 뒤' 이벤트를 실행한 뒤 남은 결과를 잇습니다.")
        note("§7창을 닫으면 남은 결과를 멈춥니다. 답 이벤트가 상점·다른 선택지를 열면 이 이벤트의 남은 결과는 생략합니다.")
    }

    private fun movementTab() {
        val b = behavior()
        val p = patrol()
        section("행동 (경로 이동이 꺼져 있을 때)")
        val modes = listOf(false to false, false to true, true to false, true to true)
        val modeLabels = listOf("행동: 제자리", "행동: 제자리+감지", "행동: 배회", "행동: 배회+감지")
        val current = modes.indexOf(flag(b, "wander") to flag(b, "engage")).coerceAtLeast(0)
        buttons(
            Btn(modeLabels[current], "제자리: 배치 지점에 서 있음 / 배회: 반경 안을 무작위로 걸어 다님\n감지: 시야 거리 안에서 도전 가능한 플레이어를 발견하면 \"!\" 후 배틀 신청\n" +
                "경로 이동이 켜져 있으면 경로가 우선하며, 감지는 경로 이동 중에도 동작합니다.") {
                val (wander, engage) = modes[(current + 1) % modes.size]
                b.addProperty("wander", wander); b.addProperty("engage", engage); rebuildWidgets()
            },
            Btn(if (flag(b, "approach")) "다가오기: 켬" else "다가오기: 끔",
                "켬: 발견한 플레이어에게 걸어와서 말을 겁니다 (제자리 트레이너는 대화 후 원위치로 복귀)\n끔: 그 자리에서 바로 대화창을 띄웁니다.", flag(b, "engage")) {
                b.addProperty("approach", !flag(b, "approach")); rebuildWidgets()
            },
            Btn(if (flag(b, "lookAtPlayers")) "바라보기: 켬" else "바라보기: 끔", "가까운 플레이어를 바라봅니다") {
                b.addProperty("lookAtPlayers", !flag(b, "lookAtPlayers")); rebuildWidgets()
            },
        )
        cells(Cell("배회 반경 (2~16)", b, "wanderRadius", 8), Cell("감지 거리 (2~16)", b, "sightRange", 4), Cell("재감지 대기 (0~3600초)", b, "reengageSeconds", 6))
        // [20] Idle animation.
        val idle = b.get("idleAnimation")?.asString.orEmpty()
        val idleOrder = listOf("") + NpcAnimations.NAMES
        buttons(Btn("대기 동작: ${NpcAnimations.LABELS[idle] ?: "없음"}", "서 있을 때 아래 간격마다 이 동작을 합니다 (배틀·대화·이동 중에는 안 함).") {
            b.addProperty("idleAnimation", idleOrder[(idleOrder.indexOf(idle) + 1) % idleOrder.size]); rebuildWidgets()
        })
        if (idle.isNotEmpty()) cells(Cell("대기 동작 간격 (5~600초)", b, "idleInterval", 4))

        scheduleSection(b)

        section("경로 이동")
        val points = array(p, "points")
        val loop = (p.get("mode")?.asString ?: "loop") == "loop"
        buttons(
            Btn(if (flag(p, "enabled")) "경로: 켜짐" else "경로: 꺼짐", "켜면 아래 지점을 순서대로 이동합니다 (지점 1개 이상 필요)", points.size() > 0 || flag(p, "enabled")) {
                p.addProperty("enabled", !flag(p, "enabled")); rebuildWidgets()
            },
            Btn(if (loop) "방식: 순환" else "방식: 왕복", "순환: 마지막 지점 다음 첫 지점으로 / 왕복: 끝에서 되돌아옴") {
                p.addProperty("mode", if (loop) "ping_pong" else "loop"); rebuildWidgets()
            },
        )
        cells(Cell("이동 속도 (0.1~2.0, 배회·접근에도 사용)", p, "speed", 16))
        note("§7지점 좌표는 최초 배치 지점 기준 상대값입니다. 대기 단위는 틱 (20틱 = 1초).")
        for (i in 0 until points.size()) {
            val point = points[i].asJsonObject
            cells(Cell("${i + 1} · X", point, "x", 24), Cell("Y", point, "y", 24), Cell("Z", point, "z", 24), Cell("대기 틱", point, "waitTicks", 6)) {
                points.remove(i)
                if (points.size() == 0) p.addProperty("enabled", false)
                rebuildWidgets()
            }
        }
        buttons(Btn("+ 지점 추가 (${points.size()}/32)", active = points.size() < 32) { points.add(gson.toJsonTree(TrainerWaypoint())); rebuildWidgets() })
    }

    /** Time windows control movement and player detection separately. */
    private fun scheduleSection(b: JsonObject) {
        section("시간대별 행동")
        note("§7게임 시각에 맞는 첫 항목을 적용합니다. 해당 시간이 아니면 평소 행동으로 돌아갑니다.")
        note("§7좌표는 배치 지점 기준 상대값(가로 64·높이 16칸 이내). 끝 시각은 포함 안 함, 20→6 처럼 자정을 넘길 수 있음.")
        val list = array(b, "schedule")
        val order = listOf("") + NpcPoses.NAMES
        for (i in 0 until list.size()) {
            val e = list[i].asJsonObject
            cells(Cell("${i + 1} · 메모", e, "label", 24), Cell("시작 시", e, "from", 2), Cell("끝 시", e, "to", 2)) {
                list.remove(i); rebuildWidgets()
            }
            fun choice(key: String, labels: Map<String, String>, tip: String): Btn {
                val options = labels.keys.toList()
                val current = e[key]?.asString ?: options.first()
                return Btn(labels[current] ?: current, tip) {
                    e.addProperty(key, options[(options.indexOf(current) + 1) % options.size]); rebuildWidgets()
                }
            }
            buttons(choice("activity", linkedMapOf("hold" to "행동: 지점 대기", "wander" to "행동: 주변 배회", "route" to "행동: 경로 순찰"),
                "대기는 아래 좌표와 자세를 사용하고 배회는 아래 좌표를 중심으로 이동합니다. 순찰은 이동 탭에 등록한 경로를 따릅니다."),
                choice("detection", linkedMapOf("inherit" to "감지: 기본값", "off" to "감지: 끔", "call" to "감지: 제자리 호출", "approach" to "감지: 다가가기"),
                    "평소 감지 설정을 따르거나 이 시간에만 다른 방식으로 플레이어를 부릅니다."))
            cells(Cell("X", e, "x", 12), Cell("Y", e, "y", 12), Cell("Z", e, "z", 12), Cell("방향 (빈칸: 그대로)", e, "yaw", 8))
            val pose = e.get("pose")?.asString?.takeIf { it in order } ?: ""
            val npc = view.npc
            buttons(
                Btn("자세: ${NpcPoses.LABELS[pose] ?: "기본 자세"}", "도착한 뒤 할 자세 (기본 자세 = 기본 탭의 NPC 자세)") {
                    e.addProperty("pose", order[(order.indexOf(pose) + 1) % order.size]); rebuildWidgets()
                },
                Btn("지금 내 위치로", "내가 서 있는 곳·바라보는 방향을 이 항목의 지점으로 (NPC를 우클릭해 열었을 때)", npc != null && minecraft?.player != null) {
                    val me = minecraft?.player
                    val home = view.npc
                    if (me != null && home != null) {
                        fun r(v: Double) = Math.round(v * 2) / 2.0
                        e.addProperty("x", r(me.x - home.x)); e.addProperty("y", r(me.y - home.y)); e.addProperty("z", r(me.z - home.z))
                        e.addProperty("yaw", Math.round(net.minecraft.util.Mth.wrapDegrees(me.yRot)).toString())
                        rebuildWidgets()
                    }
                },
            )
        }
        buttons(Btn("+ 시간대 추가 (${list.size()}/8)", active = list.size() < 8) {
            list.add(gson.toJsonTree(TrainerScheduleEntry(label = if (list.size() == 0) "낮" else "")))
            rebuildWidgets()
        })
    }

    private fun rewardTab() {
        val once = flag(draft, "rewardOnce")
        buttons(Btn(if (once) "첫 승리 보상: 1회만" else "첫 승리 보상: 매 승리",
            "1회만: 첫 승리에 첫 승리 보상, 이후 승리에는 반복 보상 지급\n매 승리: 모든 승리에 첫 승리 보상 지급 (반복 보상은 사용 안 함)") {
            draft.addProperty("rewardOnce", !once); rebuildWidgets()
        })
        section("상금 (포켓달러)")
        cells(Cell("기본 배율 (×상대 최고 레벨, 0: 없음)", draft, "prizeBase", 5), Cell("고정 상금 P (0: 자동 계산)", draft, "prizeMoney", 9))
        note("§7승리마다 지급: 기본 배율 × 상대 최고 레벨 × 보상 배율. 예: 도로 16·체육관 트레이너 40·엘리트 60·관장 100·사천왕 150·챔피언 200.")
        note("§7고정 상금은 배율 없이 그대로 지급합니다. 도전자 포켓몬이 부적금화를 지니고 배틀에 나오면 2배.")
        section("트레이너 경험치")
        note("§7와규몬 트레이너 레벨 경험치입니다 (바닐라·포켓몬 경험치 아님). 기본으로 이 배틀에서 도전자 포켓몬들이 얻은 경험치의 합을 받고,")
        note("§7아래 첫 승리·반복 승리 칸의 값 × 보상 배율을 추가로 지급합니다 (0: 추가 없음).")
        section("보상 배율")
        val bonus = flag(draft, "levelRewardBonus")
        cells(Cell("보상 배율 (0~10, 1: 그대로)", draft, "rewardMultiplier", 6))
        buttons(Btn(if (bonus) "레벨 보정만큼 추가 배율: 켬" else "레벨 보정만큼 추가 배율: 끔",
            "켬: 배틀 탭의 레벨 보정을 쓰면 1 + 보정치/50 배를 더 곱합니다\n(+5 ×1.1, +20 ×1.4, +50 ×2, +75 ×2.5)") {
            draft.addProperty("levelRewardBonus", !bonus); rebuildWidgets()
        })
        note("§7아이템·기술머신 수량, 경험치, 보상 포켓달러에 곱합니다 (반올림, 최소 1개). 명령어에서는 {x:500}처럼 쓰면 500×배율.")
        note("§7포켓몬 보상은 배율과 관계없이 적은 그대로 주며, 파티가 차면 PC로 보냅니다.")
        for (repeat in listOf(false, true)) {
            val kind = if (repeat) "반복 승리" else "첫 승리"
            section(if (repeat) "반복 승리 보상${if (once) "" else " §7(매 승리 모드에서는 사용 안 함)"}" else "첫 승리 보상")
            cells(Cell("$kind 추가 트레이너 경험치 (0~100000)", draft, if (repeat) "repeatExperience" else "experience", 10),
                Cell("$kind 보상 포켓달러 P (상금과 별도, 0: 없음)", draft, if (repeat) "repeatRewardMoney" else "rewardMoney", 9))
            val tms = array(draft, if (repeat) "repeatRewardTms" else "rewardTms")
            for (i in 0 until tms.size()) tmRow(tms, i)
            val pokemon = array(draft, if (repeat) "repeatRewardPokemon" else "rewardPokemon")
            for (i in 0 until pokemon.size()) listItem("포켓몬 ${i + 1} (속성 문자열 예 eevee level=10 shiny=yes · @sample:<샘플 ID>)", pokemon, i, 512, true)
            buttons(
                Btn("+ 기술머신 (${tms.size()}/${TrainerDefinition.MAX_TM_REWARDS})", "기술머신 목록에서 골라 보상에 추가합니다",
                    tms.size() < TrainerDefinition.MAX_TM_REWARDS) { pickTm(null, tms) },
                Btn("+ 포켓몬 샘플 (${pokemon.size()}/${TrainerDefinition.MAX_POKEMON_REWARDS})", "저장된 포켓몬 샘플을 보상으로 줍니다",
                    pokemon.size() < TrainerDefinition.MAX_POKEMON_REWARDS) {
                    com.wagyumon.client.samples.PokemonSampleScreen.pick(this) { id -> pokemon.add(TrainerParty.SAMPLE_PREFIX + id) }
                },
                Btn("+ 포켓몬 직접", "속성 문자열로 입력할 칸을 추가합니다", pokemon.size() < TrainerDefinition.MAX_POKEMON_REWARDS) {
                    pokemon.add("eevee level=10"); rebuildWidgets()
                },
            )
            val items = array(draft, if (repeat) "repeatRewards" else "rewards")
            for (i in 0 until items.size()) {
                val reward = items[i].asJsonObject
                cells(Cell("아이템 ${i + 1} · ID", reward, "item", 128), Cell("수량 (1~64)", reward, "count", 2)) { items.remove(i); rebuildWidgets() }
            }
            val commands = array(draft, if (repeat) "repeatRewardCommands" else "rewardCommands")
            for (i in 0 until commands.size()) listItem("명령어 ${i + 1} ({player}=이름, {uuid}, 서버 권한 실행)", commands, i, 256, true)
            buttons(
                Btn("+ 아이템 (${items.size()}/16)", active = items.size() < 16) { items.add(gson.toJsonTree(TrainerReward())); rebuildWidgets() },
                Btn("+ 명령어 (${commands.size()}/8)", active = commands.size() < 8) { commands.add("give {player} minecraft:emerald 1"); rebuildWidgets() },
            )
        }
    }

    /** [11] One TM reward: picker button (shows the TM's name), count, delete. */
    private fun tmRow(tms: JsonArray, index: Int) {
        val tm = tms[index].asJsonObject
        val y = content.row(30) ?: return
        val number = tm.get("number")?.takeIf { it.isJsonPrimitive }?.asString?.toIntOrNull() ?: 0
        val countW = 56
        val pickW = cw - countW - 30
        labels += Label("기술머신 ${index + 1}", cx, y, pickW)
        labels += Label("수량 (1~64)", cx + pickW + 3, y, countW)
        button(tmLabel(number), cx, y + 9, pickW - 2, "누르면 다른 기술머신으로 바꿉니다") { pickTm(tm, tms) }
        box(cx + pickW + 3, y + 10, countW, tm, "count", 2)
        button("×", cx + cw - 20, y + 9, 20, "이 항목 삭제") { tms.remove(index); rebuildWidgets() }
    }
    private fun tmLabel(number: Int): String =
        com.wagyumon.feature.tm.TechnicalMachines.clientEntries?.firstOrNull { it.number == number }?.label()
            ?: "TM${number.toString().padStart(3, '0')} (목록에 없음)"
    /** [tm] null: add a new reward row with the picked number. */
    private fun pickTm(tm: JsonObject?, tms: JsonArray) {
        val entries = com.wagyumon.feature.tm.TechnicalMachines.clientEntries.orEmpty()
        if (entries.isEmpty()) { message = "기술머신 목록을 아직 받지 못했습니다. 다시 접속한 뒤 시도하세요."; rebuildWidgets(); return }
        val current = tm?.get("number")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        minecraft!!.setScreen(com.wagyumon.client.editor.OptionPickerScreen(this, Component.literal("보상 기술머신"),
            entries.map { com.wagyumon.client.editor.Option(it.number.toString(), it.label()) }, current) { picked ->
            picked.toIntOrNull()?.let { number ->
                if (tm != null) tm.addProperty("number", number)
                else tms.add(gson.toJsonTree(TrainerTmReward(number, 1)))
            }
        })
    }

    // ------------------------------------------------------------------ actions

    private fun changeParty(change: (JsonArray) -> Unit) {
        change(draft.getAsJsonArray("party") ?: JsonArray().also { draft.add("party", it) })
        draft.getAsJsonObject("battleDraw")?.let { options ->
            val size = draft.getAsJsonArray("party").size()
            val fixed = array(options, "fixed")
            for (i in fixed.size() - 1 downTo 0) if (fixed[i].asInt > size) fixed.remove(i)
        }
        message = "파티 초안을 변경했습니다. 저장을 눌러 반영하세요."
        rebuildWidgets()
    }
    private fun pickSample(index: Int?) {
        com.wagyumon.client.samples.PokemonSampleScreen.pick(this) { id ->
            changeParty { party ->
                val reference = TrainerParty.SAMPLE_PREFIX + id
                if (index == null) {
                    if (party.size() < 6) party.add(reference)
                } else if (index in 0 until party.size()) {
                    // Replacing the Pokémon keeps the slot's size setting.
                    party.set(index, JsonPrimitive(TrainerParty.join(reference, TrainerParty.split(party[index].asString).second)))
                }
            }
        }
    }
    private inner class MusicPicker : Screen(Component.literal("트레이너 배틀 BGM 선택")), com.wagyumon.client.editor.LightEditor {
        private var query = ""
        private val scroll = EditorScroll(23)
        override fun init() {
            val w = minOf(width - 24, 440)
            val x = (width - w) / 2
            val search = addRenderableWidget(EditBox(font, x, 30, w, 20, Component.literal("곡명 / ID 검색")))
            search.setMaxLength(64); search.value = query
            search.setHint(Component.literal("곡명 / ID 검색"))
            // Refresh only results so typing retains focus and cursor position.
            search.setResponder { query = it; scroll.reset(); results() }
            results()
        }
        private val resultButtons = mutableListOf<Button>()
        private fun results() {
            resultButtons.forEach { removeWidget(it) }; resultButtons.clear()
            val w = minOf(width - 24, 440); val x = (width - w) / 2
            fun choice(label: String, y: Int, action: () -> Unit): Button {
                val b = addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(label, w - 12))) { action() }.bounds(x, y, w, 20).build())
                b.tooltip = Tooltip.create(Component.literal(label))
                resultButtons.add(b); return b
            }
            val defaultName = view.music.firstOrNull { it.id == view.defaultMusic }?.title ?: view.defaultMusic.ifEmpty { "미지정" }
            choice("공통 배틀 곡 사용: $defaultName", 55) { select("") }
            scroll.begin(x, 80, w - 8, height - 28)
            view.music.filter { it.id.contains(query, true) || it.title.contains(query, true) }.forEach { track ->
                val y = scroll.row(20, 3) ?: return@forEach
                choice("${if (draft.get("battleMusic")?.asString == track.id) "✓ " else ""}${track.title} · ${track.id}", y) { select(track.id) }
            }
            choice("취소 · 돌아가기", height - 24) { onClose() }
            if (scroll.finish()) results()
        }
        override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
            if (scroll.contains(mouseX, mouseY) && scroll.scroll(scrollY)) { results(); return true }
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        }
        private fun select(id: String) {
            draft.addProperty("battleMusic", id)
            message = "배틀 음악을 선택했습니다. 저장을 눌러 반영하세요."
            minecraft!!.setScreen(this@TrainerEditorScreen)
        }
        override fun onClose() { minecraft!!.setScreen(this@TrainerEditorScreen) }
        override fun isPauseScreen() = false
        override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
            super.renderBackground(g, mx, my, delta)
            val w = minOf(width - 24, 440)
            EditorTheme.frame(g, (width - w) / 2 - 6, 4, (width + w) / 2 + 6, height - 1)
        }
        override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
            super.render(g, mx, my, delta)
            g.drawCenteredString(font, title, width / 2, 12, 0xFFFFFF)
            scroll.renderBar(g)
            if (view.music.isEmpty()) g.drawCenteredString(font, "등록된 곡이 없습니다. 음악 설정을 먼저 등록·리로드하세요.", width / 2, 85, 0xFFDD99)
        }
    }
    private fun discard(action: () -> Unit) {
        if (draft.toString() == baseline) action() else minecraft?.setScreen(ConfirmScreen({ yes ->
            if (yes) action() else minecraft?.setScreen(this)
        }, Component.literal("변경사항 버리기"), Component.literal("저장하지 않은 변경사항을 버릴까요?")))
    }
    /** Copy the current draft into a new, unsaved trainer; the server assigns nothing until a new ID is saved. */
    private fun duplicate() {
        draft = draft.deepCopy().apply { addProperty("id", "") }
        view = view.copy(originalId = "")
        tab = 0; content.reset()
        message = "복제한 새 트레이너 초안입니다. 새 ID를 입력하고 저장하세요. (월드에 배치된 NPC는 복제되지 않습니다)"
        rebuildWidgets()
    }
    /** [01] 복사: 초안 전체 (ID 제외, 다른 트레이너에 붙여넣기용). */
    private fun copyJson() {
        val copy = draft.deepCopy().apply { remove("id") }
        minecraft!!.keyboardHandler.clipboard = gson.toJson(copy)
        message = "초안을 JSON으로 복사했습니다 (ID 제외). 다른 트레이너에서 [JSON 붙여넣기]로 붙여 넣으세요."
        rebuildWidgets()
    }
    /**
     * [01] 붙여넣기: 클립보드 JSON 의 항목만 초안에 덮어쓴다 (없는 항목은 그대로, ID 는 유지).
     * 프리셋 파일({schemaVersion,id,name,trainer})이면 그 trainer 를 쓴다. 서버는 저장할 때 다시 검증한다.
     */
    private fun pasteJson() {
        message = try {
            val text = minecraft!!.keyboardHandler.clipboard.trim()
            require(text.isNotEmpty()) { "클립보드가 비어 있습니다." }
            require(text.toByteArray(Charsets.UTF_8).size <= 28000) { "JSON이 너무 깁니다 (최대 28 KB)." }
            val root = com.google.gson.JsonParser.parseString(text)
            require(root.isJsonObject) { "트레이너 설정 JSON 객체가 아닙니다." }
            val obj = root.asJsonObject.let { o -> if (o.has("trainer") && o.get("trainer").isJsonObject && o.has("schemaVersion")) o.getAsJsonObject("trainer") else o }
            val known = gson.toJsonTree(TrainerDefinition()).asJsonObject.keySet()
            val keys = obj.keySet().filter { it != "id" && it in known }
            require(keys.isNotEmpty()) { "붙여 넣을 트레이너 항목이 없습니다." }
            val merged = draft.deepCopy().apply { keys.forEach { add(it, obj.get(it).deepCopy()) } }
            // Round-trip through the definition type: wrong value types fail here instead of on save.
            draft = gson.toJsonTree(requireNotNull(gson.fromJson(merged, TrainerDefinition::class.java))).asJsonObject
            content.reset()
            "JSON ${keys.size}개 항목을 붙여 넣었습니다 (${keys.take(6).joinToString()}${if (keys.size > 6) " …" else ""}). 저장을 눌러 반영하세요."
        } catch (e: Exception) {
            "붙여넣기 실패: ${(e.message ?: e.javaClass.simpleName).take(200)}"
        }
        rebuildWidgets()
    }
    /** Replace every field except this trainer's ID with the preset's values. Not saved until 저장. */
    private fun applyPreset(trainer: JsonObject, note: String) {
        val merged = trainer.deepCopy().apply { add("id", draft.get("id")) }
        draft = gson.toJsonTree(gson.fromJson(merged, TrainerDefinition::class.java)).asJsonObject
        content.reset()
        message = note
    }
    private fun request(id: String) = discard {
        minecraft?.setScreen(this)
        if (WagyumonClientNetwork.send(TrainerEditorRequest(id))) {
            waiting = true; waitTicks = 0; message = "트레이너 설정을 불러오고 있습니다."; rebuildWidgets()
        } else message = "서버가 편집 화면을 지원하지 않습니다."
    }
    private fun save() {
        try {
            val parsed = gson.fromJson(draft, TrainerDefinition::class.java)
            val json = gson.toJson(parsed)
            require(json.toByteArray(Charsets.UTF_8).size <= 28000) { "입력 내용이 전송 한도 28 KB를 넘었습니다." }
            if (WagyumonClientNetwork.send(TrainerEditorRequest(view.originalId, view.revision, json))) {
                waiting = true; waitTicks = 0; message = "서버에서 설정을 검증하고 있습니다."; rebuildWidgets()
            } else message = "서버가 편집 화면을 지원하지 않습니다."
        } catch (e: Exception) { message = "숫자와 입력값을 확인하세요: ${e.message}" }
    }
    fun accept(next: TrainerEditorView) {
        waiting = false
        if (next.result == "tag_changed") {
            view = view.copy(nameTag = next.nameTag, npc = view.npc?.copy(nameTag = next.nameTag))
            placementInput.addProperty("nameTag", next.nameTag)
            message = next.message
            rebuildWidgets()
            return
        }
        if (next.result != "error") placementInput.remove("basicTag")
        if (next.result != "error") {
            if (next.originalId != view.originalId) content.reset()
            // Save replies do not carry the NPC: keep the 배치 tab while editing the same trainer.
            val npc = next.npc ?: view.npc?.takeIf { it.trainerId == next.originalId }
            if (npc == null && tab == 7) tab = 0
            view = next.copy(npc = npc); draft = gson.toJsonTree(next.draft).asJsonObject; baseline = draft.toString()
        }
        message = next.message
        rebuildWidgets()
    }
    /** [01] Server answer to a 배치 tab action: updated NPC info, or null when it was removed. */
    fun placement(reply: TrainerPlacementReply) {
        waiting = false
        val npc = view.npc
        val updated = reply.npc
        if (updated != null) { view = view.copy(npc = updated, nameTag = updated.nameTag); placementInput.remove("basicTag"); fillPlacementInput(updated) }
        else if (reply.ok && npc != null) { view = view.copy(npc = null); tab = 0; content.reset() }
        message = reply.message
        rebuildWidgets()
    }
    private fun fillPlacementInput(npc: TrainerNpcInfo) {
        placementInput.addProperty("nameTag", npc.nameTag.orEmpty())
        placementInput.addProperty("pos", "%.2f %.2f %.2f".format(java.util.Locale.ROOT, npc.x, npc.y, npc.z))
        placementInput.addProperty("yaw", npc.yaw?.let { "%.0f".format(java.util.Locale.ROOT, it) }.orEmpty())
    }
    private fun act(kind: String, value: String = "") {
        val npc = view.npc ?: return
        if (WagyumonClientNetwork.send(TrainerPlacementRequest(kind, value.take(96), npc.uuid))) {
            waiting = true; waitTicks = 0; message = "처리하고 있습니다…"; rebuildWidgets()
        } else message = "서버가 배치 기능을 지원하지 않습니다."
    }
    private fun ask(question: String, action: () -> Unit) {
        minecraft?.setScreen(ConfirmScreen({ yes -> minecraft?.setScreen(this); if (yes) action() },
            Component.literal("확인"), Component.literal(question)))
    }

    /** [01] Where this NPC stands, its facing, and per-NPC actions. Trainer settings stay shared by ID. */
    private fun placementTab() {
        val npc = view.npc ?: return
        if (!placementInput.has("pos")) fillPlacementInput(npc)
        section("이 NPC")
        note("§7트레이너 ${npc.trainerId} · ${npc.dimension}")
        note("§7배치 지점 %.1f %.1f %.1f · 방향 %s".format(java.util.Locale.ROOT, npc.x, npc.y, npc.z,
            npc.yaw?.let { "%.0f°".format(java.util.Locale.ROOT, it) } ?: "지정 안 함"))
        note(if (npc.sharing > 1) "§e이 설정을 쓰는 NPC가 ${npc.sharing}명 있습니다 (불러온 곳 기준). 다른 탭의 설정은 모두에게 적용됩니다."
            else "§7이 설정을 쓰는 NPC는 이 NPC뿐입니다 (불러온 곳 기준).")
        section("위치·방향 (바로 적용, 저장 필요 없음)")
        buttons(
            Btn("내 위치로", "내가 서 있는 곳으로 옮기고, 내가 보는 방향을 보게 합니다.") { act("here") },
            Btn("나를 바라보게", "지금 자리에서 나를 향하게 돌립니다.") { act("face_me") },
            Btn("NPC에게 가기", "내가 NPC 위치로 순간이동합니다.") { act("goto") },
        )
        cells(Cell("좌표 x y z", placementInput, "pos", 64), Cell("방향 (도)", placementInput, "yaw", 8))
        buttons(
            Btn("좌표로 옮기기", "위 좌표로 옮깁니다 (같은 차원, 불러온 청크). 방향은 유지합니다.") {
                act("pos", placementInput.get("pos")?.asString.orEmpty())
            },
            Btn("방향 적용", "0 남 · 90 서 · 180 북 · -90 동") { act("yaw", placementInput.get("yaw")?.asString.orEmpty()) },
        )
        note("§7방향: 0 남 · 90 서 · 180 북 · -90 동. 제자리 NPC는 아무도 없을 때 이 방향으로 돌아섭니다.")
        section("NPC 관리")
        npc.nameTag?.let { currentTag ->
            text("이름표 번호 (현재 #$currentTag)", placementInput, "nameTag", 4)
            buttons(Btn("번호 적용", "같은 트레이너 ID를 쓰는 모든 NPC의 이름 뒤 네 자리 번호를 변경합니다.") {
                act("name_tag", placementInput.get("nameTag")?.asString.orEmpty())
            })
        }
        note("현재 태그: " + npc.tags.orEmpty().joinToString(", ").ifEmpty { "없음" })
        text("NPC 태그", placementInput, "tag", 96)
        buttons(
            Btn("태그 추가") { act("tag_add", placementInput.get("tag")?.asString.orEmpty()) },
            Btn("태그 제거") { act("tag_remove", placementInput.get("tag")?.asString.orEmpty()) },
        )
        buttons(
            Btn("내 위치에 하나 더", "같은 트레이너 NPC를 내 위치에 하나 더 세웁니다 (나를 바라봄).") { act("clone_here") },
            Btn("다른 트레이너로", "이 NPC가 쓸 트레이너 설정을 다른 ID로 바꿉니다. 위치는 그대로입니다.") { pickRetag(npc) },
        )
        buttons(
            Btn("이 NPC만 따로", "저장된 설정을 복제해 새 ID(npc_0001 등)를 만들고 이 NPC만 그 ID를 쓰게 합니다.\n다른 NPC는 지금 설정을 그대로 씁니다. 저장하지 않은 변경은 버려집니다.") {
                discard { minecraft?.setScreen(this); ask("이 NPC만 새 트레이너로 분리할까요? (저장된 설정을 복제)") { act("separate") } }
            },
            Btn("§c제거", "이 NPC를 월드에서 제거합니다. 트레이너 설정(${npc.trainerId})은 남습니다.") {
                ask("이 NPC를 제거할까요? 트레이너 설정은 남습니다.") { act("remove") }
            },
        )
        buttons(Btn("§c완전삭제") {
            ask("이 NPC와 저장된 트레이너 설정 '${npc.trainerId}'을 영구 삭제할까요? 불러오지 않은 NPC가 이 설정을 사용하면 연결이 끊깁니다.") {
                act("purge", npc.trainerId)
            }
        })
    }
    private fun pickRetag(npc: TrainerNpcInfo) = discard {
        minecraft?.setScreen(com.wagyumon.client.editor.OptionPickerScreen(this, Component.literal("이 NPC가 쓸 트레이너"),
            view.trainers.filter { it.id != npc.trainerId }.map { com.wagyumon.client.editor.Option(it.id, it.name) }, npc.trainerId) { id ->
            act("retag", id)
        })
    }

    override fun tick() { if (waiting && ++waitTicks > 200) { waiting = false; message = "응답 대기 시간 초과. 다시 불러와 저장 여부를 확인하세요."; rebuildWidgets() } }
    override fun onClose() { if (!waiting) discard { minecraft?.setScreen(null) } }
    override fun isPauseScreen() = false

    override fun mouseMoved(x: Double, y: Double) = super.mouseMoved(localX(x), localY(y))
    override fun mouseClicked(x: Double, y: Double, button: Int) =
        super.mouseClicked(localX(x), localY(y), button)
    override fun mouseReleased(x: Double, y: Double, button: Int) =
        super.mouseReleased(localX(x), localY(y), button)
    override fun mouseDragged(x: Double, y: Double, button: Int, dx: Double, dy: Double) =
        super.mouseDragged(localX(x), localY(y), button, dx / editorScale, dy / editorScale)

    override fun mouseScrolled(x: Double, y: Double, scrollX: Double, scrollY: Double): Boolean {
        val mouseX = localX(x)
        val mouseY = localY(y)
        val target = when {
            content.contains(mouseX, mouseY) -> content
            list.contains(mouseX, mouseY) -> list
            else -> return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        }
        if (target.scroll(scrollY)) rebuildWidgets()
        return true
    }

    // ------------------------------------------------------------------ drawing

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        EditorTheme.frame(g, left, top, left + panelW, top + panelH)
        val bodyTop = top + EditorTheme.HEADER_HEIGHT + 5
        EditorTheme.inset(g, left + 3, bodyTop, left + sidebar + 9, top + panelH - 30)
    }
    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        val pose = g.pose()
        pose.pushPose()
        try {
            pose.translate(width * (1f - editorScale) / 2f, height * (1f - editorScale) / 2f, 0f)
            pose.scale(editorScale, editorScale, 1f)
            renderEditor(g, kotlin.math.floor(localX(mouseX.toDouble())).toInt(),
                kotlin.math.floor(localY(mouseY.toDouble())).toInt(), partialTick)
        } finally {
            pose.popPose()
        }
    }

    private fun renderEditor(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        val changed = if (draft.toString() != baseline) " §6● 저장 안 됨" else ""
        g.drawString(font, font.plainSubstrByWidth("트레이너 편집 · ${view.originalId.ifEmpty { "새 트레이너" }}", panelW - 120) + changed, left + 10, top + 6, 0xFFFFFF, false)
        labels.forEach { l ->
            if (l.header) {
                EditorTheme.accentMark(g, l.x, l.y - 1, 9)
                g.drawString(font, font.plainSubstrByWidth(l.text, l.width - 6), l.x + 5, l.y, EditorTheme.TEXT, false)
                g.fill(l.x + 5 + minOf(font.width(l.text), l.width - 6) + 4, l.y + 4, l.x + l.width, l.y + 5, EditorTheme.DIVIDER)
            } else g.drawString(font, font.plainSubstrByWidth(l.text, l.width), l.x, l.y, 0xBBD0DE, false)
        }
        content.renderBar(g)
        list.renderBar(g)
        val messageW = panelW - 344
        g.drawString(font, font.plainSubstrByWidth(message, messageW), left + 8, top + panelH - 18, 0xE7C48C, false)
        if (mouseY in top + panelH - 24..top + panelH - 4 && mouseX in left..left + messageW && font.width(message) > messageW)
            g.renderTooltip(font, font.split(Component.literal(message), minOf(360, width - 20)), mouseX, mouseY)
    }
}

object TrainerEditorClient {
    fun register() {
        WagyumonClientNetwork.receive(TrainerEditorViewPayload.TYPE) { payload, client ->
            if (client.player == null || client.level == null) return@receive
            val view = TrainerEditorUi.gson.fromJson(payload.json, TrainerEditorView::class.java)
            val current = client.screen
            if (current is TrainerEditorScreen && view.result != "open") current.accept(view)
            else if (view.result == "open") client.setScreen(TrainerEditorScreen(view))
        }
        // [01] Wand placement: place screen, and replies to the editor's 배치 tab.
        WagyumonClientNetwork.receive(TrainerJsonPayload.TYPE) { payload, client ->
            if (client.player == null) return@receive
            when (payload.kind) {
                "place" -> client.setScreen(TrainerPlaceScreen(TrainerEditorUi.gson.fromJson(payload.json, TrainerPlaceView::class.java)))
                "placement" -> {
                    val reply = TrainerEditorUi.gson.fromJson(payload.json, TrainerPlacementReply::class.java)
                    val screen = client.screen
                    if (screen is TrainerEditorScreen) screen.placement(reply)
                    else client.player?.displayClientMessage(Component.literal(reply.message), true)
                }
            }
        }
    }
}
