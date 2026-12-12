package com.wagyumon.core.data

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.wagyumon.Wagyumon
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.storage.LevelResource

/** 월드별 players.db 저장소. 기존 JSON은 원본을 보존하여 한 번만 이전한다. */
object PlayerDataStore {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val cache = ConcurrentHashMap<UUID, PlayerData>()
    private val dirty = ConcurrentHashMap.newKeySet<UUID>()

    /** 덮어쓰면 안 되는 플레이어 (이 모드보다 새 버전이 저장한 파일). */
    private val readOnly = ConcurrentHashMap.newKeySet<UUID>()

    @Volatile
    private var dir: Path? = null

    fun attach(server: MinecraftServer) {
        attach(server.getWorldPath(LevelResource.ROOT).resolve(Wagyumon.MOD_ID).resolve("players"))
    }

    /** 저장 폴더를 직접 지정 (테스트용). */
    internal fun attach(directory: Path) {
        Files.createDirectories(directory)
        UserDatabase.open(directory.resolveSibling("players.db"))
        try {
            if (!UserDatabase.migrated("players_json_v1")) UserDatabase.transaction {
                Files.list(directory).use { files -> files.filter { it.fileName.toString().endsWith(".json") || it.fileName.toString().endsWith(".json.bak") }
                    .map { it.fileName.toString().removeSuffix(".bak").removeSuffix(".json") }.distinct().forEach { name ->
                    val uuid = runCatching { UUID.fromString(name) }.getOrNull()
                    if (uuid != null && UserDatabase.player(uuid) == null) {
                        val file = directory.resolve("$uuid.json")
                        val source = try { read(file, uuid); file } catch (e: Exception) {
                            val backup = file.resolveSibling("${file.fileName}.bak")
                            read(backup, uuid) // Fail migration instead of replacing unrecoverable data with zeros.
                            backup
                        }
                        UserDatabase.savePlayer(uuid, Files.readString(source))
                    }
                } }
                UserDatabase.markMigrated("players_json_v1")
            }
            dir = directory
        } catch (e: Exception) { UserDatabase.close(); throw e }
    }

    fun detach() {
        saveAll()
        if (dirty.isNotEmpty()) Wagyumon.LOGGER.error("저장하지 못한 플레이어 데이터가 있습니다: {}", dirty.toList())
        cache.clear()
        dirty.clear()
        readOnly.clear()
        dir = null
        UserDatabase.close()
    }

    operator fun get(player: ServerPlayer): PlayerData = get(player.uuid).also {
        it.lastKnownName = player.gameProfile.name
    }

    /**
     * 오프라인 플레이어도 조회 가능 (DB에서 읽어 캐시).
     * 서버 시작 전(attach 전)에는 호출할 수 없다. 빈 데이터가 캐시됐다가 실제 파일을 덮어쓰는 것을 막기 위함.
     */
    operator fun get(uuid: UUID): PlayerData {
        checkNotNull(dir) { "PlayerDataStore 가 아직 서버에 연결되지 않았습니다 (SERVER_STARTED 이전 호출)" }
        return cache.computeIfAbsent(uuid) { load(it) }
    }

    /** 데이터를 수정하고 저장 대상으로 표시한다. */
    inline fun edit(player: ServerPlayer, block: (PlayerData) -> Unit) {
        val data = get(player)
        block(data)
        markDirty(player.uuid)
    }

    fun markDirty(uuid: UUID) {
        dirty += uuid
    }

    fun onJoin(player: ServerPlayer) {
        edit(player) { it.lastSeen = System.currentTimeMillis() }
    }

    fun onLeave(player: ServerPlayer) {
        edit(player) { it.lastSeen = System.currentTimeMillis() }
        // 저장에 실패하면 캐시에 남겨 두고 주기 저장/서버 종료 때 다시 시도한다.
        if (save(player.uuid)) {
            cache.remove(player.uuid)
            readOnly.remove(player.uuid)
        }
    }

    fun isReadOnly(uuid: UUID): Boolean = uuid in readOnly

    /** 저장된 기록이 있거나 지금 불러와 있는 플레이어인가 (없는 UUID 로 빈 기록을 만들지 않기 위함). */
    fun exists(uuid: UUID): Boolean = cache.containsKey(uuid) || UserDatabase.player(uuid) != null

    /**
     * 즉시 저장한다. [evict] 면 저장에 성공했을 때 캐시에서 내린다 (오프라인 플레이어를 열람·편집한 뒤).
     * @return 저장했거나 저장할 필요가 없으면 true
     */
    fun flush(uuid: UUID, evict: Boolean): Boolean {
        val saved = save(uuid)
        if (saved && evict) {
            cache.remove(uuid)
            readOnly.remove(uuid)
        }
        return saved
    }

