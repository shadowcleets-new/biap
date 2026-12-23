/**
 * @file DesignReuseTest.kt
 * @description The stock, price, photo, archive and history rules for applying a typed design to an existing one.
 */
package com.sc.biap.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignReuseTest {
    private val now = 5_000L

    private fun photo(n: Int) = DesignPhoto(localPath = "p$n.jpg", ref = "r$n")

    private fun saved(
        sizes: List<SizeInventory> = listOf(SizeInventory("M", 5, 85_000L)),
        photos: Int = 1,
        archivedAt: Long = 0L
    ) = Design("old", "Block Locket", "", sizeInventories = sizes, archivedAt = archivedAt, updatedAt = 10L)
        .withPhotos((1..photos).map(::photo), now = 10L)

    private fun typed(
        sizes: List<SizeInventory> = emptyList(),
        photos: List<String> = emptyList(),
        fields: Map<String, String> = emptyMap(),
        karigars: List<String> = emptyList()
    ) = Design("new", "block locket", "Salwar Kameez", sizeInventories = sizes, customFields = fields, karigars = karigars)
        .withPhotos(photos.map { DesignPhoto(localPath = it) })

    private fun update(existing: Design, draft: Design, newPrices: Set<String> = emptySet()) = DesignReuse.apply(existing, draft, ReuseMode.Update(newPrices), now)!!

    @Test
    fun updateAddsStockAndNewSizesAndKeepsIdentity() {
        val draft = typed(listOf(SizeInventory("M", 3, 0L), SizeInventory("L", 2, 90_000L)))
        val result = update(saved(), draft)
        assertEquals("old", result.id)
        assertEquals("Block Locket", result.name)
        assertEquals(listOf(SizeInventory("M", 8, 85_000L), SizeInventory("L", 2, 90_000L)), result.sizeInventories)
        assertEquals(listOf(StockSum("M", 5, 3)), DesignReuse.stockSums(saved(), draft))
    }

    @Test
    fun stockIsNeverLowered() {
        assertEquals(5, update(saved(), typed(listOf(SizeInventory("M", 0, 0L)))).sizeInventories.single().stock)
        assertEquals(5, update(saved(), typed(listOf(SizeInventory("M", -4, 0L)))).sizeInventories.single().stock)
    }

    @Test
    fun savedPriceStaysUnlessPicked() {
        val draft = typed(listOf(SizeInventory("M", 0, 90_000L)))
        assertEquals(listOf(PriceClash("M", 85_000L, 90_000L)), DesignReuse.priceClashes(saved(), draft))
        assertEquals(85_000L, update(saved(), draft).sizeInventories.single().price)
        assertEquals(90_000L, update(saved(), draft, setOf("M")).sizeInventories.single().price)
    }

    @Test
    fun missingPriceIsFilledAndABlankOneNeverErases() {
        val unpriced = saved(listOf(SizeInventory("M", 1, 0L)))
        assertEquals(90_000L, update(unpriced, typed(listOf(SizeInventory("M", 0, 90_000L)))).sizeInventories.single().price)
        // What a role without prices types: no price at all.
        assertEquals(85_000L, update(saved(), typed(listOf(SizeInventory("M", 1, 0L))), setOf("M")).sizeInventories.single().price)
    }

    @Test
    fun sizeSpellingsAreOneSize() {
        val result = update(saved(listOf(SizeInventory("XXL", 1, 0L))), typed(listOf(SizeInventory("2XL", 2, 0L))))
        assertEquals(listOf(SizeInventory("XXL", 3, 0L)), result.sizeInventories)
    }

    @Test
    fun blanksAreFilledAndKarigarsJoined() {
        val existing = saved().copy(customFields = mapOf("Top - Fabric" to "Silk", "Top - Work" to ""), karigars = listOf("Salim"))
        val draft = typed(fields = mapOf("Top - Fabric" to "Cotton", "Top - Work" to "Block", "Top - Color" to " "), karigars = listOf("salim", "Deen"))
        val result = update(existing, draft)
        assertEquals(mapOf("Top - Fabric" to "Silk", "Top - Work" to "Block"), result.customFields)
        assertEquals(listOf("Salim", "Deen"), result.karigars)
        assertEquals("Salwar Kameez", result.category)
    }

    @Test
    fun updateAddsPhotosAfterTheMainOneUpToFive() {
        val result = update(saved(photos = 4), typed(photos = listOf("a.jpg", "b.jpg")))
        assertEquals(listOf("p1.jpg", "p2.jpg", "p3.jpg", "p4.jpg", "a.jpg"), result.photos.map { it.localPath })
        assertEquals(10L, result.imageUpdatedAt)
        assertEquals(now, result.extraImagesUpdatedAt)
    }

    @Test
    fun aReusedArchivedDesignComesBack() {
        val archived = saved(archivedAt = 3L)
        for (mode in listOf(ReuseMode.Update(), ReuseMode.Photo())) {
            val result = DesignReuse.apply(archived, typed(photos = listOf("a.jpg")), mode, now)!!
            assertFalse(result.isArchived)
            assertEquals(now, result.archiveUpdatedAt)
        }
        assertEquals(0L, update(saved(), typed()).archiveUpdatedAt)
    }

    @Test
    fun newPhotoBecomesMainAndLeavesEverythingElse() {
        val draft = typed(listOf(SizeInventory("M", 3, 90_000L)), listOf("a.jpg"), karigars = listOf("Deen"))
        val result = DesignReuse.apply(saved(photos = 2), draft, ReuseMode.Photo(), now)!!
        assertEquals(listOf("a.jpg", "p1.jpg", "p2.jpg"), result.photos.map { it.localPath })
        assertEquals("r1", result.extraImages.first().ref)
        assertNull(result.imageRef)
        assertEquals(saved().sizeInventories, result.sizeInventories)
        assertTrue(result.karigars.isEmpty())
        val kept = DesignReuse.apply(saved(photos = 2), draft, ReuseMode.Photo(makeMain = false), now)!!
        assertEquals(listOf("p1.jpg", "p2.jpg", "a.jpg"), kept.photos.map { it.localPath })
    }

    @Test
    fun aFullDesignNeedsAPhotoToReplace() {
        val full = saved(photos = 5)
        val draft = typed(photos = listOf("a.jpg", "b.jpg"))
        assertNull(DesignReuse.apply(full, draft, ReuseMode.Photo(), now))
        assertNull(DesignReuse.apply(full, draft, ReuseMode.Photo(replace = photo(9)), now))
        val asMain = DesignReuse.apply(full, draft, ReuseMode.Photo(replace = photo(3)), now)!!
        assertEquals(listOf("a.jpg", "p1.jpg", "p2.jpg", "p4.jpg", "p5.jpg"), asMain.photos.map { it.localPath })
        val inPlace = DesignReuse.apply(full, draft, ReuseMode.Photo(makeMain = false, replace = photo(3)), now)!!
        assertEquals(listOf("p1.jpg", "p2.jpg", "a.jpg", "p4.jpg", "p5.jpg"), inPlace.photos.map { it.localPath })
    }

    @Test
    fun photosAPhotoChoiceDropsAreCounted() {
        val three = typed(photos = listOf("a.jpg", "b.jpg", "c.jpg"))
        assertEquals(0, DesignReuse.photosLeftOut(saved(photos = 2), three))
        assertEquals(2, DesignReuse.photosLeftOut(saved(photos = 4), three))
        assertEquals(2, DesignReuse.photosLeftOut(saved(photos = 5), three))
        assertEquals(0, DesignReuse.photosLeftOut(saved(photos = 5), typed()))
    }

    @Test
    fun noPhotoNoPhotoAction() {
        assertNull(DesignReuse.apply(saved(), typed(), ReuseMode.Photo(), now))
    }

    @Test
    fun nothingToAddIsSeen() {
        assertFalse(DesignReuse.hasSomethingToAdd(saved().copy(category = "Kurti"), typed()))
        assertTrue(DesignReuse.hasSomethingToAdd(saved(), typed(listOf(SizeInventory("M", 1, 0L)))))
        assertTrue(DesignReuse.hasSomethingToAdd(saved().copy(category = "Kurti"), typed(listOf(SizeInventory("M", 0, 90_000L)))))
    }

    @Test
    fun historyAndNoticeSayWhatChanged() {
        val before = saved(archivedAt = 3L)
        val after = update(before, typed(listOf(SizeInventory("M", 3, 0L)), listOf("a.jpg")))
        val lines = DesignHistory.describe(before, after)
        assertTrue(lines.toString(), lines.containsAll(listOf("Stock M: 5 → 8", "Photos: 1 → 2", "Restored")))
        assertEquals("Design restored · 3 pieces added · 1 photo added", DesignReuse.notice(before, after))
    }

    @Test
    fun placeIsToldFromStockAndArchive() {
        assertEquals(DesignPlace.IN_STOCK, DesignReuse.place(saved()))
        assertEquals(DesignPlace.OUT_OF_STOCK, DesignReuse.place(saved(listOf(SizeInventory("M", 0, 0L)))))
        assertEquals(DesignPlace.ARCHIVED, DesignReuse.place(saved(archivedAt = 1L)))
    }
}
