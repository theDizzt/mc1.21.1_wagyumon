package com.wagyumon.feature.music

import net.minecraft.resources.ResourceLocation

/** Shared song metadata. file/sound is the whole song or loop segment; an intro is optional. */
data class MusicTrack(
    val id: String = "",
    val title: String = "",
    val gameTitle: String = "",
    val sound: String = "",
    val introSound: String = "",
    /** Basename under config/wagyumon/music. On the wire these are SHA-256 cache keys. */
    val file: String = "",
    val introFile: String = "",
    val volume: Float = 0.3f,
    val fadeTicks: Int = 10,
    val loop: Boolean = true,
    /** Seconds in file; end=0 and start=0 preserves whole-file looping. */
    val loopStartSeconds: Double = 0.0,
    val loopEndSeconds: Double = 0.0,
) {
    fun validate() {
        require(id.matches(Regex("[a-z0-9_./-]{1,64}"))) { "Invalid music id: $id" }
        require(title.length <= 256) { "Music title too long: $id" }
        require(gameTitle.length <= 256) { "Game title too long: $id" }
        require((file.isNotEmpty()) != (sound.isNotEmpty())) { "Specify exactly one of file or sound: $id" }
        require(sound.length <= 256 && (sound.isEmpty() || ResourceLocation.tryParse(sound) != null)) { "Invalid sound: $sound" }
        require(introSound.length <= 256 && (introSound.isEmpty() || ResourceLocation.tryParse(introSound) != null)) {
            "Invalid intro sound: $introSound"
        }
        require(volume.isFinite() && volume in 0f..1f) { "Music volume must be 0..1: $id" }
        require(fadeTicks in 0..200) { "fadeTicks must be 0..200: $id" }
        require(loopStartSeconds.isFinite() && loopEndSeconds.isFinite() && loopStartSeconds >= 0.0) {
            "Loop times must be finite, non-negative seconds: $id"
        }
        require((loopStartSeconds == 0.0 && loopEndSeconds == 0.0) || loopEndSeconds > loopStartSeconds) {
            "loopEndSeconds must be greater than loopStartSeconds (or both 0): $id"
        }
        require(loopEndSeconds == 0.0 || file.isNotEmpty()) { "Section loops require an OGG file: $id" }
        require(introFile.isEmpty() || introSound.isEmpty()) { "Specify only one intro source: $id" }
        for (name in listOf(file, introFile).filter(String::isNotEmpty)) {
            require(name.matches(Regex("[a-zA-Z0-9_-]{1,96}\\.ogg|[a-f0-9]{64}"))) { "Invalid music filename: $name" }
        }
    }
}
