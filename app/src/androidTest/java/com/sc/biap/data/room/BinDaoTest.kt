/**
 * @file BinDaoTest.kt
 * @description Moving to the bin and back on a real Room database. EMULATOR ONLY.
 */
package com.sc.biap.data.room

import androidx.room3.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sc.biap.data.BinRestore
import com.sc.biap.data.Design
import com.sc.biap.data.DesignPhoto
import com.sc.biap.data.Order
import com.sc.biap.data.OrderLine
import com.sc.biap.data.SizeInventory
import com.sc.biap.data.buildSnapshotFromDao
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Moving to the bin and back on a real Room database: nothing lost, nothing sold. EMULATOR ONLY. */
@RunWith(AndroidJUnit4::class)
class BinDaoTest {

    private lateinit var db: AppDatabase
    private val dao get() = db.designDao()

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
    }

    @After fun close() = db.close()

    private val design = Design("d1", "Liril", "Salwar Kameez", sizeInventories = listOf(SizeInventory("L", 4, 100)), updatedAt = 1)

    private suspend fun stock() = dao.getDesignById("d1")!!.inventories.first().stock

    @Test fun aBinnedDesignKeepsItsStockAndBatchesAndTakesNoNewSale() = runBlocking {
        dao.insertDesignWithInventories(design.toEntity(), design.sizeInventories.map { it.toEntity("d1") })
        dao.insertBatches(listOf(BatchEntity("b1", "d1", "L", 1, quantity = 5, remaining = 4, price = 50, createdAt = 1, updatedAt = 1)))
        dao.placeOrder(Order("o1", 10, listOf(OrderLine("d1", "L", 1, 100))).toEntity())

        assertTrue(dao.moveDesignToBin("d1", now = 20))
        assertFalse(dao.moveDesignToBin("d1", now = 21))
        assertFalse(dao.nudgeStock("d1", "L", -1, now = 22))
        assertTrue(runCatching { dao.placeOrder(Order("o2", 23, listOf(OrderLine("d1", "L", 1, 100))).toEntity()) }.isFailure)
        assertTrue(runCatching { dao.editOrder("o1", listOf(OrderLine("d1", "L", 2, 100)), now = 24) }.isFailure)
        assertEquals(3, stock())

        // Cancelling still returns the pieces to the kept row, and lists the order.
        dao.cancelOrder("o1", 30)
        assertEquals(4, stock())

        // A sync rewrites the whole database from a snapshot: the bin must come through it.
        val snapshot = buildSnapshotFromDao(dao)
        assertTrue(snapshot.designs.isEmpty())
        dao.importData(snapshot)
        assertEquals(listOf("d1"), buildSnapshotFromDao(dao).binned.map { it.id })
        assertEquals(1, dao.allBatchesOnce().size)
        assertEquals(setOf("bin-d1", "bin-o1"), dao.binEntriesOnce().map { it.id }.toSet())

        assertTrue(dao.restoreDesignFromBin("d1", now = 40))
        assertFalse(dao.restoreDesignFromBin("d1", now = 41))
        val back = buildSnapshotFromDao(dao)
        assertEquals(listOf("d1"), back.designs.map { it.id })
        assertEquals(40L, back.designs.single().updatedAt)
        assertEquals(4, stock())
    }

    private suspend fun save(d: Design) = dao.insertDesignWithInventories(d.toEntity(), d.sizeInventories.map { it.toEntity(d.id) })

    @Test fun aCancelledOrderTakesItsPiecesOutOnceAndOnlyWhenTheyAreThere() = runBlocking {
        save(design)
        dao.insertBatches(listOf(BatchEntity("b1", "d1", "L", 1, quantity = 4, remaining = 4, price = 50, createdAt = 1, updatedAt = 1)))
        dao.placeOrder(Order("o1", 10, listOf(OrderLine("d1", "L", 3, 100))).toEntity())
        dao.cancelOrder("o1", 20)
        assertEquals(4, stock())

        // Sold meanwhile: not enough left, so nothing moves and it stays in the bin.
        assertTrue(dao.nudgeStock("d1", "L", -2, now = 21))
        assertEquals("Liril has 2 left in size L, and the order needs 3", dao.restoreFromBin("bin-o1", null, now = 22))
        assertEquals(2, stock())
        assertTrue(dao.getAllOrdersOnce().isEmpty())

        assertTrue(dao.nudgeStock("d1", "L", 2, now = 23))
        assertNull(dao.restoreFromBin("bin-o1", null, now = 30))
        assertEquals(BinRestore.GONE, dao.restoreFromBin("bin-o1", null, now = 31))
        assertEquals(1, stock())
        assertEquals(1, dao.allBatchesOnce().single().remaining)
        assertEquals(10L, dao.getAllOrdersOnce().single().createdAt)
        assertTrue(dao.getAllDeletedOrdersOnce().isEmpty())
    }

    @Test fun karigarsAndActivitiesComeBackWithTheirAssignments() = runBlocking {
        dao.upsertActivity(ActivityEntity("Dyeing", 1))
        dao.upsertKarigar(KarigarEntity("k1", "Salim", listOf("Dyeing"), 1))

        dao.deleteActivity("Dyeing", 10)
        assertNull(dao.restoreFromBin("bin-activity-Dyeing", null, now = 20))
        assertEquals(listOf("Dyeing"), dao.karigarsOnce().single().activities)
        assertTrue(dao.deletedActivitiesOnce().isEmpty())

        dao.deleteKarigar("k1", 30)
        dao.upsertKarigar(KarigarEntity("k2", "salim", emptyList(), 31))
        assertEquals("Salim is already on the list", dao.restoreFromBin("bin-k1", null, now = 32))
        dao.deleteKarigar("k2", 33)
        assertNull(dao.restoreFromBin("bin-k1", null, now = 40))
        assertEquals(listOf("Dyeing"), dao.karigarsOnce().single().activities)
        assertEquals(listOf("k2"), dao.deletedKarigarsOnce().map { it.karigarId })
    }

    private suspend fun activitiesOfKarigar() = dao.karigarsOnce().single { it.id == "k1" }.activities

    private suspend fun dyeingWithSalim() {
        dao.upsertActivity(ActivityEntity("Dyeing", 1))
        dao.upsertKarigar(KarigarEntity("k1", "Salim", listOf("Dyeing"), 1))
    }

    @Test fun aKarigarRestoredWhileTheirActivityIsBinnedGetsItBackWithIt() = runBlocking {
        dyeingWithSalim()
        dao.deleteKarigar("k1", 10)
        dao.deleteActivity("Dyeing", 20)
        assertNull(dao.restoreFromBin("bin-k1", null, now = 30))
        assertNull(dao.restoreFromBin("bin-activity-Dyeing", null, now = 40))
        assertEquals(listOf("Dyeing"), activitiesOfKarigar())
    }

    @Test fun anActivityRestoredWhileTheKarigarIsBinnedWaitsForThem() = runBlocking {
        dyeingWithSalim()
        dao.deleteActivity("Dyeing", 10)
        dao.deleteKarigar("k1", 20)
        assertNull(dao.restoreFromBin("bin-activity-Dyeing", null, now = 30))
        assertNull(dao.restoreFromBin("bin-k1", null, now = 40))
        assertEquals(listOf("Dyeing"), activitiesOfKarigar())
    }

    @Test fun removingAnActivityTwiceLosesNoAssignment() = runBlocking {
        dyeingWithSalim()
        dao.deleteActivity("Dyeing", 10)
        dao.upsertActivity(ActivityEntity("Dyeing", 20))
        dao.deleteActivity("Dyeing", 30)
        assertNull(dao.restoreFromBin("bin-activity-Dyeing", null, now = 40))
        assertEquals(listOf("Dyeing"), activitiesOfKarigar())
    }

    @Test fun undoingARestoredPartPutsItBackInTheBin() = runBlocking {
        val full = design.copy(customFields = mapOf("Fabric" to "Silk"))
        save(full)
        dao.changeDesign("d1", null) { it.copy(customFields = emptyMap(), updatedAt = 10) }
        val id = "bin-d1-attribute-Fabric"
        suspend fun fabric() = dao.getDesignById("d1")!!.toDomain().customFields["Fabric"]
        suspend fun entry() = dao.binEntryById(id)!!.toDomain()

        assertNull(dao.restoreFromBin(id, null, now = 20))
        dao.removeRestoredPart(entry(), typed = null, byName = null, now = 30)
        assertNull(fabric())
        assertTrue(entry().isBinned)

        // Replacing a value typed since, then Undo: the typed one returns, Silk stays restorable.
        dao.changeDesign("d1", null) { it.copy(customFields = mapOf("Fabric" to "Cotton"), updatedAt = 40) }
        assertNull(dao.restoreFromBin(id, null, now = 50, overwrite = true))
        dao.removeRestoredPart(entry(), typed = "Cotton", byName = null, now = 60)
        assertEquals("Cotton", fabric())
        assertTrue(entry().isBinned)
        assertTrue("Silk" in entry().payload)
    }

    @Test fun removedSizesPhotosAndAttributesGoBackOnTheDesign() = runBlocking {
        val full = design.copy(
            sizeInventories = listOf(SizeInventory("L", 4, 100), SizeInventory("XL", 7, 200)),
            customFields = mapOf("Fabric" to "Cotton"),
            imageRef = "img_1",
            extraImages = listOf(DesignPhoto(ref = "img_2"))
        )
        save(full)
        dao.changeDesign("d1", null) {
            it.copy(sizeInventories = it.sizeInventories.take(1), customFields = emptyMap(), updatedAt = 10)
                .withPhotos(listOf(DesignPhoto(ref = "img_2")), now = 10)
        }

        // Not while the design itself is binned.
        dao.moveDesignToBin("d1", now = 11)
        assertEquals(BinRestore.DESIGN_FIRST, dao.restoreFromBin("bin-d1-size-XL", null, now = 12))
        assertTrue(dao.restoreDesignFromBin("d1", now = 13))

        assertNull(dao.restoreFromBin("bin-d1-size-XL", null, now = 20))
        assertNull(dao.restoreFromBin("bin-d1-photo-img_1", null, now = 21))
        dao.changeDesign("d1", null) { it.copy(customFields = mapOf("Fabric" to "Silk"), updatedAt = 22) }
        assertEquals("Fabric already has a value", dao.restoreFromBin("bin-d1-attribute-Fabric", null, now = 23))
        assertNull(dao.restoreFromBin("bin-d1-attribute-Fabric", null, now = 24, overwrite = true))

        val back = buildSnapshotFromDao(dao).designs.single()
        assertEquals(full.sizeInventories.toSet(), back.sizeInventories.toSet())
        assertEquals(listOf("img_1", "img_2"), back.photos.map { it.ref })
        assertEquals("Cotton", back.customFields["Fabric"])
    }

    @Test fun aHouseSizeIsListedAndRestored() = runBlocking {
        dao.binHouseSize("5XL", 10)
        assertNull(dao.restoreFromBin("bin-size-5XL", null, now = 11))
        assertFalse(dao.binEntriesOnce().single().binnedAt > 0L)
    }
}
