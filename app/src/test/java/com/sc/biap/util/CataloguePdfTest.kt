package com.sc.biap.util

import com.sc.biap.data.Design
import com.sc.biap.data.SizeInventory
import org.junit.Assert.assertEquals
import org.junit.Test

class CataloguePdfTest {
    @Test fun onlyActiveDesignsWithStockByName() {
        fun d(id: String, name: String, stock: Int, archived: Long = 0) =
            Design(id, name, "Salwar Kameez", sizeInventories = listOf(SizeInventory("L", stock, 100)), archivedAt = archived)
        val picked = CataloguePdf.designsFor(
            listOf(d("1", "banarasi", 2), d("2", "Anarkali", 1), d("3", "Out", 0), d("4", "Old", 5, archived = 9))
        )
        assertEquals(listOf("Anarkali", "banarasi"), picked.map { it.name })
    }
}
