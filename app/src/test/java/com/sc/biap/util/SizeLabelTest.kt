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
}
