package com.sc.biap.data.room

import android.database.sqlite.SQLiteDatabase
import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * v12 -> v13 on a real SQLCipher database, validated by Room against the exported 13.json.
 * EMULATOR ONLY: instrumented runs uninstall the app.
 */
@RunWith(AndroidJUnit4::class)
class Migration12To13Test {

    init {
        System.loadLibrary("sqlcipher")
    }

    private val file = InstrumentationRegistry.getInstrumentation().targetContext.getDatabasePath("migration-12-13")

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        file,
        SQLCipherDriver("test-key".toByteArray(), null, null, true),
        AppDatabase::class
    )

    @Test fun addsAnEmptyBinAndChangesNothingElse() = runBlocking {
        SQLiteDatabase.deleteDatabase(file)
        helper.createDatabase(12).use { db ->
            db.execSQL(
                "INSERT INTO designs (id, name, category, customFields, karigars, updatedAt, imageUpdatedAt, archivedAt, archiveUpdatedAt, extraImages, extraImagesUpdatedAt) " +
                    "VALUES ('d1', 'Liril', 'Salwar Kameez', '{}', '[]', 7, 0, 0, 0, '[]', 0)"
            )
            db.execSQL("INSERT INTO size_inventories (designId, size, stock, price) VALUES ('d1', 'L', 8, 115000)")
            db.execSQL("INSERT INTO batches (id, designId, size, number, quantity, remaining, price, createdAt, updatedAt, note) VALUES ('b1','d1','L',1,10,8,50000,1,2,'')")
            db.execSQL("INSERT INTO deleted_designs (designId, deletedAt) VALUES ('old', 3)")
        }
        helper.runMigrationsAndValidate(13, listOf(AppDatabase.MIGRATION_12_13)).use { db ->
            assertEquals("7", db.one("SELECT updatedAt FROM designs WHERE id = 'd1'"))
            assertEquals("8", db.one("SELECT stock FROM size_inventories WHERE designId = 'd1'"))
            assertEquals("8", db.one("SELECT remaining FROM batches WHERE id = 'b1'"))
            assertEquals("3", db.one("SELECT deletedAt FROM deleted_designs WHERE designId = 'old'"))
            assertEquals("0", db.one("SELECT COUNT(*) FROM bin_entries"))
        }
    }
}
