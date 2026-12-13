package com.wagyumon.feature.trainer

import com.cobblemon.mod.common.entity.npc.NPCEntity
import com.google.gson.JsonObject
import com.wagyumon.Wagyumon
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import java.util.UUID

/** Pure helpers for wand placement (unit-tested). */
object TrainerPlacementRules {
    const val AUTO_PREFIX = "npc_"
    /** First unused `npc_0001`, `npc_0002`, … */
    fun nextAutoId(existing: Collection<String>): String {
        val used = existing.toHashSet()
        var n = 1
        while ("$AUTO_PREFIX%04d".format(n) in used) n++
        return "$AUTO_PREFIX%04d".format(n)
    }
    /** Minecraft yaw (0 south, 90 west, 180 north, -90 east) looking from (fromX, fromZ) toward (toX, toZ), in -180..180. */
    fun yawToward(fromX: Double, fromZ: Double, toX: Double, toZ: Double): Float {
        val yaw = Math.toDegrees(kotlin.math.atan2(toZ - fromZ, toX - fromX)) - 90.0
        return (((yaw + 180.0) % 360.0 + 360.0) % 360.0 - 180.0).toFloat()
    }
    /** "x y z" → three finite numbers, or null. */
    fun parsePosition(text: String): Triple<Double, Double, Double>? {
        val parts = text.trim().split(Regex("\\s+"))
        if (parts.size != 3) return null
        val values = parts.map { it.toDoubleOrNull()?.takeIf(Double::isFinite) ?: return null }
        return Triple(values[0], values[1], values[2])
    }
}

/** S2C: wand right-clicked a block → pick what to place there. */
data class TrainerPlaceView(val x: Double, val y: Double, val z: Double, val trainers: List<TrainerPlaceChoice>,
    val presets: List<TrainerSummary>)
data class TrainerPlaceChoice(val id: String, val name: String, val placed: Int)
/** C2S result of the place screen. reply: TrainerPlaceRequest(kind = trainer|preset|blank, id). */
data class TrainerPlacementReply(val npc: TrainerNpcInfo?, val message: String, val ok: Boolean)

data class TrainerJsonPayload(val kind: String, val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerJsonPayload>("trainer_placement_view")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerJsonPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TrainerJsonPayload(buf.readUtf(16), buf.readUtf(262144))
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerJsonPayload) { buf.writeUtf(value.kind, 16); buf.writeUtf(value.json, 262144) }
        }
    }
}
/**
 * C2S. kind: place screen → trainer|preset|blank (id = trainer / preset ID); editor 배치 tab → action name with
 * [npc] set (here, face_me, yaw, pos, goto, clone_here, remove, retag, separate) and the value in [id].
 */
data class TrainerPlacementRequest(val kind: String, val id: String, val npc: String = "") : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerPlacementRequest>("trainer_placement_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerPlacementRequest> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TrainerPlacementRequest(buf.readUtf(16), buf.readUtf(96), buf.readUtf(36))
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerPlacementRequest) {
                buf.writeUtf(value.kind, 16); buf.writeUtf(value.id, 96); buf.writeUtf(value.npc, 36)
            }
        }
    }
}

/**
 * [01] CustomNPCs-style placement with the trainer editor tool (`wagyumon:trainer_editor`):
 * block → place screen, Shift+block → move the selected NPC there, NPC → editor with a 배치 tab, Shift+NPC → select.
 * The server keeps the clicked spot ([pending]); the client only names what to place.
 */
object TrainerPlacement {
    private val gson = TrainerEditorUi.gson
    private data class Pending(val level: ServerLevel, val pos: Vec3, val yaw: Float, val expires: Int)
    private val pending = HashMap<UUID, Pending>()
    private const val PENDING_TICKS = 20 * 60 * 5
    private const val PLACE_REACH = 24.0

    fun register() {
        WagyumonNetwork.s2c(TrainerJsonPayload.TYPE, TrainerJsonPayload.CODEC)
        WagyumonNetwork.c2s(TrainerPlacementRequest.TYPE, TrainerPlacementRequest.CODEC) { request, admin ->
            if (!admin.createCommandSourceStack().hasPermission(2)) return@c2s
            if (request.npc.isEmpty()) place(admin, request) else action(admin, request)
        }
    }
    fun leave(player: ServerPlayer) { pending.remove(player.uuid) }

