package com.wagyumon.feature.tm

import com.google.gson.GsonBuilder
import com.wagyumon.core.config.ConfigManager
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat

data class TmDefinition(
    val number: Int = 133, val name: String = "새 기술머신", val move: String = "falseswipe",
    val type: String = "normal", val category: String = "물리", val power: String = "40",
    val accuracy: String = "100", val pp: Int = 40, val description: String = "",
) {
    fun label() = "TM${number.toString().padStart(3, '0')}: $name"
}
data class TmSettings(val machines: List<TmDefinition> = emptyList())

object TmCatalog {
    val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    val types = linkedMapOf("normal" to 0xA8A878, "fire" to 0xF08030, "water" to 0x6890F0,
        "electric" to 0xF8D030, "grass" to 0x78C850, "ice" to 0x98D8D8, "fighting" to 0xC03028,
        "poison" to 0xA040A0, "ground" to 0xE0C068, "flying" to 0xA890F0, "psychic" to 0xF85888,
        "bug" to 0xA8B820, "rock" to 0xB8A038, "ghost" to 0x705898, "dragon" to 0x7038F8,
        "dark" to 0x705848, "steel" to 0xB8B8D0, "fairy" to 0xEE99AC)
    val defaults: List<TmDefinition> by lazy {
        checkNotNull(javaClass.getResourceAsStream("/data/wagyumon/tm_defaults.tsv")).bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.filter { it.isNotBlank() }.map { line ->
                val c = line.split('\t')
                TmDefinition(c[0].toInt(), c[1], c[2], c[3], c[4], c[5], c[6], c[7].toInt(), c[8])
            }.toList()
        }
    }
    val file get() = ConfigManager.configDir.resolve("technical_machines.json")
    var entries: List<TmDefinition> = emptyList(); private set
    var revision: String = ""; private set
    fun clear() { entries = emptyList(); revision = "" }
    private fun hash(bytes: ByteArray) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    fun validate(list: List<TmDefinition>) {
        require(list.size <= 512) { "기술머신은 최대 512개입니다." }
        require(list.map { it.number }.distinct().size == list.size) { "번호가 중복되었습니다." }
        list.forEach {
            require(it.number in 1..9999 && it.name.isNotBlank() && it.name.length <= 64) { "번호는 1~9999, 이름은 1~64자입니다." }
            require(it.move.matches(Regex("[a-z0-9]{1,64}")) && it.type in types) { "기술 ID 또는 타입이 올바르지 않습니다." }
            require(it.category in listOf("물리", "특수", "변화")) { "속성은 물리/특수/변화입니다." }
            require(it.power in listOf("-", "?") || (it.power.toIntOrNull() ?: -1) in 0..999) { "위력은 0~999 또는 - / ? 입니다." }
            require(it.accuracy == "-" || (it.accuracy.toIntOrNull() ?: -1) in 0..100) { "명중률은 0~100 또는 - 입니다." }
            require(it.pp in 1..99 && it.description.length <= 512) { "PP는 1~99, 설명은 512자 이하입니다." }
            require(!it.name.contains('§') && !it.description.contains('§')) { "서식 코드는 사용할 수 없습니다." }
        }
    }
    fun load() {
        Files.createDirectories(file.parent)
        if (!Files.exists(file)) write(gson.toJson(TmSettings(defaults)).toByteArray(Charsets.UTF_8))
        require(Files.size(file) <= 700000) { "설정 파일은 최대 700 KB입니다." }
        val bytes = Files.readAllBytes(file)
        val list = gson.fromJson(String(bytes, Charsets.UTF_8), TmSettings::class.java).machines
        validate(list)
        entries = list.sortedBy { it.number }; revision = hash(bytes)
    }
    fun save(original: Int, expected: String, definition: TmDefinition) {
        val before = Files.readAllBytes(file)
        require(expected == revision && hash(before) == expected) { "설정이 변경되었습니다. 불러오기 후 다시 편집하세요." }
        require(original == 0 || entries.any { it.number == original }) { "편집할 번호가 없습니다." }
        require(original == 0 || original == definition.number) { "기존 번호는 변경할 수 없습니다." }
        require(entries.none { it.number == definition.number && it.number != original }) { "이미 사용 중인 번호입니다." }
        val next = (entries.filterNot { it.number == original } + definition).sortedBy { it.number }
        validate(next)
        val bytes = gson.toJson(TmSettings(next)).toByteArray(Charsets.UTF_8)
        require(bytes.size <= 700000) { "설정 파일은 최대 700 KB입니다." }
        require(Files.readAllBytes(file).contentEquals(before)) { "설정 파일이 변경되었습니다." }
        Files.write(file.resolveSibling("technical_machines.json.bak"), before)
        write(bytes)
        entries = next; revision = hash(bytes)
    }
    private fun write(bytes: ByteArray) {
        val temp = Files.createTempFile(file.parent, "tm-", ".tmp")
        try {
            Files.write(temp, bytes)
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temp) }
    }
}
