package com.wagyumon.feature.economy

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class MoneyRulesTest {
    @Test fun `format uses thousands separators and P`() {
        assertEquals("0P", MoneyRules.format(0))
        assertEquals("1,200P", MoneyRules.format(1200))
        assertEquals("999,999,999P", MoneyRules.format(MoneyRules.MAX))
    }

    @Test fun `add caps at max, take refuses when short`() {
        assertEquals(1500, MoneyRules.added(1000, 500))
        assertEquals(MoneyRules.MAX, MoneyRules.added(MoneyRules.MAX - 10, 100))
        assertEquals(500L, MoneyRules.taken(1000, 500))
        assertEquals(0L, MoneyRules.taken(1000, 1000))
        assertNull(MoneyRules.taken(1000, 1001))
    }

    @Test fun `parse accepts commas and P suffix`() {
        assertEquals(1000L, MoneyRules.parse("1,000P"))
        assertEquals(1000L, MoneyRules.parse(" 1000 "))
        assertNull(MoneyRules.parse("-5"))
        assertNull(MoneyRules.parse("1000000000"))
        assertNull(MoneyRules.parse(""))
    }
}
