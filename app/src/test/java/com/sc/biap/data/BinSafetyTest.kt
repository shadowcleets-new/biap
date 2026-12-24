/**
 * @file BinSafetyTest.kt
 * @description Nothing restorable is written over, deleted early or left unreachable.
 */
package com.sc.biap.data

import com.sc.biap.data.company.BinDocs
import com.sc.biap.data.company.BinPurge
import com.sc.biap.data.company.Caps
import com.sc.biap.data.company.ShopPlan
import com.sc.biap.ui.hub.workDesigns
import com.sc.biap.ui.orders.pickable
import com.sc.biap.ui.settings.binItems
import com.sc.biap.ui.settings.partLosses
import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Nothing restorable is written over, deleted early or left unreachable. */
class BinSafetyTest {
    @get:Rule val temp = TemporaryFolder()

    private val design = Design(
        "d1",
        "Anarkali",
        "Salwar Kameez",
        sizeInventories = listOf(SizeInventory("L", 40, 100), SizeInventory("XL", 2, 200)),
        customFields = mapOf("Fabric" to "Silk"),
        updatedAt = 1
    )
    private val without = design.copy(sizeInventories = listOf(SizeInventory("XL", 2, 200)), customFields = emptyMap())

    private fun removed(before: Design, existing: List<BinEntry>, now: Long) = Bin.removedParts(before, without, now, existing.associateBy { it.id })

    @Test fun removingTheSameNameAgainKeepsTheEarlierRemoval() {
        val first = removed(design, emptyList(), 10)
        val again = design.copy(sizeInventories = listOf(SizeInventory("L", 3, 150), SizeInventory("XL", 2, 200)), customFields = mapOf("Fabric" to "Cotton"))
        val second = removed(again, first, 20)
        assertEquals(listOf("bin-d1-size-L~20", "bin-d1-attribute-Fabric~20"), second.map { it.id })
        val all = Bin.merge(first, second)
        assertEquals(listOf("Cotton", "Silk"), all.filter { it.type == BinType.ATTRIBUTE }.mapNotNull { Bin.text(Bin.payloadOf(it), "value") }.sorted())
        assertEquals(listOf(100L, 150L), all.filter { it.type == BinType.SIZE }.map { Bin.number(Bin.payloadOf(it), "price") }.sorted())
        // Restored in between: the same entry is used again.
        assertEquals("bin-d1-size-L", removed(again, first.map { Bin.restore(it, 15) }, 20).first().id)
        // Purging one of the two must not strip the count the other comes back with.
        val sizes = all.filter { it.type == BinType.SIZE }
        assertEquals(listOf(sizes[1]), BinPurge.sameSize(all, sizes[0]))
    }

    @Test fun anOlderAppsSecondRemovalGetsItsOwnEntryToo() {
        val owner = Caps(editCatalogue = true, seePrices = true, seeWorkshop = true, manageSettings = true)
        fun record(sizes: List<String>, at: Long) = JsonObject(
            mapOf(
                "name" to JsonPrimitive("Anarkali"),
                "sizes" to JsonArray(sizes.map(::JsonPrimitive)),
                "stock" to JsonObject(sizes.associateWith { JsonPrimitive(3) }),
                "updatedAt" to JsonPrimitive(at)
            )
        )
        val earlier = removed(design, emptyList(), 10)
        val seen = BinDocs.removalsSeen(mapOf("designs/d1" to record(listOf("L"), 20)), mapOf("designs/d1" to record(emptyList(), 30)), earlier, owner)
        assertEquals(listOf("bin-d1-size-L~30"), seen.map { it.id })
    }

    @Test fun removingAnActivityAgainStillOwesItToTheEarlierKarigars() {
        val first = Bin.moveIn(null, "bin-activity-Dyeing", BinType.ACTIVITY, "Dyeing", 10, payload = Bin.activityPayload("Dyeing", listOf("a", "b")).toString())
        assertEquals(listOf("a", "b"), Bin.activityOwed(first))
        val restored = Bin.restore(first.copy(payload = Bin.activityPayload("Dyeing", listOf("a", "b"), listOf("b")).toString()), 20)
        assertEquals(listOf("b"), Bin.activityOwed(restored))
        assertTrue(Bin.activityOwed(first.copy(purgedAt = 30)).isEmpty())
    }

