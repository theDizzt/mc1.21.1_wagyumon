package com.wagyumon.feature.music

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class LoopTimelineTest {
    @Test fun previewCrossesExclusiveEndWithoutRepeatingLastSample() {
        val rate = 44100
        val end = rate * 10L
        val t = LoopTimeline.seam(481L, end, rate)
        assertEquals(end - 88200, t.frame(0))
        assertEquals(end - 1, t.frame(88199))
        assertEquals(481L, t.frame(88200))
        assertEquals(482L, t.frame(88201))
        assertEquals(481L, t.frame(88200 + (end - 481) * 1000))
    }

    @Test fun veryShortSelectionsStayWithinLoop() {
        val t = LoopTimeline.seam(9, 12, 48000)
        assertEquals(listOf(9L, 10L, 11L, 9L, 10L), (0L..4L).map(t::frame))
        assertEquals(7L, LoopTimeline.seam(7, 8, 44100).frame(99999))
        assertThrows<IllegalArgumentException> { LoopTimeline.seam(50, 50, 44100) }
    }

    @Test fun ordinaryPlaybackStopsAtEndAfterSeek() {
        val t = LoopTimeline(0, 7000, 6800, false)
        assertEquals(6800L, t.frame(0))
        assertEquals(7000L, t.frame(201))
    }
}
