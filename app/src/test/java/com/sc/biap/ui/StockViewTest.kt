package com.sc.biap.ui

import com.sc.biap.data.Design
import com.sc.biap.data.SizeInventory
import com.sc.biap.ui.main.MoveWatch
import com.sc.biap.ui.main.StockView
import com.sc.biap.ui.main.movedMessage
import com.sc.biap.ui.main.stockView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StockViewTest {
    private fun design(vararg stock: Int, archivedAt: Long = 0L) = Design(
        id = "d",
        name = "d",
        category = "c",
        sizeInventories = stock.mapIndexed { i, n -> SizeInventory(size = "S$i", stock = n, price = 0L) },
        archivedAt = archivedAt
    )

    @Test fun everyDesignIsInExactlyOneView() {
        assertEquals(StockView.IN_STOCK, design(0, 1).stockView())
        assertEquals(StockView.OUT_OF_STOCK, design(0, 0).stockView())
        assertEquals(StockView.OUT_OF_STOCK, design().stockView())
        assertEquals(StockView.ARCHIVED, design(5, archivedAt = 1L).stockView())
        assertEquals(StockView.ARCHIVED, design(0, archivedAt = 1L).stockView())
    }

    @Test fun saysWhereDesignsWent() {
        val a = design(0).copy(id = "a", name = "Red")
        val b = design(0).copy(id = "b", name = "Ivory")
        val out = mapOf("a" to StockView.OUT_OF_STOCK, "b" to StockView.OUT_OF_STOCK)
        val wasIn = mapOf("a" to StockView.IN_STOCK, "b" to StockView.IN_STOCK)
        assertEquals("Red moved to Out of stock", movedMessage(listOf(a), wasIn, out))
        assertEquals("2 designs moved to Out of stock", movedMessage(listOf(a, b), wasIn, out))
        assertEquals("Red is under Out of stock", movedMessage(listOf(a), emptyMap(), out))
        assertNull(movedMessage(listOf(a), out, out))
        assertNull(movedMessage(listOf(a), mapOf("a" to StockView.ARCHIVED), out))
    }

    @Test fun onlyThisPhonesOwnChangesAreAnnounced() {
        val sold = design(0)
        val stocked = design(3)
        val soldStock = mapOf("d" to mapOf("S0" to 0))
        val watch = MoveWatch()

        // First sign-in: an empty phone, then the company's records.
        assertNull(watch.next(emptyList(), emptyMap()))
        assertNull(watch.next(listOf(sold), soldStock))
        // Restocked and sold out again here, back to exactly what had arrived.
        assertEquals("d moved to In stock", watch.next(listOf(stocked), soldStock))
        assertEquals("d moved to Out of stock", watch.next(listOf(sold), soldStock))
        // Another phone restocks it.
        assertNull(watch.next(listOf(stocked), mapOf("d" to mapOf("S0" to 3))))
        // Another account: nothing to compare with.
        assertNull(watch.next(null, emptyMap()))
        assertNull(watch.next(listOf(sold), emptyMap()))
    }
}
