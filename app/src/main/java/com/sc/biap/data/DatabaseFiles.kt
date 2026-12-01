/**
 * @file DatabaseFiles.kt
 * @description Naming per-identity database files, and carrying old MD5-named files to their SHA-256 names.
 */
package com.sc.biap.data
import java.io.File

/** SHA-256 truncated to 16 bytes (32 hex chars) used to name per-identity database files. */
internal fun sha256NameHash(userKey: String): String = java.security.MessageDigest.getInstance("SHA-256")
    .digest(userKey.toByteArray())
    .take(16)
    .joinToString("") { "%02x".format(it) }

internal fun sha256DatabaseSuffix(userKey: String?): String = if (userKey.isNullOrBlank()) "" else "_" + sha256NameHash(userKey)

/** Legacy MD5 suffix kept solely so [adoptDatabaseFilesWithSuffix] can locate pre-SHA256 files. */
@Suppress("DEPRECATION")
internal fun legacyMd5DatabaseSuffix(userKey: String?): String {
    if (userKey.isNullOrBlank()) return ""
    val hex = java.security.MessageDigest.getInstance("MD5")
        .digest(userKey.toByteArray())
        .joinToString("") { "%02x".format(it) }
    return "_$hex"
}

/**
 * Carry an MD5-named database and its `-wal`, `-shm`, `.bak` sidecars (plus last-sync stamp)
 * to the SHA-256 filename without overwriting an existing destination `.db` or `.bak`.
 */
internal fun adoptDatabaseFilesWithSuffix(
    fromDb: File,
    toDb: File,
    prefs: android.content.SharedPreferences,
    oldPrefKey: String,
    newPrefKey: String
): Boolean {
    var changed = false
    if (fromDb.exists() && !toDb.exists()) {
        for (ext in listOf("", "-wal", "-shm", ".bak")) {
            val src = File(fromDb.parentFile, "${fromDb.name}$ext")
            val dst = File(toDb.parentFile, "${toDb.name}$ext")
            if (src.exists() && !dst.exists() && src.renameTo(dst)) {
                changed = true
            }
        }
        val stamp = prefs.getLong(oldPrefKey, 0L)
        if (stamp > 0L) {
            prefs.edit()
                .putLong(newPrefKey, stamp)
                .remove(oldPrefKey)
                .commit()
            changed = true
        }
    } else {
        // Handle a `.db.bak` left behind if the main `.db` was migrated before `.bak` carry-over existed.
        val fromBak = File(fromDb.parentFile, "${fromDb.name}.bak")
        val toBak = File(toDb.parentFile, "${toDb.name}.bak")
        if (fromBak.exists() && !toBak.exists() && fromBak.renameTo(toBak)) {
            changed = true
        }
    }
    return changed
}
