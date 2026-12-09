package com.wagyumon.feature.trainer

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.wagyumon.feature.samples.PokemonSampleStore
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.HexFormat

/**
 * Trainer preset files: `<dir>/<id>.json` = {schemaVersion, id, name, trainer}.
 * `trainer` is a trainer definition without its own ID and without world placement (NPC entities stay in the world;
 * patrol points are relative), so a preset file can be copied to another server as-is.
 * File operations are independent of Minecraft so conflict/recovery behaviour can be tested.
 */
class TrainerPresetStore(private val directory: Path, private val validateTrainer: (JsonObject) -> Unit) {
    data class Entry(val document: JsonObject, val revision: String) {
        val id: String get() = document["id"].asString
        val name: String get() = document["name"].asString
        val trainer: JsonObject get() = document.getAsJsonObject("trainer")
    }
    private var entries = linkedMapOf<String, Entry>()
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    companion object {
        const val MAX_BYTES = 32000
        const val MAX_PRESETS = 256
        fun checkId(id: String) = PokemonSampleStore.checkId(id)
        private fun hash(bytes: ByteArray) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    }

    private fun path(id: String): Path {
        checkId(id)
        Files.createDirectories(directory)
        require(!Files.isSymbolicLink(directory)) { "프리셋 폴더는 심볼릭 링크일 수 없습니다." }
        return directory.resolve("$id.json")
    }
    private fun bytes(file: Path): ByteArray {
        require(Files.isRegularFile(file, NOFOLLOW_LINKS)) { "일반 프리셋 파일이 아닙니다: ${file.fileName}" }
        require(Files.size(file) <= MAX_BYTES) { "프리셋 파일은 최대 32 KB입니다: ${file.fileName}" }
        return Files.readAllBytes(file).also { require(it.size <= MAX_BYTES) }
    }
    private fun parse(raw: ByteArray, id: String): JsonObject {
        val document = JsonParser.parseString(String(raw, Charsets.UTF_8)).asJsonObject
        require(document.keySet() == setOf("schemaVersion", "id", "name", "trainer")) { "$id: schemaVersion/id/name/trainer 필드가 필요합니다." }
        require(document["schemaVersion"].toString() == "1") { "$id: 지원하지 않는 프리셋 버전입니다." }
        require(document["id"].isJsonPrimitive && document["id"].asJsonPrimitive.isString && document["id"].asString == id) { "$id: 파일명과 ID가 다릅니다." }
        require(document["name"].isJsonPrimitive && document["name"].asJsonPrimitive.isString) { "$id: 이름이 필요합니다." }
        val name = document["name"].asString
        require(name.isNotBlank() && name.length <= 64 && name == name.trim() && name.none { it.isISOControl() || it == '§' }) { "프리셋 이름은 앞뒤 공백·제어문자 없는 1~64자입니다." }
        require(document["trainer"].isJsonObject) { "$id: trainer는 객체여야 합니다." }
        require(!document.getAsJsonObject("trainer").has("id")) { "$id: 프리셋의 trainer에는 id를 넣지 않습니다 (적용할 트레이너의 ID를 유지)." }
        validateTrainer(document.getAsJsonObject("trainer"))
        return document
    }

    /** Rescans the folder. Invalid files are skipped (listed in the result) so one broken file never hides the rest. */
    @Synchronized fun reload(): List<String> {
        path("probe") // create and check the directory without creating a file
        val next = linkedMapOf<String, Entry>()
        val problems = mutableListOf<String>()
        Files.list(directory).use { stream ->
            val files = stream.filter { it.fileName.toString().endsWith(".json") }.sorted().toList()
            for (file in files) {
                val id = file.fileName.toString().removeSuffix(".json")
                try {
                    require(next.size < MAX_PRESETS) { "프리셋은 최대 $MAX_PRESETS 개까지 읽습니다." }
                    checkId(id)
                    val raw = bytes(file)
                    next[id] = Entry(parse(raw, id), hash(raw))
                } catch (e: Exception) { problems += "${file.fileName}: ${e.message ?: "잘못된 프리셋 형식"}" }
            }
        }
        entries = next
        return problems
    }
    @Synchronized fun list(): List<Entry> = entries.values.map { it.copy(document = it.document.deepCopy()) }
    /** Reads the file itself (not the snapshot), so loads always reflect the latest saved content. */
    @Synchronized fun readCurrent(id: String): Entry {
        val file = path(id)
        require(Files.exists(file, NOFOLLOW_LINKS)) { "프리셋이 없습니다: $id" }
        val raw = bytes(file)
        return Entry(parse(raw, id), hash(raw)).also { entries[id] = it }.let { it.copy(document = it.document.deepCopy()) }
    }

