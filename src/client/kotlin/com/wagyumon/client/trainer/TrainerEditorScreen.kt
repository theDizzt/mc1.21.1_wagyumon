package com.wagyumon.client.trainer

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.trainer.*
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

class TrainerEditorScreen(private var view: TrainerEditorView) : Screen(Component.literal("트레이너 편집기")), com.wagyumon.client.editor.ThemedEditor {
    private val gson = TrainerEditorUi.gson
    private var draft = gson.toJsonTree(view.draft).asJsonObject
    private var baseline = draft.toString()
    private var tab = 0
    private var page = 0
    private var listPage = 0
    private var message = "같은 ID로 배치된 모든 NPC의 설정을 편집합니다."
    private var waiting = false
    private var waitTicks = 0
    private var left = 0
    private var top = 0
    private var panelW = 0
    private var panelH = 0
    private var rowsPerPage = 1
    private data class Field(val label: String, val owner: JsonObject, val key: String, val limit: Int = 512, val editable: Boolean = true)
    private val labels = mutableListOf<Triple<String, Int, Int>>()
    private val tabs = listOf("기본", "대사", "파티", "배틀", "이동", "보상")
    /** 대사 tab: 0 basic dialogue, 1 after-clear dialogue. 보상 tab: first items/commands, repeat items/commands. */
    private var dialogueView = 0
    private var rewardView = 0
    /** 이동 tab: 0 route (경로), 1 behaviour (행동: wander/engage). */
    private var moveView = 0
    /** 배틀 tab: 0 music/rematch/messages, 1 level & battle rules ([05]·[06]). */
    private var battleView = 0
    private fun rules(): JsonObject = draft.getAsJsonObject("rules")
        ?: gson.toJsonTree(TrainerBattleRules()).asJsonObject.also { draft.add("rules", it) }
    private val levelLabels = mapOf("fixed" to "레벨: 고정", "equal" to "레벨: 플레이어 +0", "common" to "레벨: 플레이어 +5",
        "uncommon" to "레벨: 플레이어 +10", "rare" to "레벨: 플레이어 +20", "haunted" to "레벨: 플레이어 +25",
        "epic" to "레벨: 플레이어 +30", "legendary" to "레벨: 플레이어 +40", "ultimate" to "레벨: 플레이어 +50", "drowned" to "레벨: 플레이어 +75")
    private val formatLabels = mapOf("singles" to "형식: 싱글", "doubles" to "형식: 더블", "triples" to "형식: 트리플")
    private fun behavior(): JsonObject = draft.getAsJsonObject("behavior")
        ?: gson.toJsonTree(TrainerBehavior()).asJsonObject.also { draft.add("behavior", it) }
    private val rewardViews = listOf("rewards" to "보기: 첫 승리 아이템", "rewardCommands" to "보기: 첫 승리 명령어",
        "repeatRewards" to "보기: 반복 승리 아이템", "repeatRewardCommands" to "보기: 반복 승리 명령어")
    private val rematchLabels = mapOf("cooldown" to "재도전: 쿨타임", "once" to "재도전: 1회 (승리 후 사라짐)",
        "once_per_player" to "재도전: 플레이어당 1회", "game_day" to "재도전: 게임 하루 1회", "real_day" to "재도전: 현실 하루 1회")
    private fun listKey(): String? = when (tab) {
        1 -> if (dialogueView == 0) "dialogue" else "clearedDialogue"
        4 -> if (moveView == 0) "points" else null
        5 -> rewardViews[rewardView].first
        else -> null
    }
    /** Older drafts (e.g. from a preset written before these fields) may lack a list: create it on demand. */
    private fun array(owner: JsonObject, key: String): JsonArray =
        owner.getAsJsonArray(key) ?: JsonArray().also { owner.add(key, it) }

    private fun button(text: String, x: Int, y: Int, w: Int, action: () -> Unit): Button =
        addRenderableWidget(Button.builder(Component.literal(text)) { action() }.bounds(x, y, w, 20).build())

