package com.wagyumon.feature.trainer

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TrainerPartyScaleTest {
    @Test fun `split separates the size suffix from properties and sample references`() {
        assertEquals("pikachu level=5" to "1.3", TrainerParty.split("pikachu level=5 #scale=1.3"))
        assertEquals("@sample:onix" to "0.8", TrainerParty.split("@sample:onix #scale=0.8"))
        assertEquals("pikachu level=5" to null, TrainerParty.split("pikachu level=5"))
        // Invalid text is still split off so validation reports it instead of passing it to Cobblemon.
        assertEquals("pikachu" to "abc", TrainerParty.split("pikachu #scale=abc"))
    }

    @Test fun `join round-trips and blank removes the suffix`() {
        assertEquals("pikachu level=5 #scale=1.3", TrainerParty.join("pikachu level=5", "1.3"))
        assertEquals("pikachu level=5", TrainerParty.join("pikachu level=5 ", " "))
        assertEquals("@sample:onix", TrainerParty.join("@sample:onix", null))
        val entry = "@sample:onix #scale=1.5"
        val (base, scale) = TrainerParty.split(entry)
        assertEquals(entry, TrainerParty.join(base, scale))
    }

    @Test fun `sample ids ignore the size suffix`() {
        assertEquals("onix", TrainerParty.sampleId("@sample:onix #scale=1.5"))
        assertNull(TrainerParty.sampleId("onix level=20 #scale=1.5"))
    }
}
