package com.wagyumon.feature.editor

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.gatedisplay.GateDisplayEntity
import com.wagyumon.feature.station.Station
import com.wagyumon.feature.station.EntranceRoute
import com.wagyumon.feature.station.StationSignEntity
import com.wagyumon.feature.station.StationLine
import com.wagyumon.feature.gatedisplay.GateDisplayLayout
import com.wagyumon.feature.polesign.PoleSignBlock
import com.wagyumon.feature.polesign.PoleSignBlockEntity
import com.wagyumon.feature.polesign.PoleSigns
import com.wagyumon.feature.signboard.SignBoardEntity
import com.wagyumon.feature.signboard.SignBoardBlock
import com.wagyumon.feature.signboard.SignBoardLibrary
import com.wagyumon.feature.signboard.SignBoardData
import com.wagyumon.feature.signboard.SignPreview
import com.wagyumon.feature.statue.StatueBlock
import com.wagyumon.feature.statue.StatueBlockEntity
import com.wagyumon.feature.water.WaterEffectBlockEntity
import com.wagyumon.feature.furniture.GardenLights.Spot
import net.minecraft.core.BlockPos
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.Mth
import java.util.Locale

/**
 * One field of a block edit form. type: text | number | toggle | choice | species | header (a section title,
 * no value). options: value to label. refresh: picking a value asks the server for a new form at once.
 * maxLength: text limit (0 = default).
 */
data class FormField(
    val key: String, val label: String, val type: String, val value: String,
    val options: List<List<String>> = emptyList(), val hint: String = "",
    val refresh: Boolean = false, val maxLength: Int = 0,
)
/** Server → client: the edit form for the block at x/y/z. */
data class BlockForm(
    val kind: String, val dimension: String, val x: Int, val y: Int, val z: Int, val title: String,
    val fields: List<FormField>, val actions: List<List<String>> = emptyList(), val message: String = "", val ok: Boolean = true,
)
/** Client → server: values to apply, or an extra action (e.g. "face"). */
data class BlockFormSubmit(
    val kind: String = "", val dimension: String = "", val x: Int = 0, val y: Int = 0, val z: Int = 0,
    val values: Map<String, String> = emptyMap(), val action: String = "",
)

data class BlockFormPayload(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<BlockFormPayload>("block_form")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, BlockFormPayload> = StreamCodec.of(
            { buf, value -> buf.writeUtf(value.json, 65536) }, { buf -> BlockFormPayload(buf.readUtf(65536)) })
    }
}
data class BlockFormSubmitPayload(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<BlockFormSubmitPayload>("block_form_submit")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, BlockFormSubmitPayload> = StreamCodec.of(
            { buf, value -> buf.writeUtf(value.json, 16384) }, { buf -> BlockFormSubmitPayload(buf.readUtf(16384)) })
    }
}

/**
 * GUI editing for pole signs, sign boards and statues (replaces the chat-click menus). The server owns
 * validation: every submitted value is checked here with the same rules as the `/wm` commands.
 */
object BlockForms {
    val gson = Gson()
    private class Invalid(message: String) : Exception(message)

    fun register() {
        WagyumonNetwork.s2c(SignPreview.TYPE, SignPreview.CODEC)
        WagyumonNetwork.s2c(BlockFormPayload.TYPE, BlockFormPayload.CODEC)
        WagyumonNetwork.c2s(BlockFormSubmitPayload.TYPE, BlockFormSubmitPayload.CODEC) { payload, player -> submit(player, payload.json) }
    }

    /** Sends the form; false when there is nothing editable or the client cannot show it (caller falls back to chat). */
    @JvmStatic fun open(player: ServerPlayer, pos: BlockPos): Boolean {
        val form = build(player, pos, "", true) ?: return false
        return WagyumonNetwork.send(player, BlockFormPayload(gson.toJson(form)))
    }

    private fun admin(player: ServerPlayer) = !player.isSpectator && player.createCommandSourceStack().hasPermission(2)

    /** Pole signs are three blocks tall; the data lives in the bottom one. */
    private fun target(player: ServerPlayer, pos: BlockPos): BlockPos {
        val state = player.serverLevel().getBlockState(pos)
        return if (state.`is`(PoleSigns.BLOCK)) pos.below(state.getValue(PoleSignBlock.PART)) else pos
    }

