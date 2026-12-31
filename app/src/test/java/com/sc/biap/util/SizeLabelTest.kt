package com.sc.biap.util

import org.junit.Assert.assertEquals
import org.junit.Test

class SizeLabelTest {
    @Test fun xxlShowsAs2xlAndTypedBack() {
        assertEquals("2XL", SizeUtils.label("XXL"))
        assertEquals("3XL", SizeUtils.label("3XL"))
        assertEquals("Stock 2XL: 3 → 2", SizeUtils.labels("Stock XXL: 3 → 2"))
        assertEquals("XXL", SizeUtils.stored(" 2xl"))
        assertEquals("XL", SizeUtils.stored("xl"))
    }

    @Test fun sizesRunSmallToLargeThenNumbersThenCustomNames() {
        assertEquals(
            listOf("XS", "S", "M", "L", "XL", "XXL", "3XL", "4XL", "8", "36", "42", "FREE", "KIDS"),
            SizeUtils.sortSizes(listOf("KIDS", "42", "3XL", "L", "8", "M", "S", "FREE", "XL", "XXL", "36", "4XL", "XS"))
        )
        // The stored and the shown spelling are the same rung.
        assertEquals(listOf("XL", "2xl", "3XL"), SizeUtils.sortSizes(listOf("3XL", "2xl", "XL")))
        assertEquals(listOf("M" to 1, "XL" to 2), SizeUtils.bySize(listOf("XL" to 2, "M" to 1)) { it.first })
    }
}
