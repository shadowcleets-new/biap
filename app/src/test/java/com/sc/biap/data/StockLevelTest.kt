package com.sc.biap.data

import org.junit.Assert.assertEquals
import org.junit.Test

class StockLevelTest {
    @Test fun lowFollowsTheChosenLevel() {
        val five = SizeInventory("L", 5, 100)
        assertEquals(StockState.HEALTHY, five.state(lowAt = 3))
        assertEquals(StockState.LOW, five.state(lowAt = 5))
        assertEquals(StockState.OUT, SizeInventory("L", 0, 100).state(lowAt = 5))
    }
}
