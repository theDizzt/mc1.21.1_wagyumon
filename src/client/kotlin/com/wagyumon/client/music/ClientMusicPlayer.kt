package com.wagyumon.client.music

import com.cobblemon.mod.common.client.CobblemonClient
import com.cobblemon.mod.common.client.sound.BattleMusicController
import com.wagyumon.Wagyumon
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.music.AudioChunkPayload
import com.wagyumon.feature.music.MusicPayload
import com.wagyumon.feature.music.MusicTrack
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.Minecraft
import net.minecraft.resources.ResourceLocation
import net.minecraft.sounds.SoundSource

/** Battle > admin preview > highest-priority facility/region. Owns only its own sound instances. */
object ClientMusicPlayer {
    private val requests = mutableMapOf<String, MusicTrack>()
    private var selected: MusicTrack? = null
    private var playing: RegionMusicSound? = null
    private val outgoing = mutableListOf<RegionMusicSound>()
    private var intro = false
    private var finished = false
    private var age = 0
    private var retryTicks = 0
    private var battle = false
    private val warned = mutableSetOf<String>()

    fun register() {
        WagyumonClientNetwork.receive(MusicPayload.TYPE) { payload, _ ->
            val track = payload.track
            if (track == null) requests.remove(payload.layer) else requests[payload.layer] = track
        }
        WagyumonClientNetwork.receive(AudioChunkPayload.TYPE) { payload, _ -> ClientAudioCache.receive(payload) }
        ClientTickEvents.END_CLIENT_TICK.register(::tick)
        ClientPlayConnectionEvents.DISCONNECT.register { _, client -> clear(client) }
    }

    private fun sameAudio(a: MusicTrack?, b: MusicTrack?): Boolean =
        a?.copy(id = "", title = "", gameTitle = "") == b?.copy(id = "", title = "", gameTitle = "")

    private fun tick(client: Minecraft) {
        if (client.isPaused) return
        ClientAudioCache.tick()
        if (client.level == null || client.player == null) return
        val manager = client.soundManager
        battle = CobblemonClient.battle != null || BattleMusicController.music?.let { manager.isActive(it) } == true
        val muted = client.options.getSoundSourceVolume(SoundSource.MUSIC) == 0f ||
            client.options.getSoundSourceVolume(SoundSource.MASTER) == 0f
        val desired = if (battle || muted) null else requests["preview"] ?: requests["region"]
        ClientAudioCache.pinned = (requests.values + listOfNotNull(selected)).flatMap { listOf(it.file, it.introFile) }
            .filter(String::isNotEmpty).toSet()
        outgoing.removeAll {
            if (it.isStopped || !manager.isActive(it)) { manager.stop(it); true } else false
        }

        if (!sameAudio(selected, desired)) {
            playing?.let {
                it.fadeOut(if (battle) minOf(10, selected?.fadeTicks ?: 10) else selected?.fadeTicks ?: 30)
                outgoing.add(it)
            }
            // Fast boundary crossings cannot create an unbounded stack of fading songs.
            while (outgoing.size > 2) manager.stop(outgoing.removeAt(0))
            playing = null
            intro = desired?.let { it.introFile.isNotEmpty() || it.introSound.isNotEmpty() } == true
            finished = false; retryTicks = 0; age = 0
        }
        selected = desired
        if (desired == null || finished || desired.volume == 0f) return
        if (retryTicks > 0) { retryTicks--; return }

        playing?.let { sound ->
            age++
            if (sound.hasStreamFailed()) {
                manager.stop(sound); playing = null; retryTicks = 200
                warn(desired.id, "OGG Vorbis 디코딩 실패. 음원 형식을 확인하세요.")
                return
            }
            // SoundEngine retains stopped instances for a short cleanup period.
            if (age <= 20 || manager.isActive(sound)) return
            manager.stop(sound)
            playing = null
            if (intro) intro = false else if (!desired.loop) { finished = true; return }
            else { retryTicks = 20; return }
        }

        // Fetch both parts before starting the intro. No server tick duration is used as a song timer.
        val loopPath = desired.file.takeIf(String::isNotEmpty)?.let(ClientAudioCache::ensure)
        val introPath = desired.introFile.takeIf(String::isNotEmpty)?.let(ClientAudioCache::ensure)
        if ((desired.file.isNotEmpty() && loopPath == null) || (desired.introFile.isNotEmpty() && introPath == null)) return
        val file = if (intro) introPath else loopPath
        val eventName = if (intro) desired.introSound else desired.sound
        val event = if (file != null) Wagyumon.id("cached_music/${if (intro) desired.introFile else desired.file}")
            else ResourceLocation.parse(eventName)
        if (file == null && manager.getSoundEvent(event) == null) {
            warn(event.toString(), "음원 이벤트를 찾을 수 없습니다. file 방식 또는 설치된 모드의 sound ID를 사용하세요.")
            retryTicks = 200
            return
        }
        val sound = RegionMusicSound(event, file, desired.volume, if (intro || desired.introFile.isEmpty() && desired.introSound.isEmpty()) desired.fadeTicks else 0,
            !intro && desired.loop)
        client.musicManager.stopPlaying()
        playing = sound
        age = 0
        manager.play(sound)
    }

    private fun warn(id: String, message: String) {
        if (warned.add(id)) Wagyumon.LOGGER.warn("음악 {}: {}", id, message)
    }

    @JvmStatic
    fun suppressVanilla(): Boolean = !battle && (playing != null || outgoing.isNotEmpty() || selected?.volume == 0f)

    private fun clear(client: Minecraft) {
        playing?.let(client.soundManager::stop)
        outgoing.forEach(client.soundManager::stop)
        playing = null; outgoing.clear(); requests.clear(); selected = null
        battle = false; finished = false; intro = false; age = 0; retryTicks = 0; warned.clear()
        ClientAudioCache.clear()
    }
}
