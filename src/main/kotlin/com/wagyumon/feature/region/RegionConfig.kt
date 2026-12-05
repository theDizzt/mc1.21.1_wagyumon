package com.wagyumon.feature.region

import com.google.gson.GsonBuilder
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.feature.music.MusicTrack
import com.wagyumon.feature.music.BattleMusicConfig
import net.minecraft.resources.ResourceLocation
import java.nio.file.Files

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
) {
    fun validate() {
        require(schemaVersion == 1) { "Unsupported regions.json schemaVersion: $schemaVersion" }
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
        }
    }
}

object RegionConfigFile {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    val path get() = ConfigManager.configDir.resolve("regions.json")
    val musicPath get() = ConfigManager.configDir.resolve("music.json")

    private data class MusicCatalog(
        val schemaVersion: Int = 1,
        val tracks: List<MusicTrack> = emptyList(),
        val battle: BattleMusicConfig = BattleMusicConfig(),
    )

    /** Validate everything before the caller replaces the active snapshot. Never rewrite user JSON. */
    fun read(): RegionConfig {
        Files.createDirectories(path.parent)
        for (destination in listOf(path, musicPath)) {
            if (!Files.exists(destination)) {
                val stream = checkNotNull(javaClass.getResourceAsStream("/data/wagyumon/defaults/${destination.fileName}"))
                stream.use { Files.copy(it, destination) }
            }
            require(Files.size(destination) <= 8 * 1024 * 1024) { "$destination exceeds 8 MiB" }
        }
        val catalog = Files.newBufferedReader(musicPath).use { gson.fromJson(it, MusicCatalog::class.java) }
        requireNotNull(catalog) { "music.json must contain an object" }
        require(catalog.schemaVersion == 1) { "Unsupported music.json schemaVersion" }
        val config = Files.newBufferedReader(path).use { gson.fromJson(it, RegionConfig::class.java) }
        requireNotNull(config) { "regions.json must contain an object" }
        return config.copy(tracks = catalog.tracks, battleMusic = catalog.battle).also(RegionConfig::validate)
    }
}
