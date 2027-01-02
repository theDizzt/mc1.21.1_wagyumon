package com.wagyumon.feature.region

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.Messages
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.module.ModuleManager
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.core.BlockPos
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Server-side editor: fresh JSON per command preserves fields owned by other features. */
object RegionEditor {
    private data class Corner(val dimension: String, val pos: BlockPos)
    private data class Selection(var first: Corner? = null, var second: Corner? = null)
    private val selections = mutableMapOf<UUID, Selection>()
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    fun leave(id: UUID) { selections.remove(id) }
    fun clear() { selections.clear() }

    fun select(player: net.minecraft.server.level.ServerPlayer, pos: BlockPos, second: Boolean) {
        if (!Permissions.isAdmin(player.createCommandSourceStack()) || !ModuleManager.isEnabled(RegionModule)) {
            Messages.error(player.createCommandSourceStack(), "영역 편집 권한 또는 활성화 상태를 확인하세요.")
            return
        }
        val corner = Corner(player.level().dimension().location().toString(), pos.immutable())
        val selection = selections.getOrPut(player.uuid) { Selection() }
        if (second) selection.second = corner else selection.first = corner
        Messages.success(player.createCommandSourceStack(), "지점 ${if (second) 2 else 1}: ${pos.toShortString()}")
    }

    fun commands(): LiteralArgumentBuilder<CommandSourceStack> {
        val root = Commands.literal("edit").requires { Permissions.isAdmin(it) && ModuleManager.isEnabled(RegionModule) }
        for (index in 1..2) root.then(Commands.literal("pos$index").executes { ctx ->
            val player = ctx.source.playerOrException
            val corner = Corner(player.level().dimension().location().toString(), player.blockPosition().immutable())
            val selection = selections.getOrPut(player.uuid) { Selection() }
            if (index == 1) selection.first = corner else selection.second = corner
            Messages.success(ctx.source, "지점 $index: ${corner.dimension} ${corner.pos.toShortString()}")
            1
        })
        root.then(Commands.literal("clear").executes { ctx ->
            leave(ctx.source.playerOrException.uuid)
            Messages.success(ctx.source, "영역 선택을 해제했습니다.")
            1
        })
        root.then(Commands.literal("create")
            .then(Commands.argument("id", StringArgumentType.word())
                .then(Commands.argument("name", StringArgumentType.greedyString()).executes { ctx ->
                    save(ctx.source) { json ->
                        val id = StringArgumentType.getString(ctx, "id")
                        val regions = json.getAsJsonArray("regions") ?: com.google.gson.JsonArray().also { json.add("regions", it) }
                        require(regions.none { it.asJsonObject.get("id")?.asString == id }) { "이미 있는 영역 ID입니다: $id" }
                        val shape = selection(ctx.source)
                        regions.add(gson.toJsonTree(RegionDefinition(id = id,
                            name = StringArgumentType.getString(ctx, "name"),
                            dimension = shape.first, shapes = listOf(shape.second))))
                    }
                })))
        root.then(Commands.literal("append").then(Commands.argument("id", StringArgumentType.word()).executes { ctx ->
            save(ctx.source) { json ->
                val id = StringArgumentType.getString(ctx, "id")
                val (dimension, shape) = selection(ctx.source)
                appendFacility(json, id, dimension, shape)
            }
        }))
        root.then(Commands.literal("bounds").then(Commands.argument("id", StringArgumentType.word()).executes { ctx ->
            save(ctx.source) { json ->
                val region = find(json, StringArgumentType.getString(ctx, "id"))
                val shape = selection(ctx.source)
                region.addProperty("dimension", shape.first)
                region.add("shapes", gson.toJsonTree(listOf(shape.second)))
            }
        }))
        for (field in listOf("name", "description", "music", "titleColor")) {
            root.then(Commands.literal(field).then(Commands.argument("id", StringArgumentType.word())
                .then(Commands.argument("value", StringArgumentType.greedyString()).executes { ctx ->
                    save(ctx.source) { json ->
                        val value = StringArgumentType.getString(ctx, "value")
                        find(json, StringArgumentType.getString(ctx, "id")).addProperty(field, if (value == "-") "" else value)
                    }
                })))
        }
        root.then(Commands.literal("priority").then(Commands.argument("id", StringArgumentType.word())
            .then(Commands.argument("value", IntegerArgumentType.integer()).executes { ctx ->
                save(ctx.source) { json ->
                    find(json, StringArgumentType.getString(ctx, "id")).addProperty("priority", IntegerArgumentType.getInteger(ctx, "value"))
                }
            })))
        return root
    }

    // Empty presets exist only in the editor until the first real selection is saved.
    internal val facilities = listOf("도로게이트", "포켓몬센터", "프렌들리숍").mapIndexed { index, name ->
        val number = 91 + index
        RegionDefinition(id = "zone$number", name = name, priority = 1_000_000, announce = false,
            properties = JsonObject().apply { addProperty("legacyZone", number) })
    }

