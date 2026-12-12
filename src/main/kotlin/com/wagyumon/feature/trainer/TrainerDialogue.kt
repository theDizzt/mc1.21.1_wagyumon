package com.wagyumon.feature.trainer

import com.wagyumon.core.data.DialogueRecord
import java.security.MessageDigest
import java.util.HexFormat

/**
 * [18] One visual-novel dialogue line. Plain strings stay valid; an optional header sets who speaks and how:
 * `{speaker=player, face=smile, side=right, portrait=jiwoo, anim=win} text`.
 * speaker: npc (default) · player · narrator (no name, no portrait). name: shown name override.
 */
data class DialogueLine(val text: String, val speaker: String = "npc", val name: String = "", val face: String = "",
    val side: String = "", val portrait: String = "", val anim: String = "")

object DialogueLines {
    val KEYS = listOf("speaker", "name", "face", "side", "portrait", "anim")
    val SPEAKERS = listOf("npc", "player", "narrator")
    private val HEADER = Regex("^\\{([a-z_]+=[^{}]*)}\\s*")
    private val ASSET = Regex("[a-z0-9_-]{1,48}")

    private fun fields(header: String): List<Pair<String, String>> = header.split(',').map { part ->
        val kv = part.split('=', limit = 2)
        kv[0].trim() to kv.getOrElse(1) { "" }.trim()
    }

    fun parse(raw: String): DialogueLine {
        val match = HEADER.find(raw) ?: return DialogueLine(raw)
        val f = fields(match.groupValues[1]).toMap()
        return DialogueLine(raw.substring(match.range.last + 1),
            speaker = f["speaker"]?.takeIf { it in SPEAKERS } ?: "npc", name = f["name"].orEmpty(),
            face = f["face"].orEmpty(), side = f["side"].orEmpty(), portrait = f["portrait"].orEmpty(), anim = f["anim"].orEmpty())
    }

    /** Why the header of [raw] is invalid, or null. Lines without a header are always fine. */
    fun problem(raw: String): String? {
        val match = HEADER.find(raw) ?: return null
        for ((key, value) in fields(match.groupValues[1])) {
            when (key) {
                !in KEYS -> return "대사 머리말의 '$key'는 알 수 없는 항목입니다 (${KEYS.joinToString("/")})"
                "speaker" -> if (value !in SPEAKERS) return "speaker는 ${SPEAKERS.joinToString("/")}"
                "side" -> if (value !in listOf("", "left", "right")) return "side는 left 또는 right"
                "anim" -> if (value.isNotEmpty() && value !in NpcAnimations.NAMES) return "anim은 ${NpcAnimations.NAMES.joinToString("/")}"
                "face", "portrait" -> if (value.isNotEmpty() && !value.matches(ASSET)) return "${key}는 소문자·숫자·_·- 1~48자"
                "name" -> if (value.length > 32) return "name은 최대 32자"
            }
        }
        return null
    }
}

/** [20] Cobblemon NPC (player model) animations that can be played by name. */
object NpcAnimations {
    val LABELS = linkedMapOf("win" to "승리", "lose" to "패배", "send_out" to "포켓몬 내보내기", "recall" to "포켓몬 넣기",
        "punch_left" to "왼손 주먹", "punch_right" to "오른손 주먹")
    val NAMES: List<String> = LABELS.keys.toList()
}

/** [19] Bounded per-player dialogue history. */
object DialogueLogRules {
    const val MAX_RECORDS = 200
    const val MAX_BYTES = 200_000
    const val MAX_LINES = 40

    fun hash(trainer: String, lines: List<String>): String = HexFormat.of().formatHex(
        MessageDigest.getInstance("SHA-256").digest((trainer + "\u0000" + lines.joinToString("\u0000")).toByteArray(Charsets.UTF_8))).take(16)

    private fun size(r: DialogueRecord) = 64 + r.name.length * 3 + r.lines.sumOf { it.toByteArray(Charsets.UTF_8).size }

    /** Add (or refresh) one read conversation; drops the oldest records past the limits. */
    fun record(log: MutableList<DialogueRecord>, trainer: String, name: String, lines: List<String>, quests: List<String>, now: Long) {
        val kept = lines.take(MAX_LINES).map { it.take(512) }
        if (kept.isEmpty()) return
        val hash = hash(trainer, kept)
        val old = log.indexOfFirst { it.hash == hash }
        if (old >= 0) {
            val r = log.removeAt(old)
            r.last = now; r.count++; r.name = name; r.quests = (r.quests + quests).distinct().take(8)
            log += r
        } else log += DialogueRecord(trainer, name, kept, hash, now, now, 1, quests.distinct().take(8))
        var total = log.sumOf(::size)
        while (log.size > MAX_RECORDS || (total > MAX_BYTES && log.size > 1)) total -= size(log.removeAt(0))
    }
}

/**
 * [20] Held poses of player-model NPCs. A pose is the NPC variation aspect `wagyumon-pose-<name>`, which the client
 * resources map to the posers `wagyumon:npc_<name>` (assets/wagyumon/bedrock/npcs). In battle the poser stands.
 */
object NpcPoses {
    val LABELS = linkedMapOf("sit" to "앉기 (의자·벤치)", "sit_ground" to "바닥에 앉기", "lie" to "눕기",
        "arms_crossed" to "팔짱", "think" to "생각하기", "wave" to "손 흔들기", "crouch" to "웅크리기")
    val NAMES: List<String> = LABELS.keys.toList()
    const val PREFIX = "wagyumon-pose-"

    /** Shows [pose] (blank = standing) on [npc]; does nothing when it already shows it. */
    fun set(npc: com.cobblemon.mod.common.entity.npc.NPCEntity, pose: String) {
        val wanted = if (pose in NAMES) PREFIX + pose else null
        val aspects = npc.variationAspects
        val current = aspects.firstOrNull { it.startsWith(PREFIX) }
        if (current == wanted && aspects.count { it.startsWith(PREFIX) } <= 1) return
        aspects.removeIf { it.startsWith(PREFIX) }
        if (wanted != null) aspects.add(wanted)
        npc.updateAspects()
    }
}

