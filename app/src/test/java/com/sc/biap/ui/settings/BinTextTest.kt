package com.sc.biap.ui.settings

import com.sc.biap.data.BinEntry
import org.junit.Assert.assertEquals
import org.junit.Test

/** The question asked before the bin is emptied. */
class BinTextTest {
    private fun item(title: String) = BinItem(BinEntry(title, "karigar", title, binnedAt = 1, serverAt = 1), BinKind.WORKSHOP, title, "")

    @Test
    fun `every item is counted once and named`() {
        assertEquals("1 item is deleted forever: Ramesh.", emptyBinText(listOf(item("Ramesh"))))
        assertEquals("2 items are deleted forever: Ramesh and Suresh.", emptyBinText(listOf(item("Ramesh"), item("Suresh"))))
    }

    @Test
    fun `a long list is cut short with a count`() {
        assertEquals("A, B, C and 2 more", namesText(listOf("A", "B", "C", "D", "E")))
        assertEquals("A, B and C", namesText(listOf("A", "B", "C")))
        assertEquals("", namesText(emptyList()))
    }
}
