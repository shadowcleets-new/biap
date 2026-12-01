package com.sc.biap.util

import com.sc.biap.data.Design
import com.sc.biap.data.SizeInventory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DesignShareTest {

    private val design = Design(
        id = "a",
        name = "Liril Yellow",
        category = "Salwar Kameez",
        sizeInventories = listOf(
            SizeInventory("XL", 6, 117500),
            SizeInventory("L", 8, 115000),
            SizeInventory("XXL", 0, 119500),
            SizeInventory("3XL", 4, 122500)
        )
    )

    @Test fun onlySizesInStockSmallestFirst() {
        assertEquals("L 8 · XL 6 · 3XL 4", DesignShare.sizesInStock(design))
    }

    @Test fun priceRangeIgnoresOutOfStockAndUnpriced() {
        assertEquals("₹1,150 – ₹1,225", DesignShare.priceRange(design))
        assertNull(DesignShare.priceRange(design.copy(sizeInventories = listOf(SizeInventory("L", 3, 0)))))
    }

    @Test fun stockCountsCanBeLeftOut() {
        assertEquals("L · XL · 3XL", DesignShare.sizesInStock(design, withCounts = false))
        assertEquals(
            "Liril Yellow\nSizes: L · XL · 3XL\nPrice: ₹1,150 – ₹1,225",
            DesignShare.caption(design, ShareOptions(prices = true, stockCounts = false))
        )
    }

    @Test fun captionHonoursThePriceChoice() {
        assertEquals("Liril Yellow\nSizes: L 8 · XL 6 · 3XL 4", DesignShare.caption(design, ShareOptions(prices = false, stockCounts = true)))
        assertEquals(
            "Liril Yellow\nSizes: L 8 · XL 6 · 3XL 4\nPrice: ₹1,150 – ₹1,225",
            DesignShare.caption(design, ShareOptions(prices = true, stockCounts = true))
        )
        assertEquals(
            "Liril Yellow\nSizes: Currently out of stock",
            DesignShare.caption(design.copy(sizeInventories = emptyList()), ShareOptions())
        )
    }
}
