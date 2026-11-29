package com.sc.biap.security

import android.content.Context

/**
 * @file PassphraseStore.kt
 * @description Remembers the sync passphrase on THIS device, so it is typed once and not
 *              on every sync.
 *
 * Held in SecureStore, sealed by the Android Keystore - the same protection
 * as the database key. That is deliberately weaker than "never stored": the passphrase
 * exists to keep the key out of Google Drive, not off the owner's own phone. A phone that
 * is already trusted to hold the decrypted catalogue gains nothing from also forcing the
 * passphrase to be re-typed hourly.
 *
 * The consequence to be clear about: someone who fully compromises an unlocked phone can
 * reach this. The threat this closes is the Drive folder - where the key used to sit in
 * plain text beside the data it protected.
 */
object PassphraseStore {

    private const val PREF_NAME = "sync_passphrase"

    fun get(context: Context): CharArray? =
        SecureStore.get(context, PREF_NAME)
            ?.takeIf { it.isNotBlank() }
            ?.toCharArray()

    fun save(context: Context, passphrase: CharArray) {
        // Written synchronously: a sync runs immediately after this.
        SecureStore.put(context, PREF_NAME, String(passphrase))
    }

    fun isSet(context: Context): Boolean = get(context) != null

    fun clear(context: Context) {
        SecureStore.remove(context, PREF_NAME)
    }
}
