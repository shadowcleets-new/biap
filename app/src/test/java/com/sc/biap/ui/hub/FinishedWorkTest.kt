package com.sc.biap.ui.hub

import com.sc.biap.data.JobWork
import com.sc.biap.data.SampleOutcome
import com.sc.biap.data.WorkKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the Finished filter lists, and what it says about each lot. */
class FinishedWorkTest {
    private fun row(id: String, lot: String, sent: Int, received: Int, closed: Long = 0, kind: WorkKind = WorkKind.PRODUCTION) = JobWork(
        id = id,
        lotId = lot,
        designId = "d",
        karigar = "Ramesh",
        kind = kind,
        sentQuantity = sent,
        receivedQuantity = received,
        sentAt = 1,
        lastReceivedAt = 5,
        closedAt = closed
    )

    @Test
    fun `missing pieces are counted across every size of the lot`() {
        val lot = finishedLots(listOf(row("a", "l1", 20, 20), row("b", "l1", 20, 18, closed = 9))).single()
        assertEquals("38 of 40 came back, 2 missing", finishedText(lot))
        assertEquals(9L, lot.finishedAt)
    }

    @Test
    fun `a lot that is all back is finished without being closed by hand`() {
        assertEquals("All 20 came back", finishedText(finishedLots(listOf(row("a", "l1", 20, 20))).single()))
    }

    @Test
    fun `a lot with one size still out is not finished`() {
        assertTrue(finishedLots(listOf(row("a", "l1", 20, 20), row("b", "l1", 20, 18))).isEmpty())
    }

    @Test
    fun `a sample is finished once it is judged`() {
        val waiting = row("s", "l2", 1, 1, kind = WorkKind.SAMPLE)
        assertTrue(finishedLots(listOf(waiting)).isEmpty())
        val rejected = waiting.copy(outcome = SampleOutcome.REJECTED, closedAt = 7)
        assertEquals("Rejected", finishedText(finishedLots(listOf(rejected)).single()))
    }

    @Test
    fun `the newest comes first`() {
        assertEquals(listOf("new", "old"), finishedLots(listOf(row("a", "old", 2, 1, closed = 6), row("b", "new", 2, 1, closed = 8))).map { it.lotId })
    }
}
