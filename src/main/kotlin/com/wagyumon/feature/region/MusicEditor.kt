package com.wagyumon.feature.region

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.wagyumon.Wagyumon
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.music.MusicPayload
import com.wagyumon.feature.music.ServerAudioLibrary
import net.minecraft.server.level.ServerPlayer
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * 관리자용 음악 편집기 (서버 쪽). `/wagyumon music edit` 로 연다.
 *
 * 저장하면 music.json (곡 목록·배틀 음악) 과 region.json 의 각 지역 "music" 칸만 고쳐 쓰고 바로 다시 불러온다.
 * region.json 의 다른 칸(모양, 우선순위, properties 등)은 건드리지 않는다. 쓰기 전에 .bak 으로 백업하고,
 * 다시 불러오기에 실패하면 백업으로 되돌린다.
 */
object MusicEditor {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val FILE_NAME = Regex("[a-zA-Z0-9_-]{1,96}\\.ogg")

    fun register() {
        WagyumonNetwork.s2c(MusicEditorDataPayload.TYPE, MusicEditorDataPayload.CODEC)
        WagyumonNetwork.c2s(MusicEditorSavePayload.TYPE, MusicEditorSavePayload.CODEC) { payload, admin ->
            if (!isAdmin(admin)) return@c2s
            save(admin, payload)
        }
        WagyumonNetwork.c2s(MusicEditorPreviewPayload.TYPE, MusicEditorPreviewPayload.CODEC) { payload, admin ->
            if (!isAdmin(admin)) return@c2s
            preview(admin, payload.track)
        }
    }

    private fun isAdmin(player: ServerPlayer): Boolean {
        if (Permissions.isAdmin(player.createCommandSourceStack())) return true
        Wagyumon.LOGGER.warn("[음악 편집] 권한 없는 요청을 무시했습니다: {}", player.gameProfile.name)
        return false
    }

    /** 편집 화면을 연다 (또는 열린 화면을 새로 고친다). 클라이언트에 Wagyumon 이 없으면 false. */
    fun open(admin: ServerPlayer, message: String = "", success: Boolean = true): Boolean {
        val config = try {
            RegionConfigFile.read()
        } catch (e: Exception) {
            return WagyumonNetwork.send(admin, MusicEditorDataPayload(emptyList(), com.wagyumon.feature.music.BattleMusicConfig(), emptyList(),
                emptyList(), emptyList(), false, "music.json / region.json 을 읽지 못했습니다: ${e.message}", false))
        }
        val (good, bad) = audioFiles()
        return WagyumonNetwork.send(admin, MusicEditorDataPayload(
            tracks = config.tracks,
            battle = config.battleMusic,
            regions = config.regions.map { RegionMusic(it.id, it.name, it.music) },
            files = good,
            badFiles = bad,
            enabled = config.enabled && config.musicEnabled,
            message = message.ifEmpty { "음악 설정을 불러왔습니다." },
            success = success,
        ))
    }

    private fun audioFiles(): Pair<List<String>, List<String>> {
        val dir = ConfigManager.configDir.resolve("music")
        if (!Files.isDirectory(dir)) return emptyList<String>() to emptyList()
        val names = Files.list(dir).use { stream ->
            stream.filter { Files.isRegularFile(it) && it.fileName.toString().lowercase().endsWith(".ogg") }
                .map { it.fileName.toString() }.sorted().toList()
        }
        return names.partition { it.matches(FILE_NAME) }
    }

