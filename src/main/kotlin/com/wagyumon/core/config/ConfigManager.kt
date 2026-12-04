package com.wagyumon.core.config

import com.google.gson.GsonBuilder
import com.wagyumon.Wagyumon
import java.nio.file.Files
import java.nio.file.Path
import net.fabricmc.loader.api.FabricLoader

object ConfigManager {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    val configDir: Path = FabricLoader.getInstance().configDir.resolve(Wagyumon.MOD_ID)
    private val configFile: Path = configDir.resolve("config.json")

    @Volatile
    var config: WagyumonConfig = WagyumonConfig()
        private set

    /** 설정 파일을 읽는다. 파일이 없거나 손상된 경우 기본값으로 생성/유지한다. */
    fun load() {
        Files.createDirectories(configDir)
        config = if (Files.exists(configFile)) {
            try {
                Files.newBufferedReader(configFile).use { gson.fromJson(it, WagyumonConfig::class.java) } ?: WagyumonConfig()
            } catch (e: Exception) {
                Wagyumon.LOGGER.error("config.json 을 읽지 못했습니다. 기존 설정을 유지합니다.", e)
                return
            }
        } else {
            WagyumonConfig()
        }
        save()
    }

    fun save() {
        Files.createDirectories(configDir)
        Files.newBufferedWriter(configFile).use { gson.toJson(config, it) }
    }

    /** 모듈 활성화 여부. 설정에 없으면 기본값을 기록한다. */
    fun isModuleEnabled(id: String, default: Boolean): Boolean =
        config.modules.getOrPut(id) { default }
}
