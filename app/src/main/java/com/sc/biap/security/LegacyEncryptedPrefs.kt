package com.sc.biap.security

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Read-only access to the old EncryptedSharedPreferences file, used once by [SecureStore] to
 * copy secrets across. Deprecated library, kept only for this read.
 *
 * ponytail: delete this file and the security-crypto dependency once every install has
 * launched a SecureStore build (one release later is enough for a single-owner app).
 */
@Suppress("DEPRECATION")
internal object LegacyEncryptedPrefs {
    fun readAll(context: Context, file: String): Map<String, String> {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        val prefs = EncryptedSharedPreferences.create(
            context,
            file,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        return prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
    }
}