    private fun build(player: ServerPlayer, clicked: BlockPos, message: String, ok: Boolean): BlockForm? {
        val level = player.serverLevel()
        val pos = target(player, clicked)
        val dim = level.dimension().location().toString()
        fun form(kind: String, title: String, fields: List<FormField>, actions: List<List<String>> = emptyList()) =
            BlockForm(kind, dim, pos.x, pos.y, pos.z, title, fields, actions, message, ok)
        return when (val entity = level.getBlockEntity(pos)) {
            is PoleSignBlockEntity -> form("polesign", "폴사인 편집", listOf(
                FormField("number", "와일드존 번호 (1~3자리)", "text", entity.number()),
                FormField("interval", "광고 교체 간격 (초)", "number", entity.intervalSeconds().toString()),
                FormField("transition", "광고 전환 효과", "choice", entity.transition(), listOf(
                    listOf("fade", "페이드"), listOf("slide", "위로 밀기"), listOf("flip", "카드 뒤집기"), listOf("none", "없음"))),
                FormField("source", "광고 출처", "choice", if (entity.usesFolderImages()) "folder" else "custom",
                    listOf(listOf("folder", "config 폴더 광고"), listOf("custom", "리소스 목록 직접 지정"))),
                FormField("banners", "광고 리소스 (직접 지정일 때, 쉼표 구분)", "text",
                    if (entity.usesFolderImages()) "" else entity.banners().joinToString(", "),
                    hint = "wagyumon:textures/polesign/banner_1.png, ..."),
            ))
            is StationSignEntity -> form(if (entity.entrance) "entrance" else "station", if (entity.entrance) "역 입구 역명판 편집" else "역명판 편집", buildList {
                val layout = entity.placement
                add(FormField("", "크기와 위치 (블록 단위 · 세로 설치 시 가로와 세로를 교환)", "header", ""))
                add(FormField("width", "가로 크기 (0.25~16)", "text", layout.width.toString()))
                add(FormField("height", "세로 크기 (0.25~16)", "text", layout.height.toString()))
                add(FormField("horizontal", "좌우 이동 (−4~4, 오른쪽 +)", "text", layout.horizontal.toString()))
                add(FormField("elevation", "높이 이동 (−4~4, 위쪽 +)", "text", layout.elevation.toString()))
                add(FormField("gap", "벽과의 간격 (0~0.75, 0이면 밀착)", "text", layout.gap.toString()))
                fun preset(i: Int, number: String, line: String) {
                    val selected = StationLine.find(number, line)
                    add(FormField("routePreset$i", "노선 프리셋", "choice", selected?.prefix.orEmpty(),
                        listOf(listOf("", "직접 입력")) + StationLine.entries.map { listOf(it.prefix, it.label) }))
                }
                if (entity.entrance) {
                    val vertical = entity.blockState.getValue(com.wagyumon.feature.station.StationSignBlock.VERTICAL)
                    add(FormField("orientation", "설치 방향", "choice", if (vertical) "v" else "h", listOf(listOf("h", "가로"), listOf("v", "세로"))))
                    add(FormField("", "노선 1", "header", ""))
                    preset(1, entity.stations[1].number, entity.line)
                    add(FormField("line", "노선 기호", "text", entity.line, maxLength = 40))
                    add(FormField("lineEnglish", "호선 영문명", "text", entity.lineEnglish, maxLength = 40))
                } else {
                    preset(1, entity.stations[1].number, "")
                    add(FormField("direction", "다음 역 방향", "choice", if (entity.leftward) "left" else "right",
                        listOf(listOf("left", "← 왼쪽"), listOf("right", "오른쪽 →"))))
                }
                entity.stations.forEachIndexed { i, s ->
                    if (entity.entrance && i != 1) return@forEachIndexed
                    add(FormField("", listOf("이전 역", "현재 역", "다음 역")[i], "header", ""))
                    add(FormField("name$i", "역 이름", "text", s.name, maxLength = 40))
                    add(FormField("number$i", "역번호", "text", s.number, maxLength = 10))
                    add(FormField("color$i", "역번호 원 색상", "text", "#%06X".format(s.color), hint = "#RRGGBB", maxLength = 7))
                    add(FormField("english$i", "영문명", "text", s.english, maxLength = 40))
                    add(FormField("hanja$i", "한자명", "text", s.hanja, maxLength = 40))
                }
                if (entity.entrance) for (i in 2..StationSignEntity.MAX_ROUTES) {
                    val route = entity.extraRoutes.getOrNull(i - 2)
                    add(FormField("", "노선 $i (번호와 기호를 모두 비우면 삭제)", "header", ""))
                    preset(i, route?.number.orEmpty(), route?.line.orEmpty())
                    add(FormField("number$i", "역번호", "text", route?.number.orEmpty(), maxLength = 10))
                    add(FormField("line$i", "노선 기호", "text", route?.line.orEmpty(), maxLength = 40))
                    add(FormField("lineEnglish$i", "영문 기호", "text", route?.english.orEmpty(), maxLength = 40))
                    add(FormField("color$i", "원 색상", "text", "#%06X".format(route?.color ?: 0x808080), maxLength = 7))
                }
            })
            is GateDisplayEntity -> {
                val layout = GateDisplayLayout.of(level, pos)
                form("gatedisplay", "게이트 전광판 편집", listOf(
                    FormField("", "연결된 전광판 ${layout.owners().size}칸 · 가로 ${layout.width}칸 × 글자 줄 높이 ${layout.rows}칸 · 모두 같은 문구", "header", ""),
                    FormField("text", "문구 (줄바꿈은 \\n, 줄마다 따로 흐름)", "text", entity.text().replace("\n", "\\n"),
                        hint = "예: 회화 지방 ▶ 1번 도로 방면", maxLength = GateDisplayEntity.MAX_TEXT + 16),
                    FormField("color", "글자 색", "text", String.format("#%06X", entity.color()), hint = "#RRGGBB (기본 #FFB020 주황)", maxLength = 7),
                    FormField("scroll", "흐르기", "choice", entity.scroll(), listOf(
                        listOf("auto", "길 때만 흐름"), listOf("always", "항상 흐름"), listOf("off", "고정 (가운데, 넘치면 잘림)"))),
                    FormField("speed", "흐르는 속도 (초당 LED 칸 ${GateDisplayEntity.MIN_SPEED}~${GateDisplayEntity.MAX_SPEED}, 16칸 = 1블록)", "number", entity.speed().toString()),
                    FormField("", "안내 순환 (켜면 위 문구 다음에 차례로 표시)", "header", ""),
                    FormField("road", "도로 정보 (전광판이 있는 영역 이름·설명)", "toggle", entity.showsInfo("road").toString()),
                    FormField("weather", "날씨 정보 (그 영역의 날씨·주의 문구)", "toggle", entity.showsInfo("weather").toString()),
                    FormField("tip", "이용 팁 (1분마다 바뀜)", "toggle", entity.showsInfo("tip").toString()),
                    FormField("security", "정보 보안 문구 (1분마다 바뀜)", "toggle", entity.showsInfo("security").toString()),
                    FormField("interval", "흐르지 않는 안내 표시 시간 (초 ${GateDisplayEntity.MIN_INTERVAL}~${GateDisplayEntity.MAX_INTERVAL})", "number", entity.interval().toString()),
                ))
            }
            is SignBoardEntity -> {
                val ids = SignBoardLibrary.designIds().ifEmpty { listOf(entity.design()) }
                val designs = (if (entity.design() in ids) ids else listOf(entity.design()) + ids).map { listOf(it, it) }
                val spec = entity.localSpec() ?: SignBoardLibrary.spec(entity.design()) ?: SignBoardLibrary.Spec(id = entity.design())
                fun n(v: Float) = v.toBigDecimal().stripTrailingZeros().toPlainString()
                fun files(list: List<String>, current: String, none: String? = null) =
                    (listOfNotNull(none?.let { listOf("", it) }) +
                        (if (current.isEmpty() || current in list) list else listOf(current) + list).map { listOf(it, it) })
                form("signboard", "입체 간판 편집", listOf(
                    FormField("", "이 간판", "header", ""),
                    FormField("mount", "설치 위치", "choice", if (entity.blockState.getValue(SignBoardBlock.WALL)) "wall" else "center",
                        listOf(listOf("wall", "벽면 밀착"), listOf("center", "블록 중앙"))),
                    FormField("design", "디자인 (고르면 아래 설정을 불러옴)", "choice", entity.design(), designs, refresh = true),
                    FormField("orientation", "방향", "choice", entity.orientation(), listOf(
                        listOf("auto", "디자인 그대로"), listOf("horizontal", "가로형"), listOf("vertical", "세로형"))),
                    FormField("blockBoard", "배경판 (이 간판만)", "choice", entity.board(), listOf(
                        listOf("design", "디자인 설정 따름"), listOf("on", "켜기"), listOf("off", "끄기"))),
                    FormField("blockBoardColor", "배경판 색 (이 간판만, 비우면 디자인 색)", "text",
                        if (entity.boardColor() < 0) "" else String.format("#%06X", entity.boardColor()), hint = "#RRGGBB", maxLength = 7),
                    FormField("", "위치 조정 · 정면 기준 ±1블록 (한 칸 1/16)", "header", ""),
                    FormField("offsetX", "좌우 (− 왼쪽 / + 오른쪽)", "signOffset", n(entity.offsetX())),
                    FormField("offsetY", "높이 (− 아래 / + 위)", "signOffset", n(entity.offsetY())),
                    FormField("offsetZ", "깊이 (− 뒤로 / + 앞으로)", "signOffset", n(entity.offsetZ())),
                    FormField("", "문구와 서식 · 이 간판에만 적용", "header", ""),
                    FormField("id", "디자인 ID (변경하면 문구 없이 새 서식 등록)", "text", spec.id, hint = "영문/한글/숫자/_/-", maxLength = 64),
                    FormField("text", "문구 (줄바꿈은 \\n)", "text", spec.text.replace("\n", "\\n"), hint = "예: 와규\\n마트", maxLength = 600),
                    FormField("font", "폰트", "choice", spec.font, files(SignBoardLibrary.fonts(), spec.font)),
                    FormField("color", "글자 색", "text", spec.color, hint = "#RRGGBB", maxLength = 7),
                    FormField("lineStyles", "줄·글자별 서식", "signLines", SignBoardData.encode(spec.lineStyles)),
                    FormField("vertical", "세로쓰기 (줄바꿈 없는 문구)", "toggle", spec.vertical.toString()),
                    FormField("emissive", "발광 (어두운 곳에서도 밝게)", "toggle", spec.emissive.toString()),
                    FormField("", "크기", "header", ""),
                    FormField("width", "가로 (0.25~8 블록)", "number", n(spec.width)),
                    FormField("height", "세로 (0.25~8 블록)", "number", n(spec.height)),
                    FormField("depth", "두께 (0.01~0.5 블록)", "number", n(spec.depth)),
                    FormField("", "배경 · 이미지", "header", ""),
                    FormField("board", "배경판", "toggle", spec.board.toString()),
                    FormField("boardColor", "배경판 색", "text", spec.boardColor, hint = "#RRGGBB", maxLength = 7),
                    FormField("image", "그림·아이콘 (문구 대신 표시)", "choice", spec.image, files(SignBoardLibrary.images(), spec.image, "없음 (문구 사용)")),
                    FormField("keyColor", "투명하게 뺄 색 (비우면 없음)", "text", spec.keyColor, hint = "#RRGGBB", maxLength = 7),
                ))
            }
            is Spot -> {
                val s = entity.settings()
                form("spotlight", "스포트라이트 설정", listOf(
                    FormField("motion", "움직임", "choice", s.motion(), listOf(
                        listOf("fixed", "고정"), listOf("swing", "좌우 왕복"), listOf("rotate", "회전"))),
                    FormField("yaw", "방향 (0 남 · 90 서 · 180 북 · 270 동)", "number", s.yaw().toString()),
                    FormField("pitch", "상하 각도 (−90~90° · 위쪽 +)", "number", s.pitch().toString()),
                    FormField("sweep", "왕복 좌우 각도 (각 0~180°)", "number", s.sweep().toString()),
                    FormField("period", "주기 (1~60초)", "number", s.period().toString()),
                    FormField("range", "거리 (1~32블록)", "number", s.range().toString()),
                    FormField("width", "퍼짐 반각 (1~25°)", "number", s.width().toString()),
                    FormField("color", "조명 색", "text", String.format("#%06X", s.color()), hint = "#RRGGBB", maxLength = 7)
                ))
            }
            is WaterEffectBlockEntity -> {
                val e = entity
                fun n(v: Float) = if (v % 1f == 0f) v.toInt().toString() else "%.2f".format(Locale.ROOT, v).trimEnd('0').trimEnd('.')
                form("fountain", "분수대 노즐 설정", listOf(
                    FormField("", "모양", "header", ""),
                    FormField("pattern", "형태", "choice", e.pattern(), FOUNTAIN_PATTERNS),
                    FormField("motion", "분사 방법", "choice", e.motion(), FOUNTAIN_MOTIONS),
                    FormField("period", "분사 주기 (초, ${n(WaterEffectBlockEntity.MIN_PERIOD)}~${n(WaterEffectBlockEntity.MAX_PERIOD)}) · 맥박·물결·번갈아·회전·점프·간헐천", "number", n(e.period())),
                    FormField("", "물줄기", "header", ""),
                    FormField("height", "높이 (블록, ${n(WaterEffectBlockEntity.MIN_HEIGHT)}~${n(WaterEffectBlockEntity.MAX_HEIGHT)})", "number", n(e.height())),
                    FormField("angle", "각도 (${n(WaterEffectBlockEntity.MIN_ANGLE)}~90, 90 = 바로 위 · 낮을수록 멀리 날아감)", "number", n(e.angle())),
                    FormField("yaw", "방향 (도, 설치한 방향 기준 시계 방향)", "number", n(e.yaw())),
                    FormField("power", "세기 · 물 양 (${WaterEffectBlockEntity.MIN_POWER}~${WaterEffectBlockEntity.MAX_POWER})", "number", e.power().toString()),
                    FormField("jets", "갈래 수 (${WaterEffectBlockEntity.MIN_JETS}~${WaterEffectBlockEntity.MAX_JETS}, 한 줄기 형태는 무시)", "number", e.jets().toString()),
                    FormField("radius", "둘레 반지름 (블록, 0~${n(WaterEffectBlockEntity.MAX_RADIUS)}) · 원형·나선·기둥·음악·안개", "number", n(e.radius())),
                    FormField("", "색", "header", ""),
                    FormField("color", "물 색", "text", String.format("#%06X", e.color()), hint = "#RRGGBB (기본 #A8DCFF)", maxLength = 7),
                    FormField("rainbow", "무지개 색 (켜면 물 색 대신 바뀌는 색)", "toggle", e.rainbow().toString()),
                ))
            }
            is StatueBlockEntity -> {
                val s = entity
                val pedestal = level.getBlockState(pos).getValue(StatueBlock.PEDESTAL)
                fun n(v: Float) = if (v % 1f == 0f) v.toInt().toString() else v.toString()
                form("statue", "포켓몬 석상 편집", listOf(
                    FormField("species", "포켓몬", "species", s.species().removePrefix("cobblemon:")),
                    FormField("aspects", "특성 aspects (쉼표 구분)", "text", s.aspects(), hint = "shiny, ..."),
                    FormField("pose", "자세", "choice", s.pose(), StatueBlockEntity.POSES.map { listOf(it, it) }),
                    FormField("material", "재질", "choice", s.material(), StatueBlockEntity.MATERIALS.map { listOf(it, it) }),
                    FormField("scale", "크기 (0.05~16)", "number", n(s.scale())),
                    FormField("yaw", "방향 (0 = 남쪽)", "number", n(s.yaw())),
                    FormField("pitch", "앞뒤 기울기", "number", n(s.pitch())),
                    FormField("roll", "좌우 기울기", "number", n(s.roll())),
                    FormField("offsetX", "위치 보정: 오른쪽", "number", n(s.offsetX())),
                    FormField("offsetY", "위치 보정: 위", "number", n(s.offsetY())),
                    FormField("offsetZ", "위치 보정: 앞", "number", n(s.offsetZ())),
                    FormField("autoGround", "받침대에 자동 맞춤", "toggle", s.autoGround().toString()),
                    FormField("animated", "움직임", "toggle", s.animated().toString()),
                    FormField("pedestal", "받침대 보이기", "toggle", pedestal.toString()),
                    FormField("jet", "물줄기", "toggle", s.jet().toString()),
                    FormField("jetX", "물줄기 시작점: 오른쪽", "number", n(s.jetX())),
                    FormField("jetY", "물줄기 시작점: 위", "number", n(s.jetY())),
                    FormField("jetZ", "물줄기 시작점: 앞", "number", n(s.jetZ())),
                    FormField("jetPitch", "물줄기 각도 (90 = 위)", "number", n(s.jetPitch())),
                    FormField("jetPower", "물줄기 세기 (0~1.5)", "number", n(s.jetPower())),
                ), listOf(listOf("face", "나를 바라보게")))
            }
            else -> null
        }
    }