    internal fun appendFacility(json: JsonObject, id: String, dimension: String, shape: RegionShape): String {
        val preset = facilities.firstOrNull { it.id == id || it.id == "zone$id" }
            ?: error("시설 번호는 91, 92, 93 중 하나입니다.")
        val regions = json.getAsJsonArray("regions") ?: com.google.gson.JsonArray().also { json.add("regions", it) }
        val number = preset.id.removePrefix("zone")
        val existing = regions.firstOrNull { it.asJsonObject.get("id").asString == preset.id }?.asJsonObject
            ?: regions.firstOrNull { it.asJsonObject.get("id").asString == number }?.asJsonObject
        if (existing == null) {
            val music = checkNotNull(preset.facilityTrack())
            regions.add(gson.toJsonTree(preset.copy(dimension = dimension, shapes = listOf(shape), music = music)))
            return preset.id
        }
        val region = gson.fromJson(existing, RegionDefinition::class.java)
        require(region.dimension == dimension) { "같은 차원의 범위만 추가할 수 있습니다." }
        require(shape !in region.shapes) { "이미 등록된 범위입니다." }
        require(region.shapes.size < 256) { "한 시설에는 최대 256곳까지 등록할 수 있습니다." }
        existing.getAsJsonArray("shapes").add(gson.toJsonTree(shape))
        return region.id
    }

    private fun find(json: JsonObject, id: String): JsonObject =
        json.getAsJsonArray("regions")?.firstOrNull { it.asJsonObject.get("id")?.asString == id }?.asJsonObject
            ?: error("존재하지 않는 영역입니다: $id")

    private fun selection(source: CommandSourceStack): Pair<String, RegionShape> {
        val selected = selections[source.playerOrException.uuid]
        val a = requireNotNull(selected?.first) { "먼저 /wm region edit pos1 로 첫 지점을 선택하세요." }
        val b = requireNotNull(selected?.second) { "먼저 /wm region edit pos2 로 둘째 지점을 선택하세요." }
        require(a.dimension == b.dimension) { "두 지점의 차원이 같아야 합니다." }
        // Include both selected blocks; runtime geometry uses an exclusive maximum.
        return a.dimension to RegionShape(
            min = listOf(minOf(a.pos.x, b.pos.x).toDouble(), minOf(a.pos.y, b.pos.y).toDouble(), minOf(a.pos.z, b.pos.z).toDouble()),
            max = listOf(maxOf(a.pos.x, b.pos.x).toDouble() + 1, maxOf(a.pos.y, b.pos.y).toDouble() + 1, maxOf(a.pos.z, b.pos.z).toDouble() + 1),
        )
    }

    /** Chat-command wrapper around [write]: reports the outcome to [source]. */
    private fun save(source: CommandSourceStack, edit: (JsonObject) -> Unit): Int = try {
        val enabled = write(source.textName, edit)
        Messages.success(source, "영역을 저장하고 반영했습니다. region.json.bak에 이전 설정을 보관했습니다." +
            if (!enabled) " 영역 시스템은 꺼져 있습니다(region.json enabled=false)." else "")
        1
    } catch (e: Exception) {
        Messages.error(source, "영역 편집 실패: ${e.message}")
        0
    }

    /** Corners picked with the map tool, as a region shape (for the region edit form). */
    internal fun selectedShape(player: net.minecraft.server.level.ServerPlayer): Pair<String, RegionShape> =
        selection(player.createCommandSourceStack())

    /**
     * Edits region.json in place (fresh JSON, other features' fields kept), validates, swaps the file atomically,
     * keeps region.json.bak and reloads. Throws with a user-facing message; the old file is restored on failure.
     * Returns whether the region system is enabled.
     */
    internal fun write(actor: String, edit: (JsonObject) -> Unit): Boolean {
        val path = RegionConfigFile.path
        var original: ByteArray? = null
        var replaced = false
        var temporary: java.nio.file.Path? = null
        try {
            val current = RegionConfigFile.read()
            val before = Files.readAllBytes(path)
            original = before
            val json = JsonParser.parseString(String(before, Charsets.UTF_8)).asJsonObject
            edit(json)
            val next = gson.fromJson(json, RegionConfig::class.java)
                .copy(tracks = current.tracks, battleMusic = current.battleMusic)
            next.validate()
            val bytes = gson.toJson(json).toByteArray(Charsets.UTF_8)
            require(bytes.size <= 8 * 1024 * 1024) { "영역 설정은 8 MiB를 넘을 수 없습니다." }
            temporary = Files.createTempFile(path.parent, "regions-edit-", ".tmp")
            Files.write(temporary, bytes)
            require(Files.readAllBytes(path).contentEquals(before)) { "설정 파일이 변경되었습니다. 다시 시도하세요." }
            Files.write(path.resolveSibling("region.json.bak"), before)
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            replaced = true
            check(RegionModule.reloadDefinitions()) { "적용에 실패했습니다. 서버 로그를 확인하세요." }
            Wagyumon.LOGGER.info("[영역 편집] {} 이(가) 영역 설정을 저장했습니다.", actor)
            return next.enabled
        } catch (e: Exception) {
            if (replaced && original != null) {
                try {
                    Files.write(path, original)
                    RegionModule.reloadDefinitions()
                } catch (restore: Exception) {
                    Wagyumon.LOGGER.error("[영역 편집] 이전 파일 복구 실패. region.json.bak 확인 필요", restore)
                    throw IllegalStateException("${e.message} (이전 파일 복구 실패: region.json.bak을 확인하세요)", e)
                }
            }
            throw e
        } finally {
            temporary?.let { runCatching { Files.deleteIfExists(it) } }
        }
    }
}
