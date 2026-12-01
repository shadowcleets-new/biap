package com.sc.biap.data.room

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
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

    private val dbName = "migration-11-12"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        SupportOpenHelperFactory("test-key".toByteArray())
    )

    @Test fun addsHistoryAndKeepsDesigns() {
        helper.createDatabase(dbName, 11).use { db ->
            db.execSQL(
                "INSERT INTO designs (id, name, category, customFields, karigars, updatedAt, imageUpdatedAt, archivedAt, archiveUpdatedAt, extraImages, extraImagesUpdatedAt) " +
                    "VALUES ('d1', 'Liril', 'Salwar Kameez', '{}', '[]', 1, 0, 0, 0, '[]', 0)"
            )
        }
        helper.runMigrationsAndValidate(dbName, 12, true, AppDatabase.MIGRATION_11_12).use { db ->
            db.query("SELECT name FROM designs WHERE id = 'd1'").use { c ->
                c.moveToFirst()
                assertEquals("Liril", c.getString(0))
            }
            db.execSQL("INSERT INTO design_history (id, designId, at, byName, summary) VALUES ('h1','d1',2,NULL,'Created')")
            db.query("SELECT COUNT(*) FROM design_history").use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
            }
        }
    }
}
