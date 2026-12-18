package com.wagyumon.feature.music

/** All endpoints are exclusive PCM frame offsets, matching SectionLoopAudioStream. */
class LoopTimeline(val start: Long, val end: Long, val from: Long, val repeat: Boolean) {
    init { require(start >= 0 && end > start && from in 0 until end) }
    fun frame(elapsed: Long): Long {
        val absolute = from + elapsed
        return when {
            absolute < end -> absolute
            repeat -> start + (absolute - end) % (end - start)
            else -> end
        }
    }

    companion object {
        fun seam(start: Long, end: Long, rate: Int) =
            LoopTimeline(start, end, maxOf(start, end - rate * 2L), true)
    }
}
