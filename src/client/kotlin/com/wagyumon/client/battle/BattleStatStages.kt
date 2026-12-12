package com.wagyumon.client.battle

import com.wagyumon.Wagyumon
import java.lang.reflect.Method

/**
 * Stat stages of the Pokémon on each battle tile, taken from Mega Showdown's battle memory (MsdStatChangeMixin) and
 * drawn by [BattleHud] under the HP bar. Entries not refreshed for a moment (switched out, battle over) disappear.
 */
object BattleStatStages {
    /** Mega Showdown keys (ATK, DEF, SPA, SPD, SPE, ACCURACY, EVASION) → short Korean labels. */
    private val LABELS = linkedMapOf("atk" to "공격", "def" to "방어", "spa" to "특공", "spd" to "특방", "spe" to "스피드",
        "accuracy" to "명중", "evasion" to "회피")
    private class Entry(val stages: List<Pair<String, Int>>, val at: Long)
    private val entries = HashMap<String, Entry>()
    private var getter: Method? = null
    private var broken = false

    @JvmStatic fun capture(memory: Any?, left: Boolean, rank: Int) {
        if (memory == null || broken) return
        val map = try {
            val method = getter?.takeIf { it.declaringClass.isInstance(memory) }
                ?: memory.javaClass.getMethod("getStatChanges").also { getter = it }
            method.invoke(memory) as? Map<*, *> ?: return
        } catch (e: Exception) {
            broken = true
            Wagyumon.LOGGER.warn("Mega Showdown 능력치 랭크를 읽지 못해 랭크 표시를 끕니다", e)
            return
        }
        val stages = map.mapNotNull { (k, v) ->
            val key = k?.toString()?.lowercase() ?: return@mapNotNull null
            val value = (v as? Number)?.toInt() ?: return@mapNotNull null
            if (value == 0) null else key to value
        }.sortedBy { LABELS.keys.indexOf(it.first).let { i -> if (i < 0) 99 else i } }
        entries["$left:$rank"] = Entry(stages, System.currentTimeMillis())
    }

    /** (label, stage) for the tile, or empty. */
    @JvmStatic fun of(left: Boolean, rank: Int): List<Pair<String, Int>> {
        val entry = entries["$left:$rank"] ?: return emptyList()
        if (System.currentTimeMillis() - entry.at > 400) return emptyList()
        return entry.stages.map { (key, value) -> (LABELS[key] ?: key.uppercase()) to value }
    }
}
