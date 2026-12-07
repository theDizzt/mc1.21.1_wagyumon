package com.wagyumon.feature.nickname

import com.google.gson.GsonBuilder
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.storage.LevelResource
import java.nio.file.Files
import java.nio.file.Path
import java.text.Normalizer
import java.util.UUID
import java.security.SecureRandom
import com.wagyumon.core.data.UserDatabase

/** Server-thread cache of the DB's unique identities, including offline players. */
object NicknameRegistry {
    data class Entry(val owner: UUID, val name: String, val tag: Int) {
        fun display() = "$name#${tag.toString().padStart(4, '0')}"
    }
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val random = SecureRandom()
    private var path: Path? = null
    private var entries = emptyMap<UUID, Entry>()

    fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFC)
    fun valid(value: String): Boolean = value.toByteArray(Charsets.UTF_8).size in 1..32 &&
        value == value.trim() && value.matches(Regex("[\\p{L}\\p{N} _-]+"))

    fun load(server: MinecraftServer) {
        val destination = server.getWorldPath(LevelResource.ROOT).resolve("wagyumon/nicknames.json")
        if (path == destination) return
        Files.createDirectories(destination.parent)
        val loaded = if (!UserDatabase.migrated("nicknames_json_v1") && Files.exists(destination)) {
            require(Files.size(destination) <= 32 * 1024 * 1024) { "닉네임 파일 크기 초과" }
            Files.newBufferedReader(destination).use { gson.fromJson(it, Array<Entry>::class.java) }
                ?: error("닉네임 파일이 비어 있습니다.")
        } else emptyArray()
        require(loaded.all { it.tag in 1..9999 && (it.name.isEmpty() || valid(it.name) && normalize(it.name) == it.name) }) { "잘못된 닉네임 기록" }
        require(loaded.map { it.owner }.distinct().size == loaded.size) { "중복된 닉네임 소유자" }
        val named = loaded.filter { it.name.isNotEmpty() }
        require(named.map { it.name to it.tag }.distinct().size == named.size) { "중복된 닉네임과 태그" }
        if (!UserDatabase.migrated("nicknames_json_v1")) UserDatabase.transaction {
            loaded.forEach { UserDatabase.saveName(it.owner, it.name, it.tag) }
            UserDatabase.markMigrated("nicknames_json_v1")
        }
        entries = UserDatabase.names().associate { (owner, name, tag) -> owner to Entry(owner, name, tag) }
        path = destination // Failed loads never make an empty registry writable.
    }

    fun get(owner: UUID) = entries[owner]

    /** NPC는 정의 ID에서 만든 고정 UUID(v3)로 유저(v4)와 같은 닉네임#태그 공간을 쓴다. 이름이 바뀌어도 태그는 가능하면 유지. */
    fun npcOwner(kind: String, id: String): UUID = UUID.nameUUIDFromBytes("wagyumon:npc:$kind:$id".toByteArray(Charsets.UTF_8))
    fun reset() { path = null; entries = emptyMap() }

    fun assign(owner: UUID, raw: String): Entry {
        val name = normalize(raw)
        require(valid(name)) { "한글·문자·숫자·공백·_·- 사용 가능, 최대 32바이트이며 양끝 공백은 불가합니다." }
        val occupied = entries.values.filter { it.owner != owner && it.name == name }.map { it.tag }.toSet()
        val previous = entries[owner]?.tag
        val tag = if (previous != null && previous !in occupied) previous else {
            val available = (1..9999).filter { it !in occupied }
            require(available.isNotEmpty()) { "이 닉네임의 태그가 모두 사용 중입니다. 다른 닉네임을 선택하세요." }
            available[random.nextInt(available.size)]
        }
        val entry = Entry(owner, name, tag)
        if (entries[owner] != entry) commit(entries + (owner to entry))
        return entry
    }

    /** 관리자 편집: 닉네임과 태그를 그대로 지정한다. 같은 닉네임#태그를 다른 유저가 쓰고 있으면 거부. */
    fun set(owner: UUID, raw: String, tag: Int): Entry {
        val name = normalize(raw)
        require(valid(name)) { "한글·문자·숫자·공백·_·- 사용 가능, 최대 32바이트이며 양끝 공백은 불가합니다." }
        require(tag in 1..9999) { "태그는 1~9999 사이여야 합니다." }
        require(entries.values.none { it.owner != owner && it.name == name && it.tag == tag }) { "이미 다른 유저가 쓰는 닉네임#태그입니다." }
        val entry = Entry(owner, name, tag)
        if (entries[owner] != entry) commit(entries + (owner to entry))
        return entry
    }

    fun clear(owner: UUID) {
        val entry = entries[owner] ?: return
        commit(entries + (owner to entry.copy(name = ""))) // Preserve tag for the next name.
    }

    private fun commit(next: Map<UUID, Entry>) {
        checkNotNull(path) { "닉네임 저장소가 준비되지 않았습니다." }
        UserDatabase.transaction {
            next.values.filter { entries[it.owner] != it }.forEach { UserDatabase.saveName(it.owner, it.name, it.tag) }
        }
        entries = next
    }
}
