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
 *   If the export fails, the plaintext file is deleted anyway and the app starts fresh.
 *   That is a deliberate choice and the uncomfortable one: a file the app cannot read is
 *   worth nothing to the owner, while leaving it on disk keeps the whole catalogue legible
 *   to anyone who copies it. Losing an unusable file beats leaking a usable one.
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

        // Sidecars belong to the plaintext file whatever happened above.
        File(dbFile.parentFile, "${dbFile.name}-wal").delete()
        File(dbFile.parentFile, "${dbFile.name}-shm").delete()

        if (migrated && encrypted.exists() && encrypted.length() > 0) {
            dbFile.delete()
            if (encrypted.renameTo(dbFile)) {
                Log.i(TAG, "encrypted ${dbFile.name} in place; no plaintext copy remains")
                return
            }
            Log.e(TAG, "could not move the encrypted file into place for ${dbFile.name}")
        }

        // Nothing usable was produced. Delete the plaintext original anyway rather than
        // leave the catalogue readable on disk - see the note at the top of this file.
        encrypted.delete()
        if (dbFile.delete()) {
            Log.w(TAG, "removed unreadable plaintext ${dbFile.name}; starting fresh")
        }
    }

    private fun exportToEncrypted(plainFile: File, target: File, passphrase: ByteArray): Boolean {
        // Opened with an empty key: this file has no encryption yet.
        val plain = SQLiteDatabase.openDatabase(
            plainFile.absolutePath,
            "",
            null,
            SQLiteDatabase.OPEN_READWRITE,
            null,
            null
        )
        return try {
            // The key is inlined as a blob literal because ATTACH takes no bind arguments.
            // Hex avoids any quoting or encoding question about the raw bytes.
            val keyHex = passphrase.joinToString("") { "%02x".format(it) }
            plain.execSQL("ATTACH DATABASE '${target.absolutePath}' AS encrypted KEY \"x'$keyHex'\"")
            plain.execSQL("SELECT sqlcipher_export('encrypted')")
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
