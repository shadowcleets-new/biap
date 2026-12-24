/**
 * @file BinRestoreTest.kt
 * @description When something in the bin may come back, and what the Bin screen lists.
 */
package com.sc.biap.data

import com.sc.biap.ui.settings.BinKind
import com.sc.biap.ui.settings.binItems
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BinRestoreTest {
    private val lines = listOf(OrderLine("d1", "L", 2, 0), OrderLine("d1", "L", 1, 0))

    private fun refusal(design: StockedDesign?) = BinRestore.orderRefusal(lines, mapOf("d1" to design))

    @Test fun anOrderComesBackOnlyWithEveryPieceThere() {
        assertNull(refusal(StockedDesign("Liril", false, mapOf("L" to 3))))
        // Both lines of one size are counted together.
        assertEquals("Liril has 2 left in size L, and the order needs 3", refusal(StockedDesign("Liril", false, mapOf("L" to 2))))
        assertEquals("Liril no longer has size L", refusal(StockedDesign("Liril", false, mapOf("XL" to 9))))
        assertEquals("Liril is in the bin. Restore the design first.", refusal(StockedDesign("Liril", true, mapOf("L" to 9))))
        assertNotNull(refusal(null))
    }

    private val design = Design("d1", "Liril", "Salwar Kameez", imageRef = "a", extraImages = listOf(DesignPhoto(ref = "c")))

    private fun photo(ref: String, position: Int) = Bin.moveIn(null, "p", BinType.PHOTO, ref, 5, "d1", Bin.photoPayload(DesignPhoto(ref = ref), position).toString())

    @Test fun aPhotoGoesBackWhereItWasOrLast() {
        assertEquals(listOf("a", "b", "c"), BinRestore.withPhoto(design, photo("b", 1), 9).photos.map { it.ref })
        assertEquals(listOf("a", "c", "b"), BinRestore.withPhoto(design, photo("b", 4), 9).photos.map { it.ref })
        assertEquals(listOf("a", "c"), BinRestore.withPhoto(design, photo("c", 0), 9).photos.map { it.ref })
        val full = design.copy(extraImages = listOf("c", "d", "e", "f").map { DesignPhoto(ref = it) })
        assertNotNull(BinRestore.photoRefusal(full, photo("b", 1)))
        assertNull(BinRestore.photoRefusal(full, photo("c", 1)))
    }

    @Test fun theBinListsEveryKindNewestFirstAndSkipsPartsOfADesignThatIsGone() {
        val order = Order("o1", 0, lines)
        val data = BusinessIntelligenceData(
            designs = listOf(design),
            bin = listOf(
                Bin.moveIn(null, "bin-o1", BinType.ORDER, "o1", 1, payload = Json.encodeToString(order)),
                photo("b", 1),
                Bin.moveIn(null, "gone", BinType.SIZE, "S", 6, "purged"),
                Bin.moveIn(null, "bin-activity-Katha", BinType.ACTIVITY, "Katha", 7, payload = Bin.activityPayload("Katha", listOf("k1")).toString()),
                Bin.restore(Bin.moveIn(null, "back", BinType.KARIGAR, "k1", 8), 9),
                Bin.moveIn(null, "later", "voice", "x", 10)
            )
        )
        val items = binItems(data)
        assertEquals(listOf(BinKind.WORKSHOP, BinKind.PARTS, BinKind.ORDERS), items.map { it.kind })
        assertEquals("Activity · 1 karigar", items[0].detail)
        assertEquals("Photo of Liril", items[1].title)
        assertEquals("3 pieces · Liril", items[2].detail)
    }
}