    private val FOUNTAIN_PATTERNS = listOf(
        listOf("single", "한 줄기"), listOf("multi", "가운데 + 여러 갈래"), listOf("ring_out", "원형 (바깥으로)"),
        listOf("ring_in", "원형 (안쪽으로 · 왕관)"), listOf("fan", "부채꼴"), listOf("dome", "돔 (사방으로 흩뿌림)"),
        listOf("column", "기둥 (굵은 물기둥)"), listOf("spiral", "나선 (소용돌이)"), listOf("musical", "음악 분수 (자동 연출)"),
        listOf("mist", "안개"),
    )
    private val FOUNTAIN_MOTIONS = listOf(
        listOf("steady", "계속 분사"), listOf("pulse", "맥박 (다 같이 오르내림)"), listOf("wave", "물결 (차례로 오르내림)"),
        listOf("alternate", "번갈아"), listOf("rotate", "회전"), listOf("jump", "점프 (끊어서 쏘기)"), listOf("geyser", "간헐천 (가끔 크게 분출)"),
    )

    /** Sign design settings from the form, with the quick checks; the full check is rendering it. */
    private fun signSpec(v: Map<String, String>): SignBoardLibrary.Spec {
        fun text(key: String) = v[key]?.trim() ?: throw Invalid("$key 값이 없습니다.")
        fun size(key: String, label: String, min: Float, max: Float): Float {
            val value = text(key).toFloatOrNull()?.takeIf { it.isFinite() } ?: throw Invalid("$label: 숫자를 입력하세요.")
            if (value < min || value > max) throw Invalid("$label: ${min}~${max} 사이로 입력하세요.")
            return value
        }
        fun color(key: String, label: String, optional: Boolean = false): String {
            val value = text(key).let { if (it.isNotEmpty() && !it.startsWith("#")) "#$it" else it }.uppercase(Locale.ROOT)
            if (optional && value.isEmpty()) return ""
            if (!value.matches(Regex("#[0-9A-F]{6}"))) throw Invalid("$label: #RRGGBB 형식으로 입력하세요. 예: #FFF4DC")
            return value
        }
        val id = text("id")
        if (!id.matches(Regex("[\\p{L}\\p{N}_-]{1,64}"))) throw Invalid("디자인 ID는 문자/숫자/_/- 1~64자입니다.")
        val image = text("image")
        val words = (v["text"] ?: "").replace("\\n", "\n")
        if (words.length > 256) throw Invalid("문구는 최대 256자입니다.")
        if (words.split('\n').size > 32) throw Invalid("문구는 최대 32줄입니다.")
        val font = text("font")
        val fonts = SignBoardLibrary.fonts()
        if (image.isEmpty() && font !in fonts) throw Invalid("폰트 파일이 없습니다: $font")
        val rows = try { SignBoardData.decode(v["lineStyles"].orEmpty()) }
        catch (e: Exception) { throw Invalid(e.message ?: "줄별 서식을 확인하세요.") }
        if (image.isEmpty()) rows.forEachIndexed { index, row ->
            if (row.font.isNotEmpty() && row.font !in fonts) throw Invalid("${index + 1}줄 폰트가 없습니다: ${row.font}")
        }
        if (image.isNotEmpty() && image !in SignBoardLibrary.images()) throw Invalid("이미지 파일이 없습니다: $image")
        return SignBoardLibrary.Spec(
            id = id, text = words, font = font, image = image,
            lineStyles = rows,
            width = size("width", "가로", 0.25f, 8f), height = size("height", "세로", 0.25f, 8f), depth = size("depth", "두께", 0.01f, 0.5f),
            board = text("board") == "true", boardColor = color("boardColor", "배경판 색"), color = color("color", "글자 색"),
            emissive = text("emissive") == "true", vertical = text("vertical") == "true", keyColor = color("keyColor", "투명 색", true),
        )
    }

