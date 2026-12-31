/**
 * @file ShopPlanTest.kt
 * @description Who gets a buyer-safe copy of a design, when it goes, and when an Undo brings it back.
 */
package com.sc.biap.data.company

import com.sc.biap.data.BinEntry
import com.sc.biap.data.BinType
import com.sc.biap.data.Design
import com.sc.biap.data.SizeInventory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShopPlanTest {
    private fun design(id: String, name: String = "Green", archived: Boolean = false) = Design(
        id = id,
        name = name,
        category = "Salwar Kameez",
        imageRef = "img_${id}_1.enc",
        sizeInventories = listOf(SizeInventory("L", 4, 99_500), SizeInventory("XL", 2, 99_500)),
        archivedAt = if (archived) 1L else 0L
    )

    private val all = setOf("a", "b")

    @Test fun aCopyCarriesOnlyWhatBuyersMaySee() {
        val e = ShopPlan.entryFor(design("d1"), Visibility(allBuyers = true, chosen = emptySet()), all)
        assertEquals(setOf("name", "category", "sizes", "photos", "allBuyers", "visibleTo"), e.toMap().keys)
        assertEquals(listOf("L", "XL"), e.sizes)
        assertEquals(listOf("a", "b"), e.visibleTo)
        assertEquals(listOf("img_d1_1.enc"), e.photos)
    }

    @Test fun nobodyRemovesTheCopy() {
        assertEquals(ShopChange.Delete("d1"), ShopPlan.set(design("d1"), Visibility.NOBODY, all))
    }

    @Test fun chosenBuyersOnlyIncludeActiveOnes() {
        val c = ShopPlan.set(design("d1"), Visibility(false, setOf("a", "gone")), all) as ShopChange.Put
        assertEquals(listOf("a"), c.entry.visibleTo)
    }

    @Test fun reconcileFollowsRenamesArchivingAndBuyers() {
        val current = mapOf(
            "d1" to ShopPlan.entryFor(design("d1"), Visibility(true, emptySet()), setOf("a")),
            "d2" to ShopPlan.entryFor(design("d2"), Visibility(false, setOf("b")), all),
            "d3" to ShopPlan.entryFor(design("d3"), Visibility(false, setOf("a")), all)
        )
        val changes = ShopPlan.reconcile(
            designs = listOf(design("d1"), design("d2", name = "Red"), design("d3", archived = true)),
            current = current,
            activeBuyers = all
        )
        // d1: "All my buyers" gains the new buyer b. d2: renamed. d3: archived, so removed.
        assertEquals(listOf("a", "b"), (changes.first { it.designId == "d1" } as ShopChange.Put).entry.visibleTo)
        assertEquals("Red", (changes.first { it.designId == "d2" } as ShopChange.Put).entry.name)
        assertEquals(ShopChange.Delete("d3"), changes.first { it.designId == "d3" })
    }

    @Test fun aRemovedBuyerLeavesEveryCopyAndAnOnlyBuyerCopyGoes() {
        val current = mapOf("d1" to ShopPlan.entryFor(design("d1"), Visibility(false, setOf("b")), all))
        assertEquals(listOf(ShopChange.Delete("d1")), ShopPlan.reconcile(listOf(design("d1")), current, setOf("a")))
    }

    @Test fun undoOfTheBinPutsBackExactlyWhoSawItAndOnlyANewerCopyStays() {
        for (before in listOf(Visibility(true, emptySet()), Visibility(false, setOf("b")))) {
            val old = ShopPlan.entryFor(design("d1"), before, all).copy(updatedAt = 50L)
            val binnedAt = mapOf("d1" to 100L)
            // The copy from before the bin goes even though the design is back.
            assertEquals(listOf(ShopChange.Delete("d1")), ShopPlan.reconcile(listOf(design("d1")), mapOf("d1" to old), all, binnedAt))
            val again = (ShopPlan.set(design("d1"), old.visibility, all) as ShopChange.Put).entry
            assertEquals(old.toMap(), again.toMap())
            assertTrue(ShopPlan.reconcile(listOf(design("d1")), mapOf("d1" to again.copy(updatedAt = 150L)), all, binnedAt).isEmpty())
        }
    }

    @Test fun aPendingUndoIsKeptAndReadBack() {
        val kept = listOf(PendingShare("d1", allBuyers = false, chosen = setOf("a", "b"), at = 5L), PendingShare("d2", true, emptySet(), 6L, failed = true))
        assertEquals(kept, PendingShare.decode(PendingShare.encode(kept)))
        assertTrue(PendingShare.decode("not json").isEmpty())
    }

    @Test fun aPendingUndoEndsWhenTheDesignIsTakenAwayAgain() {
        val p = PendingShare("d1", true, emptySet(), at = 100L)
        fun entry(binnedAt: Long) = BinEntry("bin-d1", BinType.DESIGN, "d1", binnedAt = binnedAt)
        assertTrue(!p.isTakenBack(design("d1"), entry(0L)))
        // Still showing the state from before the Undo.
        assertTrue(!p.isTakenBack(design("d1", archived = true), entry(90L)))
        assertTrue(p.isTakenBack(design("d1"), entry(110L)))
        assertTrue(p.isTakenBack(design("d1").copy(archivedAt = 110L), null))
    }

    @Test fun anUndoGoesByTheServersCopyNeverByMemory() {
        val limited = ShopPlan.entryFor(design("d1"), Visibility(false, setOf("a")), all).copy(updatedAt = 50L)
        val both = RemovedCopy(Visibility(true, emptySet()), at = 1_000L)
        // Limited on another phone while this one was offline: that stays, however old it looks.
        assertEquals(Visibility(false, setOf("a")), ShopPlan.whoSeesAgain(limited, both, now = 2_000L))
        // Taken down here a moment ago: known.
        assertEquals(both.visibility, ShopPlan.whoSeesAgain(null, both, now = 2_000L))
        // Gone for another reason, long ago, or before a restart of the phone: ask.
        assertEquals(null, ShopPlan.whoSeesAgain(null, null, now = 2_000L))
        assertEquals(null, ShopPlan.whoSeesAgain(null, both, now = 1_001L + RemovedCopy.FRESH_MS))
        assertEquals(null, ShopPlan.whoSeesAgain(null, both, now = 500L))
    }

    @Test fun nothingChangesWhenAllIsInStep() {
        val current = mapOf("d1" to ShopPlan.entryFor(design("d1"), Visibility(false, setOf("a")), all))
        assertTrue(ShopPlan.reconcile(listOf(design("d1")), current, all).isEmpty())
    }

    @Test fun choosingForOneBuyerAddsAndRemovesOnlyThem() {
        val current = mapOf("d1" to ShopPlan.entryFor(design("d1"), Visibility(true, emptySet()), all))
        val changes = ShopPlan.forBuyer("b", shown = setOf("d2"), designs = listOf(design("d1"), design("d2")), current = current, activeBuyers = all)
        // d1 was "All my buyers": it becomes an explicit list without b. d2 is newly shown to b.
        assertEquals(listOf("a"), (changes.first { it.designId == "d1" } as ShopChange.Put).entry.visibleTo)
        assertEquals(false, (changes.first { it.designId == "d1" } as ShopChange.Put).entry.allBuyers)
        assertEquals(listOf("b"), (changes.first { it.designId == "d2" } as ShopChange.Put).entry.visibleTo)
    }

    @Test
    fun `a design this phone does not have is checked with the server before its copy goes`() {
        val copy = ShopEntry("Green", "", emptyList(), emptyList(), allBuyers = true, visibleTo = emptyList(), updatedAt = 100L)
        val delete = ShopChange.Delete("d1")
        val current = mapOf("d1" to copy)

        assertTrue(ShopPlan.needsServerCheck(delete, emptySet(), current, emptyMap()))
        // Binned after the copy was written: known to be gone.
        assertTrue(!ShopPlan.needsServerCheck(delete, emptySet(), current, mapOf("d1" to 200L)))
        // On this phone: it was unshared or archived on purpose.
        assertTrue(!ShopPlan.needsServerCheck(delete, setOf("d1"), current, emptyMap()))
    }
}