    /**
     * Saves every changed player. Play-time stats mark everyone online as changed each second, so this is
     * usually the whole player list: one transaction makes it a single disk sync instead of one per player
     * (synchronous=FULL), which was a lag spike on every autosave with many players online.
     */
    fun saveAll() {
        val ids = dirty.toList()
        if (ids.size <= 1 || !UserDatabase.idle()) { ids.forEach(::save); return }
        try {
            UserDatabase.transaction { ids.forEach(::save) }
        } catch (e: Exception) {
            // Nothing of the batch was written: mark it changed again for the next attempt.
            ids.filter { cache.containsKey(it) && it !in readOnly }.forEach { dirty += it }
            Wagyumon.LOGGER.error("플레이어 데이터 일괄 저장 실패 ({}명), 다음 저장 때 다시 시도합니다.", ids.size, e)
        }
    }

    // ---------------------------------------------------------------- 읽기

    private fun load(uuid: UUID): PlayerData {
        val stored = UserDatabase.player(uuid) ?: return PlayerData(uuid = uuid)
        return decode(JsonParser.parseString(stored).asJsonObject, uuid)
    }

    private fun read(file: Path, uuid: UUID): PlayerData {
        val json = Files.newBufferedReader(file).use { JsonParser.parseReader(it) }
        require(json.isJsonObject) { "JSON 객체가 아닙니다" }
        val obj = json.asJsonObject
        return decode(obj, uuid)
    }

    private fun decode(obj: JsonObject, uuid: UUID): PlayerData {
        val version = obj.get("dataVersion")?.asInt ?: 0
        if (version > PlayerData.CURRENT_VERSION) {
            readOnly += uuid
            Wagyumon.LOGGER.error(
                "플레이어 데이터가 더 새로운 모드 버전(형식 {})으로 저장되어 있어 이 서버에서는 저장하지 않습니다: {}",
                version, uuid,
            )
        } else {
            migrate(obj, version)
        }
        val data = requireNotNull(gson.fromJson(obj, PlayerData::class.java)) { "빈 데이터" }
        return data.normalized(uuid)
    }

    /**
     * 저장 형식 변환. 형식을 바꿀 때 PlayerData.CURRENT_VERSION 을 올리고 여기에 단계를 추가한다.
     * 예: `if (from < 2) { obj.add("badges", obj.remove("badgeList")) }`
     */
    private fun migrate(obj: JsonObject, from: Int) {
        if (from < 1) {
            // 0 → 1: dataVersion 필드 도입 (구조 변경 없음)
        }
        obj.addProperty("dataVersion", PlayerData.CURRENT_VERSION)
    }

    /**
     * JSON 의 null 이나 누락된 값을 Kotlin 의 non-null 기본값으로 채운다 (Gson 은 null 검사를 하지 않음).
     * 타입상 non-null 이라 `x ?: y`, `x == null` 은 컴파일러가 지워 버리므로 Any? 로 바꿔서 검사한다.
     */
    private fun PlayerData.normalized(uuid: UUID): PlayerData = apply {
        this.uuid = uuid
        if ((lastKnownName as Any?) == null) lastKnownName = ""
        if ((stats as Any?) == null) stats = linkedMapOf()
        if ((flags as Any?) == null) flags = linkedMapOf()
        if ((dialogueLog as Any?) == null) dialogueLog = mutableListOf()
        dialogueLog.removeIf { (it as Any?) == null || (it.lines as Any?) == null }
        stats.entries.removeIf { (it.value as Any?) == null }
        flags.entries.removeIf { (it.value as Any?) == null }
    }

    // ---------------------------------------------------------------- 저장

    /** @return 저장했거나 저장할 필요가 없으면 true */
    private fun save(uuid: UUID): Boolean {
        val data = cache[uuid] ?: return true
        if (dir == null) return false
        if (uuid in readOnly) {
            dirty -= uuid
            return true
        }
        return try {
            data.dataVersion = PlayerData.CURRENT_VERSION
            // dirty 표시를 먼저 지워야, 쓰는 도중에 바뀐 값이 다음 저장에서 빠지지 않는다.
            dirty -= uuid
            UserDatabase.savePlayer(uuid, gson.toJson(data))
            true
        } catch (e: Exception) {
            dirty += uuid
            Wagyumon.LOGGER.error("플레이어 데이터를 저장하지 못했습니다: {}", uuid, e)
            false
        }
    }


}
