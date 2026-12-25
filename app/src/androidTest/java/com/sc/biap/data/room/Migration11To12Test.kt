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
 * v11 -> v12 on a real SQLCipher database, validated by Room against the exported 12.json.
 * EMULATOR ONLY: instrumented runs uninstall the app.
 */
@RunWith(AndroidJUnit4::class)
class Migration11To12Test {

    init {
        System.loadLibrary("sqlcipher")
    }

    private val file = InstrumentationRegistry.getInstrumentation().targetContext.getDatabasePath("migration-11-12")

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        file,
        SQLCipherDriver("test-key".toByteArray(), null, null, true),
        AppDatabase::class
    )

    @Test fun addsHistoryAndKeepsDesigns() = runBlocking {
        SQLiteDatabase.deleteDatabase(file)
        helper.createDatabase(11).use { db ->
            db.execSQL(
                "INSERT INTO designs (id, name, category, customFields, karigars, updatedAt, imageUpdatedAt, archivedAt, archiveUpdatedAt, extraImages, extraImagesUpdatedAt) " +
                    "VALUES ('d1', 'Liril', 'Salwar Kameez', '{}', '[]', 1, 0, 0, 0, '[]', 0)"
            )
        }
        helper.runMigrationsAndValidate(12, listOf(AppDatabase.MIGRATION_11_12)).use { db ->
            assertEquals("Liril", db.one("SELECT name FROM designs WHERE id = 'd1'"))
            db.execSQL("INSERT INTO design_history (id, designId, at, byName, summary) VALUES ('h1','d1',2,NULL,'Created')")
            assertEquals("1", db.one("SELECT COUNT(*) FROM design_history"))
        }
    }
}
