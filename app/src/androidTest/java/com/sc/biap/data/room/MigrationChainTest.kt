/**
 * @file MigrationChainTest.kt
 * @description The oldest database still in the field (v3) upgraded through every migration to v13, on a real SQLCipher database,...
 */
package com.sc.biap.data.room

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The oldest database still in the field (v3) upgraded through every migration to v13, on a
 * real SQLCipher database, and validated by Room against the exported 13.json.
 *
 * v3 was never exported, so its layout is rebuilt from the migrations themselves: every step
 * since v3 is additive (new columns, new tables), so v3 is today's layout minus exactly those.
 * EMULATOR ONLY: instrumented runs uninstall the app.
 */
@RunWith(AndroidJUnit4::class)
class MigrationChainTest {

    init {
        System.loadLibrary("sqlcipher")
    }

    private val dbName = "migration-chain"
    private fun key() = "chain-test-key".toByteArray() // fresh each time: SQLCipher zeroes it

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        SupportOpenHelperFactory(key())
    )

    private val v3 = listOf(
        "CREATE TABLE IF NOT EXISTS `designs` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
            "`category` TEXT NOT NULL, `imagePath` TEXT, `customFields` TEXT NOT NULL, " +
            "`karigars` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `size_inventories` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`designId` TEXT NOT NULL, `size` TEXT NOT NULL, `stock` INTEGER NOT NULL, `price` INTEGER NOT NULL, " +
            "FOREIGN KEY(`designId`) REFERENCES `designs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_size_inventories_designId_size` ON `size_inventories` (`designId`, `size`)",
        "CREATE TABLE IF NOT EXISTS `global_custom_fields` (`field` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`field`))",
        "CREATE TABLE IF NOT EXISTS `deleted_designs` (`designId` TEXT NOT NULL, `deletedAt` INTEGER NOT NULL, PRIMARY KEY(`designId`))",
        "CREATE TABLE IF NOT EXISTS `deleted_custom_fields` (`field` TEXT NOT NULL, `deletedAt` INTEGER NOT NULL, PRIMARY KEY(`field`))"
    )

    @Test fun v3UpgradesToV13AndKeepsEverything() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(dbName)
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) = v3.forEach(db::execSQL)
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        SupportOpenHelperFactory(key()).create(config).writableDatabase.use { db ->
            db.execSQL(
                "INSERT INTO designs VALUES ('d1', 'Liril Yellow', 'Salwar Kameez', '/photos/a.jpg', " +
                    "'{\"Top - Fabric\":\"Rayon\"}', '[\"Deen Mohd.\"]', 100)"
            )
            db.execSQL("INSERT INTO size_inventories (designId, size, stock, price) VALUES ('d1', 'L', 8, 115000)")
            db.execSQL("INSERT INTO global_custom_fields VALUES ('Occasion', 5)")
        }

        helper.runMigrationsAndValidate(dbName, 13, true, *AppDatabase.ALL_MIGRATIONS).use { db ->
            db.query(
                "SELECT name, imagePath, customFields, imageUpdatedAt, archivedAt, extraImages FROM designs WHERE id = 'd1'"
            ).use { c ->
                c.moveToFirst()
                assertEquals("Liril Yellow", c.getString(0))
                assertEquals("/photos/a.jpg", c.getString(1))
                assertEquals("{\"Top - Fabric\":\"Rayon\"}", c.getString(2))
                assertEquals(0L, c.getLong(3)) // added in v4, defaulted
                assertEquals(0L, c.getLong(4)) // added in v6: not archived
                assertEquals("[]", c.getString(5)) // added in v8: no extra photos
            }
            db.query("SELECT stock, price FROM size_inventories WHERE designId = 'd1' AND size = 'L'").use { c ->
                c.moveToFirst()
                assertEquals(8, c.getInt(0))
                assertEquals(115000L, c.getLong(1))
            }
            db.query("SELECT COUNT(*) FROM global_custom_fields").use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
            }
            // Tables added along the way exist and are empty.
            listOf("user_profile", "orders", "batches", "karigars", "job_work", "design_history", "bin_entries").forEach { table ->
                db.query("SELECT COUNT(*) FROM $table").use { c ->
                    c.moveToFirst()
                    assertEquals(table, 0, c.getInt(0))
                }
            }
        }
    }
}
