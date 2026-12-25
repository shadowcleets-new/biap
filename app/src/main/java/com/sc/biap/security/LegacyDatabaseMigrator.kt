/**
 * @file LegacyDatabaseMigrator.kt
 * @description Converts a pre-encryption plaintext database in place, leaving no readable
 *              copy behind.
 *
 * WHY THIS EXISTS - found by testing, not by reasoning:
 *   After SQLCipher was introduced, reinstalling the app produced a database the app could
 *   not open, because Google Auto Backup had restored the OLD plaintext one. The recovery
 *   path did what it was written to do and preserved the unreadable file as
 *   "<name>.corrupt_<timestamp>" so nothing was lost.
 *
 *   That preservation was correct for a genuinely corrupt file and catastrophic for this
 *   one: it left a complete, plaintext, readable copy of the catalogue sitting beside the
 *   encrypted database. Every design, cost price and margin, in the clear, defeating the
 *   encryption entirely. Verified on a real device - the preserved file opened with no key
 *   and reported "SQLite format 3".
 *
 * WHAT IT DOES INSTEAD:
 *   A plaintext database is recognised by its magic header, copied into an encrypted one
 *   with sqlcipher_export, and the plaintext original is then deleted. Data survives and no
 *   readable copy remains.
 *
 *   If the export fails, the original is moved, unchanged, into no-backup storage. It is the
 *   only copy of the owner's data, so it is never deleted; there it is private to the app and
 *   cannot be carried off by Auto Backup or device transfer.
 */
package com.sc.biap.security

import android.content.Context
import android.util.Log
import java.io.File
import net.zetetic.database.sqlcipher.SQLiteDatabase

object LegacyDatabaseMigrator {

    private const val TAG = "LegacyDbMigrator"
    private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    /** True if [file] is an UNENCRYPTED SQLite database. */
    fun isPlaintextDatabase(file: File): Boolean = !(!file.exists() || file.length() < SQLITE_MAGIC.size) && try {
        val head = ByteArray(SQLITE_MAGIC.size)
        file.inputStream().use { it.read(head) }
        head.contentEquals(SQLITE_MAGIC)
    } catch (e: Exception) {
        false
    }

    /**
     * Encrypt [dbFile] in place if it is plaintext. Safe to call on every open.
     *
     * Also clears the -wal and -shm sidecars: they belong to the plaintext file and would
     * otherwise be replayed into, or confused with, the encrypted one.
     */
    fun migrateIfPlaintext(context: Context, dbFile: File, passphrase: ByteArray) {
        if (!isPlaintextDatabase(dbFile)) return

        Log.w(TAG, "found a plaintext database (${dbFile.name}); encrypting it in place")
        val encrypted = File(dbFile.parentFile, "${dbFile.name}.migrating")
        encrypted.delete()

        val migrated = try {
            exportToEncrypted(dbFile, encrypted, passphrase)
        } catch (e: Exception) {
            Log.e(TAG, "could not encrypt ${dbFile.name}: ${e.message}")
            false
        }

        // A rename replaces the plaintext file in one step, so there is no moment with neither.
        if (migrated && encrypted.length() > 0 && encrypted.renameTo(dbFile)) {
            // Closing the plaintext database emptied these; they must not be read as the new one's.
            File(dbFile.path + "-wal").delete()
            File(dbFile.path + "-shm").delete()
            Log.i(TAG, "encrypted ${dbFile.name} in place; no plaintext copy remains")
            return
        }

        encrypted.delete()
        for (suffix in listOf("", "-wal", "-shm")) {
            val part = File(dbFile.path + suffix)
            if (!part.exists()) continue
            val kept = File(context.noBackupFilesDir, "${dbFile.name}.unconverted$suffix")
            if (!part.renameTo(kept)) Log.e(TAG, "could not set ${part.name} aside")
        }
    }

    private fun exportToEncrypted(plainFile: File, target: File, passphrase: ByteArray): Boolean {
        // Opened with an empty key: this file has no encryption yet.
        val plain = SQLiteDatabase.openDatabase(
            plainFile.absolutePath,
            "",
            null,
            // Without CREATE_IF_NECESSARY, ATTACH cannot create the encrypted copy.
            SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY,
            null,
            null
        )
        return try {
            // Bound as bytes, so the key is derived exactly as the app's own open derives it.
            plain.execSQL("ATTACH DATABASE ? AS encrypted KEY ?", arrayOf(target.absolutePath, passphrase))
            // A SELECT runs only when its row is read; execSQL refuses it.
            plain.rawQuery("SELECT sqlcipher_export('encrypted')", null).use { it.moveToFirst() }
            // user_version carries the Room schema number; without it Room would treat the
            // migrated database as version 0 and try to create every table again.
            plain.execSQL("PRAGMA encrypted.user_version = ${plain.version}")
            plain.execSQL("DETACH DATABASE encrypted")
            true
        } finally {
            plain.close()
        }
    }
}
