package com.sc.biap.security

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.zetetic.database.sqlcipher.SQLiteDatabase as Cipher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** A database from before encryption must end up encrypted, never gone. EMULATOR ONLY. */
@RunWith(AndroidJUnit4::class)
class LegacyDatabaseMigratorTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = context.getDatabasePath("legacy_test.db")

    // Raw random bytes, as DatabaseKey makes them: not text.
    private val key = ByteArray(32) { (it * 37 + 200).toByte() }

    @Before fun setUp() {
        System.loadLibrary("sqlcipher")
        clear()
        file.parentFile!!.mkdirs()
    }

    @After fun clear() {
        context.deleteDatabase(file.name)
        context.noBackupFilesDir.listFiles()?.filter { it.name.startsWith(file.name) }?.forEach { it.delete() }
    }

    private fun writePlaintext() = SQLiteDatabase.openOrCreateDatabase(file, null).use {
        it.execSQL("CREATE TABLE designs (name TEXT)")
        it.execSQL("INSERT INTO designs VALUES ('Block Locket')")
        it.version = 7
    }

    @Test fun plaintextDataSurvivesAndOpensWithTheAppsKey() {
        writePlaintext()

        LegacyDatabaseMigrator.migrateIfPlaintext(context, file, key)

        assertTrue("the database is still there", file.exists())
        assertFalse("and is no longer readable without the key", LegacyDatabaseMigrator.isPlaintextDatabase(file))
        val db = Cipher.openDatabase(file.path, key, null, Cipher.OPEN_READONLY, null, null)
        db.rawQuery("SELECT name FROM designs", null).use {
            assertTrue(it.moveToFirst())
            assertEquals("Block Locket", it.getString(0))
        }
        assertEquals(7, db.version)
        db.close()
    }

    @Test fun aFileThatCannotBeConvertedIsKeptOutOfBackups() {
        val broken = "SQLite format 3\u0000".toByteArray() + ByteArray(200) { 9 }
        file.writeBytes(broken)

        LegacyDatabaseMigrator.migrateIfPlaintext(context, file, key)

        val kept = context.noBackupFilesDir.listFiles().orEmpty().single { it.name == "${file.name}.unconverted" }
        assertTrue(kept.readBytes().contentEquals(broken))
        assertFalse(file.exists())
    }
}
