package com.wagyumon.feature.trainer

import com.google.gson.Gson
import kotlin.random.Random
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class TrainerRoutineTest {
    @Test fun oldSettingsKeepTheirScheduleAndParty() {
        val entry = Gson().fromJson("""{"from":20,"to":6}""", TrainerScheduleEntry::class.java)
        assertTrue(entry.covers(20))
        assertTrue(entry.covers(0))
        assertFalse(entry.covers(6))
        assertEquals("hold", entry.activity)
        assertTrue(entry.detects(true))
        assertFalse(entry.detects(false))
        val party = listOf("eevee", "pikachu")
        assertEquals(party, TrainerBattleDraw().draw(party))
    }

    @Test fun scheduleOverridesDetectionIndependently() {
        val route = TrainerScheduleEntry(activity = "route", detection = "call")
        assertTrue(route.detects(false))
        assertFalse(route.approaches(true))
        assertTrue(route.copy(detection = "approach").approaches(false))
        assertFalse(route.copy(detection = "off").detects(true))
    }

    @Test fun fixedAceStaysInPlaceAndSizeDoesNotCreateAnotherCandidate() {
        val party = listOf("eevee", "pikachu", "@sample:ace #scale=1.2")
        val rule = TrainerBattleDraw(true, fixed = listOf(3), pool = listOf("@sample:ace", "@sample:reserve"))
        assertEquals(listOf("eevee", "pikachu", "@sample:reserve"), rule.candidates(party))
        val draws = (0..30).map { rule.draw(party, Random(it)) }
        assertTrue(draws.any { "@sample:reserve" in it })
        draws.forEach {
            assertEquals(3, it.distinct().size)
            assertEquals(party.last(), it.last())
            assertFalse("@sample:ace" in it)
        }
    }

    @Test fun insufficientCandidatesRequireExplicitDuplicates() {
        val party = listOf("@sample:one", "@sample:one")
        val rule = TrainerBattleDraw(enabled = true)
        assertThrows<IllegalArgumentException> { rule.draw(party) }
        assertEquals(party, rule.copy(duplicates = true).draw(party))
        assertThrows<IllegalArgumentException> { rule.copy(fixed = listOf(1, 2)).validate(party) }
        assertThrows<IllegalArgumentException> { rule.copy(fixed = listOf(3)).validate(party) }
        assertThrows<IllegalArgumentException> { rule.copy(pool = List(25) { "eevee" }).validate(party) }
    }
}
