package com.sc.biap.reminders

import com.sc.biap.data.Batch
import com.sc.biap.data.BusinessIntelligenceData
import com.sc.biap.data.Design
import com.sc.biap.data.Order
import com.sc.biap.data.OrderLine
import com.sc.biap.data.SizeInventory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetSnapshotTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 400 * day

    private fun design(id: String, vararg stock: Pair<String, Int>) =
        Design(id = id, name = "Design $id", category = "Kurti", sizeInventories = stock.map { SizeInventory(it.first, it.second, 100) })

    private fun made(id: String) = Batch("b$id", id, "L", 1, 10, 0, 100, createdAt = now - 60 * day)
    private fun sold(id: String, qty: Int) = Order("o$id", now - day, listOf(OrderLine(id, "L", qty, 100)))

    private val data = BusinessIntelligenceData(
        designs = listOf(
            design("slow", "3XL" to 1, "L" to 10),
            design("fast", "L" to 0, "XL" to 2, "5XL" to 9),
            design("fine", "L" to 10),
        ),
        batches = listOf(made("slow"), made("fast")),
        orders = listOf(sold("slow", 2), sold("fast", 12)),
    )

    @Test fun countsAndSizesInGarmentOrder() {
        val s = WidgetSnapshots.build(data, syncedAt = 0, names = false, now = now)
        assertEquals(3, s.designs)
        assertEquals(2, s.attention)
        assertEquals(listOf("L", "XL", "3XL"), s.sizes.map { it.size })
        assertEquals(SizeShort("L", 0, 1), s.sizes.first())
    }

    @Test fun namesOffStoresNoNames() {
        assertTrue(WidgetSnapshots.build(data, 0, names = false, now = now).top.isEmpty())
    }

    @Test fun namesOnRanksFastestSellingFirst() {
        val top = WidgetSnapshots.build(data, 0, names = true, now = now).top
        assertEquals(listOf("fast", "slow"), top.map { it.id })
        assertEquals("L out", top[0].label)
        assertEquals("3XL low", top[1].label)
    }

    @Test fun staleAfterTwoDays() {
        val s = WidgetSnapshots.build(data, syncedAt = now - 3 * day, names = false, now = now)
        assertTrue(s.isStale(now))
        assertTrue(!s.copy(syncedAt = now - day).isStale(now))
    }
}
