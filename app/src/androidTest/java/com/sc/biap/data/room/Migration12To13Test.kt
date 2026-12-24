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
 * v12 -> v13 on a real SQLCipher database, validated by Room against the exported 13.json.
 * EMULATOR ONLY: instrumented runs uninstall the app.
 */
@RunWith(AndroidJUnit4::class)
class Migration12To13Test {

    init {
        System.loadLibrary("sqlcipher")
    }

    private val dbName = "migration-12-13"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        SupportOpenHelperFactory("test-key".toByteArray())
    )

    @Test fun addsAnEmptyBinAndChangesNothingElse() {
        helper.createDatabase(dbName, 12).use { db ->
            db.execSQL(
                "INSERT INTO designs (id, name, category, customFields, karigars, updatedAt, imageUpdatedAt, archivedAt, archiveUpdatedAt, extraImages, extraImagesUpdatedAt) " +
                    "VALUES ('d1', 'Liril', 'Salwar Kameez', '{}', '[]', 7, 0, 0, 0, '[]', 0)"
            )
            db.execSQL("INSERT INTO size_inventories (designId, size, stock, price) VALUES ('d1', 'L', 8, 115000)")
            db.execSQL("INSERT INTO batches (id, designId, size, number, quantity, remaining, price, createdAt, updatedAt, note) VALUES ('b1','d1','L',1,10,8,50000,1,2,'')")
            db.execSQL("INSERT INTO deleted_designs (designId, deletedAt) VALUES ('old', 3)")
        }
        helper.runMigrationsAndValidate(dbName, 13, true, AppDatabase.MIGRATION_12_13).use { db ->
            fun one(sql: String) = db.query(sql).use { c ->
                c.moveToFirst()
                c.getString(0)
            }
            assertEquals("7", one("SELECT updatedAt FROM designs WHERE id = 'd1'"))
            assertEquals("8", one("SELECT stock FROM size_inventories WHERE designId = 'd1'"))
            assertEquals("8", one("SELECT remaining FROM batches WHERE id = 'b1'"))
            assertEquals("3", one("SELECT deletedAt FROM deleted_designs WHERE designId = 'old'"))
            assertEquals("0", one("SELECT COUNT(*) FROM bin_entries"))
        }
    }
}
