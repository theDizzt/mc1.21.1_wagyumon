package com.wagyumon.client.music

import com.cobblemon.mod.common.client.CobblemonClient
import com.cobblemon.mod.common.client.sound.BattleMusicController
import com.wagyumon.feature.music.MusicTrack
import net.minecraft.client.Minecraft
import java.util.UUID

/** Themes are prefetched; victory is a one-shot triggered only by the server's winners list. */
object ClientBattleMusic {
    data class Choice(val track: MusicTrack? = null, val key: String = "", val blockAmbient: Boolean = false)
    private var wild: MusicTrack? = null
    private var victory: MusicTrack? = null
    private var pendingVictory: UUID? = null
    private var lastVictory: UUID? = null
    private var waitingTicks = 0
    private var victoryStarted = false

    fun theme(layer: String, track: MusicTrack?) {
        if (layer == "wild") wild = track
        if (layer == "victory_theme") {
            victory = track?.copy(loop = false, loopStartSeconds = 0.0, loopEndSeconds = 0.0)
            if (track == null) pendingVictory = null
        }
    }

    fun won(battleId: UUID) {
        if (battleId == lastVictory || victory == null) return
        val current = CobblemonClient.battle
        if (current != null && (current.battleId != battleId || current.spectating)) return
        lastVictory = battleId
        pendingVictory = battleId
        waitingTicks = 0
        victoryStarted = false
    }

    fun choose(client: Minecraft): Choice {
        val current = CobblemonClient.battle
        if (current != null) {
            if (pendingVictory != null && current.battleId != pendingVictory) pendingVictory = null
            return if (BattleMusicBridge.isWildParticipant()) {
                Choice(wild, "wild:${current.battleId}", true)
            } else Choice(blockAmbient = true)
        }
        val pending = pendingVictory
        if (pending != null) {
            // Do not play a stale fanfare long after a failed/slow download.
            if ((victoryStarted || ++waitingTicks <= 600) && victory != null) return Choice(victory, "victory:$pending", true)
            pendingVictory = null
        }
        val native = BattleMusicController.music
        return Choice(blockAmbient = native != null && client.soundManager.isActive(native))
    }

    fun started(key: String) {
        if (key == "victory:$pendingVictory") victoryStarted = true
    }

    fun completed(key: String) {
        if (key == "victory:$pendingVictory") pendingVictory = null
    }

    fun hashes(): Set<String> = listOfNotNull(wild, victory).flatMap { listOf(it.file, it.introFile) }
        .filter(String::isNotEmpty).toSet()

    fun prefetch() { hashes().forEach(ClientAudioCache::ensure) }

    fun clear() {
        wild = null; victory = null; pendingVictory = null; lastVictory = null; waitingTicks = 0; victoryStarted = false
    }
}