    private val previewTicks = java.util.WeakHashMap<ServerPlayer, Int>()

    private fun submit(player: ServerPlayer, json: String) {
        if (!admin(player)) return
        val request = runCatching { gson.fromJson(json, BlockFormSubmit::class.java) }.getOrNull() ?: return
        if (request.kind == "flightPad") { com.wagyumon.feature.townmap.FlightSpotBlocks.submit(player, request); return }
        if (request.kind == "center") { com.wagyumon.feature.region.CenterRegistration.submit(player, request); return }
        if (request.kind == "region" || request.kind == "townmap") { MapForms.submit(player, request); return }
        val level = player.serverLevel()
        if (request.dimension != level.dimension().location().toString()) return
        val pos = BlockPos(request.x, request.y, request.z)
        if (!level.isLoaded(pos) || player.blockPosition().distSqr(pos) > 128.0 * 128.0) return
        if (request.kind == "sign_preview") {
            if (request.action.length != 36 || level.getBlockEntity(pos) !is SignBoardEntity) return
            val tick = player.server.tickCount
            if (previewTicks[player]?.let { tick - it < 3 } == true) {
                WagyumonNetwork.send(player, SignPreview(request.action, null, "잠시 후 다시 시도하세요."))
                return
            }
            previewTicks[player] = tick
        }
        val message = try {
            apply(player, pos, request) ?: return // answered later (sign design being rendered)
        } catch (e: Invalid) {
            if (request.kind == "sign_preview") {
                WagyumonNetwork.send(player, SignPreview(request.action, null, e.message ?: "입력값을 확인하세요."))
                return
            }
            reply(player, pos, e.message ?: "입력값을 확인하세요.", false, request.values); return
        }
        reply(player, pos, message, true, null)
    }

