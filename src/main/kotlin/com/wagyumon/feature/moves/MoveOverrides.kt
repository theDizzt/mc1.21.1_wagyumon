package com.wagyumon.feature.moves

import com.cobblemon.mod.common.battles.runner.ShowdownService
import com.cobblemon.mod.common.battles.runner.graal.GraalShowdownService
import com.google.gson.*
import com.wagyumon.Wagyumon
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.feature.tm.TmTraits
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant

data class MoveSpec(val power: Double, val accuracy: Double, val pp: Int) {
    fun validate() {
        require(power.isFinite() && power in 0.0..1000.0) { "위력은 0~1000입니다." }
        require(accuracy.isFinite() && (accuracy == -1.0 || accuracy in 1.0..100.0)) { "명중률은 1~100 또는 -1(필중)입니다." }
        require(pp in 1..64) { "기본 PP는 1~64입니다." }
    }
    fun json() = JsonObject().apply {
        addProperty("power", power); addProperty("accuracy", accuracy); addProperty("pp", pp)
    }
    fun summary() = "위력 $power / 명중 ${if (accuracy == -1.0) "필중" else accuracy.toString()} / PP $pp"
    companion object {
        fun read(o: JsonObject) = MoveSpec(o["power"].asDouble, o["accuracy"].asDouble,
            o["pp"].asBigDecimal.intValueExact()).also { it.validate() }
        fun engine(o: JsonObject) = MoveSpec(o["basePower"].asDouble,
            if (o["accuracy"].asJsonPrimitive.isBoolean) -1.0 else o["accuracy"].asDouble, o["pp"].asInt)
    }
}

/** The engine's full move object is retained, including callbacks, flags and secondary effects. */
object MoveOverrides {
    private val file get() = ConfigManager.configDir.resolve("move_overrides.json")
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private var diskText: String? = null
    private var saved = linkedMapOf<String, MoveSpec>()
    private var applied = mapOf<String, MoveSpec>()
    private var originals = mapOf<String, MoveSpec>()
    private var history = JsonArray()
    var revision = 0L; private set
    var error = ""; private set
    @Volatile var applying = false
    private var supported = false

    @Synchronized fun canApply() = supported && originals.isNotEmpty()

    @Synchronized fun clear() {
        diskText = null; saved.clear(); applied = emptyMap(); originals = emptyMap()
        history = JsonArray(); supported = false; applying = false; error = ""; revision++
    }

    private fun readFile(): Pair<LinkedHashMap<String, MoveSpec>, JsonArray> {
        if (!Files.exists(file)) { diskText = null; return linkedMapOf<String, MoveSpec>() to JsonArray() }
        require(Files.size(file) <= 2_000_000) { "기술 설정 파일이 2MB를 초과합니다." }
        val text = Files.readString(file)
        val root = JsonParser.parseString(text).asJsonObject
        require(root["schemaVersion"].asInt == 1) { "지원하지 않는 기술 설정 버전입니다." }
        val entries = root.getAsJsonObject("moves")
        require(entries.size() <= 4096)
        val next = linkedMapOf<String, MoveSpec>()
        entries.entrySet().forEach { (id, value) ->
            require(id.matches(Regex("[a-z0-9]{1,64}"))) { "잘못된 기술 ID: $id" }
            require(id in originals) { "존재하지 않는 기술: $id" }
            next[id] = MoveSpec.read(value.asJsonObject)
        }
        val log = root.getAsJsonArray("history") ?: JsonArray()
        require(log.size() <= 200) { "변경 기록은 최대 200개입니다." }
        log.forEach {
            val entry = it.asJsonObject
            require(entry["move"].asString.length <= 64 && entry["text"].asString.length <= 512)
        }
        diskText = text
        return next to log
    }