    fun info(npc: NPCEntity): TrainerNpcInfo {
        val id = TrainerModule.trainerOf(npc).orEmpty()
        val (home, yaw) = TrainerPatrol.home(npc) ?: (npc.position() to null)
        return TrainerNpcInfo(npc.uuid.toString(), id, home.x, home.y, home.z, yaw, npc.level().dimension().location().toString(),
            TrainerModule.loadedUsing(id), npc.tags.filterNot { it.startsWith("wagyumon.") }.sorted(), TrainerModule.nameTag(id))
    }
    private fun mark(admin: ServerPlayer, npc: Entity) {
        admin.serverLevel().sendParticles(admin, ParticleTypes.HAPPY_VILLAGER, true, npc.x, npc.y + npc.bbHeight + 0.3, npc.z,
            14, 0.3, 0.25, 0.3, 0.0)
    }
    private fun bar(admin: ServerPlayer, text: String) = admin.displayClientMessage(Component.literal(text), true)
    private fun chat(admin: ServerPlayer, text: String) = admin.sendSystemMessage(Component.literal("[트레이너 배치] $text"))

    // ------------------------------------------------------------------ wand

    @JvmStatic fun wandEntity(admin: ServerPlayer, entity: Entity) {
        val npc = entity as? NPCEntity
        val id = npc?.let(TrainerModule::trainerOf)
        if (npc == null || id == null) { bar(admin, "§e트레이너 편집 도구로 와규몬 트레이너나 땅을 우클릭하세요."); return }
        if (admin.isShiftKeyDown) {
            TrainerModule.select(admin, npc); mark(admin, npc)
            bar(admin, "§a선택: ${TrainerModule.describe(npc)} §7· Shift+땅 우클릭으로 옮기기")
            return
        }
        TrainerModule.select(admin, npc); mark(admin, npc)
        TrainerEditorUi.open(admin, id, info(npc), "이 NPC를 편집합니다. 같은 ID의 NPC 모두에 적용되며, 위치·방향은 [배치] 탭에서 바꿉니다.")
    }

    @JvmStatic fun wandBlock(admin: ServerPlayer, hit: BlockHitResult) {
        val level = admin.serverLevel()
        val pos = standPosition(level, hit) ?: run { bar(admin, "§c여기에는 NPC를 세울 수 없습니다 (발밑 블록과 머리 위 2칸 공간 필요)."); return }
        if (admin.isShiftKeyDown) {
            val npc = TrainerModule.selectedNpc(admin) ?: run { bar(admin, "§e먼저 Shift+우클릭으로 옮길 트레이너를 선택하세요."); return }
            try {
                TrainerModule.moveTo(admin, npc, pos, null); mark(admin, npc)
                bar(admin, "§a옮겼습니다: ${TrainerModule.describe(npc)}")
            } catch (e: Exception) { bar(admin, "§c${e.message}") }
            return
        }
        val yaw = TrainerPlacementRules.yawToward(pos.x, pos.z, admin.x, admin.z)
        pending[admin.uuid] = Pending(level, pos, yaw, admin.server.tickCount + PENDING_TICKS)
        val trainers = TrainerModule.trainerNames().entries.sortedBy { it.value }
            .map { TrainerPlaceChoice(it.key, it.value, TrainerModule.loadedUsing(it.key)) }
        val presets = runCatching { TrainerPresets.choices() }.getOrDefault(emptyList()).map { TrainerSummary(it.first, it.second) }
        val view = TrainerPlaceView(pos.x, pos.y, pos.z, trainers, presets)
        if (!WagyumonNetwork.send(admin, TrainerJsonPayload("place", gson.toJson(view))))
            chat(admin, "클라이언트를 업데이트해야 배치 화면을 열 수 있습니다. /wm trainer spawn <ID> 를 쓰세요.")
    }

