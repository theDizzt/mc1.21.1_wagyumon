package com.wagyumon.core.data

import com.google.gson.GsonBuilder
import com.wagyumon.Wagyumon
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.storage.LevelResource

/**
 * 월드 폴더(world/wagyumon/players/<uuid>.json)에 플레이어 데이터를 저장한다.
 * 접속 중인 플레이어는 메모리에 캐시되고, 접속 종료/서버 종료/주기 저장 시 파일로 기록된다.
 */
object PlayerDataStore {
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val cache = ConcurrentHashMap<UUID, PlayerData>()
    private val dirty = ConcurrentHashMap.newKeySet<UUID>()
    private var dir: Path? = null

    fun attach(server: MinecraftServer) {
        dir = server.getWorldPath(LevelResource.ROOT).resolve(Wagyumon.MOD_ID).resolve("players").also {
            Files.createDirectories(it)
        }
    }

    fun detach() {
        saveAll()
        cache.clear()
        dirty.clear()
        dir = null
    }

    operator fun get(player: ServerPlayer): PlayerData = get(player.uuid).also {
        it.lastKnownName = player.gameProfile.name
    }

    /** 오프라인 플레이어도 조회 가능 (파일에서 읽어 캐시). */
    operator fun get(uuid: UUID): PlayerData = cache.computeIfAbsent(uuid) { load(it) }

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
        save(player.uuid)
        cache.remove(player.uuid)
    }

    fun saveAll() {
        dirty.toList().forEach(::save)
    }

    private fun file(uuid: UUID): Path? = dir?.resolve("$uuid.json")

    private fun load(uuid: UUID): PlayerData {
        val file = file(uuid)
        if (file != null && Files.exists(file)) {
            try {
                Files.newBufferedReader(file).use { reader ->
                    gson.fromJson(reader, PlayerData::class.java)?.let { return it.apply { this.uuid = uuid } }
                }
            } catch (e: Exception) {
                Wagyumon.LOGGER.error("플레이어 데이터를 읽지 못했습니다: {}", uuid, e)
            }
        }
        return PlayerData(uuid = uuid)
    }

    private fun save(uuid: UUID) {
        val data = cache[uuid] ?: return
        val file = file(uuid) ?: return
        try {
            // 임시 파일에 쓴 뒤 교체하여 저장 중 크래시로 인한 손상을 방지
            val tmp = file.resolveSibling("$uuid.json.tmp")
            Files.newBufferedWriter(tmp).use { gson.toJson(data, it) }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            dirty -= uuid
        } catch (e: Exception) {
            Wagyumon.LOGGER.error("플레이어 데이터를 저장하지 못했습니다: {}", uuid, e)
        }
    }
}
