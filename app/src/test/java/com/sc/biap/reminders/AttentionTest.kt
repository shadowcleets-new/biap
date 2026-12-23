package com.sc.biap.reminders

import com.sc.biap.data.CatalogueSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class AttentionTest {
    @Test fun wording() {
        assertEquals("All designs stocked", Attention.headline(CatalogueSummary(0, 0, 0)))
        assertEquals("1 design needs attention", Attention.headline(CatalogueSummary(1, 0, 1)))
        assertEquals("20 designs need attention", Attention.headline(CatalogueSummary(20, 3, 17)))
        assertEquals("17 running low · 3 out of stock", Attention.detail(CatalogueSummary(20, 3, 17)))
        assertEquals("", Attention.detail(CatalogueSummary(0, 0, 0)))
    }
}
