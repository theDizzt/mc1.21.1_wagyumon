package com.wagyumon.feature.stats

import java.util.UUID

/** 접속한 틱부터 20틱이 지날 때마다 같은 칸을 다시 처리한다. */
internal class PlayTimeSchedule {
    private val slots = Array(20) { linkedSetOf<UUID>() }
    private val assigned = mutableMapOf<UUID, Int>()
    private var cursor = 0

    fun join(id: UUID) {
        if (assigned.putIfAbsent(id, cursor) == null) slots[cursor].add(id)
    }

    fun leave(id: UUID) {
        val slot = assigned.remove(id) ?: return
        slots[slot].remove(id)
    }

    fun tick(): Set<UUID> {
        cursor = (cursor + 1) % slots.size
        return slots[cursor]
    }

    fun clear() {
        assigned.clear()
        slots.forEach { it.clear() }
        cursor = 0
    }
}
