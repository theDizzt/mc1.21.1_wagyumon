package com.wagyumon.feature.shop

import com.wagyumon.feature.economy.MoneyRules
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ShopRulesTest {
    @Test fun `totals reject bad quantities and overflow`() {
        assertEquals(2000L, ShopRules.total(200, 10))
        assertNull(ShopRules.total(200, 0))
        assertNull(ShopRules.total(200, ShopRules.MAX_QUANTITY + 1))
        assertNull(ShopRules.total(MoneyRules.MAX, 2))
        assertNull(ShopRules.total(0, 1))
    }

    @Test fun `item counts stay within one inventory`() {
        assertEquals(30, ShopRules.items(3, 10))
        assertEquals(ShopRules.MAX_ITEMS, ShopRules.items(64, 36))
        assertNull(ShopRules.items(64, 37))
        assertNull(ShopRules.items(0, 1))
    }

    @Test fun `sellable and affordable quantities`() {
        assertEquals(3, ShopRules.sellable(10, 3))
        assertEquals(0, ShopRules.sellable(2, 3))
        assertEquals(5, ShopRules.affordable(1000, 200, 1))
        assertEquals(36, ShopRules.affordable(MoneyRules.MAX, 1, 64))
        assertEquals(0, ShopRules.affordable(100, 200, 1))
    }

    @Test fun `badge gate`() {
        assertTrue(ShopRules.visible(ShopEntry(badges = 0), 0))
        assertFalse(ShopRules.visible(ShopEntry(badges = 3), 2))
        assertTrue(ShopRules.visible(ShopEntry(badges = 3), 3))
    }
}
