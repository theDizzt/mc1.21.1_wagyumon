package com.wagyumon.feature.region

import com.wagyumon.feature.music.MusicTrack
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RegionStateTest {
    private val point = Vec3(1.0, 2.0, 3.0)
    private val box = AABB(0.7, 2.0, 2.7, 1.3, 3.8, 3.3)
    private val state = RegionModule.State("world", emptyList(), point, box)

    @Test fun checksExactPositionAndPose() {
        assertTrue(state.unchanged("world", point, box))
        assertFalse(state.unchanged("world", point.add(0.01, 0.0, 0.0), box))
        assertFalse(state.unchanged("world", point, box.inflate(0.1)))
        assertFalse(state.unchanged("other", point, box))
    }

    @Test fun onlyReuseDeliveredMusicInSameDimension() {
        val track = MusicTrack(id = "town")
        state.track = track
        assertFalse(state.canReuseMusic("world", track))
        state.delivered = true
        assertTrue(state.canReuseMusic("world", track))
        assertFalse(state.canReuseMusic("world", null))
        assertFalse(state.canReuseMusic("world", track.copy(id = "center")))
        assertFalse(state.canReuseMusic("other", track))
    }
}
