package com.sc.biap.security

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Proves the one-time copy out of the deprecated EncryptedSharedPreferences on a real
 * Android runtime (Keystore + Tink). EMULATOR ONLY: instrumented runs uninstall the app.
 */
@RunWith(AndroidJUnit4::class)
@Suppress("DEPRECATION")
class SecureStoreMigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun legacy() = EncryptedSharedPreferences.create(
        context,
        "biap_secure_prefs",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    @Test fun copiesOldSecretsVerifiedAndKeepsOldFile() {
        context.deleteSharedPreferences("biap_secure_store")
        legacy().edit()
            .putString("local_db_passphrase", "db-key-base64")
            .putString("sync_passphrase", "correct horse")
            .commit()

        assertEquals("db-key-base64", SecureStore.get(context, "local_db_passphrase"))
        assertEquals("correct horse", SecureStore.get(context, "sync_passphrase"))
        assertTrue(context.dataDir.resolve("shared_prefs/biap_secure_prefs.xml").exists())

        // Stored sealed, not in plain text.
        val raw = context.getSharedPreferences("biap_secure_store", Context.MODE_PRIVATE)
            .getString("sync_passphrase", null)!!
        assertTrue(!raw.contains("horse"))
    }

    @Test fun newValuesWinAndSurviveReopen() {
        context.deleteSharedPreferences("biap_secure_store")
        legacy().edit().putString("sync_passphrase", "old").commit()
        SecureStore.put(context, "sync_passphrase", "new")
        // A second touch must not re-copy the old value over the new one.
        assertEquals("new", SecureStore.get(context, "sync_passphrase"))
        SecureStore.remove(context, "sync_passphrase")
        assertNull(SecureStore.get(context, "sync_passphrase"))
    }
}