    @Test fun whatAPurgeWouldDestroyIsRestoredOnlyOnline() {
        fun entry(type: String, serverAt: Long) = BinEntry("bin-x", type, "x", binnedAt = 1, serverAt = serverAt)
        assertTrue(listOf(BinType.DESIGN, BinType.PHOTO, BinType.KARIGAR, BinType.ACTIVITY).all { BinRestore.needsServer(entry(it, 5)) })
        // Not yet in the company, so nobody can have purged it: Undo still works offline.
        assertFalse(BinRestore.needsServer(entry(BinType.DESIGN, 0)))
        assertFalse(BinRestore.needsServer(entry(BinType.ATTRIBUTE, 5)))
    }

    @Test fun buyerCopiesAreComparedWithTheServersTimeNotAPhones() {
        val entry = BinEntry("bin-d1", BinType.DESIGN, "d1", lastBinnedAt = 9_000_000, serverAt = 500)
        assertEquals(mapOf("d1" to 500L), ShopPlan.binnedAt(listOf(entry)))
    }

    @Test fun aBinnedDesignOnAnOrderIsListedWithNothingToAdd() {
        val data = BusinessIntelligenceData(binned = listOf(design.copy(archivedAt = 5)))
        assertTrue(pickable(data, "", emptySet()).isEmpty())
        val row = pickable(data, "anar", setOf("d1")).single()
        assertEquals("Anarkali · In bin", row.name)
        assertEquals(listOf(0, 0), row.sizeInventories.map { it.stock })
    }

    @Test fun workOutOnABinnedOrDeletedDesignIsStillNamed() {
        val named = workDesigns(BusinessIntelligenceData(binned = listOf(design)))
        assertEquals("Anarkali · In bin", named["d1"]!!.name)
        assertEquals("Deleted design", JobWork(id = "j", designId = "gone", karigar = "k", kind = WorkKind.ALTERATION, sentQuantity = 1, sentAt = 1).titleOr(null))
    }

    @Test fun emptyingTheBinNamesTheStockOfRemovedSizes() {
        val entries = removed(design, emptyList(), 10)
        val data = BusinessIntelligenceData(designs = listOf(without), bin = entries)
        assertEquals(" Removed sizes lose 40 pieces of stock.", partLosses(binItems(data), data))
        // Added again since: that count is the new size's and stays.
        val back = data.copy(designs = listOf(design))
        assertEquals("", partLosses(binItems(back), back))
    }

    @Test fun discardedOfflineDataIsSetAsideWholeAndComesBack() {
        val dir = temp.root
        File(dir, DiscardedData.GUEST).writeText("db")
        File(dir, "${DiscardedData.GUEST}-wal").writeText("journal")
        val name = DiscardedData.fileName(1000, 3)
        assertTrue(DiscardedData.move(dir, DiscardedData.GUEST, name))
        assertFalse(File(dir, DiscardedData.GUEST).exists())
        assertEquals(listOf(DiscardedData.Item(name, 1000, 3)), DiscardedData.list(dir))
        assertEquals("journal", File(dir, "$name-wal").readText())

        // Never written over new offline data.
        File(dir, DiscardedData.GUEST).writeText("newer")
        assertFalse(DiscardedData.move(dir, name, DiscardedData.GUEST))
        assertFalse(DiscardedData.delete(dir, DiscardedData.GUEST))
        assertEquals("newer", File(dir, DiscardedData.GUEST).readText())

        assertNull(DiscardedData.parse(DiscardedData.restoredName(name)))
        assertTrue(DiscardedData.delete(dir, name))
        assertFalse(File(dir, "$name-wal").exists())
        assertTrue(DiscardedData.list(dir).isEmpty())
    }
}
