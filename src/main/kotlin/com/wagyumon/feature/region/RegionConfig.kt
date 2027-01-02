package com.wagyumon.feature.region

import com.google.gson.GsonBuilder
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.feature.music.MusicTrack
import com.wagyumon.feature.music.BattleMusicConfig
import net.minecraft.resources.ResourceLocation
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import com.google.gson.JsonParser
import com.wagyumon.feature.townmap.TownMapConfig
import net.minecraft.world.phys.AABB

data class RegionConfig(
    val schemaVersion: Int = 1,
    /** Enable after disabling the legacy bgm datapack. */
    val enabled: Boolean = false,
    val checkIntervalTicks: Int = 5,
    val showTitles: Boolean = true,
    val showMusicInSubtitle: Boolean = true,
    /** 진입 연출 효과음. 모드가 있는 클라이언트의 HUD 연출에만 적용. */
    val titleSound: Boolean = true,
    val musicEnabled: Boolean = true,
    @Transient val tracks: List<MusicTrack> = emptyList(),
    @Transient val battleMusic: BattleMusicConfig = BattleMusicConfig(),
    val regions: List<RegionDefinition> = emptyList(),
    val townMap: TownMapConfig = TownMapConfig(),
) {
    fun validate() {
        townMap.validate()
        require(schemaVersion == 1) { "Unsupported region.json schemaVersion: $schemaVersion" }
        require(checkIntervalTicks in 1..100) { "checkIntervalTicks must be 1..100" }
        require(regions.size <= 4096 && tracks.size <= 1024) { "Too many regions or tracks" }
        tracks.forEach(MusicTrack::validate)
        require(tracks.all { track -> listOf(track.file, track.introFile).all { it.isEmpty() || it.endsWith(".ogg") } }) {
            "Configured audio files must use the .ogg extension"
        }
        require(tracks.map { it.id }.distinct().size == tracks.size) { "Duplicate music id" }
        require(regions.map { it.id }.distinct().size == regions.size) { "Duplicate region id" }
        val trackIds = tracks.map { it.id }.toSet()
        battleMusic.validate(trackIds)
        for (region in regions) {
            require(region.id.matches(Regex("[a-z0-9_./-]{1,64}"))) { "Invalid region id: ${region.id}" }
            require(region.name.isNotBlank() && region.name.length <= 256 && region.description.length <= 512) {
                "Invalid region name/description: ${region.id}"
            }
            require(ResourceLocation.tryParse(region.dimension) != null) { "Invalid dimension: ${region.id}" }
            require(RegionTitlePayload.parseColor(region.titleColor) != null) { "Invalid titleColor (#RRGGBB): ${region.id}" }
            require(region.music.isEmpty() || region.music in trackIds) { "Unknown music ${region.music}: ${region.id}" }
            require(region.shapes.size in 1..256) { "Region requires 1..256 shapes: ${region.id}" }
            region.shapes.forEach(RegionShape::validate)
            region.fly?.let { fly ->
                fly.validate()
                if (fly.enabled) require(region.acceptsLanding(fly.x, fly.y, fly.z,
                    AABB(fly.x, fly.y, fly.z, fly.x, fly.y, fly.z))) { "공중날기 좌표가 영역 밖입니다: ${region.id}" }
            }
        }
    }
}

object RegionConfigFile {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    val path get() = ConfigManager.configDir.resolve("region.json")
    val musicPath get() = ConfigManager.configDir.resolve("music.json")

    private data class MusicCatalog(
        val schemaVersion: Int = 1,
        val tracks: List<MusicTrack> = emptyList(),
        val battle: BattleMusicConfig = BattleMusicConfig(),
    )

    /** Validate before activation; migrate missing townMap once while preserving other JSON fields and legacy files. */
    fun read(): RegionConfig {
        Files.createDirectories(path.parent)
        for (destination in listOf(musicPath)) {
            if (!Files.exists(destination)) {
                val stream = checkNotNull(javaClass.getResourceAsStream("/data/wagyumon/defaults/${destination.fileName}"))
                stream.use { Files.copy(it, destination) }
            }
            require(Files.size(destination) <= 8 * 1024 * 1024) { "$destination exceeds 8 MiB" }
        }
        val catalog = Files.newBufferedReader(musicPath).use { gson.fromJson(it, MusicCatalog::class.java) }
        requireNotNull(catalog) { "music.json must contain an object" }
        require(catalog.schemaVersion == 1) { "Unsupported music.json schemaVersion" }
        val existing = Files.exists(path)
        val legacy = path.resolveSibling("regions.json")
        // An older server jar still writes regions.json; edits there are silently ignored once region.json exists.
        if (existing && Files.exists(legacy) && Files.getLastModifiedTime(legacy) > Files.getLastModifiedTime(path)) {
            com.wagyumon.Wagyumon.LOGGER.warn("regions.json이 region.json보다 최근에 수정되었습니다. 현재는 region.json만 읽습니다. 변경 내용을 region.json으로 옮기세요.")
        }
        val original = when {
            existing -> { require(Files.size(path) <= 8 * 1024 * 1024); Files.readAllBytes(path) }
            Files.exists(legacy) -> { require(Files.size(legacy) <= 8 * 1024 * 1024); Files.readAllBytes(legacy) }
            else -> checkNotNull(javaClass.getResourceAsStream("/data/wagyumon/defaults/regions.json")).use { it.readAllBytes() }
        }
        val json = JsonParser.parseString(String(original, Charsets.UTF_8)).asJsonObject
        val missingMap = !json.has("townMap")
        if (missingMap) {
            val oldMap = ConfigManager.configDir.resolve("townmap/map.json")
            val map = if (Files.exists(oldMap)) {
                require(Files.size(oldMap) <= 256 * 1024)
                Files.newBufferedReader(oldMap).use { gson.fromJson(it, TownMapConfig::class.java) }
            } else TownMapConfig()
            map.validate(); json.add("townMap", gson.toJsonTree(map))
        }
        val next = gson.fromJson(json, RegionConfig::class.java).copy(tracks = catalog.tracks, battleMusic = catalog.battle)
        next.validate()
        if (!existing || missingMap) {
            val bytes = gson.toJson(json).toByteArray(Charsets.UTF_8)
            require(bytes.size <= 8 * 1024 * 1024)
            val temp = Files.createTempFile(path.parent, "region-migrate-", ".tmp")
            try {
                Files.write(temp, bytes)
                if (existing) {
                    require(Files.readAllBytes(path).contentEquals(original)) { "region.json이 변경되었습니다." }
                    Files.write(path.resolveSibling("region.json.bak"), original)
                } else require(!Files.exists(path)) { "region.json이 다른 작업에서 생성되었습니다. 다시 불러오세요." }
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally { Files.deleteIfExists(temp) }
        }
        val ids = catalog.tracks.mapTo(mutableSetOf()) { it.id }
        return next.copy(regions = next.regions.map { region ->
            val preset = region.facilityTrack() ?: return@map region
            // Keep the registration form's explicit "주변 음악 유지" option for custom centers.
            val music = if (region.music.isBlank() && !region.isCenter() && preset in ids) preset else region.music
            region.copy(priority = 1_000_000, music = music)
        })
    }
}
