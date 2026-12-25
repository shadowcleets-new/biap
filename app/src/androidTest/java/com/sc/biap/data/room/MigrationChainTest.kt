/**
 * @file MigrationChainTest.kt
 * @description Every database version still in the field (v3 to v12) opened by the app's own builder, on a real SQLCipher database.
 */
package com.sc.biap.data.room

import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sc.biap.security.DatabaseKey
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Each older database upgraded to today's version by opening it exactly as the app does, which
 * makes Room check the result against the current layout.
 *
 * v3 was never exported, so its layout is rebuilt from the migrations themselves: every step
 * since v3 is additive (new columns, new tables), so v3 is today's layout minus exactly those.
 * EMULATOR ONLY: instrumented runs uninstall the app.
 */
@RunWith(AndroidJUnit4::class)
class MigrationChainTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dbName = "migration-chain"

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

    private suspend fun createOldDatabase(version: Int) {
        context.deleteDatabase(dbName)
        val file = context.getDatabasePath(dbName).apply { parentFile?.mkdirs() }
        val driver = SQLCipherDriver(DatabaseKey.getOrCreate(context), null, null, true)
        driver.open(file.path).use { db ->
            v3.forEach(db::execSQL)
            db.execSQL(
                "INSERT INTO designs VALUES ('d1', 'Liril Yellow', 'Salwar Kameez', '/photos/a.jpg', " +
                    "'{\"Top - Fabric\":\"Rayon\"}', '[\"Deen Mohd.\"]', 100)"
            )
            db.execSQL("INSERT INTO size_inventories (designId, size, stock, price) VALUES ('d1', 'L', 8, 115000)")
            db.execSQL("INSERT INTO global_custom_fields VALUES ('Occasion', 5)")
            AppDatabase.ALL_MIGRATIONS.filter { it.endVersion <= version }.forEach { it.migrate(db) }
            db.execSQL("PRAGMA user_version = $version")
        }
    }

    @Test fun everyOldVersionUpgradesAndKeepsEverything() = runBlocking {
        for (version in 3..12) {
            createOldDatabase(version)
            val db = AppDatabase.open(context, dbName)
            val design = db.designDao().getAllDesignsOnce().single()
            assertEquals("v$version", "Liril Yellow", design.design.name)
            assertEquals("/photos/a.jpg", design.design.imagePath)
            assertEquals(mapOf("Top - Fabric" to "Rayon"), design.design.customFields)
            assertEquals(listOf("Deen Mohd."), design.design.karigars)
            assertEquals(8 to 115000L, design.inventories.single().let { it.stock to it.price })
            assertEquals("0", db.one("SELECT imageUpdatedAt FROM designs")) // added in v4, defaulted
            assertEquals("0", db.one("SELECT archivedAt FROM designs")) // added in v6: not archived
            assertEquals("[]", db.one("SELECT extraImages FROM designs")) // added in v8: no extra photos
            assertEquals("1", db.one("SELECT COUNT(*) FROM global_custom_fields"))
            assertEquals("13", db.one("PRAGMA user_version"))
            // Tables added along the way exist and are empty.
            listOf("user_profile", "orders", "batches", "karigars", "job_work", "design_history", "bin_entries").forEach { table ->
                assertEquals(table, "0", db.one("SELECT COUNT(*) FROM $table"))
            }
            db.close()
        }
        context.deleteDatabase(dbName)
        Unit
    }
}