    /**
     * Where an NPC stands when the wand clicks [hit]: the block in front of the clicked face, dropping up to 3 blocks
     * to the floor. Low blocks (slab, carpet ≤ ½) count as floor. Null when there is no floor or no 2-block headroom.
     */
    private fun standPosition(level: ServerLevel, hit: BlockHitResult): Vec3? {
        val start = hit.blockPos.relative(hit.direction)
        for (down in 0..3) {
            val p = start.below(down)
            val own = level.getBlockState(p).getCollisionShape(level, p)
            val floorY = when {
                !own.isEmpty && own.max(Direction.Axis.Y) <= 0.5 -> p.y + own.max(Direction.Axis.Y)
                own.isEmpty && !level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty -> p.y.toDouble()
                own.isEmpty -> continue
                else -> return null
            }
            val body = AABB(p.x + 0.2, floorY + 0.01, p.z + 0.2, p.x + 0.8, floorY + 1.8, p.z + 0.8)
            return if (level.noCollision(body)) Vec3(p.x + 0.5, floorY, p.z + 0.5) else null
        }
        return null
    }

    // ------------------------------------------------------------------ place screen

    private fun place(admin: ServerPlayer, request: TrainerPlacementRequest) {
        val spot = pending.remove(admin.uuid)
        try {
            requireNotNull(spot) { "배치 위치가 없습니다. 트레이너 편집 도구로 땅을 다시 우클릭하세요." }
            require(admin.server.tickCount <= spot.expires) { "배치 화면이 오래되었습니다. 땅을 다시 우클릭하세요." }
            require(admin.serverLevel() == spot.level && admin.position().distanceTo(spot.pos) <= PLACE_REACH) {
                "배치 위치에서 너무 멀어졌습니다. 땅을 다시 우클릭하세요."
            }
            when (request.kind) {
                "trainer" -> {
                    val npc = TrainerModule.place(admin, request.id, spot.pos, spot.yaw); mark(admin, npc)
                    chat(admin, "${TrainerModule.describe(npc)} 배치 완료. NPC를 우클릭하면 편집, Shift+우클릭하면 선택합니다.")
                }
                "preset", "blank" -> {
                    val body = if (request.kind == "preset") TrainerPresets.trainerOf(request.id)
                        else gson.toJsonTree(TrainerDefinition(id = "", name = "새 트레이너")).asJsonObject
                    val id = create(admin, body)
                    val npc = TrainerModule.place(admin, id, spot.pos, spot.yaw); mark(admin, npc)
                    TrainerEditorUi.open(admin, id, info(npc),
                        "새 트레이너 '$id'를 만들어 배치했습니다. 이름·대사·파티를 바꾸고 저장하세요.")
                }
                else -> error("알 수 없는 배치 요청입니다.")
            }
        } catch (e: Exception) {
            chat(admin, "§c배치 실패: ${e.message}")
        }
    }

    /** Add [body] to trainers.json under a fresh `npc_0001`-style ID; returns the ID. */
    private fun create(admin: ServerPlayer, body: JsonObject): String {
        var id = ""
        var problem = ""
        val ok = TrainerEditor.save(admin.createCommandSourceStack(), { problem = it }) { root ->
            val list = root.getAsJsonArray("trainers")
            id = TrainerPlacementRules.nextAutoId(list.mapNotNull { it.asJsonObject.get("id")?.asString })
            body.addProperty("id", id)
            // Normalise through the data class so every field is present.
            list.add(gson.toJsonTree(requireNotNull(gson.fromJson(body, TrainerDefinition::class.java))).asJsonObject)
        }
        check(ok == 1) { "트레이너를 만들지 못했습니다: $problem" }
        Wagyumon.LOGGER.info("[트레이너 배치] {} 새 트레이너 {}", admin.gameProfile.name, id)
        return id
    }

    // ------------------------------------------------------------------ editor 배치 tab

    private fun reply(admin: ServerPlayer, npc: NPCEntity?, message: String, ok: Boolean = true) {
        WagyumonNetwork.send(admin, TrainerJsonPayload("placement", gson.toJson(TrainerPlacementReply(npc?.let(::info), message.take(300), ok))))
    }

