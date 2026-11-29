package com.sc.biap.data.room

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sc.biap.data.Design
import com.sc.biap.data.SizeInventory
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The catalogue's quick -1 / +1, on a real Room database. EMULATOR ONLY. */
@RunWith(AndroidJUnit4::class)
class NudgeStockTest {

    private lateinit var db: AppDatabase
    private val dao get() = db.designDao()

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
    }

    @After fun close() = db.close()

    private fun batch(id: String, number: Int, remaining: Int, at: Long) =
        BatchEntity(id, "d1", "L", number, quantity = 5, remaining = remaining, price = 100, createdAt = at, updatedAt = at)

    @Test fun nudgesStockLedgerAndTimestamp() = runBlocking {
        val design = Design("d1", "Liril", "Salwar Kameez", sizeInventories = listOf(SizeInventory("L", 4, 100)), updatedAt = 1)
        dao.insertDesignWithInventories(design.toEntity(), design.sizeInventories.map { it.toEntity("d1") })
        dao.insertBatches(listOf(batch("old", 1, 2, at = 10), batch("new", 2, 2, at = 20)))

        assertTrue(dao.nudgeStock("d1", "L", -1, now = 100))
        fun stock() = runBlocking { dao.getDesignById("d1")!!.inventories.first().stock }
        fun remaining(id: String) = runBlocking { dao.batchesFor("d1", "L").first { it.id == id }.remaining }
        assertEquals(3, stock())
        assertEquals(1, remaining("old"))       // sold out of the oldest batch
        assertEquals(100L, dao.getDesignById("d1")!!.design.updatedAt)

        assertTrue(dao.nudgeStock("d1", "L", +1, now = 200))
        assertEquals(4, stock())
        assertEquals(3, remaining("new"))       // returned to the newest batch
        assertEquals(1, remaining("old"))

        repeat(4) { assertTrue(dao.nudgeStock("d1", "L", -1, now = 300)) }
        assertEquals(0, stock())
        assertFalse(dao.nudgeStock("d1", "L", -1, now = 400))   // never below zero
        assertEquals(0, stock())
    }
}
