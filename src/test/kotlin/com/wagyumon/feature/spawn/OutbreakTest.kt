package com.wagyumon.feature.spawn

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class OutbreakTest {
    private val event = Outbreak("cobblemon:goodra hisuian", 1000L, 30, 0, 60, 0, 0)

    @Test fun `one shot keeps its original deadline after reload`() {
        val loaded = Outbreak.read(event.json())
        assertEquals(event, loaded)
        assertEquals("goodra", loaded.species)
        assertNull(loaded.endAt(999))
        assertEquals(2800L, loaded.endAt(1000))
        assertEquals(2800L, loaded.endAt(2799))
        assertNull(loaded.endAt(2800))
        assertNull(loaded.endAt(987654321))
    }

    @Test fun `repeat uses absolute start and skips missed windows`() {
        val repeating = event.copy(repeatMinutes = 60)
        assertNull(repeating.endAt(2800))
        assertNull(repeating.endAt(4599))
        assertEquals(6400L, repeating.endAt(4600))
        assertEquals(38800L, repeating.endAt(37000))
        assertNull(repeating.endAt(38800))
    }

    @Test fun `invalid schedules and odds fail before saving`() {
        assertThrows(IllegalArgumentException::class.java) { event.copy(minutes = 0) }
        assertThrows(IllegalArgumentException::class.java) { event.copy(repeatMinutes = 30) }
        assertThrows(IllegalArgumentException::class.java) { event.copy(chance = 101) }
        assertThrows(IllegalArgumentException::class.java) { event.copy(shinyDenominator = -1) }
        assertThrows(IllegalArgumentException::class.java) { event.copy(perfectChance = 101) }
    }
}
