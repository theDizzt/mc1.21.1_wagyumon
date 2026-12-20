package com.wagyumon.feature.trainer

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mojang.brigadier.arguments.BoolArgumentType
import com.mojang.brigadier.arguments.DoubleArgumentType
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.Messages
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.commands.arguments.ResourceLocationArgument
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** Edits only requested JSON fields; battle snapshots and player progress remain untouched. */
object TrainerEditor {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    fun commands(): LiteralArgumentBuilder<CommandSourceStack> {
        val root = Commands.literal("edit").requires { it.hasPermission(2) }.executes {
            TrainerEditorUi.open(it.source.playerOrException, ""); 1
        }
        root.then(Commands.literal("create").then(Commands.argument("id", StringArgumentType.word())
            .then(Commands.argument("name", StringArgumentType.greedyString()).executes { ctx ->
                save(ctx.source) { json ->
                    val id = StringArgumentType.getString(ctx, "id")
                    val trainers = json.getAsJsonArray("trainers") ?: JsonArray().also { json.add("trainers", it) }
                    require(trainers.none { it.asJsonObject.get("id")?.asString == id }) { "이미 있는 트레이너 ID: $id" }
                    trainers.add(gson.toJsonTree(TrainerDefinition(id = id, name = StringArgumentType.getString(ctx, "name"))))
                }
            })))
        for (field in listOf("name", "skinPlayer", "skinFile", "skinModel", "battleMusic", "winMessage", "loseMessage",
                "rematch", "ai", "healItem", "battleStartMessage", "rematchWinMessage", "waitMessage", "doneMessage")) {
            root.then(Commands.literal(field).then(Commands.argument("id", StringArgumentType.word())
                .then(Commands.argument("value", StringArgumentType.greedyString()).executes { ctx ->
                    save(ctx.source) { json ->
                        val value = StringArgumentType.getString(ctx, "value")
                        find(json, StringArgumentType.getString(ctx, "id")).addProperty(field, if (value == "-") "" else value)
                    }
                })))
        }
        // [08] /wm trainer edit gimmicks <id> <mega,zmove,max,terastal | ->   ("-" = none)
        root.then(Commands.literal("gimmicks").then(Commands.argument("id", StringArgumentType.word())
            .then(Commands.argument("value", StringArgumentType.greedyString())
                .suggests { _, builder -> SharedSuggestionProvider.suggest(listOf("-", TrainerBattleAi.GIMMICKS.joinToString(",")) + TrainerBattleAi.GIMMICKS, builder) }
                .executes { ctx ->
                    save(ctx.source) { json ->
                        val value = StringArgumentType.getString(ctx, "value").trim()
                        val list = JsonArray()
                        if (value != "-") value.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach { list.add(it) }
                        find(json, StringArgumentType.getString(ctx, "id")).add("gimmicks", list)
                    }
                })))
        for ((field, maximum) in listOf("skill" to 5, "cooldownSeconds" to 2592000, "experience" to 100000, "repeatExperience" to 100000, "healItems" to 10)) {
            root.then(Commands.literal(field).then(Commands.argument("id", StringArgumentType.word())
                .then(Commands.argument("value", IntegerArgumentType.integer(0, maximum)).executes { ctx ->
                    save(ctx.source) { json ->
                        find(json, StringArgumentType.getString(ctx, "id")).addProperty(field, IntegerArgumentType.getInteger(ctx, "value"))
                    }
                })))
        }
        // [05]·[06] rules: /wm trainer edit rules <id> <levelMode|format|partySize|levelCap|raiseToCap|fullHeal> <value>
        val rules = Commands.argument("id", StringArgumentType.word())
        fun rule(key: String, value: (com.mojang.brigadier.context.CommandContext<CommandSourceStack>) -> com.google.gson.JsonElement) =
            com.mojang.brigadier.Command<CommandSourceStack> { ctx ->
                save(ctx.source) { json ->
                    val trainer = find(json, StringArgumentType.getString(ctx, "id"))
                    val current = trainer.getAsJsonObject("rules") ?: gson.toJsonTree(TrainerBattleRules()).asJsonObject
                    current.add(key, value(ctx)); trainer.add("rules", current)
                }
            }
        for (key in listOf("levelMode", "format")) {
            val options = if (key == "levelMode") TrainerBattleRules.LEVEL_OFFSETS.keys.toList() else TrainerBattleRules.FORMATS
            rules.then(Commands.literal(key).then(Commands.argument("value", StringArgumentType.word())
                .suggests { _, builder -> SharedSuggestionProvider.suggest(options, builder) }
                .executes(rule(key) { com.google.gson.JsonPrimitive(StringArgumentType.getString(it, "value")) })))
        }
        for ((key, maximum) in listOf("partySize" to 6, "levelCap" to 100, "turnTime" to TrainerBattleRules.MAX_TURN_SECONDS)) {
            rules.then(Commands.literal(key).then(Commands.argument("value", IntegerArgumentType.integer(0, maximum))
                .executes(rule(key) { com.google.gson.JsonPrimitive(IntegerArgumentType.getInteger(it, "value")) })))
        }
        for (key in listOf("raiseToCap", "fullHeal", "teamPreview", "exitable")) {
            rules.then(Commands.literal(key).then(Commands.argument("value", BoolArgumentType.bool())
                .executes(rule(key) { com.google.gson.JsonPrimitive(BoolArgumentType.getBool(it, "value")) })))
        }
        // [07] /wm trainer edit rules <id> clause <name> <true|false>
        rules.then(Commands.literal("clause").then(Commands.argument("name", StringArgumentType.word())
            .suggests { _, builder -> SharedSuggestionProvider.suggest(TrainerBattleRules.CLAUSES, builder) }
            .then(Commands.argument("value", BoolArgumentType.bool()).executes { ctx ->
                save(ctx.source) { json ->
                    val name = StringArgumentType.getString(ctx, "name")
                    require(name in TrainerBattleRules.CLAUSES) { "제한 규칙: ${TrainerBattleRules.CLAUSES.joinToString("/")}" }
                    val trainer = find(json, StringArgumentType.getString(ctx, "id"))
                    val current = trainer.getAsJsonObject("rules") ?: gson.toJsonTree(TrainerBattleRules()).asJsonObject
                    val list = (current.getAsJsonArray("clauses") ?: com.google.gson.JsonArray()).map { it.asString }.toMutableList()
                    list.remove(name)
                    if (BoolArgumentType.getBool(ctx, "value")) list += name
                    val ordered = com.google.gson.JsonArray()
                    TrainerBattleRules.CLAUSES.filter { it in list }.forEach { ordered.add(it) }
                    current.add("clauses", ordered); trainer.add("rules", current)
                }
            })))
        root.then(Commands.literal("rules").then(rules))
        // Difficulty: /wm trainer edit rewardMultiplier <id> <0~10>, levelRewardBonus <id> <true|false>
        root.then(Commands.literal("rewardMultiplier").then(Commands.argument("id", StringArgumentType.word())
            .then(Commands.argument("value", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.0, 10.0)).executes { ctx ->
                save(ctx.source) { json ->
                    find(json, StringArgumentType.getString(ctx, "id"))
                        .addProperty("rewardMultiplier", com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "value"))
                }
            })))
        root.then(Commands.literal("levelRewardBonus").then(Commands.argument("id", StringArgumentType.word())
            .then(Commands.argument("value", BoolArgumentType.bool()).executes { ctx ->
                save(ctx.source) { json ->
                    find(json, StringArgumentType.getString(ctx, "id")).addProperty("levelRewardBonus", BoolArgumentType.getBool(ctx, "value"))
                }
            })))
        root.then(Commands.literal("rewardOnce").then(Commands.argument("id", StringArgumentType.word())
            .then(Commands.argument("value", BoolArgumentType.bool()).executes { ctx ->
                save(ctx.source) { json ->
                    find(json, StringArgumentType.getString(ctx, "id")).addProperty("rewardOnce", BoolArgumentType.getBool(ctx, "value"))
                }
            })))
        // Replacing/adding one slot preserves the rest. '-' removes a slot; validation forbids empty lists.
        for ((field, maximum) in listOf("party" to 6, "dialogue" to 12)) {
            root.then(Commands.literal(field).then(Commands.argument("id", StringArgumentType.word())
                .then(Commands.argument("slot", IntegerArgumentType.integer(1, maximum))
                    .then(Commands.argument("value", StringArgumentType.greedyString()).executes { ctx ->
                        save(ctx.source) { json ->
                            val trainer = find(json, StringArgumentType.getString(ctx, "id"))
                            val defaults = gson.fromJson(trainer, TrainerDefinition::class.java)
                            val values = (if (field == "party") defaults.party else defaults.dialogue).toMutableList()
                            val index = IntegerArgumentType.getInteger(ctx, "slot") - 1
                            val value = StringArgumentType.getString(ctx, "value")
                            if (value == "-") {
                                require(index in values.indices) { "삭제할 번호가 없습니다." }
                                values.removeAt(index)
                            } else {
                                require(index <= values.size) { "추가는 현재 마지막 번호 다음에만 가능합니다." }
                                if (index == values.size) values.add(value) else values[index] = value
                            }
                            trainer.add(field, gson.toJsonTree(values))
                        }
                    }))))
        }
        root.then(patrolCommands())
        root.then(Commands.literal("reward").then(Commands.argument("id", StringArgumentType.word())
            .then(Commands.argument("slot", IntegerArgumentType.integer(1, 16))
                .then(Commands.literal("remove").executes { ctx ->
                    save(ctx.source) { json ->
                        val trainer = find(json, StringArgumentType.getString(ctx, "id"))
                        val rewards = trainer.getAsJsonArray("rewards")
                            ?: gson.toJsonTree(gson.fromJson(trainer, TrainerDefinition::class.java).rewards).asJsonArray
                        val index = IntegerArgumentType.getInteger(ctx, "slot") - 1
                        require(index < rewards.size()) { "삭제할 보상 번호가 없습니다." }
                        rewards.remove(index)
                        trainer.add("rewards", rewards)
                    }
                })
                .then(Commands.literal("set")
                    .then(Commands.argument("item", ResourceLocationArgument.id())
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 64)).executes { ctx ->
                            save(ctx.source) { json ->
                                val trainer = find(json, StringArgumentType.getString(ctx, "id"))
                                val rewards = trainer.getAsJsonArray("rewards")
                                    ?: gson.toJsonTree(gson.fromJson(trainer, TrainerDefinition::class.java).rewards).asJsonArray
                                val index = IntegerArgumentType.getInteger(ctx, "slot") - 1
                                require(index <= rewards.size()) { "추가는 현재 마지막 보상 번호 다음에만 가능합니다." }
                                val reward = gson.toJsonTree(TrainerReward(ResourceLocationArgument.getId(ctx, "item").toString(), IntegerArgumentType.getInteger(ctx, "count")))
                                if (index == rewards.size()) rewards.add(reward) else rewards.set(index, reward)
                                trainer.add("rewards", rewards)
                            }
                        }))))))
        return root
    }

    private fun patrolCommands(): LiteralArgumentBuilder<CommandSourceStack> {
        val root = Commands.literal("patrol")
        val id = Commands.argument("id", StringArgumentType.word())
        id.then(Commands.literal("enabled").then(Commands.argument("value", BoolArgumentType.bool()).executes { ctx ->
            save(ctx.source) { json -> patrol(find(json, StringArgumentType.getString(ctx, "id")))
                .addProperty("enabled", BoolArgumentType.getBool(ctx, "value")) }
        }))
        id.then(Commands.literal("speed").then(Commands.argument("value", DoubleArgumentType.doubleArg(0.1, 2.0)).executes { ctx ->
            save(ctx.source) { json -> patrol(find(json, StringArgumentType.getString(ctx, "id")))
                .addProperty("speed", DoubleArgumentType.getDouble(ctx, "value")) }
        }))
        for (mode in listOf("loop", "ping_pong")) id.then(Commands.literal(mode).executes { ctx ->
            save(ctx.source) { json -> patrol(find(json, StringArgumentType.getString(ctx, "id"))).addProperty("mode", mode) }
        })
        id.then(Commands.literal("point").then(Commands.argument("slot", IntegerArgumentType.integer(1, 32))
            .then(Commands.literal("remove").executes { ctx ->
                save(ctx.source) { json ->
                    val route = patrol(find(json, StringArgumentType.getString(ctx, "id")))
                    val points = points(route)
                    val index = IntegerArgumentType.getInteger(ctx, "slot") - 1
                    require(index < points.size()) { "삭제할 경로 번호가 없습니다." }
                    points.remove(index)
                    if (points.size() == 0) route.addProperty("enabled", false)
                }
            })
            .then(Commands.literal("set")
                .then(Commands.argument("x", DoubleArgumentType.doubleArg(-32.0, 32.0))
                    .then(Commands.argument("y", DoubleArgumentType.doubleArg(-32.0, 32.0))
                        .then(Commands.argument("z", DoubleArgumentType.doubleArg(-32.0, 32.0))
                            .then(Commands.argument("wait", IntegerArgumentType.integer(0, 12000)).executes { ctx ->
                                save(ctx.source) { json ->
                                    val points = points(patrol(find(json, StringArgumentType.getString(ctx, "id"))))
                                    val index = IntegerArgumentType.getInteger(ctx, "slot") - 1
                                    require(index <= points.size()) { "추가는 현재 마지막 경로 번호 다음에만 가능합니다." }
                                    val point = gson.toJsonTree(TrainerWaypoint(DoubleArgumentType.getDouble(ctx, "x"),
                                        DoubleArgumentType.getDouble(ctx, "y"), DoubleArgumentType.getDouble(ctx, "z"), IntegerArgumentType.getInteger(ctx, "wait")))
                                    if (index == points.size()) points.add(point) else points.set(index, point)
                                }
                            })))))))
        return root.then(id)
    }

    private fun patrol(trainer: JsonObject): JsonObject = trainer.getAsJsonObject("patrol")
        ?: JsonObject().also { trainer.add("patrol", it) }

    private fun points(patrol: JsonObject): JsonArray = patrol.getAsJsonArray("points")
        ?: JsonArray().also { patrol.add("points", it) }

    private fun find(json: JsonObject, id: String): JsonObject =
        json.getAsJsonArray("trainers")?.firstOrNull { it.asJsonObject.get("id")?.asString == id }?.asJsonObject
            ?: error("존재하지 않는 트레이너 ID: $id")

    private fun replace(path: Path, bytes: ByteArray) {
        val temp = Files.createTempFile(path.parent, "trainers-edit-", ".tmp")
        try {
            Files.write(temp, bytes)
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temp) }
    }

    internal fun save(source: CommandSourceStack, onError: (String) -> Unit = {}, edit: (JsonObject) -> Unit): Int {
        val path = TrainerConfig.file
        var before: ByteArray? = null
        var saved = false
        try {
            TrainerConfig.load(resolveSamples = false)
            val original = Files.readAllBytes(path)
            before = original
            val json = JsonParser.parseString(String(original, Charsets.UTF_8)).asJsonObject
            edit(json)
            TrainerConfig.validate(gson.fromJson(json, TrainerSettings::class.java))
            val bytes = gson.toJson(json).toByteArray(Charsets.UTF_8)
            require(bytes.size <= 1024 * 1024) { "trainers.json 최대 1 MiB" }
            require(Files.readAllBytes(path).contentEquals(original)) { "설정 파일이 변경되었습니다. 다시 시도하세요." }
            Files.write(path.resolveSibling("trainers.json.bak"), original)
            replace(path, bytes)
            saved = true
            check(TrainerModule.reloadDefinitions()) { "적용 실패. 서버 로그를 확인하세요." }
            Wagyumon.LOGGER.info("[트레이너 편집] {} 이(가) 설정을 저장했습니다.", source.textName)
            val dexIssues = runCatching { TrainerConfig.load(false).values.flatMap { com.wagyumon.feature.species.HoehwaDexAudit.partyIssues(it.partySources()) }.distinct() }
                .getOrDefault(emptyList())
            Messages.success(source, "트레이너 설정을 저장했습니다. 같은 ID의 NPC에 적용되며 배틀 중인 NPC는 종료 후 갱신됩니다." +
                com.wagyumon.feature.species.HoehwaDexAudit.warning(dexIssues))
            return 1
        } catch (e: Exception) {
            if (saved && before != null) {
                try {
                    replace(path, before)
                    check(TrainerModule.reloadDefinitions()) { "복구한 설정 리로드 실패" }
                } catch (restore: Exception) {
                    Wagyumon.LOGGER.error("[트레이너 편집] 복구 실패", restore)
                    Messages.error(source, "복구 실패: trainers.json.bak을 확인하세요.")
                }
            }
            Messages.error(source, "트레이너 편집 실패: ${e.message}")
            onError(e.message ?: "저장 실패")
            return 0
        }
    }
}
