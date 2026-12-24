package com.wagyumon.feature.samples

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.*
import java.security.MessageDigest
import java.util.HexFormat

/** File operations are independent of Minecraft so conflict/recovery behaviour can be tested. */
class PokemonSampleStore(private val directory: Path, private val validateSpec: (JsonObject) -> Unit) {
    data class Entry(val document: JsonObject, val revision: String) {
        val id: String get() = document["id"].asString
        val name: String get() = document["name"].asString
    }
    private var entries = linkedMapOf<String, Entry>()
    var generation = 0L
        private set
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    companion object {
        const val MAX_BYTES = 16000
        const val MAX_SAMPLES = 512
        fun checkId(id: String) {
            require(id.matches(Regex("[a-z0-9][a-z0-9_-]{0,47}"))) { "ID는 영문 소문자·숫자로 시작하는 1~48자의 영문 소문자·숫자·_·-입니다." }
            require(id.substringBefore('.').uppercase() !in setOf("CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9", "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9")) { "예약된 파일 이름입니다." }
        }
        private fun hash(bytes: ByteArray) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    }

    private fun path(id: String): Path {
        checkId(id)
        Files.createDirectories(directory)
        require(!Files.isSymbolicLink(directory)) { "샘플 폴더는 심볼릭 링크일 수 없습니다." }
        return directory.resolve("$id.json")
    }
    private fun bytes(file: Path): ByteArray {
        require(Files.isRegularFile(file, NOFOLLOW_LINKS)) { "일반 샘플 파일이 아닙니다: ${file.fileName}" }
        require(Files.size(file) <= MAX_BYTES) { "샘플 파일은 최대 16 KB입니다: ${file.fileName}" }
        return Files.readAllBytes(file).also { require(it.size <= MAX_BYTES) }
    }
    private fun parse(raw: ByteArray, id: String): JsonObject {
        val document = JsonParser.parseString(String(raw, Charsets.UTF_8)).asJsonObject
        require(document.keySet() == setOf("schemaVersion", "id", "name", "spec")) { "$id: schemaVersion/id/name/spec 필드가 필요합니다." }
        require(document["schemaVersion"].toString() == "1") { "$id: 지원하지 않는 샘플 버전입니다." }
        require(document["id"].isJsonPrimitive && document["id"].asJsonPrimitive.isString && document["id"].asString == id) { "$id: 파일명과 ID가 다릅니다." }
        require(document["name"].isJsonPrimitive && document["name"].asJsonPrimitive.isString) { "$id: 이름이 필요합니다." }
        val name = document["name"].asString
        require(name.isNotBlank() && name.length <= 64 && name == name.trim() && name.none { it.isISOControl() || it == '§' }) { "샘플 이름은 앞뒤 공백·제어문자 없는 1~64자입니다." }
        validateSpec(document.getAsJsonObject("spec"))
        return document
    }
    @Synchronized fun reload() {
        path("probe") // create and check the directory without creating a file
        val next = linkedMapOf<String, Entry>()
        Files.list(directory).use { stream ->
            val files = stream.filter { it.fileName.toString().endsWith(".json") }.sorted().limit((MAX_SAMPLES + 1).toLong()).toList()
            require(files.size <= MAX_SAMPLES) { "샘플은 최대 $MAX_SAMPLES 개입니다." }
            for (file in files) {
                val id = file.fileName.toString().removeSuffix(".json")
                checkId(id)
                val raw = bytes(file)
                try { next[id] = Entry(parse(raw, id), hash(raw)) }
                catch (e: Exception) { throw IllegalArgumentException("${file.fileName}: ${e.message ?: "잘못된 샘플 형식"}", e) }
            }
        }
        entries = next // never replace a healthy snapshot with a partial/invalid load
        generation++
    }
    @Synchronized fun list(): List<Entry> = entries.values.map { it.copy(document = it.document.deepCopy()) }
    /** Read only the referenced file, so a broken unrelated sample does not block a trainer. */
    @Synchronized fun readCurrent(id: String): Entry {
        val raw = bytes(path(id))
        return Entry(parse(raw, id), hash(raw))
    }
    @Synchronized fun get(id: String): Entry = requireNotNull(entries[id]) { "샘플이 없습니다: $id" }.let { it.copy(document = it.document.deepCopy()) }

    private fun checkRevision(file: Path, expected: String): ByteArray? {
        if (expected.isEmpty()) {
            require(!Files.exists(file, NOFOLLOW_LINKS)) { "이미 사용 중인 ID입니다." }
            return null
        }
        require(Files.exists(file, NOFOLLOW_LINKS)) { "샘플이 삭제되었습니다. 다시 불러오세요." }
        return bytes(file).also { require(hash(it) == expected) { "다른 편집으로 파일이 변경되었습니다. 초안을 복제하거나 다시 불러오세요." } }
    }
    private fun backup(file: Path, original: ByteArray) {
        val target = file.resolveSibling("${file.fileName}.bak")
        require(!Files.isSymbolicLink(target)) { "백업 파일은 심볼릭 링크일 수 없습니다." }
        Files.write(target, original)
    }
    @Synchronized fun save(document: JsonObject, expected: String): Entry {
        val id = document["id"].asString
        val file = path(id)
        val raw = (gson.toJson(document) + "\n").toByteArray(Charsets.UTF_8)
        require(raw.size <= MAX_BYTES) { "샘플 파일은 최대 16 KB입니다." }
        val checked = parse(raw, id)
        if (expected.isEmpty()) {
            Files.list(directory).use { files ->
                require(files.filter { it.fileName.toString().endsWith(".json") }.count() < MAX_SAMPLES) { "샘플은 최대 $MAX_SAMPLES 개입니다." }
            }
        }
        val original = checkRevision(file, expected)
        val temp = Files.createTempFile(directory, "sample-", ".tmp")
        try {
            Files.write(temp, raw)
            checkRevision(file, expected)
            if (original == null) Files.move(temp, file) // fail if another editor created this ID
            else {
                backup(file, original)
                Files.move(temp, file, ATOMIC_MOVE, REPLACE_EXISTING)
            }
        } finally { Files.deleteIfExists(temp) }
        return Entry(checked, hash(raw)).also { entries[id] = it; generation++ }.let { it.copy(document = it.document.deepCopy()) }
    }
    @Synchronized fun delete(id: String, expected: String) {
        require(expected.isNotEmpty()) { "저장된 샘플만 삭제할 수 있습니다." }
        val file = path(id)
        val original = requireNotNull(checkRevision(file, expected))
        backup(file, original)
        checkRevision(file, expected)
        Files.delete(file)
        entries.remove(id)
        generation++
    }
}
