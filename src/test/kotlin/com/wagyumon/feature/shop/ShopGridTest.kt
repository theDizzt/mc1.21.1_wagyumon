package com.wagyumon.feature.shop

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ShopGridTest {
    @Test fun visibleCellsMatchClicks() {
        for (width in listOf(304, 360, 420)) for (height in listOf(224, 260, 310)) {
            val grid = ShopGrid(width, height, 53, 0)
            assertTrue(grid.bottom <= height - 54)
            assertTrue(width - grid.right >= 110)
            for (r in 0..grid.limit) {
                grid.firstRow = r
                for (i in grid.first until grid.end) {
                    val x = grid.x + (i - grid.first) % grid.columns * grid.cell
                    val y = grid.y + (i - grid.first) / grid.columns * grid.cell
                    assertEquals(i, grid.hit(x, y))
                    assertEquals(i, grid.hit(x + grid.cell - 3, y + grid.cell - 3))
                    assertNull(grid.hit(x + grid.cell - 1, y))
                }
            }
            assertEquals(53, grid.end)
            assertNull(grid.hit(grid.right - 4, grid.bottom - 4))
            assertEquals(grid.bottom, grid.thumbY + grid.thumbHeight)
        }
    }

    @Test fun emptyAndShrinkingCatalogs() {
        val empty = ShopGrid(304, 224, 0, 99)
        assertEquals(0, empty.firstRow)
        assertNull(empty.hit(empty.x, empty.y))
        val grid = ShopGrid(304, 224, 16, 99)
        assertEquals(1, grid.firstRow)
        grid.firstRow = -1
        assertEquals(0, grid.firstRow)
    }
}
