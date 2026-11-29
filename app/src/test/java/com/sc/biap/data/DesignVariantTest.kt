package com.sc.biap.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignVariantTest {

    @Test fun variantKeepsTheRecipeButNotStockOrPhotos() {
        val original = Design(
            id = "a", name = "Liril", category = "Salwar Kameez",
            imagePath = "/p/cover.jpg", imageRef = "designs/a/1.jpg",
            sizeInventories = listOf(SizeInventory("L", 8, 115000), SizeInventory("XL", 6, 117500)),
            customFields = mapOf("Top - Fabric" to "Rayon"),
            karigars = listOf("Deen Mohd."),
            archivedAt = 5L,
        )
        val copy = original.asVariant("b", now = 10L)

        assertEquals("b", copy.id)
        assertEquals("Liril (copy)", copy.name)
        assertEquals(listOf(0, 0), copy.sizeInventories.map { it.stock })
        assertEquals(listOf(115000L, 117500L), copy.sizeInventories.map { it.price })
        assertEquals(original.customFields, copy.customFields)
        assertEquals(original.karigars, copy.karigars)
        assertTrue(copy.photos.isEmpty())
        assertEquals(false, copy.isArchived)
    }
}
