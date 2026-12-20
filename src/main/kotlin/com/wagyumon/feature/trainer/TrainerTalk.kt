package com.wagyumon.feature.trainer

import com.wagyumon.Wagyumon
import com.wagyumon.core.data.PlayerDataStore
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import java.util.UUID

/**
 * [18] Visual-novel dialogue window.
 * mode: challenge (trainer: last line offers 배틀 도전 / 다음에 할게요, answered with TrainerChallengePayload),
 * talk (NPC lines; the server waits for TrainerTalkDonePayload before running the next event result),
 * replay (quest log history, client only). [npc]: entity ID drawn as the portrait when no image fits (-1: none).
 * [portraits]: portrait ID → hash for every image this conversation may show.
 */
data class TalkView(val token: String, val mode: String, val name: String, val npc: Int, val portrait: String,
    val lines: List<String>, val status: String = "", val canChallenge: Boolean = false,
    val portraits: Map<String, String> = emptyMap(), val trainer: String = "",
    val selectionCount: Int = 0, val candidates: Map<UUID, String> = emptyMap(), val opponentSpecies: List<String>? = null)

data class TrainerTalkPayload(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerTalkPayload>("trainer_talk")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerTalkPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TrainerTalkPayload(buf.readUtf(131072))
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerTalkPayload) { buf.writeUtf(value.json, 131072) }
        }
    }
}
/** C2S: the window for [token] closed; [read]: the player reached the last line. */
data class TrainerTalkDonePayload(val token: UUID, val read: Boolean) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerTalkDonePayload>("trainer_talk_done")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerTalkDonePayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TrainerTalkDonePayload(buf.readUUID(), buf.readBoolean())
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerTalkDonePayload) { buf.writeUUID(value.token); buf.writeBoolean(value.read) }
        }
    }
}

object TrainerTalk {
    const val MAX_LINES = 40
    private class Pending(val token: UUID, val expires: Long, val trainer: String, val name: String, val lines: List<String>,
        val onDone: (() -> Unit)?, val speaker: Int = -1)
    private val pending = HashMap<UUID, Pending>()
    fun speaking(npc: Int) = pending.values.any { it.speaker == npc && it.expires >= System.currentTimeMillis() }
    fun reading(player: UUID) = pending[player]?.let { it.speaker >= 0 && it.expires >= System.currentTimeMillis() } == true
    private val gson = TrainerEditorUi.gson

    fun register() {
        WagyumonNetwork.s2c(TrainerTalkPayload.TYPE, TrainerTalkPayload.CODEC)
        WagyumonNetwork.c2s(TrainerTalkDonePayload.TYPE, TrainerTalkDonePayload.CODEC) { done, player -> done(player, done.token, done.read) }
    }

    /** Portrait images a conversation may need: the NPC default plus each line's portrait/face. */
    fun portraits(defaultPortrait: String, lines: List<String>): Map<String, String> {
        val ids = LinkedHashSet<String>()
        ids += TrainerPortraits.candidates(defaultPortrait, "")
        lines.forEach { raw ->
            val line = DialogueLines.parse(raw)
            val base = line.portrait.ifEmpty { if (line.speaker == "npc") defaultPortrait else "" }
            ids += TrainerPortraits.candidates(base, line.face)
        }
        return ids.mapNotNull { id -> TrainerPortraits.hash(id)?.let { id to it } }.toMap()
    }

    /**
     * Shows [lines] in the VN window. [onDone] runs once when it closes (read or not), so a waiting event continues.
     * False when the client cannot show it (caller falls back to chat; [onDone] is not called).
     */
    fun open(player: ServerPlayer, trainer: String, name: String, npc: Int, portrait: String, lines: List<String>,
             onDone: (() -> Unit)?): Boolean {
        val shown = lines.take(MAX_LINES).map { it.take(512) }
        val token = UUID.randomUUID()
        val view = TalkView(token.toString(), "talk", name, npc, portrait, shown, portraits = portraits(portrait, shown), trainer = trainer)
        if (!WagyumonNetwork.send(player, TrainerTalkPayload(gson.toJson(view)))) return false
        replace(player, Pending(token, System.currentTimeMillis() + 600_000, trainer, name, shown, onDone, npc))
        return true
    }

    /** Challenge dialogue (answered through TrainerChallengePayload); only remembered for the dialogue log. */
    fun challenge(player: ServerPlayer, token: UUID, trainer: String, name: String, npc: Int, portrait: String,
                  lines: List<String>, status: String, canChallenge: Boolean, partySize: Int, candidates: Map<UUID, String>,
                  opponentSpecies: List<String>?): Boolean {
        val shown = lines.take(MAX_LINES).map { it.take(512) }
        val view = TalkView(token.toString(), "challenge", name, npc, portrait, shown, status, canChallenge,
            portraits(portrait, shown), trainer, minOf(partySize, candidates.size), candidates, opponentSpecies)
        if (!WagyumonNetwork.send(player, TrainerTalkPayload(gson.toJson(view)))) return false
        replace(player, Pending(token, System.currentTimeMillis() + 600_000, trainer, name, shown, null))
        return true
    }

    /** A newer window replaces an older one (the client shows one screen); the older event's remaining results are dropped. */
    private fun replace(player: ServerPlayer, next: Pending) { pending[player.uuid] = next }

    private fun done(player: ServerPlayer, token: UUID, read: Boolean) {
        val p = pending[player.uuid]?.takeIf { it.token == token } ?: return
        pending.remove(player.uuid)
        if (System.currentTimeMillis() > p.expires) return
        if (read) runCatching { record(player, p.trainer, p.name, p.lines) }.onFailure { Wagyumon.LOGGER.error("대화 기록 저장 실패", it) }
        p.onDone?.let { runCatching(it).onFailure { e -> Wagyumon.LOGGER.error("대화 이어서 실행 실패", e) } }
    }

    /** [19] Remember a conversation read to the end. */
    fun record(player: ServerPlayer, trainer: String, name: String, lines: List<String>) {
        val quests = runCatching { com.wagyumon.feature.quest.QuestModule.relatedQuests(player, trainer) }.getOrDefault(emptyList())
        PlayerDataStore.edit(player) { DialogueLogRules.record(it.dialogueLog, trainer, name, lines, quests, System.currentTimeMillis()) }
    }

    fun leave(player: ServerPlayer) { pending.remove(player.uuid) }
    fun clear() { pending.clear() }
}