    /** Sends the refreshed form; on an error [kept] puts back what the admin typed so one mistake does not wipe it. */
    private fun reply(player: ServerPlayer, pos: BlockPos, message: String, ok: Boolean, kept: Map<String, String>?) {
        if (player.hasDisconnected()) return
        val form = build(player, pos, message, ok) ?: return
        val shown = if (kept == null) form else form.copy(fields = form.fields.map { f ->
            if (f.type == "header") f else kept[f.key]?.let { f.copy(value = it) } ?: f
        })
        WagyumonNetwork.send(player, BlockFormPayload(gson.toJson(shown)))
    }

    /** Applies the submit and returns the message, or null when the answer is sent later. */
    private fun apply(player: ServerPlayer, pos: BlockPos, r: BlockFormSubmit): String? {
        val level = player.serverLevel()
        val v = r.values
        fun text(key: String) = v[key]?.trim() ?: throw Invalid("$key 값이 없습니다.")
        fun number(key: String, label: String, min: Float, max: Float): Float {
            val value = text(key).toFloatOrNull()?.takeIf { it.isFinite() } ?: throw Invalid("$label: 숫자를 입력하세요.")
            if (value < min || value > max) throw Invalid("$label: ${min}~${max} 사이로 입력하세요.")
            return value
        }
        fun bool(key: String) = text(key) == "true"
        return when (val entity = level.getBlockEntity(pos)) {
            is PoleSignBlockEntity -> {
                if (r.kind != "polesign") throw Invalid("블록이 바뀌었습니다. 다시 여세요.")
                val number = text("number")
                if (!number.matches(Regex("[0-9]{1,3}"))) throw Invalid("와일드존 번호는 1~3자리 숫자입니다. 예: 01")
                val interval = text("interval").toIntOrNull()?.takeIf { it in 1..86400 } ?: throw Invalid("광고 간격은 1~86400초입니다.")
                val custom = text("source") == "custom"
                // Older clients do not send the field; keep the current effect then.
                val transition = v["transition"]?.trim() ?: entity.transition()
                if (transition !in PoleSignBlockEntity.TRANSITIONS) throw Invalid("전환 효과를 고르세요.")
                val banners = if (custom) {
                    val entries = text("banners").split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    if (entries.isEmpty() || entries.size > PoleSignBlockEntity.MAX_BANNERS) throw Invalid("광고 리소스를 1~32개 입력하세요.")
                    entries.map { ResourceLocation.tryParse(it)?.takeIf(PoleSignBlockEntity::validTexture)
                        ?: throw Invalid("잘못된 리소스: $it (textures/...png)") }
                } else null
                entity.setNumber(number); entity.setInterval(interval); entity.setTransition(transition)
                if (banners != null) entity.setBanners(banners) else if (!entity.usesFolderImages()) entity.resetBanners()
                "폴사인을 저장했습니다."
            }
            is StationSignEntity -> {
                val entrance = entity.entrance
                val layout = com.wagyumon.feature.station.SignPlacement(number("width", "가로", 0.25f, 16f),
                    number("height", "세로", 0.25f, 16f), number("horizontal", "좌우 이동", -4f, 4f),
                    number("elevation", "높이 이동", -4f, 4f), number("gap", "벽과의 간격", 0f, 0.75f))
                if (r.kind != (if (entrance) "entrance" else "station")) throw Invalid("블록이 바뀌었습니다. 다시 여세요.")
                fun field(key: String, limit: Int): String {
                    val value = text(key)
                    if (value.length > limit || value.any { it.isISOControl() }) throw Invalid("입력 길이와 줄바꿈을 확인하세요.")
                    return value
                }
                fun stationNumber(i: Int): String {
                    val raw = field("number$i", 10)
                    val preset = v["routePreset${if (entrance) i else 1}"]
                    val route = StationLine.entries.find { it.prefix == preset } ?: return raw
                    if (raw.length !in 1..4 || !raw.all { it in '0'..'9' }) return raw
                    val previous = if (!entrance || i == 1) entity.stations[i].number
                        else entity.extraRoutes.getOrNull(i - 2)?.number
                    return if (raw == previous) raw else route.prefix + raw
                }
                val stations = entity.stations.mapIndexed { i, old ->
                    if (entrance && i != 1) return@mapIndexed old
                    val color = field("color$i", 7).removePrefix("#")
                    if (!color.matches(Regex("[0-9a-fA-F]{6}"))) throw Invalid("원 색상을 #RRGGBB 형식으로 입력하세요.")
                    Station(field("name$i", 40), stationNumber(i), field("english$i", 40), field("hanja$i", 40), color.toInt(16))
                }
                if (entrance) {
                    val orientation = text("orientation")
                    if (orientation !in listOf("h", "v")) throw Invalid("설치 방향을 선택하세요.")
                    val extras = (2..StationSignEntity.MAX_ROUTES).mapNotNull { i ->
                        val id = stationNumber(i)
                        val line = field("line$i", 40)
                        val english = field("lineEnglish$i", 40)
                        if (id.isBlank() && line.isBlank()) return@mapNotNull null
                        val color = field("color$i", 7).removePrefix("#")
                        if (!color.matches(Regex("[0-9a-fA-F]{6}"))) throw Invalid("노선 $i 색상을 #RRGGBB 형식으로 입력하세요.")
                        EntranceRoute(id, line, english, color.toInt(16))
                    }
                    entity.update(stations, false, layout, field("line", 40), field("lineEnglish", 40), extras)
                    level.setBlockAndUpdate(pos, entity.blockState.setValue(com.wagyumon.feature.station.StationSignBlock.VERTICAL, orientation == "v"))
                } else {
                    val direction = text("direction")
                    if (direction !in listOf("left", "right")) throw Invalid("다음 역 방향을 선택하세요.")
                    entity.update(stations, direction == "left", layout)
                }
                "역명판에 저장했습니다."
            }
            is GateDisplayEntity -> {
                if (r.kind != "gatedisplay") throw Invalid("블록이 바뀌었습니다. 다시 여세요.")
                val words = (v["text"] ?: "").replace("\\n", "\n")
                val clean = GateDisplayEntity.clean(words)
                // Older clients do not send the info toggles: keep the current ones then.
                val info = if (v.containsKey("road")) GateDisplayEntity.INFO_KINDS.filter { text(it) == "true" }.joinToString(",") else entity.info()
                if (clean.isBlank() && info.isEmpty()) throw Invalid("문구를 입력하거나 안내 순환 항목을 하나 이상 켜세요.")
                if (clean != words) throw Invalid("문구는 ${GateDisplayEntity.MAX_TEXT}자, ${GateDisplayEntity.MAX_LINES}줄까지입니다.")
                val color = text("color").let { if (it.isNotEmpty() && !it.startsWith("#")) "#$it" else it }.uppercase(Locale.ROOT)
                if (!color.matches(Regex("#[0-9A-F]{6}"))) throw Invalid("글자 색: #RRGGBB 형식으로 입력하세요. 예: #FFB020")
                val scroll = text("scroll")
                if (scroll !in GateDisplayEntity.SCROLLS) throw Invalid("흐르기 방식을 고르세요.")
                val speed = text("speed").toIntOrNull()?.takeIf { it in GateDisplayEntity.MIN_SPEED..GateDisplayEntity.MAX_SPEED }
                    ?: throw Invalid("속도는 ${GateDisplayEntity.MIN_SPEED}~${GateDisplayEntity.MAX_SPEED} 사이 정수입니다.")
                // One message per display: write every connected panel.
                val panels = GateDisplayLayout.of(level, pos).owners().mapNotNull { level.getBlockEntity(it) as? GateDisplayEntity }
                val interval = v["interval"]?.trim()?.let { raw ->
                    raw.toIntOrNull()?.takeIf { it in GateDisplayEntity.MIN_INTERVAL..GateDisplayEntity.MAX_INTERVAL }
                        ?: throw Invalid("안내 표시 시간은 ${GateDisplayEntity.MIN_INTERVAL}~${GateDisplayEntity.MAX_INTERVAL}초입니다.")
                } ?: entity.interval()
                panels.forEach {
                    it.applyInfo(info, interval)
                    it.apply(clean, color.substring(1).toInt(16), speed, scroll)
                    com.wagyumon.feature.gatedisplay.GateDisplayInfoModule.refresh(it)
                }
                "연결된 전광판 ${panels.size}칸에 저장했습니다."
            }
            is SignBoardEntity -> {
                if (r.kind != "signboard" && r.kind != "sign_preview") throw Invalid("블록이 바뀌었습니다. 다시 여세요.")
                val design = text("design"); val orientation = text("orientation")
                if (design != entity.design() && design !in SignBoardLibrary.designIds()) throw Invalid("없는 디자인입니다: $design")
                if (orientation !in SignBoardEntity.ORIENTATIONS) throw Invalid("방향을 고르세요.")
                // Older clients do not send the per-block board fields; keep the current values then.
                val blockBoard = v["blockBoard"]?.trim() ?: entity.board()
                if (blockBoard !in SignBoardEntity.BOARD_MODES) throw Invalid("배경판 설정을 고르세요.")
                val blockBoardColor = v["blockBoardColor"]?.trim()?.let { raw ->
                    val c = (if (raw.isNotEmpty() && !raw.startsWith("#")) "#$raw" else raw).uppercase(Locale.ROOT)
                    when {
                        c.isEmpty() -> -1
                        c.matches(Regex("#[0-9A-F]{6}")) -> c.substring(1).toInt(16)
                        else -> throw Invalid("배경판 색: #RRGGBB 형식으로 입력하거나 비우세요.")
                    }
                } ?: entity.boardColor()
                val mount = v["mount"]
                if (mount != null && mount !in listOf("wall", "center")) throw Invalid("설치 위치를 고르세요.")
                fun offset(key: String, current: Float) =
                    if (key in v) number(key, "간판 위치", -1f, 1f) else current
                val dx = offset("offsetX", entity.offsetX())
                val dy = offset("offsetY", entity.offsetY())
                val dz = offset("offsetZ", entity.offsetZ())
                val switching = design != entity.design()
                val spec = if (switching) {
                    val template = SignBoardLibrary.spec(design) ?: throw Invalid("디자인을 불러올 수 없습니다.")
                    template.copy(text = (v["text"] ?: "").replace("\\n", "\n"))
                } else signSpec(v)
                if (spec.text.length > 256) throw Invalid("문구는 최대 256자입니다.")
                val publish = spec.id != design
                if (publish && SignBoardLibrary.spec(spec.id) != null) throw Invalid("이미 있는 디자인 ID입니다: ${spec.id}")
                val server = player.server
                val previous = entity.localSpec()
                val previousId = entity.design()
                val rendered = SignBoardLibrary.renderLocal(spec, orientation)
                if (r.kind == "sign_preview") {
                    rendered.whenComplete { result, error ->
                        server.execute {
                            if (player.hasDisconnected() || player.serverLevel() !== level) return@execute
                            val preview = result?.copy(
                                board = when (blockBoard) { "on" -> true; "off" -> false; else -> result.board },
                                boardColor = if (blockBoardColor < 0) result.boardColor else (0xFF000000.toInt() or blockBoardColor))
                            WagyumonNetwork.send(player, SignPreview(r.action, preview, (error?.cause ?: error)?.message.orEmpty()))
                        }
                    }
                    return null
                }
                val ready = if (publish) rendered.thenCompose { SignBoardLibrary.saveDesign(spec.copy(text = "")) } else rendered
                ready.whenComplete { _, error ->
                    server.execute {
                        if (error == null && publish) SignBoardLibrary.saved(spec.copy(text = ""))
                        if (player.hasDisconnected() || player.serverLevel() !== level) return@execute
                        if (error != null) {
                            val reason = (error.cause ?: error).message ?: "간판을 저장하지 못했습니다."
                            reply(player, pos, "저장 실패: $reason", false, v)
                            return@execute
                        }
                        if (level.getBlockEntity(pos) !== entity || entity.localSpec() !== previous || entity.design() != previousId) {
                            reply(player, pos, "간판이 변경되었습니다. 다시 확인하세요.", false, null)
                            return@execute
                        }
                        if (mount != null) level.setBlockAndUpdate(pos, entity.blockState.setValue(SignBoardBlock.WALL, mount == "wall"))
                        entity.setLocal(spec, orientation, blockBoard, blockBoardColor, dx, dy, dz)
                        reply(player, pos, if (publish) "새 서식 ${spec.id} 저장 완료. 문구는 이 간판에만 적용됩니다."
                            else "이 간판에만 저장했습니다.", true, null)
                    }
                }
                null
            }
            is Spot -> {
                if (r.kind != "spotlight") throw Invalid("블록이 바뀌었습니다. 다시 여세요.")
                val motion = text("motion")
                if (motion !in listOf("fixed", "swing", "rotate")) throw Invalid("움직임을 선택하세요.")
                val rgb = text("color").removePrefix("#")
                if (!rgb.matches(Regex("[0-9a-fA-F]{6}"))) throw Invalid("조명 색은 #RRGGBB 형식으로 입력하세요.")
                entity.configure(Spot.Settings(motion, number("yaw","방향",-360f,360f),
                    number("pitch","상하 각도",-90f,90f), number("sweep","왕복 각도",0f,180f),
                    number("period","주기",1f,60f), number("range","거리",1f,32f),
                    number("width","퍼짐 반각",1f,25f), rgb.toInt(16)))
                "스포트라이트 설정을 저장했습니다."
            }
            is WaterEffectBlockEntity -> {
                if (r.kind != "fountain") throw Invalid("블록이 바뀌었습니다. 다시 여세요.")
                val pattern = text("pattern"); val motion = text("motion")
                if (pattern !in WaterEffectBlockEntity.PATTERNS) throw Invalid("형태를 고르세요.")
                if (motion !in WaterEffectBlockEntity.MOTIONS) throw Invalid("분사 방법을 고르세요.")
                fun int(key: String, label: String, min: Int, max: Int) =
                    text(key).toIntOrNull()?.takeIf { it in min..max } ?: throw Invalid("$label: ${min}~${max} 사이 정수를 입력하세요.")
                val height = number("height", "높이", WaterEffectBlockEntity.MIN_HEIGHT, WaterEffectBlockEntity.MAX_HEIGHT)
                val angle = number("angle", "각도", WaterEffectBlockEntity.MIN_ANGLE, WaterEffectBlockEntity.MAX_ANGLE)
                val yaw = number("yaw", "방향", -360f, 360f)
                val power = int("power", "세기", WaterEffectBlockEntity.MIN_POWER, WaterEffectBlockEntity.MAX_POWER)
                val jets = int("jets", "갈래 수", WaterEffectBlockEntity.MIN_JETS, WaterEffectBlockEntity.MAX_JETS)
                val radius = number("radius", "둘레 반지름", 0f, WaterEffectBlockEntity.MAX_RADIUS)
                val period = number("period", "분사 주기", WaterEffectBlockEntity.MIN_PERIOD, WaterEffectBlockEntity.MAX_PERIOD)
                val color = text("color").let { if (it.isNotEmpty() && !it.startsWith("#")) "#$it" else it }.uppercase(Locale.ROOT)
                if (!color.matches(Regex("#[0-9A-F]{6}"))) throw Invalid("물 색: #RRGGBB 형식으로 입력하세요. 예: #A8DCFF")
                entity.apply(pattern, motion, height, angle, yaw, jets, radius, power, color.substring(1).toInt(16), bool("rainbow"), period)
                "분수대 노즐을 저장했습니다."
            }
            is StatueBlockEntity -> {
                if (r.kind != "statue") throw Invalid("블록이 바뀌었습니다. 다시 여세요.")
                if (r.action == "face") {
                    val yaw = Math.round(((Mth.atan2(player.z - (pos.z + 0.5), player.x - (pos.x + 0.5)) * Mth.RAD_TO_DEG) - 90.0) / 15.0) * 15f
                    entity.setRotation(yaw, entity.pitch(), entity.roll())
                    return "나를 바라보도록 돌렸습니다."
                }
                val raw = text("species").lowercase(Locale.ROOT)
                val id = ResourceLocation.tryParse(if (raw.contains(':')) raw else "cobblemon:$raw")
                if (id == null || PokemonSpecies.getByIdentifier(id) == null) throw Invalid("알 수 없는 포켓몬입니다. 예: pikachu")
                val aspects = text("aspects").lowercase(Locale.ROOT).replace(" ", "").let { if (it == "none") "" else it }
                if (!StatueBlockEntity.validAspects(aspects)) throw Invalid("특성은 영문 소문자/숫자/_/-/= 를 쉼표로 구분합니다.")
                val pose = text("pose"); val material = text("material")
                if (pose !in StatueBlockEntity.POSES || material !in StatueBlockEntity.MATERIALS) throw Invalid("자세/재질을 고르세요.")
                val scale = number("scale", "크기", 0.05f, 16f)
                val yaw = number("yaw", "방향", -360f, 360f); val pitch = number("pitch", "앞뒤 기울기", -180f, 180f)
                val roll = number("roll", "좌우 기울기", -180f, 180f)
                val ox = number("offsetX", "위치 보정", -8f, 8f); val oy = number("offsetY", "위치 보정", -8f, 8f)
                val oz = number("offsetZ", "위치 보정", -8f, 8f)
                val jx = number("jetX", "물줄기 시작점", -16f, 16f); val jy = number("jetY", "물줄기 시작점", -16f, 16f)
                val jz = number("jetZ", "물줄기 시작점", -16f, 16f)
                val jetPitch = number("jetPitch", "물줄기 각도", -90f, 90f); val jetPower = number("jetPower", "물줄기 세기", 0f, 1.5f)
                entity.setSpecies(id.toString()); entity.setAspects(aspects); entity.setPose(pose); entity.setMaterial(material)
                entity.setScale(scale); entity.setRotation(yaw, pitch, roll); entity.setOffset(ox, oy, oz)
                entity.setAutoGround(bool("autoGround")); entity.setAnimated(bool("animated")); entity.setJet(bool("jet"))
                entity.setJetOrigin(jx, jy, jz); entity.setJetAim(jetPitch, jetPower)
                val state = level.getBlockState(pos)
                if (state.getValue(StatueBlock.PEDESTAL) != bool("pedestal")) level.setBlock(pos, state.setValue(StatueBlock.PEDESTAL, bool("pedestal")), 3)
                "석상을 저장했습니다."
            }
            else -> throw Invalid("편집할 블록이 없습니다.")
        }
    }
}
