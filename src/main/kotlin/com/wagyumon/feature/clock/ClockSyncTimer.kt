package com.wagyumon.feature.clock

/** HUD가 전송 사이의 시간을 보간한다. 서버 시계 조정은 단조 시간과 비교해 감지한다. */
internal class ClockSyncTimer {
    private var lastWall: Long? = null
    private var lastNanos = 0L

    fun due(wallMillis: Long, nanos: Long, force: Boolean = false): Boolean {
        val previous = lastWall
        val elapsed = (nanos - lastNanos) / 1_000_000L
        if (!force && previous != null && elapsed < 30_000L &&
            kotlin.math.abs(wallMillis - previous - elapsed) < 1_000L) return false
        lastWall = wallMillis
        lastNanos = nanos
        return true
    }
}
