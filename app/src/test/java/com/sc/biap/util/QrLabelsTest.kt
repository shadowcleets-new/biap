package com.sc.biap.util

import com.sc.biap.data.Design
import com.sc.biap.data.SizeInventory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrLabelsTest {
    @Test fun roundTripsDesignAndSize() {
        assertEquals("abc-1" to "XL", QrLabels.parse(QrLabels.payload("abc-1", "XL")))
        assertEquals("abc-1" to null, QrLabels.parse(QrLabels.payload("abc-1")))
        assertEquals("a b/c" to "3 XL", QrLabels.parse(QrLabels.payload("a b/c", "3 XL")))
    }

    @Test fun oneLabelForTheDesignAndTheChosenNumberOfEachSize() {
        val design = Design("d", "Rose", "Kurti", sizeInventories = listOf(SizeInventory("3XL", 1, 0), SizeInventory("M", 1, 0)))
        assertEquals(listOf(null, "M", "M", "3XL", "3XL"), QrLabels.labelsFor(design, 2))
        assertEquals(listOf(null), QrLabels.labelsFor(design, 0))
        assertEquals(1, QrLabels.pagesFor(21))
        assertEquals(2, QrLabels.pagesFor(22))
    }

    @Test fun rejectsForeignCodes() {
        assertNull(QrLabels.parse("https://example.com"))
        assertNull(QrLabels.parse("biap://design/"))
    }
}
