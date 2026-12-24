/**
 * @file CompanyDocsTest.kt
 * @description Tests for CompanyDocs.
 */
package com.sc.biap.data.company

import com.sc.biap.data.AccessLevel
import com.sc.biap.data.Batch
import com.sc.biap.data.BusinessIntelligenceData
import com.sc.biap.data.Design
import com.sc.biap.data.DesignChange
import com.sc.biap.data.DesignPhoto
import com.sc.biap.data.Karigar
import com.sc.biap.data.Order
import com.sc.biap.data.OrderLine
import com.sc.biap.data.SizeInventory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanyDocsTest {
    private val owner = Caps(editCatalogue = true, seePrices = true, seeWorkshop = true, manageSettings = true)
    private val staff = Caps(editCatalogue = true, seePrices = false, seeWorkshop = false, manageSettings = false)
    private val settings = CompanySettings(listOf("L", "XL"), 3)

    private val design = Design(
        id = "d1", name = "Green Patti", category = "Salwar Kameez",
        imagePath = "/local/cover.jpg", imageRef = "img_d1_1.enc", imageUpdatedAt = 5,
        sizeInventories = listOf(SizeInventory("L", 3, 99500), SizeInventory("XXL", 0, 105000)),
        customFields = mapOf("Fabric" to "Cotton"), karigars = listOf("Salim"),
        extraImages = listOf(DesignPhoto(localPath = "/local/2.jpg", ref = "img_d1_2.enc")),
        updatedAt = 10
    )
    private val data = BusinessIntelligenceData(
        designs = listOf(design),
        deletedDesigns = mapOf("gone" to 20L),
        batches = listOf(Batch("b1", "d1", "L", 1, 10, 3, 50000, createdAt = 1, updatedAt = 2)),
        orders = listOf(Order("o1", 3, listOf(OrderLine("d1", "L", 2, 99500)), updatedAt = 4)),
        deletedOrders = mapOf("o0" to 9L),
        karigars = listOf(Karigar("k1", "Salim", listOf("Embroidery"), updatedAt = 1)),
        activities = mapOf("Embroidery" to 1L),
        globalCustomFields = setOf("Fabric"), globalCustomFieldsMetadata = mapOf("Fabric" to 1L),
        designHistory = listOf(DesignChange("c1", "d1", 7, "u1", "Stock L: 5 → 3\nPrice L: ₹900 → ₹995\nKarigar added: Salim"))
    )

    @Test fun ownerRoundTripLosesNothing() {
        val docs = CompanyDocs.toDocs(data, settings, owner, "u1", emptyMap())
        val back = CompanyDocs.fromDocs(docs, data, owner)
        assertEquals(data.designs, back.designs)
        assertEquals(data.batches, back.batches)
        assertEquals(data.orders, back.orders)
        assertEquals(data.karigars, back.karigars)
        assertEquals(data.activities, back.activities)
        assertEquals(data.designHistory, back.designHistory)
        assertEquals(mapOf("gone" to 20L), back.deletedDesigns)
        assertEquals(mapOf("o0" to 9L), back.deletedOrders)
        assertEquals(settings, CompanyDocs.settingsFrom(docs, CompanySettings(emptyList(), 0)))
    }

    @Test fun pricesAndKarigarsLiveOnlyInProtectedRecords() {
        val docs = CompanyDocs.toDocs(data, settings, owner, "u1", emptyMap())
        val shared = docs.filterKeys { it.startsWith("designs/") || it.startsWith("batches/") || it.startsWith("orders/") }
            .values.joinToString()
        assertFalse(shared.contains("99500"))
        assertFalse(shared.contains("50000"))
        assertFalse(shared.contains("Salim"))
        assertFalse(shared.contains("/local/"))
        assertTrue(docs.containsKey("designPrices/d1"))
        assertTrue(docs.containsKey("designWorkshop/d1"))
        assertEquals(
            setOf("history/c1-stock", "history/c1-price", "history/c1-workshop"),
            docs.keys.filter { it.startsWith("history/") }.toSet()
        )
    }

    @Test fun staffRecordsCarryNoPricesOrKarigars() {
        val docs = CompanyDocs.toDocs(data, settings, staff, "u2", emptyMap())
        assertTrue(docs.keys.none { it.startsWith("designPrices/") || it.startsWith("batchCosts/") || it.startsWith("orderPrices/") })
        assertTrue(docs.keys.none { it.startsWith("karigars/") || it.startsWith("designWorkshop/") || it.startsWith("workshop/") })
        assertEquals(setOf("history/c1-stock"), docs.keys.filter { it.startsWith("history/") }.toSet())
    }

    @Test fun staffRebuiltFromCompanyHasZeroPricesAndNoKarigars() {
        val docs = CompanyDocs.toDocs(data, settings, owner, "u1", emptyMap())
        val readable = docs.filterKeys { k -> CompanyDocs.readable(staff).any { k.startsWith("$it/") } || k.startsWith("history/c1-stock") }
        val back = CompanyDocs.fromDocs(readable, BusinessIntelligenceData(), staff)
        assertTrue(back.designs.single().sizeInventories.all { it.price == 0L })
        assertEquals(3, back.designs.single().sizeInventories.first().stock)
        assertTrue(back.designs.single().karigars.isEmpty())
        assertTrue(back.karigars.isEmpty())
        assertEquals(0L, back.orders.single().lines.single().unitPrice)
        assertEquals("Stock L: 5 → 3", back.designHistory.single().summary)
    }

    @Test fun aShopOwnerHasNoWorkshopOrBatchCostRecordsButKeepsPrices() {
        val shop = capsFor(AccessLevel.OWNER, shop = true)
        val barred = listOf("designWorkshop", "karigars", "jobWork", "workshop", "batchCosts")
        val docs = CompanyDocs.toDocs(data, settings, shop, "u3", emptyMap())
        assertTrue(docs.keys.none { it.substringBefore('/') in barred })
        assertTrue(barred.none { it in CompanyDocs.readable(shop) || CompanyDocs.writable("$it/x", shop) })
        assertEquals(setOf("history/c1-stock", "history/c1-price"), docs.keys.filter { it.startsWith("history/") }.toSet())
        assertTrue(docs.containsKey("designPrices/d1"))
        assertTrue(docs.containsKey("orderPrices/o1"))

        // Rows an older build left on the phone go when the shop's copy is rebuilt.
        val back = CompanyDocs.fromDocs(docs, data, shop)
        assertTrue(back.karigars.isEmpty() && back.jobWork.isEmpty() && back.designs.single().karigars.isEmpty())
        assertEquals(0L, back.batches.single().price)
        assertEquals(99500L, back.designs.single().sizeInventories.first().price)
        assertEquals(99500L, back.orders.single().lines.single().unitPrice)
    }

    @Test fun theMainCompanyKeepsItsCapabilities() {
        assertEquals(owner, capsFor(AccessLevel.OWNER, shop = false))
        assertEquals(staff, capsFor(AccessLevel.STAFF, shop = false))
        assertTrue("batchCosts" in CompanyDocs.readable(owner))
    }

    @Test fun aRoundEndsWhenTheAccountOrCompanyChanges() {
        val main = "companies/main/"
        assertTrue(CompanySync.stillSame("u1", main, "u1", main))
        assertFalse(CompanySync.stillSame("u1", main, "u2", main))
        assertFalse(CompanySync.stillSame("u1", main, null, null))
        assertFalse(CompanySync.stillSame("u1", main, "u1", "companies/shopA/"))
    }

    @Test fun aShopRoleDescriptionNeverMentionsAWorkshop() {
        assertTrue(AccessLevel.entries.none { it.describe(shop = true).contains("workshop") })
        assertTrue(AccessLevel.entries.all { it.describe(shop = false) == it.description })
    }

    @Test fun aDesignEditedAfterItsDeletionStays() {
        val docs = CompanyDocs.toDocs(data, settings, owner, "u1", emptyMap()).toMutableMap()
        val d = docs["designs/d1"]!!
        docs["designs/d1"] = kotlinx.serialization.json.JsonObject(d + ("deletedAt" to kotlinx.serialization.json.JsonPrimitive(5L)))
        assertEquals(1, CompanyDocs.fromDocs(docs, data, owner).designs.size)
        docs["designs/d1"] = kotlinx.serialization.json.JsonObject(d + ("deletedAt" to kotlinx.serialization.json.JsonPrimitive(50L)))
        val back = CompanyDocs.fromDocs(docs, data, owner)
        // Gone from the live list, into the bin rather than lost.
        assertTrue(back.designs.isEmpty())
        assertEquals("d1", back.binned.single().id)
        assertEquals(50L, back.bin.single().binnedAt)
    }

    /** What a round does with one design record: this phone has [mine], the company has [theirs]. */
    private fun merged(mine: Design, theirs: Design): Design {
        fun docs(d: Design) = CompanyDocs.toDocs(data.copy(designs = listOf(d)), settings, owner, "u1", emptyMap())
        val base = docs(design)
        val local = docs(mine)
        val remote = docs(theirs)
        val result = remote.mapValues { (path, r) ->
            when (val decision = ThreeWay.decide(base[path], local[path], r, CompanyDocs.COUNTERS)) {
                is ThreeWay.Decision.Merge -> decision.merged
                is ThreeWay.Decision.SendLocal -> decision.local
                else -> r
            }
        }
        return CompanyDocs.fromDocs(result, data.copy(designs = listOf(mine)), owner).designs.single()
    }

    @Test fun aCoverChangedOnAnotherPhoneReplacesThisPhonesOldFile() {
        val theirs = design.copy(imageRef = "img_d1_3.enc", imageUpdatedAt = 20, updatedAt = 20)
        val back = merged(mine = design.copy(name = "Green Patti 2", updatedAt = 30), theirs = theirs)
        assertEquals("Green Patti 2", back.name)
        assertEquals("img_d1_3.enc", back.imageRef)
        assertEquals(null, back.imagePath)
        assertEquals("/local/2.jpg", back.extraImages.single().localPath)
    }

    @Test fun anUntouchedCoverKeepsThisPhonesFile() {
        val back = merged(mine = design, theirs = design.copy(name = "Renamed", updatedAt = 20))
        assertEquals("/local/cover.jpg", back.imagePath)
    }

    @Test fun aCoverBeingReplacedElsewhereDoesNotKeepTheOldFile() {
        // The other phone has picked a new photo and not uploaded it yet: no key.
        val back = merged(mine = design, theirs = design.copy(imageRef = null, imageUpdatedAt = 20, updatedAt = 20))
        assertEquals(null, back.imagePath)
    }

    @Test fun aCoverNotYetUploadedIsNeverDropped() {
        val pending = design.copy(imagePath = "/local/new.jpg", imageRef = null, imageUpdatedAt = 30, updatedAt = 30)
        assertEquals("/local/new.jpg", merged(mine = pending, theirs = design).imagePath)
        // Even when the other phone saved a different cover later: the upload still needs this file.
        val theirs = design.copy(imageRef = "img_d1_3.enc", imageUpdatedAt = 40, updatedAt = 40)
        assertEquals("/local/new.jpg", merged(mine = pending, theirs = theirs).imagePath)
    }

    @Test fun severalExtrasNotYetUploadedEachKeepTheirOwnFile() {
        val extras = design.extraImages + DesignPhoto(localPath = "/local/a.jpg") + DesignPhoto(localPath = "/local/b.jpg")
        val mine = design.copy(extraImages = extras, extraImagesUpdatedAt = 30, updatedAt = 30)
        val back = merged(mine = mine, theirs = design.copy(name = "Renamed", updatedAt = 20))
        assertEquals(extras.map { it.localPath }, back.extraImages.map { it.localPath })
    }

    @Test fun photosSwappedOnAnotherPhoneKeepTheirFiles() {
        val theirs = design.copy(
            imageRef = "img_d1_2.enc",
            imageUpdatedAt = 20,
            extraImages = listOf(DesignPhoto(ref = "img_d1_1.enc")),
            extraImagesUpdatedAt = 20,
            updatedAt = 20
        )
        val back = merged(mine = design, theirs = theirs)
        assertEquals("/local/2.jpg", back.imagePath)
        assertEquals("/local/cover.jpg", back.extraImages.single().localPath)
    }
}
