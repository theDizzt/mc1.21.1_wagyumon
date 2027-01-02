package com.wagyumon.feature.clock

import com.google.gson.GsonBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.GameRules
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import java.util.IdentityHashMap

data class ClockConfig(val enabled: Boolean = true, val zone: String = "Asia/Seoul",
    val phaseMinutes: Int = 60, val protectPlants: Boolean = true, val hudScale: Float = 0.9f)

/** Dates follow the real calendar; only time-of-day cycles faster. Never advances gameTime. */
object ClockModule : WagyumonModule {
    override val id = "world_clock"
    private var config = ClockConfig()
    private var ready = false
    private val syncTimer = ClockSyncTimer()
    private var clockZone = ZoneId.of(config.zone)
    private data class Previous(val daylight: Boolean, val randomTicks: Int)
    private val previous = IdentityHashMap<GameRules, Previous>()
    @JvmStatic fun protectsPlants(): Boolean = ready && config.enabled && config.protectPlants && ModuleManager.isEnabled(this)

    override fun onInitialize() { WagyumonNetwork.s2c(ClockPayload.TYPE, ClockPayload.CODEC) }
    private fun load(): Boolean = try {
        val path = ConfigManager.configDir.resolve("clock.json")
        if (!Files.exists(path)) {
            Files.createDirectories(path.parent)
            Files.writeString(path, GsonBuilder().setPrettyPrinting().create().toJson(ClockConfig()) + "\n", java.nio.file.StandardOpenOption.CREATE_NEW)
        }
        require(Files.size(path) <= 16384)
        val next = GsonBuilder().create().fromJson(Files.readString(path), ClockConfig::class.java)
        val zone = ZoneId.of(next.zone)
        require(next.zone.length <= 64)
        require(next.phaseMinutes in 1..1440 && next.hudScale.isFinite() && next.hudScale in 0.5f..1.5f)
        Wagyumon.server?.let(::restore)
        clockZone = zone
        config = next; ready = true; true
    } catch (e: Exception) { Wagyumon.LOGGER.error("clock.json 오류: 기존 설정 유지", e); false }

    override fun onServerStarted(server: MinecraftServer) { if (load()) update(server, true) }
    override fun onReload() { if (load()) Wagyumon.server?.let { update(it, true) } }
    override fun onServerTick(server: MinecraftServer) { if (ready) update(server, false) }
    override fun onPlayerJoin(player: ServerPlayer) { WagyumonNetwork.send(player, packet()) }
    override fun onDisabled() {
        Wagyumon.server?.let { restore(it); WagyumonNetwork.broadcast(it, packet(false)) }
    }
    override fun onServerStopping(server: MinecraftServer) { restore(server); ready = false }

    /** Time zone for "real day" limits (clock.json zone, even when the clock HUD is off). */
    fun zone(): ZoneId = clockZone
    /** Current real calendar day (epoch day) in [zone]. */
    fun realDay(): Long = java.time.LocalDate.now(zone()).toEpochDay()
    /**
     * Index of the current day/night cycle ("one Minecraft day"). With the world clock running this follows the
     * real-time cycle (phaseMinutes day + phaseMinutes night); otherwise the overworld's dayTime / 24000.
     */
    fun gameDay(server: MinecraftServer): Long {
        if (ready && config.enabled && ModuleManager.isEnabled(this)) {
            val now = java.time.ZonedDateTime.now(zone())
            val cycle = config.phaseMinutes.toLong() * 120000L
            val perDay = (86_400_000L + cycle - 1) / cycle // cycles restart at local midnight (see ClockTime.dayTicks)
            return now.toLocalDate().toEpochDay() * perDay + now.toLocalTime().toNanoOfDay() / 1_000_000L / cycle
        }
        return server.overworld().dayTime / 24000L
    }

    private fun packet(enabled: Boolean = ready && config.enabled && ModuleManager.isEnabled(this)) =
        ClockPayload(enabled, System.currentTimeMillis(), config.zone, config.phaseMinutes, config.hudScale)

    private fun update(server: MinecraftServer, force: Boolean) {
        if (!config.enabled && !force) return
        val millis = System.currentTimeMillis()
        if (config.enabled) {
            val now = Instant.ofEpochMilli(millis).atZone(clockZone)
            val ticks = ClockTime.dayTicks(now.toLocalTime().toNanoOfDay() / 1_000_000L, config.phaseMinutes)
            for (level in server.allLevels) {
                val rules = level.gameRules
                previous.getOrPut(rules) { Previous(rules.getBoolean(GameRules.RULE_DAYLIGHT), rules.getInt(GameRules.RULE_RANDOMTICKING)) }
                if (rules.getBoolean(GameRules.RULE_DAYLIGHT)) rules.getRule(GameRules.RULE_DAYLIGHT).set(false, server)
                if (config.protectPlants && rules.getInt(GameRules.RULE_RANDOMTICKING) != 0) rules.getRule(GameRules.RULE_RANDOMTICKING).set(0, server)
                level.setDayTime(now.toLocalDate().toEpochDay() * 24000L + ticks)
            }
        }
        if (server.playerList.players.isNotEmpty() && syncTimer.due(millis, System.nanoTime(), force)) {
            WagyumonNetwork.broadcast(server, packet())
        }
    }
    private fun restore(server: MinecraftServer) {
        previous.forEach { (rules, old) ->
            rules.getRule(GameRules.RULE_DAYLIGHT).set(old.daylight, server)
            rules.getRule(GameRules.RULE_RANDOMTICKING).set(old.randomTicks, server)
        }
        previous.clear()
    }
}

object ClockTime {
    fun isNight(ticks: Long): Boolean = Math.floorMod(ticks, 24000L) >= 12000L

    fun dayTicks(localMillis: Long, phaseMinutes: Int): Long {
        val cycle = phaseMinutes.toLong() * 120000L
        return Math.floorMod(localMillis, cycle) * 24000L / cycle
    }
}
