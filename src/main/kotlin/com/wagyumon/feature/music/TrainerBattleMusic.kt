package com.wagyumon.feature.music

import com.cobblemon.mod.common.battles.BattleRegistry
import com.wagyumon.Wagyumon
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionModule
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import java.util.UUID

object TrainerBattleMusic {
    private data class Session(val player: UUID, val trackId: String)
    private val sessions = mutableMapOf<UUID, Session>()
    fun register() {
        WagyumonNetwork.s2c(TrainerMusicPayload.TYPE, TrainerMusicPayload.CODEC)
        ServerTickEvents.END_SERVER_TICK.register { server ->
            if (server.tickCount % 20 == 0) sessions.toMap().forEach { (battle, session) ->
                val player = server.playerList.getPlayer(session.player)
                if (player == null || BattleRegistry.getBattle(battle) == null) {
                    if (player != null) WagyumonNetwork.send(player, TrainerMusicPayload(battle, null))
                    sessions.remove(battle)
                }
            }
        }
    }
    private fun selected(id: String) = id.ifEmpty { RegionModule.defaultTrainerMusic() }
    private fun send(player: ServerPlayer, battle: UUID?, id: String) {
        val track = RegionModule.battleTrack(id)
        val resolved = ServerAudioLibrary.resolve(player, track)
        if (id.isNotEmpty() && RegionModule.battleMusicEnabled() && resolved == null) {
            Wagyumon.LOGGER.warn("트레이너 배틀 음악 {} 사용 불가. music.json과 음원 파일을 확인하세요.", id)
        }
        WagyumonNetwork.send(player, TrainerMusicPayload(battle, resolved))
    }
    fun prefetch(player: ServerPlayer, id: String) { send(player, null, selected(id)) }
    fun start(player: ServerPlayer, battle: UUID, id: String) {
        val chosen = selected(id)
        sessions[battle] = Session(player.uuid, chosen)
        send(player, battle, chosen)
    }
    /** Audio-library reload revokes offers, so re-offer active tracks, even if their ids stayed the same. */
    fun refresh(server: MinecraftServer) {
        sessions.forEach { (battle, session) -> server.playerList.getPlayer(session.player)?.let { send(it, battle, session.trackId) } }
    }
    fun leave(player: ServerPlayer) { sessions.entries.removeIf { it.value.player == player.uuid } }
    fun clear(server: MinecraftServer? = null) {
        if (server != null) {
            sessions.forEach { (battle, session) -> server.playerList.getPlayer(session.player)?.let {
                WagyumonNetwork.send(it, TrainerMusicPayload(battle, null))
            } }
            server.playerList.players.forEach { WagyumonNetwork.send(it, TrainerMusicPayload(null, null)) }
        }
        sessions.clear()
    }
}
