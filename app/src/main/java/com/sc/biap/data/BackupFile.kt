package com.sc.biap.data

import com.sc.biap.security.SyncPassphrase
import com.sc.biap.util.EncryptionUtils
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A backup file the owner keeps wherever they like (Downloads, a pen drive, another cloud),
 * independent of Google Drive.
 *
 * Same cryptography as the Drive backup: the catalogue is AES-256-GCM encrypted under a fresh
 * random key, and that key is wrapped with the file's passphrase (PBKDF2-HMAC-SHA256,
 * 210,000 iterations). Without the passphrase the file is noise - including to Google, the
 * file host, or anyone who copies it.
 *
 * Holds the records (designs, stock, prices, orders, batches, karigars, work, history), not
 * the photographs; those stay on the phone and in Drive.
 */
object BackupFile {

    const val MIME = "application/octet-stream"
    private const val FORMAT = "biap-backup"

    @Serializable
    private data class Envelope(
        val format: String,
        val version: Int,
        val createdAt: Long,
        val wrappedKey: String,
        val data: String,
    )

    private val json = Json { ignoreUnknownKeys = true }

    fun fileName(now: java.util.Date = java.util.Date()): String =
        "biap-backup-" + java.text.SimpleDateFormat("yyyy-MM-dd-HHmm", java.util.Locale.US).format(now) + ".biap"

    /** The file's contents. */
    fun seal(payloadJson: String, passphrase: CharArray, now: Long = System.currentTimeMillis()): String {
        val key = EncryptionUtils.generateRandomKey()
        return json.encodeToString(
            Envelope.serializer(),
            Envelope(
                format = FORMAT,
                version = 1,
                createdAt = now,
                wrappedKey = SyncPassphrase.wrap(key, passphrase),
                data = EncryptionUtils.encryptWithKey(payloadJson, key),
            )
        )
    }

    sealed interface Opened {
        data class Ok(val payloadJson: String, val createdAt: Long) : Opened
        data object NotABackup : Opened
        data object WrongPassphrase : Opened
    }

    fun open(contents: String, passphrase: CharArray): Opened {
        val envelope = runCatching { json.decodeFromString(Envelope.serializer(), contents) }.getOrNull()
            ?.takeIf { it.format == FORMAT }
            ?: return Opened.NotABackup
        val key = SyncPassphrase.unwrap(envelope.wrappedKey, passphrase) ?: return Opened.WrongPassphrase
        val payload = runCatching { EncryptionUtils.decryptWithKey(envelope.data, key) }.getOrNull()
            ?: return Opened.NotABackup
        return Opened.Ok(payload, envelope.createdAt)
    }
}
