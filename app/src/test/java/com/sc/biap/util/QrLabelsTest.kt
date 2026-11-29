package com.sc.biap.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrLabelsTest {
    @Test fun roundTripsDesignAndSize() {
        assertEquals("abc-1" to "XL", QrLabels.parse(QrLabels.payload("abc-1", "XL")))
        assertEquals("abc-1" to null, QrLabels.parse(QrLabels.payload("abc-1")))
        assertEquals("a b/c" to "3 XL", QrLabels.parse(QrLabels.payload("a b/c", "3 XL")))
    }

    @Test fun rejectsForeignCodes() {
        assertNull(QrLabels.parse("https://example.com"))
        assertNull(QrLabels.parse("biap://design/"))
    }
}