    override fun init() {
        flushLists()
        adapters.clear()
        panelW = minOf(width - 12, 680).coerceAtLeast(300)
        panelH = minOf(height - 12, 390).coerceAtLeast(220)
        left = (width - panelW) / 2; top = (height - panelH) / 2
        labels.clear()
        val sidebar = if (panelW < 440) 88 else 116
        val x = left + sidebar + 12
        val contentW = panelW - sidebar - 24
        tabs.forEachIndexed { index, label ->
            button(label, x + index * (contentW / tabs.size), top + 30, contentW / tabs.size - 2) {
                tab = index; page = 0; rebuildWidgets()
            }.active = index != tab && !waiting
        }
        val listRows = ((panelH - 178) / 23).coerceAtLeast(1)
        button("복제", left + 8, top + panelH - 112, sidebar - 8) { duplicate() }.active = !waiting
        button("프리셋", left + 8, top + panelH - 89, sidebar - 8) {
            flushLists()
            minecraft!!.setScreen(TrainerPresetScreen(this, { flushLists(); draft.deepCopy() }, ::applyPreset))
        }.active = !waiting
        val listPages = ((view.trainers.size + listRows - 1) / listRows).coerceAtLeast(1)
        listPage = listPage.coerceIn(0, listPages - 1)
        view.trainers.drop(listPage * listRows).take(listRows).forEachIndexed { i, trainer ->
            button(font.plainSubstrByWidth(trainer.name, sidebar - 18), left + 8, top + 57 + i * 23, sidebar - 8) {
                request(trainer.id)
            }.active = !waiting
        }
        button("새로 만들기", left + 8, top + 30, sidebar - 8) { request("") }.active = !waiting
        button("<", left + 8, top + panelH - 66, 30) { listPage--; rebuildWidgets() }.active = listPage > 0 && !waiting
        button(">", left + sidebar - 30, top + panelH - 66, 30) { listPage++; rebuildWidgets() }.active = listPage < listPages - 1 && !waiting
        val fields = fields()
        if (tab == 0 || (tab == 3 && battleView == 0)) {
            val id = draft.get("battleMusic")?.asString.orEmpty()
            val name = view.music.firstOrNull { it.id == id }?.title ?: id.ifEmpty { "공통 곡" }
            val musicW = (if (tab == 3) contentW / 3 else contentW / 2) - 3
            button(font.plainSubstrByWidth("배틀 BGM 선택: $name", musicW - 8), x, top + 55, musicW) {
                flushLists(); minecraft!!.setScreen(MusicPicker())
            }.active = !waiting
        }
        if (tab == 3) button(if (battleView == 0) "보기: 대사" else "보기: 규칙", x + contentW * 2 / 3, top + 55, contentW - contentW * 2 / 3) {
            battleView = 1 - battleView; page = 0; rebuildWidgets()
        }.active = !waiting
        if (tab == 3 && battleView == 1) {
            val r = rules()
            val third = contentW / 3
            val levels = TrainerBattleRules.LEVEL_OFFSETS.keys.toList()
            val level = r.get("levelMode")?.asString?.takeIf { it in levels } ?: "fixed"
            button(font.plainSubstrByWidth(levelLabels.getValue(level), third - 11), x, top + 55, third - 3) {
                r.addProperty("levelMode", levels[(levels.indexOf(level) + 1) % levels.size]); rebuildWidgets()
            }.also { it.tooltip = net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                "고정: 파티에 적은 레벨 그대로
플레이어 +N: 도전자 파티 최고 레벨 + N에 맞춰 상대 파티 전체를 올리거나 내림 (멤버 간 레벨 차는 유지, 1~100)
" +
                "moves=를 적지 않은 포켓몬은 바뀐 레벨에 맞는 기술로 다시 배웁니다. 샘플 포켓몬은 기술을 유지합니다.")) }.active = !waiting
            val formats = TrainerBattleRules.FORMATS
            val format = r.get("format")?.asString?.takeIf { it in formats } ?: "singles"
            val half = third / 2
            button(formatLabels.getValue(format), x + third, top + 55, half - 3) {
                r.addProperty("format", formats[(formats.indexOf(format) + 1) % formats.size]); rebuildWidgets()
            }.active = !waiting
            val heal = r.get("fullHeal")?.asBoolean ?: false
            button(if (heal) "회복: 켬" else "회복: 끔", x + third + half, top + 55, third - half - 3) {
                r.addProperty("fullHeal", !heal); rebuildWidgets()
            }.also { it.tooltip = net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                "켬: 배틀 시작 시 도전자의 포켓몬을 완전 회복합니다.
참가 수·레벨 상한이 없으면 실제 파티가 회복됩니다.")) }.active = !waiting
        }
        if (tab == 3 && battleView == 0) {
            val modes = TrainerDefinition.REMATCH_MODES
            val current = draft.get("rematch")?.asString?.takeIf { it in modes } ?: "cooldown"
            val b = button(font.plainSubstrByWidth(rematchLabels.getValue(current), contentW / 3 - 8), x + contentW / 3, top + 55, contentW / 3 - 3) {
                draft.addProperty("rematch", modes[(modes.indexOf(current) + 1) % modes.size]); rebuildWidgets()
            }
            b.tooltip = net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                "쿨타임: 승리 후 대기시간이 지나면 다시 도전\n1회: 승리한 플레이어에게 NPC가 보이지 않음 (OP는 보임)\n" +
                "플레이어당 1회: NPC는 보이지만 다시 도전 불가\n게임/현실 하루 1회: 하루에 한 번 승리까지\n패배·도주는 횟수에 포함되지 않습니다."))
            b.active = !waiting
        }
        if (tab == 0) {
            val skinFile = draft.get("skinFile")?.asString.orEmpty()
            val slim = draft.get("skinModel")?.asString == "slim"
            val label = if (skinFile.isEmpty()) "스킨 파일: 없음" else "스킨 파일: $skinFile${if (slim) " (슬림)" else ""}"
            button(font.plainSubstrByWidth(label, contentW / 2 - 8), x + contentW / 2, top + 55, contentW / 2) {
                flushLists()
                minecraft!!.setScreen(TrainerSkinPicker(this, skinFile, if (slim) "slim" else "default") { id, model ->
                    draft.addProperty("skinFile", id); draft.addProperty("skinModel", model)
                    message = if (id.isEmpty()) "파일 스킨을 해제했습니다. 저장을 눌러 반영하세요."
                        else "스킨 파일을 선택했습니다. 저장을 눌러 반영하세요. (파일 스킨이 플레이어 스킨보다 우선)"
                })
            }.active = !waiting
        }
        val collection = listKey()
        if (collection != null) {
            val owner = if (tab == 4) draft.getAsJsonObject("patrol") else draft
            val list = array(owner, collection)
            val commands = collection.endsWith("Commands")
            val maximum = when { tab == 1 -> 12; tab == 4 -> 32; commands -> 8; else -> 16 }
            val slot = if (tab == 5 || tab == 4) contentW / 4 else contentW / 3
            button("+ 추가", x, top + 55, slot - 3) {
                when {
                    tab == 1 -> list.add("새 대사")
                    tab == 4 -> list.add(gson.toJsonTree(TrainerWaypoint()))
                    commands -> list.add("give {player} minecraft:emerald 1")
                    else -> list.add(gson.toJsonTree(TrainerReward()))
                }
                page = Int.MAX_VALUE; rebuildWidgets()
            }.active = list.size() < maximum && !waiting
            button("끝 삭제", x + slot, top + 55, slot - 3) {
                list.remove(list.size() - 1)
                if (tab == 4 && list.size() == 0) owner.addProperty("enabled", false)
                rebuildWidgets()
            }.active = list.size() > (if (collection == "dialogue") 1 else 0) && !waiting
        }
        if (tab == 1) button(if (dialogueView == 0) "보기: 기본 대사" else "보기: 클리어 후 대사", x + contentW * 2 / 3, top + 55, contentW / 3) {
            dialogueView = 1 - dialogueView; page = 0; rebuildWidgets()
        }.active = !waiting
        if (tab == 4) {
            val quarter = contentW / 4
            val patrol = draft.getAsJsonObject("patrol")
            if (moveView == 0) {
                button(if (patrol.get("enabled").asBoolean) "경로: 켜짐" else "경로: 꺼짐", x + quarter * 2, top + 55, quarter - 3) {
                    patrol.addProperty("enabled", !patrol.get("enabled").asBoolean); rebuildWidgets()
                }.active = !waiting
            } else {
                val b = behavior()
                fun flag(key: String) = b.get(key)?.asBoolean ?: false
                val modes = listOf(false to false, false to true, true to false, true to true)
                val modeLabels = listOf("행동: 제자리", "행동: 제자리+감지", "행동: 배회", "행동: 배회+감지")
                val current = modes.indexOf(flag("wander") to flag("engage")).coerceAtLeast(0)
                button(font.plainSubstrByWidth(modeLabels[current], quarter * 2 - 11), x, top + 55, quarter * 2 - 3) {
                    val (wander, engage) = modes[(current + 1) % modes.size]
                    b.addProperty("wander", wander); b.addProperty("engage", engage); rebuildWidgets()
                }.also { it.tooltip = net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                    "제자리: 배치 지점에 서 있음 / 배회: 반경 안을 무작위로 걸어 다님\n감지: 시야 거리 안에서 도전 가능한 플레이어를 발견하면 \"!\" 후 배틀 신청\n" +
                    "경로 이동이 켜져 있으면 경로가 우선하며, 감지는 경로 이동 중에도 동작합니다.")) }.active = !waiting
                button(if (flag("approach")) "다가오기: 켬" else "다가오기: 끔", x + quarter * 2, top + 55, quarter - 3) {
                    b.addProperty("approach", !flag("approach")); rebuildWidgets()
                }.also { it.tooltip = net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                    "켬: 발견한 플레이어에게 걸어와서 말을 겁니다 (제자리 트레이너는 대화 후 원위치로 복귀)\n끔: 그 자리에서 바로 대화창을 띄웁니다.")) }
                    .active = !waiting && flag("engage")
            }
            button(if (moveView == 0) "보기: 경로" else "보기: 행동", x + quarter * 3, top + 55, contentW - quarter * 3) {
                moveView = 1 - moveView; page = 0; rebuildWidgets()
            }.active = !waiting
        }
        if (tab == 2) {
            val party = draft.getAsJsonArray("party")
            val fifth = contentW / 5
            button("+ 샘플", x, top + 55, fifth - 3) { pickSample(null) }.active = !waiting && party.size() < 6
            button("+ 직접", x + fifth, top + 55, fifth - 3) {
                changeParty { it.add("pidgey level=5"); page = it.size() - 1 }
            }.active = !waiting && party.size() < 6
            button("무작위", x + fifth * 2, top + 55, fifth - 3) {
                flushLists()
                minecraft!!.setScreen(TrainerPartyDrawScreen(this) { ids ->
                    changeParty { list ->
                        while (list.size() > 0) list.remove(0)
                        ids.forEach { list.add(TrainerParty.SAMPLE_PREFIX + it) }
                        page = 0
                    }
                    message = "무작위 샘플 ${ids.size}마리로 파티 초안을 바꿨습니다. 저장을 눌러 반영하세요."
                })
            }.also { it.tooltip = net.minecraft.client.gui.components.Tooltip.create(Component.literal("저장된 샘플에서 타입·마릿수를 정해 무작위로 파티를 구성합니다. 미리보기 후 적용하며, 저장한 파티로 매 배틀을 진행합니다.")) }
                .active = !waiting
            button("초기화", x + fifth * 3, top + 55, fifth - 3) {
                flushLists()
                minecraft!!.setScreen(ConfirmScreen({ yes ->
                    minecraft!!.setScreen(this)
                    if (yes) {
                        changeParty { list -> while (list.size() > 0) list.remove(0); list.add("pidgey level=5"); page = 0 }
                        message = "파티 초안을 초기화했습니다 (구구 5레벨 1마리). 저장 전까지는 반영되지 않습니다."
                    }
                }, Component.literal("파티 초기화"), Component.literal("파티를 구구 5레벨 1마리로 초기화할까요? 저장하기 전에는 불러오기로 되돌릴 수 있습니다.")))
            }.active = !waiting
            button("샘플 관리", x + fifth * 4, top + 55, contentW - fifth * 4) {
                flushLists()
                com.wagyumon.client.samples.PokemonSampleScreen.open(this)
            }.active = !waiting
        }
        if (tab == 5) {
            val quarter = contentW / 4
            button(if (draft.get("rewardOnce").asBoolean) "첫 보상: 1회만" else "첫 보상: 매 승리", x + quarter * 2, top + 55, quarter - 3) {
                draft.addProperty("rewardOnce", !draft.get("rewardOnce").asBoolean); rebuildWidgets()
            }.also {
                it.tooltip = net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                    "1회만: 첫 승리에 첫 보상, 이후 승리에는 반복 보상 지급\n매 승리: 모든 승리에 첫 보상 지급 (반복 보상은 사용 안 함)"))
            }.active = !waiting
            button(font.plainSubstrByWidth(rewardViews[rewardView].second, contentW - quarter * 3 - 8), x + quarter * 3, top + 55, contentW - quarter * 3) {
                rewardView = (rewardView + 1) % rewardViews.size; page = 0; rebuildWidgets()
            }.active = !waiting
        }
        rowsPerPage = ((panelH - 151) / 36).coerceAtLeast(1)
        val pages = if (tab == 2) draft.getAsJsonArray("party").size().coerceAtLeast(1)
            else ((fields.size + rowsPerPage - 1) / rowsPerPage).coerceAtLeast(1)
        page = page.coerceIn(0, pages - 1)
        if (tab == 2) initPartySlot(x, contentW)
        fields.drop(page * rowsPerPage).take(rowsPerPage).forEachIndexed { i, field ->
            val y = top + 82 + i * 36
            labels += Triple(field.label, x, y)
            val box = addRenderableWidget(EditBox(font, x, y + 11, contentW, 18, Component.literal(field.label)))
            box.setMaxLength(field.limit)
            box.value = field.owner.get(field.key)?.asString.orEmpty()
            box.setEditable(field.editable && !waiting)
            box.setResponder { field.owner.addProperty(field.key, it) }
        }
        button("<", x, top + panelH - 61, 28) { page--; rebuildWidgets() }.active = page > 0 && !waiting
        button(">", x + 32, top + panelH - 61, 28) { page++; rebuildWidgets() }.active = page < pages - 1 && !waiting
        labels += Triple("${page + 1}/$pages", x + 64, top + panelH - 55)
        button("불러오기", x + contentW - 76, top + panelH - 61, 76) { request(view.originalId) }.active = !waiting
        button(if (waiting) "대기 중…" else "저장", left + panelW - 130, top + panelH - 27, 58) { save() }.active = !waiting
        button("닫기", left + panelW - 66, top + panelH - 27, 58) { onClose() }
    }

    private fun fields(): List<Field> = buildList {
        fun field(label: String, key: String, owner: JsonObject = draft, limit: Int = 512, editable: Boolean = true) {
            add(Field(label, owner, key, limit, editable))
        }
        when (tab) {
            0 -> {
                field("ID (저장 후 변경 불가)", "id", limit = 48, editable = view.originalId.isEmpty())
                field("이름", "name", limit = 64); field("스킨 플레이어 이름 (파일 스킨이 없을 때 사용, 빈칸: 기본)", "skinPlayer", limit = 16)
                field("NPC 클래스", "npcClass", limit = 128)
            }
            1 -> {
                // Wrap list elements for EditBox bindings; responders update the backing array below.
                val list = array(draft, listKey()!!)
                val adapter = listAdapter(list)
                val prefix = if (dialogueView == 0) "대사" else "클리어 후 대사 (빈 목록: 기본 대사 사용)"
                list.forEachIndexed { index, _ ->
                    field("$prefix ${index + 1}", "$index", adapter, 512)
                }
            }
            3 -> if (battleView == 1) {
                val r = rules()
                field("배틀 난이도 (0~5)", "skill", limit = 8)
                field("참가 수 제한 (0: 제한 없음, 1~6: 파티 앞에서부터 싸울 수 있는 포켓몬)", "partySize", r, 2)
                field("도전자 레벨 상한 (0: 없음, 1~100: 넘는 포켓몬은 상한 레벨로 배틀)", "levelCap", r, 3)
                field("상한까지 레벨 올리기: true / false (상한 필요)", "raiseToCap", r, 5)
            } else {
                field("배틀 난이도 (0~5)", "skill", limit = 8); field("재도전 대기시간 (초, 쿨타임 방식)", "cooldownSeconds", limit = 10)
                field("배틀 시작 시 대사 (빈칸: 없음)", "battleStartMessage")
                field("플레이어 승리 시 대사", "winMessage"); field("재승리 시 대사 (빈칸: 승리 대사 사용)", "rematchWinMessage")
                field("플레이어 패배 시 대사", "loseMessage")
                field("대기 중 안내 ({time}=남은 시간, 빈칸: 기본 문구)", "waitMessage", limit = 200)
                field("더 이상 도전할 수 없을 때 대사 (빈칸: 기본 문구)", "doneMessage")
            }
            4 -> if (moveView == 1) {
                val b = behavior()
                field("배회 반경 (2~16블록, 배치 지점 기준)", "wanderRadius", b, 8)
                field("감지 거리 (2~16블록, 시야가 트인 플레이어만)", "sightRange", b, 4)
                field("같은 플레이어 재감지 대기 (0~3600초)", "reengageSeconds", b, 6)
                field("플레이어 바라보기: true / false", "lookAtPlayers", b, 5)
                field("이동 속도 (0.1~2.0, 배회·접근에도 사용)", "speed", draft.getAsJsonObject("patrol"), 16)
            } else {
                val patrol = draft.getAsJsonObject("patrol")
                field("이동 속도 (0.1~2.0)", "speed", patrol, 16)
                field("이동 방식: loop / ping_pong", "mode", patrol, 16)
                patrol.getAsJsonArray("points").forEachIndexed { i, point ->
                    listOf("x", "y", "z", "waitTicks").forEach { key ->
                        field("지점 ${i + 1} · ${if (key == "waitTicks") "대기 틱" else "상대 $key"} (최초 배치점 기준)", key, point.asJsonObject, 24)
                    }
                }
            }
            5 -> {
                val key = listKey()!!
                val repeat = key.startsWith("repeat")
                val kind = if (repeat) "반복 승리" else "첫 승리"
                val list = array(draft, key)
                if (key.endsWith("Commands")) {
                    val adapter = listAdapter(list)
                    list.forEachIndexed { index, _ ->
                        field("$kind 명령어 ${index + 1} ({player}=이름, {uuid}, 서버 권한 실행)", "$index", adapter, 256)
                    }
                } else {
                    field("$kind Minecraft 경험치 (0~10000)", if (repeat) "repeatExperience" else "experience", limit = 10)
                    list.forEachIndexed { i, reward ->
                        field("$kind 보상 ${i + 1} · 아이템 ID", "item", reward.asJsonObject, 128)
                        field("$kind 보상 ${i + 1} · 수량 (1~64)", "count", reward.asJsonObject, 8)
                    }
                }
            }
        }
    }

    private val adapters = mutableListOf<Pair<JsonArray, JsonObject>>()
    private fun changeParty(change: (JsonArray) -> Unit) {
        flushLists(); adapters.clear()
        change(draft.getAsJsonArray("party"))
        message = "파티 초안을 변경했습니다. 저장을 눌러 반영하세요."
        rebuildWidgets()
    }
    private fun pickSample(index: Int?) {
        flushLists(); adapters.clear()
        com.wagyumon.client.samples.PokemonSampleScreen.pick(this) { id ->
            changeParty { party ->
                val reference = com.google.gson.JsonPrimitive(TrainerParty.SAMPLE_PREFIX + id)
                if (index == null) {
                    if (party.size() < 6) { party.add(reference); page = party.size() - 1 }
                } else if (index in 0 until party.size()) {
                    // Replacing the Pokémon keeps the slot's size setting.
                    party.set(index, com.google.gson.JsonPrimitive(TrainerParty.join(reference.asString, TrainerParty.split(party[index].asString).second)))
                }
            }
        }
    }
    private fun initPartySlot(x: Int, contentW: Int) {
        val party = draft.getAsJsonArray("party")
        if (party.size() == 0) {
            labels += Triple("샘플 또는 직접 입력으로 포켓몬을 추가하세요.", x, top + 83)
            return
        }
        val index = page
        val value = party[index].asString
        labels += Triple("파티 ${index + 1}/${party.size()} · ${if (value.startsWith(TrainerParty.SAMPLE_PREFIX)) "샘플 참조" else "속성 직접 입력"}", x, top + 82)
        // The entry and its size suffix are edited separately; each responder re-joins with the other's current value.
        val (base, scale) = TrainerParty.split(value)
        val box = addRenderableWidget(EditBox(font, x, top + 93, contentW, 18, Component.literal("포켓몬 속성 또는 @sample:ID")))
        box.setMaxLength(2000); box.value = base; box.setEditable(!waiting)
        box.setResponder { party.set(index, com.google.gson.JsonPrimitive(TrainerParty.join(it, TrainerParty.split(party[index].asString).second))) }
        labels += Triple("크기 배율 (${TrainerParty.MIN_SCALE}~${TrainerParty.MAX_SCALE}, 빈칸: 기본 크기)", x, top + 145)
        val scaleBox = addRenderableWidget(EditBox(font, x, top + 156, contentW / 3, 18, Component.literal("크기 배율")))
        scaleBox.setMaxLength(8); scaleBox.value = scale.orEmpty(); scaleBox.setEditable(!waiting)
        scaleBox.setHint(Component.literal("예: 1.2"))
        scaleBox.setResponder { party.set(index, com.google.gson.JsonPrimitive(TrainerParty.join(TrainerParty.split(party[index].asString).first, it))) }
        val quarter = contentW / 4
        button("샘플 선택", x, top + 119, quarter - 2) { pickSample(index) }.active = !waiting
        button("앞으로", x + quarter, top + 119, quarter - 2) {
            changeParty { val selected = it[index]; it.set(index, it[index - 1]); it.set(index - 1, selected); page-- }
        }.active = !waiting && index > 0
        button("뒤로", x + quarter * 2, top + 119, quarter - 2) {
            changeParty { val selected = it[index]; it.set(index, it[index + 1]); it.set(index + 1, selected); page++ }
        }.active = !waiting && index + 1 < party.size()
        button("제거", x + quarter * 3, top + 119, quarter - 2) {
            changeParty { it.remove(index) }
        }.active = !waiting && party.size() > 1
    }
    private inner class MusicPicker : Screen(Component.literal("트레이너 배틀 BGM 선택")), com.wagyumon.client.editor.ThemedEditor {
        private var query = ""
        private var musicPage = 0
        override fun init() {
            val w = minOf(width - 24, 440)
            val x = (width - w) / 2
            val search = addRenderableWidget(EditBox(font, x, 30, w, 20, Component.literal("곡명 / ID 검색")))
            search.setMaxLength(64); search.value = query
            search.setHint(Component.literal("곡명 / ID 검색"))
            // Refresh only results so typing retains focus and cursor position.
            search.setResponder { query = it; musicPage = 0; results() }
            results()
        }
        private val resultButtons = mutableListOf<Button>()
        private fun results() {
            resultButtons.forEach { removeWidget(it) }; resultButtons.clear()
            val w = minOf(width - 24, 440); val x = (width - w) / 2
            fun choice(label: String, y: Int, action: () -> Unit): Button {
                val b = addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(label, w - 12))) { action() }.bounds(x, y, w, 20).build())
                b.tooltip = net.minecraft.client.gui.components.Tooltip.create(Component.literal(label))
                resultButtons.add(b); return b
            }
            val defaultName = view.music.firstOrNull { it.id == view.defaultMusic }?.title ?: view.defaultMusic.ifEmpty { "미지정" }
            choice("공통 배틀 곡 사용: $defaultName", 55) { select("") }
            val matches = view.music.filter { it.id.contains(query, true) || it.title.contains(query, true) }
            val rows = ((height - 154) / 23).coerceAtLeast(1)
            val pages = ((matches.size + rows - 1) / rows).coerceAtLeast(1)
            musicPage = musicPage.coerceIn(0, pages - 1)
            matches.drop(musicPage * rows).take(rows).forEachIndexed { i, track ->
                choice("${if (draft["battleMusic"].asString == track.id) "✓ " else ""}${track.title} · ${track.id}", 80 + i * 23) { select(track.id) }
            }
            choice("이전 페이지 (${musicPage + 1}/$pages)", height - 68) { musicPage--; results() }.active = musicPage > 0
            choice("다음 페이지", height - 45) { musicPage++; results() }.active = musicPage + 1 < pages
            choice("취소 · 돌아가기", height - 22) { onClose() }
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
            com.wagyumon.client.editor.EditorTheme.frame(g, (width - w) / 2 - 6, 4, (width + w) / 2 + 6, height - 1)
        }
        override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
            super.render(g, mx, my, delta)
            g.drawCenteredString(font, title, width / 2, 12, 0xFFFFFF)
            if (view.music.isEmpty()) g.drawCenteredString(font, "등록된 곡이 없습니다. 음악 설정을 먼저 등록·리로드하세요.", width / 2, 85, 0xFFDD99)
        }
    }
    private fun listAdapter(list: JsonArray): JsonObject = JsonObject().also { obj ->
        list.forEachIndexed { index, element -> obj.add("$index", element) }; adapters += list to obj
    }
    private fun flushLists() {
        adapters.forEach { (list, values) -> values.entrySet().forEach { (key, value) ->
            val index = key.toInt(); if (index < list.size()) list.set(index, value)
        } }
    }
    private fun discard(action: () -> Unit) {
        flushLists()
        if (draft.toString() == baseline) action() else minecraft?.setScreen(ConfirmScreen({ yes ->
            if (yes) action() else minecraft?.setScreen(this)
        }, Component.literal("변경사항 버리기"), Component.literal("저장하지 않은 변경사항을 버릴까요?")))
    }
    /** Copy the current draft into a new, unsaved trainer; the server assigns nothing until a new ID is saved. */
    private fun duplicate() {
        flushLists(); adapters.clear()
        draft = draft.deepCopy().apply { addProperty("id", "") }
        view = view.copy(originalId = "")
        tab = 0; page = 0
        message = "복제한 새 트레이너 초안입니다. 새 ID를 입력하고 저장하세요. (월드에 배치된 NPC는 복제되지 않습니다)"
        rebuildWidgets()
    }
    /** Replace every field except this trainer's ID with the preset's values. Not saved until 저장. */
    private fun applyPreset(trainer: JsonObject, note: String) {
        adapters.clear()
        val merged = trainer.deepCopy().apply { add("id", draft.get("id")) }
        draft = gson.toJsonTree(gson.fromJson(merged, TrainerDefinition::class.java)).asJsonObject
        page = 0
        message = note
    }
    private fun request(id: String) = discard {
        minecraft?.setScreen(this)
        if (WagyumonClientNetwork.send(TrainerEditorRequest(id))) {
            waiting = true; waitTicks = 0; message = "트레이너 설정을 불러오고 있습니다."; rebuildWidgets()
        } else message = "서버가 편집 화면을 지원하지 않습니다."
    }
    private fun save() {
        flushLists()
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
        if (next.result != "error") {
            adapters.clear(); view = next; draft = gson.toJsonTree(next.draft).asJsonObject; baseline = draft.toString()
        }
        message = next.message
        rebuildWidgets()
    }
    override fun tick() { if (waiting && ++waitTicks > 200) { waiting = false; message = "응답 대기 시간 초과. 다시 불러와 저장 여부를 확인하세요."; rebuildWidgets() } }
    override fun onClose() { if (!waiting) discard { minecraft?.setScreen(null) } }
    override fun isPauseScreen() = false
    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        com.wagyumon.client.editor.EditorTheme.frame(g, left - 4, top - 4, left + panelW + 4, top + panelH + 4)
    }
    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawString(font, "트레이너 편집 · ${view.originalId.ifEmpty { "새 트레이너" }}", left + 8, top + 5, 0xFFFFFF, false)
        labels.forEach { (label, x, y) -> g.drawString(font, font.plainSubstrByWidth(label, panelW - 145), x, y, 0xBBD0DE, false) }
        g.drawString(font, font.plainSubstrByWidth(message, panelW - 154), left + 10, top + panelH - 21, 0xE7C48C, false)
        if (mouseY in top + panelH - 29..top + panelH - 8 && mouseX < left + panelW - 140)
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
    }
}
