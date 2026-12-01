package com.sc.biap.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DesignHistoryTest {

    private val base = Design(
        id = "a",
        name = "Liril",
        category = "Salwar Kameez",
        sizeInventories = listOf(SizeInventory("L", 8, 115000), SizeInventory("XL", 6, 117500)),
        customFields = mapOf("Top - Fabric" to "Rayon"),
        karigars = listOf("Deen Mohd.")
    )

    @Test fun createdAndUnchanged() {
        assertEquals(listOf("Created"), DesignHistory.describe(null, base))
        assertEquals(emptyList<String>(), DesignHistory.describe(base, base.copy(updatedAt = 99)))
    }

    @Test fun describesEachKindOfEdit() {
        val edited = base.copy(
            name = "Liril Yellow",
            sizeInventories = listOf(SizeInventory("L", 9, 120000), SizeInventory("3XL", 2, 125000)),
            customFields = mapOf("Top - Fabric" to "Cotton", "Occasion" to "Festive"),
            karigars = listOf("Babli"),
            archivedAt = 5
        )
        assertEquals(
            listOf(
                "Name: Liril → Liril Yellow",
                "Size added: 3XL",
                "Size removed: XL",
                "Price L: ₹1,150 → ₹1,200",
                "Stock L: 8 → 9",
                "Occasion: — → Festive",
                "Top - Fabric: Rayon → Cotton",
                "Karigar added: Babli",
                "Karigar removed: Deen Mohd.",
                "Archived"
            ),
            DesignHistory.describe(base, edited)
        )
    }

    @Test fun mergeUnionsCapsAndDropsDeleted() {
        val a = DesignChange("1", "a", at = 10, summary = "x")
        val b = DesignChange("2", "a", at = 20, summary = "y")
        val gone = DesignChange("3", "gone", at = 5, summary = "z")
        val merged = DesignHistory.merge(listOf(a, gone), listOf(a, b), deletedDesigns = mapOf("gone" to 6L))
        assertEquals(listOf("2", "1"), merged.map { it.id })

        val many = (1..150).map { DesignChange("c$it", "a", at = it.toLong(), summary = "") }
        val capped = DesignHistory.merge(many, emptyList(), emptyMap())
        assertEquals(DesignHistory.MAX_PER_DESIGN, capped.size)
        assertEquals(150L, capped.first().at)
    }
}
