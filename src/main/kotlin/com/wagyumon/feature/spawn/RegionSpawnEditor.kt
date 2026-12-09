package com.wagyumon.feature.spawn

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mojang.brigadier.arguments.BoolArgumentType
import com.mojang.brigadier.arguments.DoubleArgumentType
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.wagyumon.Wagyumon
import com.wagyumon.core.Messages
import com.wagyumon.core.command.Permissions
import com.wagyumon.feature.region.RegionConfigFile
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

object RegionSpawnEditor {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    fun commands() = Commands.literal("edit").requires(Permissions::isAdmin).apply {
        executes { ctx ->
            try { SpawnEditorGui.open(ctx.source.playerOrException); 1 }
            catch (e: Exception) { Messages.error(ctx.source, "스폰 GUI 열기 실패: ${e.message}"); 0 }
        }
        then(Commands.literal("enabled").then(Commands.argument("value", BoolArgumentType.bool()).executes { ctx ->
            save(ctx.source) { it.addProperty("enabled", BoolArgumentType.getBool(ctx, "value")) }
        }))
        then(Commands.literal("blockDefaultSpawns").then(Commands.argument("value", BoolArgumentType.bool()).executes { ctx ->
            save(ctx.source) { it.addProperty("blockDefaultSpawns", BoolArgumentType.getBool(ctx, "value")) }
        }))
        then(Commands.argument("region", StringArgumentType.string()).apply {
            then(Commands.literal("show").executes { ctx ->
                try {
                    val id = StringArgumentType.getString(ctx, "region")
                    val table = RegionSpawnModule.readJson().getAsJsonObject("regions")?.getAsJsonObject(id)
                    Messages.success(ctx.source, "$id 스폰 (replaceDefault=${table?.get("replaceDefault")?.asBoolean ?: true})")
                    val entries = table?.getAsJsonArray("spawns")
                    if (entries == null || entries.size() == 0) Messages.success(ctx.source, "등록된 항목 없음")
                    else entries.forEachIndexed { index, entry ->
                        val value = entry.asJsonObject
                        Messages.success(ctx.source, "${index + 1}. ${value.get("pokemon")} / 레벨 ${value.get("level")} / " +
                            "${value.get("habitat") ?: value.get("spawnablePositionType") ?: "land"} / 가중치 ${value.get("weight")}")
                    }
                    1
                } catch (e: Exception) { Messages.error(ctx.source, "조회 실패: ${e.message}"); 0 }
            })
            then(Commands.literal("replaceDefault").then(Commands.argument("value", BoolArgumentType.bool()).executes { ctx ->
                save(ctx.source) { table(it, StringArgumentType.getString(ctx, "region"))
                    .addProperty("replaceDefault", BoolArgumentType.getBool(ctx, "value")) }
            }))
            then(Commands.literal("remove").then(Commands.argument("slot", IntegerArgumentType.integer(1, 4096)).executes { ctx ->
                save(ctx.source) {
                    val entries = entries(table(it, StringArgumentType.getString(ctx, "region")))
                    val index = IntegerArgumentType.getInteger(ctx, "slot") - 1
                    require(index < entries.size()) { "삭제할 스폰 번호가 없습니다." }
                    entries.remove(index)
                }
            }))
            then(Commands.literal("set").then(Commands.argument("slot", IntegerArgumentType.integer(1, 4096))
                .then(Commands.argument("habitat", StringArgumentType.word())
                    .suggests { _, builder -> RegionSpawnFormat.HABITATS.keys.filter { it.startsWith(builder.remaining) }.forEach(builder::suggest); builder.buildFuture() }
                    .then(Commands.argument("min", IntegerArgumentType.integer(1, 100))
                        .then(Commands.argument("max", IntegerArgumentType.integer(1, 100))
                            .then(Commands.argument("weight", DoubleArgumentType.doubleArg(0.000001, 1000000.0))
                                .then(Commands.argument("pokemon", StringArgumentType.greedyString()).executes { ctx ->
                                    save(ctx.source) {
                                        val min = IntegerArgumentType.getInteger(ctx, "min")
                                        val max = IntegerArgumentType.getInteger(ctx, "max")
                                        require(min <= max) { "최소 레벨은 최대 레벨 이하여야 합니다." }
                                        val entries = entries(table(it, StringArgumentType.getString(ctx, "region")))
                                        val index = IntegerArgumentType.getInteger(ctx, "slot") - 1
                                        require(index <= entries.size()) { "추가는 마지막 번호 다음에만 가능합니다." }
                                        val entry = if (index < entries.size()) entries[index].asJsonObject else JsonObject()
                                        entry.addProperty("pokemon", StringArgumentType.getString(ctx, "pokemon"))
                                        entry.addProperty("level", if (min == max) "$min" else "$min-$max")
                                        entry.addProperty("weight", DoubleArgumentType.getDouble(ctx, "weight"))
                                        entry.remove("spawnablePositionType")
                                        entry.addProperty("habitat", StringArgumentType.getString(ctx, "habitat"))
                                        if (index == entries.size()) entries.add(entry)
                                    }
                                })))))))
        })
    }

