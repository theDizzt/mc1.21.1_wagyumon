package com.wagyumon

import com.wagyumon.compat.cobblemon.CobblemonHooks
import com.wagyumon.core.command.WagyumonCommands
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.data.PlayerDataStore
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.network.VersionHandshake
import com.wagyumon.feature.announcer.AnnouncerModule
import com.wagyumon.feature.stats.StatsModule
import com.wagyumon.feature.safety.NoDrowningModule
import com.wagyumon.feature.region.RegionModule
import com.wagyumon.feature.spawn.RegionSpawnModule
import com.wagyumon.feature.weather.RegionWeatherModule
import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import org.slf4j.Logger
import org.slf4j.LoggerFactory

object Wagyumon : ModInitializer {
    const val MOD_ID = "wagyumon"
    val LOGGER: Logger = LoggerFactory.getLogger(MOD_ID)

    /** 자동 저장 주기 (틱). 5분 */
    private const val AUTOSAVE_INTERVAL = 20 * 60 * 5

    /** 현재 실행 중인 서버 (서버 시작 전/종료 후에는 null) */
    var server: MinecraftServer? = null
        private set

    override fun onInitialize() {
        HerbCrops.register()
        com.wagyumon.feature.spawn.BottleCaps.register()
        ConfigManager.load()
        com.wagyumon.feature.polesign.PoleSigns.register()
        com.wagyumon.feature.gatedisplay.GateDisplays.register()
        com.wagyumon.feature.station.StationSigns.register()
        com.wagyumon.feature.turnstile.Turnstiles.register()
        com.wagyumon.feature.water.TerrainBlocks.register()
        com.wagyumon.feature.furniture.Cushions.register()
        com.wagyumon.feature.furniture.RopeBridge.register()
        com.wagyumon.feature.furniture.GardenLights.register()
        com.wagyumon.feature.clock.CoveredGrass.register()
        com.wagyumon.feature.furniture.CafeDrinks.register()
        com.wagyumon.feature.townmap.FlightSpotBlocks.register()
        com.wagyumon.feature.water.WaterEffects.register()
        com.wagyumon.feature.statue.Statues.register()
        com.wagyumon.feature.editor.EditorTools.register()
        com.wagyumon.feature.tm.TechnicalMachines.register()
        com.wagyumon.feature.badges.Badges.register()
        com.wagyumon.feature.economy.Money.register()

        // ── 기능 모듈 등록 ── 새 모듈은 여기에 추가
        ModuleManager.register(
            AnnouncerModule,
            StatsModule,
            com.wagyumon.feature.clock.ClockModule,
            com.wagyumon.feature.nickname.NicknameModule,
            com.wagyumon.feature.trainer.TrainerModule,
            com.wagyumon.feature.shop.ShopModule,
            com.wagyumon.feature.tower.TowerModule,
            com.wagyumon.feature.polesign.PoleImageLibrary,
            com.wagyumon.feature.signboard.SignBoardLibrary,
            NoDrowningModule,
            RegionModule,
            com.wagyumon.feature.townmap.TownMapModule,
            RegionSpawnModule, // after RegionModule: reads its definitions on start/reload
            RegionWeatherModule, // after RegionModule: same reason
            com.wagyumon.feature.gatedisplay.GateDisplayInfoModule, // after RegionWeatherModule: reads regions and weather
            com.wagyumon.feature.pokedex.PokedexModule,
            com.wagyumon.feature.quest.QuestModule, // after RegionModule: warns about unknown unlock regions on start/reload
            com.wagyumon.feature.card.TrainerCardModule,
        )
        ModuleManager.initialize()
        com.wagyumon.feature.editor.EditorTools.registerTab()

        VersionHandshake.register()
        com.wagyumon.feature.battle.CriticalHitPayload.register()
        Bag.register()
        CobblemonHooks.register()
        com.wagyumon.feature.editor.PokemonEditor.register()
        com.wagyumon.feature.editor.DashboardPayload.register()
        com.wagyumon.feature.samples.PokemonSamples.register()
        com.wagyumon.feature.species.SpeciesEditor.register()
        com.wagyumon.feature.moves.MoveEditor.register()
        com.wagyumon.feature.userdata.UserDataEditor.register()
        com.wagyumon.feature.evpoints.EvPoints.register()
        WagyumonCommands.register()
        registerLifecycle()

        LOGGER.info("Wagyumon 초기화 완료")
    }

    private fun registerLifecycle() {
        ServerLifecycleEvents.SERVER_STARTED.register { srv ->
            server = srv
            com.wagyumon.compat.addon.ModPackOrder.warnIfNotApplied()
            PlayerDataStore.attach(srv)
            ModuleManager.forEachEnabled("serverStarted") { it.onServerStarted(srv) }
        }
        ServerLifecycleEvents.SERVER_STOPPING.register { srv ->
            ModuleManager.forEachEnabled("serverStopping") { it.onServerStopping(srv) }
            PlayerDataStore.detach()
            server = null
        }
        ServerTickEvents.END_SERVER_TICK.register { srv ->
            ModuleManager.forEachEnabled("serverTick") { it.onServerTick(srv) }
            if (srv.tickCount % AUTOSAVE_INTERVAL == 0) PlayerDataStore.saveAll()
        }
        ServerPlayConnectionEvents.JOIN.register { handler, _, _ ->
            PlayerDataStore.onJoin(handler.player)
            ModuleManager.forEachEnabled("playerJoin") { it.onPlayerJoin(handler.player) }
        }
        ServerPlayConnectionEvents.DISCONNECT.register { handler, _ ->
            ModuleManager.forEachEnabled("playerLeave") { it.onPlayerLeave(handler.player) }
            PlayerDataStore.onLeave(handler.player)
        }
    }

    fun reload() {
        val previouslyEnabled = ModuleManager.enabled.toSet()
        ConfigManager.load()
        for (module in previouslyEnabled) {
            if (!ModuleManager.isEnabled(module)) {
                try { module.onDisabled() }
                catch (e: Exception) { LOGGER.error("모듈 {} 비활성화 정리 실패", module.id, e) }
            }
        }
        ModuleManager.forEachEnabled("reload") { it.onReload() }
        com.wagyumon.feature.badges.BadgeCatalog.reload()
        server?.let { com.wagyumon.feature.species.GenderlessGenders.reload(it) }
        LOGGER.info("설정 리로드 완료 (활성 모듈: {})", ModuleManager.enabled.joinToString { it.id })
    }

    fun id(path: String): ResourceLocation = ResourceLocation.fromNamespaceAndPath(MOD_ID, path)

    inline fun debug(message: () -> String) {
        if (ConfigManager.config.debug) LOGGER.info("[debug] {}", message())
    }
}
