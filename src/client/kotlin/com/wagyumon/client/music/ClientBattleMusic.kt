package com.wagyumon.client.music

import com.cobblemon.mod.common.client.CobblemonClient
import com.cobblemon.mod.common.client.sound.BattleMusicController
import com.wagyumon.feature.music.MusicTrack
import net.minecraft.client.Minecraft
import java.util.UUID

/** Themes are prefetched; the server identifies the winning participants. */
object ClientBattleMusic {
    data class Choice(val track: MusicTrack? = null, val key: String = "", val blockAmbient: Boolean = false)
    private var wild: MusicTrack? = null
    private var victory: MusicTrack? = null
    private var pendingVictory: UUID? = null
    private var lastVictory: UUID? = null
    private var waitingTicks = 0
    private var captureTicksLeft = 0
    private var victoryStarted = false
    private var victoryDone: UUID? = null
    private var trainerBattle: UUID? = null
    private var trainerTrack: MusicTrack? = null
    private var trainerSeen = false
    private var trainerAge = 0
    private var prefetchedTrainer: MusicTrack? = null
    private var prefetchAge = 0

    fun trainerTheme(battle: UUID?, track: MusicTrack?) {
        if (battle == null) {
            prefetchedTrainer = track; prefetchAge = 0
            if (track == null) clearTrainer()
        } else if (track == null) {
            if (trainerBattle == battle) clearTrainer()
        } else {
            if (trainerBattle != battle) trainerSeen = false
            trainerBattle = battle; trainerTrack = track; trainerAge = 0
            prefetchedTrainer = null
        }
    }
    private fun clearTrainer() {
        trainerBattle = null; trainerTrack = null; trainerSeen = false; trainerAge = 0
    }

    fun theme(layer: String, track: MusicTrack?) {
        if (layer == "wild") wild = track
        if (layer == "victory_theme") {
            victory = track?.copy(loop = true)
            if (track == null) pendingVictory = null
        }
    }

    fun won(battleId: UUID, capture: Boolean) {
        if (battleId == lastVictory || victory == null) return
        val current = CobblemonClient.battle
        if (current != null && (current.battleId != battleId || current.spectating)) return
        lastVictory = battleId
        pendingVictory = battleId
        waitingTicks = 0
        captureTicksLeft = if (capture) 60 else 0
        victoryStarted = false
    }

    /**
     * Victory plays from the server's win notice (faint → result log) while the battle screen is still up,
     * and is cut as soon as the client leaves the battle. Nothing plays after leaving.
     */
    fun choose(client: Minecraft): Choice {
        val current = CobblemonClient.battle
        if (++prefetchAge > 600) prefetchedTrainer = null
        if (trainerBattle != null) {
            if (current != null && current.battleId == trainerBattle && !current.spectating) trainerSeen = true
            else if (trainerSeen || ++trainerAge > 600) clearTrainer()
        }
        val captureId = pendingVictory
        if (captureId != null && captureTicksLeft > 0 && (current == null || current.battleId == captureId)) {
            if (victoryStarted) captureTicksLeft--
            if (captureTicksLeft > 0 && (victoryStarted || ++waitingTicks <= 60) && victory != null)
                return Choice(victory, "victory:$captureId", true)
            pendingVictory = null
            victoryDone = captureId
        }
        if (current == null) {
            pendingVictory = null; victoryDone = null
            val native = BattleMusicController.music
            return Choice(blockAmbient = native != null && client.soundManager.isActive(native))
        }
        if (pendingVictory != null && current.battleId != pendingVictory) pendingVictory = null
        if (victoryDone != null && current.battleId != victoryDone) victoryDone = null
        val pending = pendingVictory
        if (pending != null) {
            // Do not play a stale fanfare long after a failed/slow download.
            if ((victoryStarted || ++waitingTicks <= 600) && victory != null) return Choice(victory, "victory:$pending", true)
            pendingVictory = null; victoryDone = pending
        }
        // Fanfare over (or given up): stay silent until the battle is left instead of restarting the theme.
        if (current.battleId == victoryDone) return Choice(blockAmbient = true)
        if (!current.spectating && current.battleId == trainerBattle && trainerTrack != null) {
            return Choice(trainerTrack, "trainer:${current.battleId}", true)
        }
        return if (BattleMusicBridge.isWildParticipant()) {
            Choice(wild, "wild:${current.battleId}", true)
        } else Choice(blockAmbient = true)
    }

    /** True while this battle's victory has been handled, so Cobblemon's own battle theme must not come back. */
    fun holdsBattle(): Boolean {
        val id = CobblemonClient.battle?.battleId ?: return false
        return id == pendingVictory || id == victoryDone
    }

    fun started(key: String) {
        if (key == "victory:$pendingVictory") victoryStarted = true
    }

    fun completed(key: String) {
        if (key == "victory:$pendingVictory") { victoryDone = pendingVictory; pendingVictory = null }
    }

    fun hashes(): Set<String> = listOfNotNull(wild, victory, trainerTrack, prefetchedTrainer).flatMap { listOf(it.file, it.introFile) }
        .filter(String::isNotEmpty).toSet()

    fun prefetch() { hashes().forEach { ClientAudioCache.prefetch(it) } }

    fun clear() {
        clearTrainer(); prefetchedTrainer = null; prefetchAge = 0
        wild = null; victory = null; pendingVictory = null; lastVictory = null; waitingTicks = 0; victoryStarted = false; victoryDone = null
    }
}