    private fun save(admin: ServerPlayer, payload: MusicEditorSavePayload) {
        val current = try {
            RegionConfigFile.read()
        } catch (e: Exception) {
            open(admin, "지금 설정 파일을 읽을 수 없어 저장하지 않았습니다: ${e.message}", false)
            return
        }
        val unknownRegions = payload.regionMusic.keys - current.regions.map { it.id }.toSet()
        if (unknownRegions.isNotEmpty()) {
            open(admin, "없는 지역이 있습니다: ${unknownRegions.joinToString()} (다른 곳에서 region.json 이 바뀌었을 수 있습니다)", false)
            return
        }

        // 저장 전에 전부 검사한다.
        val next = current.copy(
            tracks = payload.tracks,
            battleMusic = payload.battle,
            regions = current.regions.map { region -> payload.regionMusic[region.id]?.let { region.copy(music = it) } ?: region },
        )
        val problems = ArrayList<String>()
        try {
            next.validate()
        } catch (e: Exception) {
            problems += e.message ?: e.toString()
        }
        val available = audioFiles().first.toSet()
        payload.tracks.flatMap { t -> listOf(t.file, t.introFile).filter(String::isNotEmpty).map { t.id to it } }
            .filter { (_, file) -> file !in available }
            .forEach { (id, file) -> problems += "$id: 음원 파일이 없습니다 ($file)" }
        if (problems.isNotEmpty()) {
            // 실패 응답이면 클라이언트는 입력 중인 값을 그대로 둔다.
            open(admin, "저장하지 않았습니다: " + problems.take(4).joinToString(" / "), false)
            return
        }

        val musicPath = RegionConfigFile.musicPath
        val regionsPath = RegionConfigFile.path
        try {
            backup(musicPath)
            backup(regionsPath)
            val music = readObject(musicPath)
            music.add("tracks", gson.toJsonTree(payload.tracks))
            music.add("battle", gson.toJsonTree(payload.battle))
            write(musicPath, music)

            val regions = readObject(regionsPath)
            regions.getAsJsonArray("regions")?.forEach { element ->
                val obj = element.asJsonObject
                val id = obj.get("id")?.asString ?: return@forEach
                payload.regionMusic[id]?.let { obj.addProperty("music", it) }
            }
            write(regionsPath, regions)
        } catch (e: Exception) {
            Wagyumon.LOGGER.error("[음악 편집] 저장 실패", e)
            restore(musicPath)
            restore(regionsPath)
            open(admin, "파일을 쓰지 못했습니다: ${e.message}", false)
            return
        }

        if (!RegionModule.reloadDefinitions()) {
            restore(musicPath)
            restore(regionsPath)
            RegionModule.reloadDefinitions()
            open(admin, "저장한 설정을 불러오지 못해 이전 설정으로 되돌렸습니다. 서버 로그를 확인하세요.", false)
            return
        }
        Wagyumon.LOGGER.info("[음악 편집] {} 이(가) 음악 설정을 저장했습니다: {}", admin.gameProfile.name, describe(current, next))
        open(admin, "저장하고 다시 불러왔습니다. 모든 플레이어에게 바로 적용됩니다.", true)
    }

    private fun preview(admin: ServerPlayer, id: String) {
        if (id.isEmpty()) {
            WagyumonNetwork.send(admin, MusicPayload("preview", null))
            return
        }
        if (id.startsWith(":")) {
            val name = id.drop(1)
            if (FILE_NAME.matches(name)) ServerAudioLibrary.waveform(admin, name)
            else WagyumonNetwork.send(admin, MusicPayload("wave", null))
            return
        }
        val track = RegionModule.track(id)
        if (track == null || !ServerAudioLibrary.send(admin, "preview", track)) {
            open(admin, "미리듣기 실패: 저장된 곡이 아니거나, 음악 시스템이 꺼져 있거나, 음원 파일이 없습니다.", false)
        }
    }

    private fun readObject(path: Path): JsonObject =
        Files.newBufferedReader(path).use { JsonParser.parseReader(it).asJsonObject }

    private fun write(path: Path, json: JsonObject) {
        val tmp = path.resolveSibling(path.fileName.toString() + ".tmp")
        Files.newBufferedWriter(tmp).use { gson.toJson(json, it) }
        Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun backup(path: Path) {
        if (Files.exists(path)) Files.copy(path, path.resolveSibling(path.fileName.toString() + ".bak"), StandardCopyOption.REPLACE_EXISTING)
    }

    private fun restore(path: Path) {
        val bak = path.resolveSibling(path.fileName.toString() + ".bak")
        if (Files.exists(bak)) runCatching { Files.copy(bak, path, StandardCopyOption.REPLACE_EXISTING) }
    }

    private fun describe(before: RegionConfig, after: RegionConfig): String {
        val parts = ArrayList<String>()
        val oldTracks = before.tracks.associateBy { it.id }
        val newTracks = after.tracks.associateBy { it.id }
        (newTracks.keys - oldTracks.keys).takeIf { it.isNotEmpty() }?.let { parts += "곡 추가 $it" }
        (oldTracks.keys - newTracks.keys).takeIf { it.isNotEmpty() }?.let { parts += "곡 삭제 $it" }
        newTracks.filter { (id, t) -> oldTracks[id]?.let { it != t } ?: false }.keys.takeIf { it.isNotEmpty() }?.let { parts += "곡 수정 $it" }
        if (before.battleMusic != after.battleMusic) parts += "배틀 ${before.battleMusic} → ${after.battleMusic}"
        val oldMusic = before.regions.associate { it.id to it.music }
        after.regions.filter { oldMusic[it.id] != it.music }.forEach { parts += "${it.id}: ${oldMusic[it.id]} → ${it.music}" }
        return parts.ifEmpty { listOf("변경 없음") }.joinToString(", ")
    }
}
