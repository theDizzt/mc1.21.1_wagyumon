package com.wagyumon.feature.gatedisplay

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.wagyumon.Wagyumon
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.feature.region.RegionModule
import com.wagyumon.feature.weather.RegionWeatherModule
import com.wagyumon.feature.weather.WeatherType
import net.minecraft.server.MinecraftServer
import java.nio.file.Files

/**
 * Information slides for gate displays: road (the region at the display), weather there, a rotating tip and a rotating
 * information-security notice. Every 5 seconds the server rebuilds the slides of loaded displays that have them on and
 * sends a block update only when they changed; the client cycles through them (GateDisplayRenderer).
 * Tips and notices come from `config/wagyumon/gate_display_messages.json` (copied from the defaults on first start).
 */
object GateDisplayInfoModule : WagyumonModule {
    override val id = "gate_display_info"

    data class Messages(val tips: List<String> = emptyList(), val security: List<String> = emptyList())

    private const val REFRESH_TICKS = 100
    /** A new tip / notice every minute. */
    private const val ROTATE_TICKS = 20 * 60
    @Volatile private var messages = Messages()
    private val path get() = ConfigManager.configDir.resolve("gate_display_messages.json")

    override fun onServerStarted(server: MinecraftServer) { load(); refreshAll(server) }
    override fun onReload() { load(); Wagyumon.server?.let(::refreshAll) }
    override fun onDisabled() { GateDisplayEntity.serverLoaded().forEach { it.setLive("") } }

    override fun onServerTick(server: MinecraftServer) {
        if (server.tickCount % REFRESH_TICKS == 0) refreshAll(server)
    }

    private fun load() {
        messages = try {
            Files.createDirectories(path.parent)
            if (!Files.exists(path)) {
                javaClass.getResourceAsStream("/data/wagyumon/defaults/gate_display_messages.json")?.use { Files.copy(it, path) }
            }
            require(Files.size(path) <= 256 * 1024) { "$path exceeds 256 KiB" }
            val root = Files.newBufferedReader(path).use { JsonParser.parseReader(it) }
            val parsed = Gson().fromJson(root, Messages::class.java) ?: Messages()
            fun clean(list: List<String>?) = list.orEmpty().map { GateDisplayEntity.clean(it.replace("\n", " ")).trim() }.filter { it.isNotEmpty() }
            Messages(clean(parsed.tips), clean(parsed.security))
        } catch (e: Exception) {
            Wagyumon.LOGGER.error("gate_display_messages.json 로드 실패: 기존 문구 유지", e)
            messages
        }
    }

    private fun refreshAll(server: MinecraftServer) {
        val tick = server.tickCount
        GateDisplayEntity.serverLoaded().forEach { display ->
            if (display.isRemoved) return@forEach
            display.setLive(if (display.info().isEmpty()) "" else slides(display, tick).joinToString(GateDisplayEntity.SLIDE_SEPARATOR))
        }
    }

    /** Refreshes one display right after its settings were saved. */
    fun refresh(display: GateDisplayEntity) {
        val server = Wagyumon.server ?: return
        display.setLive(if (display.info().isEmpty()) "" else slides(display, server.tickCount).joinToString(GateDisplayEntity.SLIDE_SEPARATOR))
    }

    private fun slides(display: GateDisplayEntity, tick: Int): List<String> {
        val level = display.getLevel() ?: return emptyList()
        val pos = display.blockPos
        val dimension = level.dimension().location().toString()
        val x = pos.x + 0.5; val y = pos.y + 0.5; val z = pos.z + 0.5
        val region = RegionModule.regionsAt(dimension, x, y, z).firstOrNull { it.name.isNotBlank() }
        val out = ArrayList<String>(4)
        val step = tick / ROTATE_TICKS
        if (display.showsInfo("road")) {
            if (region != null) out += "▶ 현재 구간: ${region.name}" + region.description.takeIf { it.isNotBlank() }?.let { " · ${it.replace("\n", " ")}" }.orEmpty()
            else out += "▶ 도로 안내: 안전 운행하세요"
        }
        if (display.showsInfo("weather")) {
            val weather = RegionWeatherModule.weatherAt(dimension, x, y, z) ?: when {
                level.isThundering -> WeatherType.THUNDER
                level.isRaining -> WeatherType.RAIN
                else -> WeatherType.CLEAR
            }
            val where = region?.name ?: "이 지역"
            out += "날씨 정보 · $where ${weather.label}" + advice(weather)
        }
        if (display.showsInfo("tip")) messages.tips.takeIf { it.isNotEmpty() }?.let { out += "TIP · " + it[step % it.size] }
        if (display.showsInfo("security")) messages.security.takeIf { it.isNotEmpty() }?.let { out += "정보보안 · " + it[step % it.size] }
        return out.map { GateDisplayEntity.clean(it) }
    }

    private fun advice(weather: WeatherType) = when (weather) {
        WeatherType.CLEAR -> " · 쾌청한 날씨입니다"
        WeatherType.RAIN -> " · 빗길 미끄럼 주의"
        WeatherType.THUNDER -> " · 낙뢰 주의, 외출 자제"
        WeatherType.SNOW -> " · 눈길 미끄럼 주의"
        WeatherType.SANDSTORM -> " · 모래바람, 시야 확보 주의"
        WeatherType.HEAT -> " · 열기, 물·얼음 기술 위력 감소"
        WeatherType.ASH -> " · 화산재, 매 턴 피해 주의"
        WeatherType.FOG -> " · 안개, 저속 운행"
    }
}
