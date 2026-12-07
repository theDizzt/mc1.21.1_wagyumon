package com.wagyumon.feature.editor

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.polesign.PoleSignBlock
import com.wagyumon.feature.polesign.PoleSignBlockEntity
import com.wagyumon.feature.polesign.PoleSigns
import com.wagyumon.feature.signboard.SignBoardEntity
import com.wagyumon.feature.signboard.SignBoardLibrary
import com.wagyumon.feature.statue.StatueBlock
import com.wagyumon.feature.statue.StatueBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.Mth
import java.util.Locale

/** One field of a block edit form. type: text | number | toggle | choice | species. options: value to label. */
data class FormField(
    val key: String, val label: String, val type: String, val value: String,
    val options: List<List<String>> = emptyList(), val hint: String = "",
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
                FormField("source", "광고 출처", "choice", if (entity.usesFolderImages()) "folder" else "custom",
                    listOf(listOf("folder", "config 폴더 광고"), listOf("custom", "리소스 목록 직접 지정"))),
                FormField("banners", "광고 리소스 (직접 지정일 때, 쉼표 구분)", "text",
                    if (entity.usesFolderImages()) "" else entity.banners().joinToString(", "),
                    hint = "wagyumon:textures/polesign/banner_1.png, ..."),
            ))
            is SignBoardEntity -> {
                val ids = SignBoardLibrary.designIds().ifEmpty { listOf(entity.design()) }
                val designs = (if (entity.design() in ids) ids else listOf(entity.design()) + ids).map { listOf(it, it) }
                form("signboard", "입체 간판 편집", listOf(
                    FormField("design", "디자인", "choice", entity.design(), designs),
                    FormField("orientation", "방향", "choice", entity.orientation(), listOf(
                        listOf("auto", "디자인 그대로"), listOf("horizontal", "가로형"), listOf("vertical", "세로형"))),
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

    private fun submit(player: ServerPlayer, json: String) {
        if (!admin(player)) return
        val request = runCatching { gson.fromJson(json, BlockFormSubmit::class.java) }.getOrNull() ?: return
        val level = player.serverLevel()
        if (request.dimension != level.dimension().location().toString()) return
        val pos = BlockPos(request.x, request.y, request.z)
        if (!level.isLoaded(pos) || player.blockPosition().distSqr(pos) > 128.0 * 128.0) return
        val message = try {
            apply(player, pos, request)
        } catch (e: Invalid) {
            val form = build(player, pos, e.message ?: "입력값을 확인하세요.", false) ?: return
            // Keep what the admin typed so a single mistake does not wipe the whole form.
            val kept = form.copy(fields = form.fields.map { f -> request.values[f.key]?.let { f.copy(value = it) } ?: f })
            WagyumonNetwork.send(player, BlockFormPayload(gson.toJson(kept)))
            return
        }
        build(player, pos, message, true)?.let { WagyumonNetwork.send(player, BlockFormPayload(gson.toJson(it))) }
    }

    private fun apply(player: ServerPlayer, pos: BlockPos, r: BlockFormSubmit): String {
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
                val banners = if (custom) {
                    val entries = text("banners").split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    if (entries.isEmpty() || entries.size > PoleSignBlockEntity.MAX_BANNERS) throw Invalid("광고 리소스를 1~32개 입력하세요.")
                    entries.map { ResourceLocation.tryParse(it)?.takeIf(PoleSignBlockEntity::validTexture)
                        ?: throw Invalid("잘못된 리소스: $it (textures/...png)") }
                } else null
                entity.setNumber(number); entity.setInterval(interval)
                if (banners != null) entity.setBanners(banners) else if (!entity.usesFolderImages()) entity.resetBanners()
                "폴사인을 저장했습니다."
            }
            is SignBoardEntity -> {
                if (r.kind != "signboard") throw Invalid("블록이 바뀌었습니다. 다시 여세요.")
                val design = text("design"); val orientation = text("orientation")
                if (design != entity.design() && design !in SignBoardLibrary.designIds()) throw Invalid("없는 디자인입니다: $design")
                if (orientation !in SignBoardEntity.ORIENTATIONS) throw Invalid("방향을 고르세요.")
                if (design != entity.design()) entity.setDesign(design)
                entity.setOrientation(orientation)
                "간판을 저장했습니다."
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
