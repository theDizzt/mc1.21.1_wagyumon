package com.wagyumon.feature.region

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.editor.*
import com.wagyumon.feature.townmap.TownMapModule
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import org.joml.Vector3f
import java.util.UUID

internal object CenterRegistration {
    private data class Draft(val dimension: String, val layout: CenterLayout, val token: String = UUID.randomUUID().toString(),
        var values: Map<String, String> = emptyMap(), var preview: RegionDefinition? = null, var until: Int = 0)
    private val drafts = mutableMapOf<UUID, Draft>()
    fun clear() = drafts.clear()
    fun leave(id: UUID) { drafts.remove(id) }

    fun open(player: ServerPlayer, fresh: Boolean): Int {
        if (player.isSpectator || !player.hasPermissions(2)) return 0
        val dimension = player.level().dimension().location().toString()
        val old = drafts[player.uuid]
        val draft = if (!fresh && old?.dimension == dimension) old else {
            val d = player.direction
            Draft(dimension, CenterLayout(player.blockX, player.blockY, player.blockZ, d.stepX, d.stepZ))
        }
        drafts[player.uuid] = draft
        show(player, draft)
        return 1
    }

    private fun show(player: ServerPlayer, draft: Draft, error: String = "") {
        val a = draft.layout
        val direction = when { a.dx == 1 -> "동"; a.dx == -1 -> "서"; a.dz == 1 -> "남"; else -> "북" }
        val tracks = RegionModule.musicTracks()
        val last = RegionModule.allRegions().lastOrNull { it.isCenter() && it.music.isNotBlank() }?.music
        val music = last ?: tracks.firstOrNull {
            Regex("포켓몬센터|pok[eé]moncenter|pok[eé]center", RegexOption.IGNORE_CASE)
                .containsMatchIn((it.title + it.id).replace(Regex("[ _-]"), ""))
        }?.id.orEmpty()
        val fields = listOf(
            FormField("", "중앙 ${a.x}, ${a.y}, ${a.z} · 정문 ${direction}쪽", "header", ""),
            FormField("name", "센터 이름", "text", "포켓몬센터", maxLength = 40),
            FormField("kind", "실내 범위", "choice", "round", listOf(listOf("round", "구형 · heal.schem"),
                listOf("box", "직사각형 · 중앙 기준"), listOf("selection", "직사각형 · 선택한 두 지점"))),
            FormField("music", "센터 배경음악", "choice", music, listOf(listOf("", "주변 음악 유지")) +
                tracks.map { listOf(it.id, it.title.ifBlank { it.id }) }),
            FormField("", "직사각형 중앙 기준 · 벽을 제외한 실내 크기", "header", ""),
            FormField("width", "가로", "number", "15"),
            FormField("depth", "세로 (정문 방향)", "number", "15"),
            FormField("height", "높이", "number", "6"),
            FormField("style", "공중날기 스팟 표시", "choice", "marker",
                listOf(listOf("marker", "조형물과 바닥 표시"), listOf("floor", "바닥 표시만"))),
            FormField("", "착륙점 · 비우면 정문 앞 자동 계산", "header", ""),
            FormField("x", "X", "number", ""), FormField("y", "Y", "number", ""), FormField("z", "Z", "number", "")
        ).map { f -> draft.values[f.key]?.let { f.copy(value = it) } ?: f }
        val form = BlockForm("center", draft.token, 0, 0, 0, "포켓몬센터 등록", fields,
            listOf(listOf("preview", "미리보기")), error.ifBlank { "미리보기 후 /wm center 로 돌아오세요." }, error.isEmpty())
        WagyumonNetwork.send(player, BlockFormPayload(BlockForms.gson.toJson(form)))
    }