    /** Invoked inside Moves.reload, after native/datapack scripts and before template construction. */
    @JvmStatic @Synchronized
    fun reloadMoves(service: ShowdownService, type: String): JsonArray {
        val base = service.getRegistryData(type)
        originals = base.associate { val o = it.asJsonObject; o["id"].asString to MoveSpec.engine(o) }
        supported = service is GraalShowdownService
        try {
            val (next, log) = readFile()
            saved = next; history = log; error = ""
        } catch (e: Exception) {
            // Never overwrite malformed config. Retain the last known valid overrides where possible.
            error = "설정 읽기 실패: ${e.message}".take(512)
            Wagyumon.LOGGER.error("[기술 스펙] {}", error)
        }
        val valid = saved.filterKeys { it in originals }
        if (valid.isNotEmpty() && !supported) {
            error = "기술 스펙 변경은 기본 Graal 배틀 엔진에서만 지원됩니다."
            TmTraits.refresh(base)
            applied = emptyMap(); revision++; return base
        }
        if (supported) {
            val scripts = valid.mapValues { (id, spec) ->
                // Numeric input and JSON-escaped registry IDs only; never execute user supplied scripts.
                val patch = JsonObject().apply {
                    addProperty("basePower", spec.power)
                    if (spec.accuracy == -1.0) addProperty("accuracy", true) else addProperty("accuracy", spec.accuracy)
                    addProperty("pp", spec.pp)
                }
                "Object.assign({}, Dex.mod(Cobblemon.modId).moves.get(${gson.toJson(id)}), ${patch})"
            }
            val shock = scripts["doubleshock"] ?: "Dex.mod(Cobblemon.modId).moves.get('doubleshock')"
            val punch = "(m => Object.assign({}, m, {flags: Object.assign({}, m.flags, {punch: 1})}))($shock)"
            service.sendRegistryData(scripts + ("doubleshock" to punch), type)
        }
        val result = if (supported) service.getRegistryData(type) else base
        // Refuse to report success unless the engine reports all requested values back.
        val actual = result.associate { val o = it.asJsonObject; o["id"].asString to MoveSpec.engine(o) }
        check(valid.all { (id, spec) -> actual[id] == spec }) { "배틀 엔진의 기술 수치 확인에 실패했습니다." }
        TmTraits.refresh(result)
        applied = valid.toMap()
        revision++
        return result
    }

    @Synchronized
    fun save(id: String, spec: MoveSpec?, expected: Long, actor: String) {
        require(!applying) { "반영 중입니다. 잠시 후 다시 시도하세요." }
        require(supported) { "기본 Graal 배틀 엔진에서만 편집할 수 있습니다." }
        require(error.isEmpty()) { error }
        require(expected == revision) { "다른 변경이 있습니다. 새로고침 후 다시 저장하세요." }
        val base = originals[id] ?: error("존재하지 않는 기술입니다.")
        spec?.validate()
        val before = saved[id] ?: base
        val after = spec ?: base
        if (before == after) return
        val next = LinkedHashMap(saved)
        if (after == base) next.remove(id) else next[id] = after
        val log = JsonArray()
        history.toList().takeLast(199).forEach { log.add(it) }
        log.add(JsonObject().apply {
            addProperty("move", id)
            addProperty("text", "${Instant.now()} $actor ${if (spec == null) "기본값 복원" else "저장"}: ${before.summary()} → ${after.summary()}".take(512))
        })
        val root = JsonObject().apply {
            addProperty("schemaVersion", 1)
            add("moves", JsonObject().apply { next.forEach { (key, value) -> add(key, value.json()) } })
            add("history", log)
        }
        Files.createDirectories(file.parent)
        val now = if (Files.exists(file)) Files.readString(file) else null
        require(now == diskText) { "외부에서 파일이 변경되었습니다. 반영 후 다시 편집하세요." }
        val text = gson.toJson(root) + "\n"
        val temp = Files.createTempFile(file.parent, "move-overrides-", ".tmp")
        try {
            Files.writeString(temp, text)
            if (Files.exists(file)) Files.copy(file, file.resolveSibling("move_overrides.json.bak"), StandardCopyOption.REPLACE_EXISTING)
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temp) }
        saved = next; history = log; diskText = text; revision++
        Wagyumon.LOGGER.info("[기술 스펙] {} {}: {} -> {}", actor, id, before.summary(), after.summary())
    }

    @Synchronized
    fun detail(id: String, message: String = "", ok: Boolean = true, open: Boolean = false): String = JsonObject().apply {
        addProperty("open", open); addProperty("id", id); addProperty("revision", revision)
        addProperty("ok", ok); addProperty("message", message.take(512)); addProperty("error", error)
        addProperty("supported", supported); addProperty("applying", applying)
        originals[id]?.let { base ->
            add("original", base.json()); add("saved", (saved[id] ?: base).json()); add("live", (applied[id] ?: base).json())
        }
        add("changed", JsonArray().apply { (saved.keys + applied.keys).sorted().forEach { add(it) } })
        add("pending", JsonArray().apply { (saved.keys + applied.keys).filter { saved[it] != applied[it] }.sorted().forEach { add(it) } })
        add("history", JsonArray().apply {
            history.filter { it.asJsonObject["move"].asString == id }.takeLast(20).reversed().forEach { add(it.asJsonObject["text"].asString) }
        })
    }.toString()
}
