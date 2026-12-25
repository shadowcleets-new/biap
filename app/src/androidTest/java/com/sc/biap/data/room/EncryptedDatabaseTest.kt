/**
 * @file EncryptedDatabaseTest.kt
 * @description The app's own database builder on a real encrypted file: cascade, checkpoint, two openers. EMULATOR ONLY.
 */
package com.sc.biap.data.room

import androidx.room3.useWriterConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sc.biap.security.DatabaseKey
import com.sc.biap.security.LegacyDatabaseMigrator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The first column of the first row, as text. */
internal fun SQLiteConnection.one(sql: String): String = prepare(sql).use {
    it.step()
    it.getText(0)
}

internal suspend fun AppDatabase.one(sql: String): String = useWriterConnection { connection ->
    connection.usePrepared(sql) {
        it.step()
        it.getText(0)
    }
}

@RunWith(AndroidJUnit4::class)
class EncryptedDatabaseTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "encrypted-check.db"
    private val copy = "encrypted-check-copy.db"
    private lateinit var db: AppDatabase

    private fun design(id: String, name: String = "Liril") = DesignEntity(id, name, "Salwar Kameez", null, emptyMap(), emptyList(), 1L)

    private fun batch(id: String, designId: String) = BatchEntity(id, designId, "L", 1, quantity = 5, remaining = 5, price = 100, createdAt = 1, updatedAt = 1)

    @Before fun open() {
        listOf(name, copy).forEach(context::deleteDatabase)
        db = AppDatabase.open(context, name)
    }

    @After fun close() {
        db.close()
        listOf(name, copy).forEach(context::deleteDatabase)
    }

    /** Many reads at once make SQLCipher open extra connections; deletes must still cascade after that. */
    @Test fun deletingADesignTakesItsStockAndBatches() = runBlocking {
        val dao = db.designDao()
        dao.insertDesignWithInventories(design("d1"), listOf(SizeInventoryEntity(designId = "d1", size = "L", stock = 5, price = 100)))
        dao.insertBatches(listOf(batch("b1", "d1")))
        List(20) { async(Dispatchers.IO) { dao.getAllDesignsOnce() } }.awaitAll()

        assertEquals("1", db.one("PRAGMA foreign_keys"))
        db.useWriterConnection { it.usePrepared("DELETE FROM designs WHERE id = 'd1'") { delete -> delete.step() } }
        assertEquals("0", db.one("SELECT COUNT(*) FROM size_inventories"))
        assertEquals("0", db.one("SELECT COUNT(*) FROM batches"))
        assertEquals(true, runCatching { dao.insertBatches(listOf(batch("b2", "gone"))) }.isFailure)
    }

    @Test fun savingAgainUpdatesInsteadOfFailing() = runBlocking {
        val dao = db.designDao()
        dao.insertDesign(design("d1"))
        dao.insertDesign(design("d1", "Liril 2"))
        assertEquals("Liril 2", dao.getAllDesignsOnce().single().design.name)
    }

    /** What the local backup does: checkpoint, then copy the main file alone. */
    @Test fun aCheckpointedCopyHoldsEveryRow() = runBlocking {
        val dao = db.designDao()
        repeat(50) { dao.insertDesign(design("d$it")) }
        assertEquals("0", db.one("PRAGMA wal_checkpoint(FULL)")) // 0: not blocked
        context.getDatabasePath(name).copyTo(context.getDatabasePath(copy))
        assertFalse(LegacyDatabaseMigrator.isPlaintextDatabase(context.getDatabasePath(copy)))
        val copied = AppDatabase.open(context, copy)
        assertEquals(50, copied.designDao().getAllDesignsOnce().size)
        copied.close()
    }

    /** The photo cleanup opens the live file while the app has it open, then closes it again. */
    @Test fun aSecondOpenerLeavesTheFirstWorking() = runBlocking {
        val dao = db.designDao()
        dao.insertDesign(design("d1"))
        val second = AppDatabase.open(context, name)
        assertEquals(1, second.designDao().getAllDesignsOnce().size)
        dao.insertDesign(design("d2"))
        assertEquals(2, second.designDao().getAllDesignsOnce().size)
        second.close()
        dao.insertDesign(design("d3"))
        assertEquals(3, dao.getAllDesignsOnce().size)
        assertEquals("wal", db.one("PRAGMA journal_mode"))
        assertEquals("1", db.one("PRAGMA foreign_keys"))
    }

    /** The error the app's repair step must not mistake for damage, or it would delete a good file. */
    @Test fun aFileInUseIsReportedAsBusy() = runBlocking {
        db.designDao().insertDesign(design("d1"))
        db.useWriterConnection { it.usePrepared("DROP TABLE bin_entries") { drop -> drop.step() } }
        db.useWriterConnection { it.usePrepared("PRAGMA user_version = 12") { set -> set.step() } }
        db.close()
        val holder = SQLCipherDriver(DatabaseKey.getOrCreate(context), null, null, true).open(context.getDatabasePath(name).path)
        holder.execSQL("BEGIN IMMEDIATE")
        db = AppDatabase.open(context, name) // needs to upgrade, so needs to write
        val error = runCatching { db.designDao().getAllDesignsOnce() }.exceptionOrNull()
        assertTrue("$error", error!!.isDatabaseBusy())
        holder.execSQL("ROLLBACK")
        holder.close()
        db.close()
        db = AppDatabase.open(context, name)
        assertEquals("d1", db.designDao().getAllDesignsOnce().single().design.id)
    }

    @Test fun screensSeeAWrite() = runBlocking {
        val dao = db.designDao()
        val seen = async(Dispatchers.IO) { withTimeout(10_000) { dao.getAllDesignsFlow().first { it.isNotEmpty() } } }
        dao.insertDesign(design("d1"))
        assertEquals("d1", seen.await().single().design.id)
    }
}
