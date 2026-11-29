package com.sc.biap.security

/**
 * @file SecureStore.kt
 * @description The app's secrets (database key, sync key, sync passphrase), each sealed with
 *   an AES-256-GCM key that lives in the Android Keystore and never leaves it.
 *
 *   Replaces androidx.security:security-crypto's EncryptedSharedPreferences, which Google has
 *   deprecated. Same protection: values are unreadable without this phone's Keystore key.
 *
 *   MIGRATION, and why it is careful:
 *   The old store holds the key that opens the on-phone database. Losing it makes the
 *   catalogue on this phone unreadable. So on first use every old value is copied across,
 *   read back and compared, and only then is the copy marked done. The old file is never
 *   deleted here: if anything about the copy is wrong, the old value is still there.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS & DEPENDENCIES
 * 2. LOCAL CONSTANTS & CONFIG
 * 3. MAIN EXPORT
 * 4. HELPER UTILITIES
 */

// #region Imports
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
// #endregion

object SecureStore {

    // #region Constants
    private const val TAG = "SecureStore"
    private const val FILE = "biap_secure_store"
    private const val LEGACY_FILE = "biap_secure_prefs"
    private const val KEY_ALIAS = "biap_secure_store_v1"
    private const val MIGRATED = "__migrated_from_legacy"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    // #endregion

    // #region Main export
    /** The value, or null when absent or no longer decryptable (e.g. restored to a new phone). */
    @Synchronized
    fun get(context: Context, name: String): String? {
        val prefs = prefs(context)
        migrateOnce(context, prefs)
        val sealed = prefs.getString(name, null) ?: return null
        return try {
            open(sealed)
        } catch (e: Exception) {
            // The Keystore key is gone (backup restored onto another phone). The value is
            // unrecoverable either way; dropping it lets the caller make a fresh one, which
            // is exactly what the old store did by deleting its whole file.
            Log.w(TAG, "Dropping undecryptable '$name'", e)
            prefs.edit(commit = true) { remove(name) }
            null
        }
    }

    /** Written synchronously: callers open the database or sync straight after. */
    @Synchronized
    fun put(context: Context, name: String, value: String) {
        val prefs = prefs(context)
        migrateOnce(context, prefs)
        check(prefs.edit().putString(name, seal(value)).commit()) { "Could not save '$name'" }
    }

    @Synchronized
    fun remove(context: Context, name: String) {
        val prefs = prefs(context)
        migrateOnce(context, prefs)
        prefs.edit(commit = true) { remove(name) }
    }
    // #endregion

    // #region Helper utilities
    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /**
     * Copies every old value across, verified, the first time the store is touched. If the
     * old file cannot be opened the flag is NOT set, so a later launch tries again; nothing is
     * deleted on failure.
     */
    private fun migrateOnce(context: Context, prefs: SharedPreferences) {
        if (prefs.getBoolean(MIGRATED, false)) return
        val legacyExists = context.applicationContext.dataDir
            .resolve("shared_prefs/$LEGACY_FILE.xml").exists()
        if (legacyExists) {
            val old = try {
                LegacyEncryptedPrefs.readAll(context.applicationContext, LEGACY_FILE)
            } catch (e: Exception) {
                Log.e(TAG, "Old secure store unreadable; left in place", e)
                return
            }
            prefs.edit(commit = true) {
                old.forEach { (name, value) ->
                    // Never overwrite something already written to the new store.
                    if (!prefs.contains(name)) putString(name, seal(value))
                }
            }
            val verified = old.all { (name, value) ->
                runCatching { open(prefs.getString(name, null)!!) }.getOrNull() == value
            }
            if (!verified) {
                Log.e(TAG, "Copied values did not read back; will retry next launch")
                return
            }
        }
        prefs.edit(commit = true) { putBoolean(MIGRATED, true) }
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
        }.generateKey()
    }

    /** Base64(iv ‖ ciphertext+tag). */
    private fun seal(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun open(sealed: String): String {
        val bytes = Base64.decode(sealed, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_BYTES))
        }
        return String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
    }
    // #endregion
}
