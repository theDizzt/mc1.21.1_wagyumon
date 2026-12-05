package com.wagyumon.feature.music

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class MusicTrackTest {
    private val track = MusicTrack(id = "example", file = "example.ogg")

    @Test fun `whole song and fractional section loops are valid`() {
        track.validate()
        track.copy(loopStartSeconds = 12.5, loopEndSeconds = 95.25).validate()
        track.copy(loopStartSeconds = 0.0, loopEndSeconds = 20.0).validate()
        track.copy(loop = false, loopStartSeconds = 12.5, loopEndSeconds = 95.25).validate()
    }

    @Test fun `invalid section ranges fail before configuration replaces the active snapshot`() {
        for ((start, end) in listOf(-1.0 to 10.0, 12.0 to 0.0, 10.0 to 10.0, 20.0 to 10.0,
            Double.NaN to 20.0, 0.0 to Double.POSITIVE_INFINITY, 0.0 to -1.0)) {
            assertThrows(IllegalArgumentException::class.java) {
                track.copy(loopStartSeconds = start, loopEndSeconds = end).validate()
            }
        }
    }

    @Test fun `section loops require a file rather than a resource sound event`() {
        assertThrows(IllegalArgumentException::class.java) {
            track.copy(file = "", sound = "minecraft:music.game", loopEndSeconds = 10.0).validate()
        }
    }

    @Test fun `battle assignments must reference catalog entries`() {
        BattleMusicConfig().validate(emptySet())
        BattleMusicConfig(wild = "bgm52", victory = "bgm53").validate(setOf("bgm52", "bgm53"))
        assertThrows(IllegalArgumentException::class.java) {
            BattleMusicConfig(wild = "missing").validate(setOf("bgm52"))
        }
    }
}
