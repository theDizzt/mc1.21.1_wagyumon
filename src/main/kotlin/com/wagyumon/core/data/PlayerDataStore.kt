package com.wagyumon.core.data

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.wagyumon.Wagyumon
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.storage.LevelResource

/**
 * 월드 폴더(world/wagyumon/players/<uuid>.json)에 플레이어 데이터를 저장한다.
 * 접속 중인 플레이어는 메모리에 캐시되고, 접속 종료/서버 종료/주기 저장 시 파일로 기록된다.
 *
 * 데이터 보호:
 *  - 저장: 임시 파일에 쓴 뒤 원자적으로 교체하고, 교체 직전 파일은 `<uuid>.json.bak` 으로 한 벌 남긴다.
 *  - 읽기 실패: 손상된 파일을 `<uuid>.corrupt-<시각>.json` 으로 옮겨 보존하고 `.bak` 으로 복구를 시도한다.
 *    `.bak` 도 실패할 때만 빈 데이터로 시작한다 (원본은 보존 파일로 남아 있으므로 덮어써도 잃지 않음).
 *  - 형식 변경: 파일의 `dataVersion` 을 보고 [migrate] 에서 단계별로 변환한 뒤 읽는다.
 *    현재 버전보다 새로운 파일(모드를 다운그레이드한 경우)은 덮어쓰지 않도록 저장을 막는다.
 */
object PlayerDataStore {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val cache = ConcurrentHashMap<UUID, PlayerData>()
    private val dirty = ConcurrentHashMap.newKeySet<UUID>()

    /** 덮어쓰면 안 되는 플레이어 (이 모드보다 새 버전이 저장한 파일). */
    private val readOnly = ConcurrentHashMap.newKeySet<UUID>()
    private val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    @Volatile
    private var dir: Path? = null

    fun attach(server: MinecraftServer) {
        attach(server.getWorldPath(LevelResource.ROOT).resolve(Wagyumon.MOD_ID).resolve("players"))
    }

    /** 저장 폴더를 직접 지정 (테스트용). */
    internal fun attach(directory: Path) {
        dir = Files.createDirectories(directory)
    }

    fun detach() {
        saveAll()
        if (dirty.isNotEmpty()) Wagyumon.LOGGER.error("저장하지 못한 플레이어 데이터가 있습니다: {}", dirty.toList())
        cache.clear()
        dirty.clear()
        readOnly.clear()
        dir = null
    }

    operator fun get(player: ServerPlayer): PlayerData = get(player.uuid).also {
        it.lastKnownName = player.gameProfile.name
    }

    /**
     * 오프라인 플레이어도 조회 가능 (파일에서 읽어 캐시).
     * 서버 시작 전(attach 전)에는 호출할 수 없다. 빈 데이터가 캐시됐다가 실제 파일을 덮어쓰는 것을 막기 위함.
     */
    operator fun get(uuid: UUID): PlayerData {
        val directory = checkNotNull(dir) { "PlayerDataStore 가 아직 서버에 연결되지 않았습니다 (SERVER_STARTED 이전 호출)" }
        return cache.computeIfAbsent(uuid) { load(directory, it) }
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

    fun saveAll() {
        dirty.toList().forEach(::save)
    }

    // ---------------------------------------------------------------- 읽기

    private fun load(directory: Path, uuid: UUID): PlayerData {
        val file = directory.resolve("$uuid.json")
        if (!Files.exists(file)) return PlayerData(uuid = uuid)

        try {
            return read(file, uuid)
        } catch (e: Exception) {
            val kept = quarantine(file)
            Wagyumon.LOGGER.error("플레이어 데이터가 손상되었습니다: {} (원본 보존: {})", uuid, kept?.fileName, e)
        }

        val backup = directory.resolve("$uuid.json.bak")
        if (Files.exists(backup)) {
            try {
                return read(backup, uuid).also {
                    markDirty(uuid) // 복구한 데이터를 바로 본 파일로 다시 기록
                    Wagyumon.LOGGER.warn("플레이어 데이터를 백업(.bak)에서 복구했습니다: {}", uuid)
                }
            } catch (e: Exception) {
                Wagyumon.LOGGER.error("플레이어 데이터 백업도 읽지 못했습니다: {}", uuid, e)
            }
        }
        Wagyumon.LOGGER.error("플레이어 데이터를 복구하지 못해 빈 데이터로 시작합니다: {}", uuid)
        return PlayerData(uuid = uuid)
    }

    private fun read(file: Path, uuid: UUID): PlayerData {
        val json = Files.newBufferedReader(file).use { JsonParser.parseReader(it) }
        require(json.isJsonObject) { "JSON 객체가 아닙니다" }
        val obj = json.asJsonObject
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
        stats.entries.removeIf { (it.value as Any?) == null }
        flags.entries.removeIf { (it.value as Any?) == null }
    }

    /** 손상된 파일을 덮어쓰지 않도록 옆으로 옮겨 보존한다. */
    private fun quarantine(file: Path): Path? = try {
        val target = file.resolveSibling(file.fileName.toString().removeSuffix(".json") + ".corrupt-${LocalDateTime.now().format(stamp)}.json")
        Files.move(file, target, StandardCopyOption.REPLACE_EXISTING)
        target
    } catch (e: Exception) {
        Wagyumon.LOGGER.error("손상된 플레이어 데이터를 옮기지 못했습니다: {}", file, e)
        null
    }

    // ---------------------------------------------------------------- 저장

    /** @return 저장했거나 저장할 필요가 없으면 true */
    private fun save(uuid: UUID): Boolean {
        val data = cache[uuid] ?: return true
        val directory = dir ?: return false
        if (uuid in readOnly) {
            dirty -= uuid
            return true
        }
        val file = directory.resolve("$uuid.json")
        val tmp = directory.resolve("$uuid.json.tmp")
        return try {
            data.dataVersion = PlayerData.CURRENT_VERSION
            // dirty 표시를 먼저 지워야, 쓰는 도중에 바뀐 값이 다음 저장에서 빠지지 않는다.
            dirty -= uuid
            Files.newBufferedWriter(tmp).use { gson.toJson(data, it) }
            if (Files.exists(file)) Files.copy(file, directory.resolve("$uuid.json.bak"), StandardCopyOption.REPLACE_EXISTING)
            replace(tmp, file)
            true
        } catch (e: Exception) {
            dirty += uuid
            Wagyumon.LOGGER.error("플레이어 데이터를 저장하지 못했습니다: {}", uuid, e)
            false
        }
    }

    private fun replace(source: Path, target: Path) {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
