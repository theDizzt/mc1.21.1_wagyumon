package com.wagyumon.client

import com.wagyumon.Wagyumon
import com.wagyumon.client.font.WagyumonFonts
import com.wagyumon.client.ime.ImeController
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.client.music.ClientMusicPlayer
import com.wagyumon.client.region.RegionTitleOverlay
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.Screens
import net.minecraft.client.gui.screens.PauseScreen
import net.minecraft.network.chat.contents.TranslatableContents

/**
 * 클라이언트 전용 진입점. 렌더러, 화면(GUI), HUD, 키바인드, S2C 패킷 수신 처리는 이 소스셋(src/client)에 둔다.
 *
 * - client 소스셋은 main 을 참조할 수 있지만, main 은 client 를 참조할 수 없다.
 * - 데디케이티드 서버에서는 이 클래스가 로드되지 않는다.
 */
object WagyumonClient : ClientModInitializer {
    override fun onInitializeClient() {
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is PauseScreen) return@register
            val buttons = Screens.getButtons(screen)
            fun find(key: String) = buttons.firstOrNull { (it.message.contents as? TranslatableContents)?.key == key }
            val advancements = find("gui.advancements") ?: return@register
            val stats = find("gui.stats")
            if (stats != null && stats.y == advancements.y && stats.x > advancements.x) {
                stats.width = stats.x + stats.width - advancements.x
                stats.x = advancements.x
            }
            buttons.remove(advancements)
        }
        com.wagyumon.feature.furniture.CafeDrinks.ICED.forEach {
            net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap.INSTANCE.putBlock(
                it, net.minecraft.client.renderer.RenderType.cutout())
        }
        com.wagyumon.HerbCrops.blocks.forEach {
            net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap.INSTANCE.putBlock(
                it, net.minecraft.client.renderer.RenderType.cutout())
        }
        WagyumonFonts.register()
        net.minecraft.client.gui.screens.MenuScreens.register(com.wagyumon.Bag.type, ::BagScreen)
        com.wagyumon.client.party.PartyHudScale.register()
        com.wagyumon.client.party.CaptureDisplay.register()
        net.minecraft.client.renderer.blockentity.BlockEntityRenderers.register(
            com.wagyumon.feature.station.StationSigns.ENTITY,
            { context -> com.wagyumon.client.station.StationSignRenderer(context) }
        )
        com.wagyumon.client.water.PuddleColors.register()
        PokemonLights.register()
        com.wagyumon.client.furniture.BridgeCableRenderer.registerSpans()
        net.minecraft.client.renderer.blockentity.BlockEntityRenderers.register(
            com.wagyumon.feature.furniture.GardenLights.TYPE
        ) { com.wagyumon.client.furniture.SpotRenderer() }
        net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry.register(
            com.wagyumon.feature.furniture.BridgeCable.TYPE
        ) { com.wagyumon.client.furniture.BridgeCableRenderer(it) }
        net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry.register(
            com.wagyumon.feature.furniture.Cushions.SEAT
        ) { net.minecraft.client.renderer.entity.NoopRenderer(it) }
        com.wagyumon.client.water.WaterEffectParticles.register()
        net.minecraft.client.renderer.blockentity.BlockEntityRenderers.register(
            com.wagyumon.feature.polesign.PoleSigns.ENTITY,
            { context -> com.wagyumon.client.polesign.PoleSignRenderer(context) }
        )
        net.minecraft.client.renderer.blockentity.BlockEntityRenderers.register(
            com.wagyumon.feature.gatedisplay.GateDisplays.ENTITY,
            { context -> com.wagyumon.client.gatedisplay.GateDisplayRenderer(context) }
        )
        net.minecraft.client.renderer.blockentity.BlockEntityRenderers.register(
            com.wagyumon.feature.statue.Statues.ENTITY,
            { context -> com.wagyumon.client.statue.StatueRenderer(context) }
        )
        WagyumonClientNetwork.register()
        com.wagyumon.client.clock.ClockHud.register()
        WagyumonKeys.register()
        InventoryQuickMenu.register()
        com.wagyumon.client.tm.TmClient.register()
        com.wagyumon.client.trainer.TrainerClient.register()
        com.wagyumon.client.trainer.TrainerEditorClient.register()
        com.wagyumon.client.trainer.TrainerModelClient.register()
        com.wagyumon.client.editor.UiSounds.register()
        com.wagyumon.client.trainer.TrainerSkinTextures.register()
        com.wagyumon.client.trainer.TrainerPresetClient.register()
        com.wagyumon.client.trainer.TrainerPartyDrawClient.register()
        com.wagyumon.client.stats.StatsClient.register()
        com.wagyumon.client.economy.MoneyClient.register()
        com.wagyumon.client.shop.ShopClient.register()
        com.wagyumon.client.quest.QuestClient.register()
        com.wagyumon.client.card.TrainerCardClient.register()
        com.wagyumon.client.nickname.NicknameClient.register()
        com.wagyumon.client.townmap.TownMapClient.register()
        com.wagyumon.client.polesign.ClientPoleImages.register()
        com.wagyumon.client.signboard.ClientSignBoards.register()
        net.minecraft.client.renderer.blockentity.BlockEntityRenderers.register(
            com.wagyumon.feature.signboard.SignBoards.ENTITY,
            { context -> com.wagyumon.client.signboard.SignBoardRenderer(context) }
        )
        ClientMusicPlayer.register()
        com.wagyumon.client.battle.BattleHud.registerEffects()
        RegionTitleOverlay.register()
        com.wagyumon.client.pokedex.DexHabitatClient.register()
        com.wagyumon.client.weather.ClientWeather.register()
        com.wagyumon.client.editor.EditorClient.register()
        com.wagyumon.client.samples.PokemonSampleScreen.register()
        com.wagyumon.client.editor.BlockFormScreen.register()
        com.wagyumon.client.userdata.UserDataClient.register()
        com.wagyumon.client.species.SpeciesClient.register()
        com.wagyumon.client.moves.MoveEditorScreen.register()
        com.wagyumon.client.spawn.SpawnEditorScreen.register()
        com.wagyumon.client.spawn.OutbreakClient.register()
        com.wagyumon.client.spawn.CapScreen.register()
        com.wagyumon.client.badges.BadgeCaseScreen.register()
        com.wagyumon.client.tower.TowerScreen.register()
        com.wagyumon.client.evpoints.EvPointsClient.register()
        com.wagyumon.client.music.MusicEditorClient.register()

        // 한/영 개선은 게임 창이 만들어진 뒤에 붙인다 (Windows 전용, 다른 OS 에서는 아무것도 하지 않음)
        ClientLifecycleEvents.CLIENT_STARTED.register(ImeController::init)
        ClientTickEvents.END_CLIENT_TICK.register(ImeController::update)

        Wagyumon.LOGGER.info("Wagyumon 클라이언트 초기화 완료")
    }
}
