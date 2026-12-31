/**
 * @file OrderRequestsTest.kt
 * @description What the supplier and the shop are told about a request, and what may open one.
 */
package com.sc.biap.ui.orders

import com.sc.biap.data.BusinessIntelligenceData
import com.sc.biap.data.Design
import com.sc.biap.data.SizeInventory
import com.sc.biap.data.company.ComparedLine
import com.sc.biap.data.company.OrderRequest
import com.sc.biap.data.company.RequestLine
import com.sc.biap.reminders.LaunchLink
import com.sc.biap.ui.buyer.requestTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrderRequestsTest {
    private val large = RequestLine("d1", "Rose", "L", 6)
    private val medium = RequestLine("d1", "Rose", "M", 4)

    private fun request(status: String, lines: List<RequestLine>, asked: List<RequestLine> = lines) = OrderRequest("r1", "Lakshmi", status, lines, "", 0L, asked)

    @Test
    fun `a reduced request says so and marks what changed`() {
        val reduced = request("ACCEPTED", listOf(large), asked = listOf(large, medium))

        assertEquals("6 of 10 accepted", requestTitle(reduced))
        assertEquals(listOf(ComparedLine(large, 6, 6), ComparedLine(medium, 4, 0)), reduced.compared())
    }

    @Test
    fun `a size the supplier added is listed and never read as fewer`() {
        val extra = request("ACCEPTED", listOf(large, medium), asked = listOf(large))

        assertEquals("10 pieces accepted, you asked for 6", requestTitle(extra))
        assertEquals(ComparedLine(medium, 0, 4), extra.compared().last())
    }

    @Test
    fun `an unchanged or undecided request keeps the plain title`() {
        assertEquals("6 pieces · Accepted", requestTitle(request("ACCEPTED", listOf(large))))
        assertEquals("6 pieces · Sent", requestTitle(request("SENT", listOf(large))))
    }

    @Test
    fun `names are listed once and shortened`() {
        assertEquals("Rose", shortList(listOf("Rose", "Rose")))
        assertEquals("Rose and Lily", shortList(listOf("Rose", "Lily")))
        assertEquals("Rose, Lily and 2 more", shortList(listOf("Rose", "Lily", "Jasmine", "Lotus")))
    }

    @Test
    fun `a design or size that is gone has no stock`() {
        val live = mapOf("d1" to Design("d1", "Rose", "Kurti", sizeInventories = listOf(SizeInventory("L", 3, 0L))))

        assertEquals(3, stockOf(live, large))
        assertEquals(0, stockOf(live, medium))
        assertEquals(0, stockOf(emptyMap(), large))
    }

    @Test
    fun `an edited order lists its own designs first`() {
        val stock = listOf(SizeInventory("L", 3, 0L))
        val data = BusinessIntelligenceData(designs = listOf("a", "b", "c").map { Design(it, it, "Kurti", sizeInventories = stock) })

        assertEquals(listOf("c", "a", "b"), pickable(data, "", setOf("c"), first = setOf("c")).map { it.id })
        assertEquals(listOf("a", "b", "c"), pickable(data, "", setOf("c")).map { it.id })
    }

    @Test
    fun `only a plain request id from a notification is believed`() {
        assertEquals("aB3_-x", LaunchLink.requestId("aB3_-x"))
        assertNull(LaunchLink.requestId(null))
        assertNull(LaunchLink.requestId(""))
        assertNull(LaunchLink.requestId("../designs/d1"))
        assertNull(LaunchLink.requestId("a".repeat(65)))
    }
}