    private fun action(admin: ServerPlayer, request: TrainerPlacementRequest) {
        val uuid = runCatching { UUID.fromString(request.npc) }.getOrNull()
        val npc = uuid?.let(TrainerModule::npc)
        if (npc == null) { reply(admin, null, "NPC를 찾을 수 없습니다. 제거되었거나 불러오지 않은 곳에 있습니다.", false); return }
        try {
            val message = when (request.kind) {
                "here" -> { TrainerModule.moveTo(admin, npc, admin.position(), admin.yRot); "내 위치로 옮겼습니다." }
                "face_me" -> { TrainerModule.faceTo(npc, TrainerModule.yawToward(npc, admin)); "나를 바라보게 했습니다." }
                "yaw" -> {
                    val yaw = requireNotNull(request.id.trim().toFloatOrNull()?.takeIf(Float::isFinite)) { "방향은 숫자(도)로 입력하세요. 0 남, 90 서, 180 북, -90 동" }
                    TrainerModule.faceTo(npc, yaw); "방향을 정했습니다."
                }
                "pos" -> {
                    val (x, y, z) = requireNotNull(TrainerPlacementRules.parsePosition(request.id)) { "좌표는 'x y z' 숫자 세 개로 입력하세요." }
                    TrainerModule.moveTo(admin, npc, Vec3(x, y, z), null); "좌표로 옮겼습니다."
                }
                "goto" -> {
                    val level = npc.level() as ServerLevel
                    admin.teleportTo(level, npc.x, npc.y, npc.z, admin.yRot, admin.xRot); "NPC에게 이동했습니다."
                }
                "clone_here" -> {
                    val id = requireNotNull(TrainerModule.trainerOf(npc))
                    val copy = TrainerModule.place(admin, id, admin.position(), admin.yRot + 180f); mark(admin, copy)
                    TrainerModule.select(admin, npc)
                    "같은 트레이너를 내 위치에 하나 더 배치했습니다."
                }
                "remove" -> { TrainerModule.remove(npc); reply(admin, null, "NPC를 제거했습니다. 트레이너 설정은 남아 있습니다."); return }
                "tag_add", "tag_remove" -> {
                    TrainerModule.editable(npc)
                    val tag = request.id.trim()
                    require(tag.isNotEmpty() && tag.none { it.isWhitespace() || it.isISOControl() } && !tag.startsWith("wagyumon.")) { "공백 없는 태그를 입력하세요. wagyumon.은 예약된 접두사입니다." }
                    if (request.kind == "tag_add") {
                        check(npc.addTag(tag)) { "이미 있거나 추가할 수 없는 태그입니다." }
                    } else check(npc.removeTag(tag)) { "NPC에 해당 태그가 없습니다." }
                    "NPC 태그를 변경했습니다."
                }
                "name_tag" -> {
                    TrainerModule.changeNameTag(requireNotNull(TrainerModule.trainerOf(npc)), request.id)
                    "트레이너의 이름표 번호를 변경했습니다."
                }
                "purge" -> {
                    TrainerModule.editable(npc)
                    val id = requireNotNull(TrainerModule.trainerOf(npc))
                    check(id == request.id && TrainerModule.loadedUsing(id) == 1) { "트레이너가 변경되었거나 다른 NPC가 같은 설정을 사용합니다." }
                    var problem = ""
                    val result = TrainerEditor.save(admin.createCommandSourceStack(), { problem = it }) { root ->
                        val trainers = root.getAsJsonArray("trainers")
                        val entry = trainers.firstOrNull { it.asJsonObject.get("id").asString == id }
                        require(entry != null) { "트레이너 설정이 없습니다." }
                        trainers.remove(entry)
                    }
                    check(result == 1) { problem }
                    TrainerModule.remove(npc)
                    TrainerEditorUi.open(admin, "", note = "NPC와 트레이너 설정을 완전삭제했습니다.")
                    return
                }
                "retag" -> {
                    TrainerModule.retag(npc, request.id)
                    TrainerEditorUi.open(admin, request.id, info(npc), "이 NPC를 '${request.id}' 트레이너로 바꿨습니다.")
                    return
                }
                "separate" -> {
                    val old = requireNotNull(TrainerModule.trainerOf(npc))
                    val body = requireNotNull(TrainerConfig.load(resolveSamples = false)[old]) { "트레이너가 없습니다: $old" }
                        .let { gson.toJsonTree(it).asJsonObject }
                    val id = create(admin, body)
                    TrainerModule.retag(npc, id)
                    TrainerEditorUi.open(admin, id, info(npc), "이 NPC만 새 트레이너 '$id'(으)로 분리했습니다. 다른 NPC는 '$old' 그대로입니다.")
                    return
                }
                else -> error("알 수 없는 배치 작업입니다.")
            }
            if (!npc.isRemoved) mark(admin, npc)
            reply(admin, npc, message)
        } catch (e: Exception) {
            reply(admin, npc.takeIf { !it.isRemoved }, e.message ?: "실패했습니다.", false)
        }
    }
}