    private fun region(player: ServerPlayer, draft: Draft): RegionDefinition {
        val v = draft.values
        val a = draft.layout
        val name = v["name"].orEmpty().trim()
        require(name.length in 1..40 && name.none { it.isISOControl() || it == '§' }) { "센터 이름을 1~40자로 입력하세요." }
        require(draft.dimension == RegionModule.townMapConfig().dimension) { "타운맵과 같은 차원에서 등록하세요." }
        fun size(key: String) = v[key]?.toIntOrNull() ?: error("실내 크기를 정수로 입력하세요.")
        val shapes = when (v["kind"]) {
            "round" -> a.round()
            "box" -> a.rectangle(size("width"), size("depth"), size("height"))
            "selection" -> {
                val (dim, shape) = RegionEditor.selectedShape(player)
                require(dim == draft.dimension && (0..2).all { shape.max[it] - shape.min[it] <= 128 }) {
                    "같은 차원에서 한 변이 128블록 이하인 실내를 선택하세요."
                }
                listOf(shape)
            }
            else -> error("건물 형태를 선택하세요.")
        }
        val auto = a.landing(shapes, v["kind"] == "round")
        fun coordinate(key: String, fallback: Double): Double {
            val input = v[key].orEmpty().trim()
            if (input.isEmpty()) return fallback
            return input.toDoubleOrNull()?.takeIf { it.isFinite() } ?: error("착륙 좌표를 확인하세요.")
        }
        val fly = auto.copy(name = name, floorOnly = v["style"] == "floor", x = coordinate("x", auto.x), y = coordinate("y", auto.y), z = coordinate("z", auto.z))
        fly.validate()
        val music = v["music"].orEmpty()
        require(music.isEmpty() || RegionModule.musicTracks().any { it.id == music }) { "등록된 음악을 선택하세요." }
        val id = "center_" + draft.token.take(12)
        val priority = RegionModule.allRegions().filterNot { it.isCenter() }.maxOfOrNull { it.priority } ?: 0
        val region = RegionDefinition(id = id, name = name, dimension = draft.dimension, shapes = shapes,
            priority = maxOf(100, (priority.toLong() + 1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()),
            music = music, fly = fly, properties = JsonObject().apply {
                addProperty("facility", "pokemon_center")
                addProperty("mapType", "landmark")
                addProperty("mapFacilities", "포켓몬센터")
            })
        require(region.acceptsLanding(fly.x, fly.y, fly.z, player.boundingBox.move(fly.x-player.x, fly.y-player.y, fly.z-player.z))) {
            "착륙점을 센터 가까이에 지정하세요."
        }
        return region
    }

    fun submit(player: ServerPlayer, request: BlockFormSubmit) {
        val draft = drafts[player.uuid] ?: return
        if (player.isSpectator || !player.hasPermissions(2) || request.dimension != draft.token ||
            player.level().dimension().location().toString() != draft.dimension) return
        draft.values = request.values
        draft.preview = null
        try {
            val region = region(player, draft)
            if (request.action == "preview") {
                draft.preview = region
                draft.until = player.serverLevel().server.tickCount + 240
                player.sendSystemMessage(Component.literal("§a실내 경계 §e정문 방향 §b착륙점 §f· 12초 표시 · /wm center 로 계속 등록"))
                return
            }
            require(request.action.isEmpty())
            require(RegionModule.allRegions().none { it.isCenter() && it.dimension == region.dimension && it.shapes == region.shapes }) {
                "같은 위치에 센터가 있습니다. 영역 편집기에서 수정하세요."
            }
            RegionEditor.write(player.gameProfile.name) { json ->
                val regions = json.getAsJsonArray("regions") ?: JsonArray().also { json.add("regions", it) }
                regions.add(BlockForms.gson.toJsonTree(region))
            }
            drafts.remove(player.uuid)
            val visible = TownMapModule.redraw() && TownMapModule.placeOf(region.id) != null
            MapForms.openRegion(player, region.id, if (visible) "센터 등록 완료 · ${region.name}" else "센터 저장 완료 · 타운맵 장소 제한과 설정을 확인하세요.", visible)
        } catch (e: Exception) {
            show(player, draft, e.message ?: "센터 설정을 확인하세요.")
        }
    }

    private val green = DustParticleOptions(Vector3f(.1f, 1f, .35f), 1f)
    private val blue = DustParticleOptions(Vector3f(.1f, .55f, 1f), 1.4f)
    private val yellow = DustParticleOptions(Vector3f(1f, .85f, .1f), 1f)
    fun tick(server: MinecraftServer) {
        if (server.tickCount % 10 != 0) return
        for ((id, draft) in drafts) {
            val region = draft.preview ?: continue
            val player = server.playerList.getPlayer(id) ?: continue
            if (server.tickCount > draft.until || player.level().dimension().location().toString() != draft.dimension || !player.hasPermissions(2)) {
                draft.preview = null
                continue
            }
            fun dot(color: DustParticleOptions, x: Double, y: Double, z: Double) {
                player.serverLevel().sendParticles(player, color, true, x, y, z, 1, 0.0, 0.0, 0.0, 0.0)
            }
            val floor = region.shapes.minOf { it.min[1] }
            val base = region.shapes.filter { it.min[1] == floor }
            for (s in base) {
                val (x, y, z) = s.min
                val (xx, yy, zz) = s.max
                val count = if (base.size == 1) 24 else 5
                for (i in 0 until count) {
                    val t = i.toDouble() / count
                    dot(green, x + (xx-x)*t, y+.2, z)
                    dot(green, xx - (xx-x)*t, y+.2, zz)
                    dot(green, x, y+.2, zz - (zz-z)*t)
                    dot(green, xx, y+.2, z + (zz-z)*t)
                    if (base.size == 1 && i % 3 == 0) {
                        dot(green, x, y + (yy-y)*t, z)
                        dot(green, xx, y + (yy-y)*t, zz)
                    }
                }
            }
            val a = draft.layout
            val cx = (base.minOf { it.min[0] } + base.maxOf { it.max[0] }) / 2
            val cz = (base.minOf { it.min[2] } + base.maxOf { it.max[2] }) / 2
            for (i in 1..12) dot(yellow, cx + a.dx*i*.4, floor+.5, cz + a.dz*i*.4)
            val fly = requireNotNull(region.fly)
            for (i in 0..12) dot(blue, fly.x, fly.y + i*.2, fly.z)
        }
    }
}
