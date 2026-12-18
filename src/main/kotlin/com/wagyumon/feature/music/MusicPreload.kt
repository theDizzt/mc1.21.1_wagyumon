package com.wagyumon.feature.music

import com.google.gson.GsonBuilder
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.nio.file.Files

data class MusicPreload(
    val enabled: Boolean = true,
    val preloadAll: Boolean = true,
    val prioritizeNearbyRegions: Boolean = true,
    val downloadSpeedKiB: Int = 1024,
    val globalDownloadSpeedKiB: Int = 8192,
    val cacheSizeMiB: Int = 512,
    val showProgress: Boolean = true,
) {
    val playerBytesPerTick get() = downloadSpeedKiB * 1024 / 20
    val globalBytesPerTick get() = globalDownloadSpeedKiB * 1024 / 20

    fun validate() {
        require(downloadSpeedKiB in 20..8192 && globalDownloadSpeedKiB in 20..65536)
        require(cacheSizeMiB in 32..4096)
    }

    companion object {
        fun load(): MusicPreload {
            val path = ConfigManager.configDir.resolve("music_preload.json")
            val gson = GsonBuilder().setPrettyPrinting().create()
            if (!Files.exists(path)) Files.writeString(path, gson.toJson(MusicPreload()))
            return gson.fromJson(Files.readString(path), MusicPreload::class.java).also { it.validate() }
        }
    }
}

/** Reserve room in priority order. Bundled music is outside the writable disk budget. */
fun preloadPlan(files: Map<String, Int>, budget: Long, bundled: Set<String>): Map<String, Int> {
    var left = budget
    return files.filter { (hash, bytes) ->
        when {
            hash in bundled -> true
            bytes > left -> false
            else -> { left -= bytes; true }
        }
    }
}

/** Ordered, deduplicated content hashes. Never transmit local paths. */
data class AudioCatalog(val files: Map<String, Int>, val budget: Int, val show: Boolean, val action: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<AudioCatalog>("audio_catalog")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, AudioCatalog> {
            override fun decode(buf: RegistryFriendlyByteBuf): AudioCatalog {
                val budget = buf.readVarInt().also { require(it in 32..4096) }
                val show = buf.readBoolean()
                val action = buf.readUtf(12)
                val count = buf.readVarInt().also { require(it in 0..2048) }
                val files = linkedMapOf<String, Int>()
                repeat(count) {
                    val key = buf.readUtf(64)
                    val size = buf.readVarInt()
                    require(isAudioHash(key) && size in 4..MAX_AUDIO_BYTES && files.put(key, size) == null)
                }
                return AudioCatalog(files, budget, show, action)
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: AudioCatalog) {
                buf.writeVarInt(value.budget).writeBoolean(value.show).writeUtf(value.action, 12)
                buf.writeVarInt(value.files.size)
                value.files.forEach { (hash, size) -> buf.writeUtf(hash, 64).writeVarInt(size) }
            }
        }
    }
}