    internal fun table(root: JsonObject, id: String): JsonObject {
        require(RegionConfigFile.read().regions.any { it.id == id }) { "region.json에 없는 영역입니다: $id" }
        val regions = root.getAsJsonObject("regions") ?: JsonObject().also { root.add("regions", it) }
        // New tables add to vanilla spawning until an administrator explicitly enables replacement.
        return regions.getAsJsonObject(id) ?: JsonObject().also {
            it.addProperty("replaceDefault", false)
            regions.add(id, it)
        }
    }

    internal fun entries(table: JsonObject): JsonArray = table.getAsJsonArray("spawns")
        ?: JsonArray().also { table.add("spawns", it) }

    private fun replace(path: Path, bytes: ByteArray) {
        val temp = Files.createTempFile(path.parent, "spawn-edit-", ".tmp")
        try {
            Files.write(temp, bytes)
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temp) }
    }

    internal fun save(source: CommandSourceStack, edit: (JsonObject) -> Unit): Int {
        val path = RegionSpawnModule.path
        var before: ByteArray? = null
        var saved = false
        try {
            RegionSpawnModule.readJson()
            val original = Files.readAllBytes(path)
            before = original
            val root = JsonParser.parseString(String(original, Charsets.UTF_8)).asJsonObject
            edit(root)
            RegionSpawnModule.validate(source.server, root)
            val bytes = gson.toJson(root).toByteArray(Charsets.UTF_8)
            require(bytes.size <= 8 * 1024 * 1024) { "region_spawns.json 최대 8 MiB" }
            require(Files.readAllBytes(path).contentEquals(original)) { "설정 파일이 변경되었습니다. 다시 시도하세요." }
            Files.write(path.resolveSibling("region_spawns.json.bak"), original)
            replace(path, bytes)
            saved = true
            val error = RegionSpawnModule.reload(source.server)
            check(error == null) { error.orEmpty() }
            Wagyumon.LOGGER.info("[스폰 편집] {} 이(가) 설정을 저장했습니다.", source.textName)
            Messages.success(source, "스폰 설정을 저장하고 반영했습니다. 활성 상태는 /wm spawn list로 확인하세요." +
                com.wagyumon.feature.species.HoehwaDexAudit.warning(com.wagyumon.feature.species.HoehwaDexAudit.spawnIssues(root)))
            return 1
        } catch (e: Exception) {
            if (saved && before != null) try {
                replace(path, before)
                check(RegionSpawnModule.reload(source.server) == null) { "복구한 설정 리로드 실패" }
            } catch (restore: Exception) {
                Wagyumon.LOGGER.error("[스폰 편집] 복구 실패", restore)
                Messages.error(source, "복구 실패: region_spawns.json.bak을 확인하세요.")
            }
            Messages.error(source, "스폰 편집 실패: ${e.message}")
            return 0
        }
    }
}