    private fun checkRevision(file: Path, expected: String): ByteArray? {
        if (expected.isEmpty()) {
            require(!Files.exists(file, NOFOLLOW_LINKS)) { "이미 있는 프리셋 ID입니다. 덮어쓰려면 목록에서 선택한 뒤 덮어쓰기를 사용하세요." }
            return null
        }
        require(Files.exists(file, NOFOLLOW_LINKS)) { "프리셋이 삭제되었습니다. 목록을 새로고침하세요." }
        return bytes(file).also { require(hash(it) == expected) { "다른 편집으로 프리셋 파일이 변경되었습니다. 목록을 새로고침한 뒤 다시 시도하세요." } }
    }
    private fun backup(file: Path, original: ByteArray) {
        val target = file.resolveSibling("${file.fileName}.bak")
        require(!Files.isSymbolicLink(target)) { "백업 파일은 심볼릭 링크일 수 없습니다." }
        Files.write(target, original)
    }

    /** [expected] empty = create only (fails if the ID exists); otherwise overwrite only that exact revision. */
    @Synchronized fun save(id: String, name: String, trainer: JsonObject, expected: String): Entry {
        val file = path(id)
        val document = JsonObject().apply {
            addProperty("schemaVersion", 1); addProperty("id", id); addProperty("name", name)
            add("trainer", trainer.deepCopy().also { it.remove("id") })
        }
        val raw = (gson.toJson(document) + "\n").toByteArray(Charsets.UTF_8)
        require(raw.size <= MAX_BYTES) { "프리셋 파일은 최대 32 KB입니다." }
        val checked = parse(raw, id)
        if (expected.isEmpty()) {
            Files.list(directory).use { files ->
                require(files.filter { it.fileName.toString().endsWith(".json") }.count() < MAX_PRESETS) { "프리셋은 최대 $MAX_PRESETS 개입니다." }
            }
        }
        val original = checkRevision(file, expected)
        val temp = Files.createTempFile(directory, "preset-", ".tmp")
        try {
            Files.write(temp, raw)
            checkRevision(file, expected)
            if (original == null) Files.move(temp, file) // fail if another editor created this ID meanwhile
            else {
                backup(file, original)
                Files.move(temp, file, ATOMIC_MOVE, REPLACE_EXISTING)
            }
        } finally { Files.deleteIfExists(temp) }
        return Entry(checked, hash(raw)).also { entries[id] = it }.let { it.copy(document = it.document.deepCopy()) }
    }

    /**
     * Copy bundled presets into the folder without ever overwriting a file. IDs already installed once are listed in
     * `.defaults_installed` and skipped, so presets the admin deleted stay deleted unless [restore] is set.
     * Returns (installed IDs, problems). Invalid bundled content is skipped and reported, never written.
     */
    @Synchronized fun installDefaults(defaults: Map<String, ByteArray>, restore: Boolean = false): Pair<List<String>, List<String>> {
        path("probe")
        val marker = directory.resolve(".defaults_installed")
        require(!Files.isSymbolicLink(marker)) { "기본 프리셋 기록 파일은 심볼릭 링크일 수 없습니다." }
        val seen = if (Files.exists(marker)) Files.readAllLines(marker).map { it.trim() }.filter { it.isNotEmpty() }.toMutableSet()
            else mutableSetOf()
        val installed = mutableListOf<String>()
        val problems = mutableListOf<String>()
        for ((id, raw) in defaults) {
            if (!restore && id in seen) continue
            try {
                val file = path(id)
                if (!Files.exists(file, NOFOLLOW_LINKS)) {
                    require(raw.size <= MAX_BYTES) { "최대 32 KB" }
                    parse(raw, id)
                    Files.write(file, raw, java.nio.file.StandardOpenOption.CREATE_NEW)
                    installed += id
                }
                seen += id
            } catch (e: Exception) { problems += "$id: ${e.message}" }
        }
        Files.write(marker, (seen.sorted().joinToString("\n") + "\n").toByteArray(Charsets.UTF_8))
        if (installed.isNotEmpty()) reload()
        return installed to problems
    }

    @Synchronized fun delete(id: String, expected: String) {
        require(expected.isNotEmpty()) { "저장된 프리셋만 삭제할 수 있습니다." }
        val file = path(id)
        val original = requireNotNull(checkRevision(file, expected))
        backup(file, original)
        checkRevision(file, expected)
        Files.delete(file)
        entries.remove(id)
    }
}
