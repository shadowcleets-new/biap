package com.sc.biap.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on a device (android.util.Base64 + real JCE). EMULATOR ONLY. */
@RunWith(AndroidJUnit4::class)
class BackupFileTest {

    private val payload = """{"designs":[{"id":"d1","name":"Liril","category":"Salwar Kameez"}]}"""

    @Test fun sealsAndOpensWithTheRightPassphraseOnly() {
        val file = BackupFile.seal(payload, "correct horse".toCharArray(), now = 42)
        assertFalse("payload must not be readable in the file", file.contains("Liril"))

        val ok = BackupFile.open(file, "correct horse".toCharArray())
        assertTrue(ok is BackupFile.Opened.Ok)
        assertEquals(payload, (ok as BackupFile.Opened.Ok).payloadJson)
        assertEquals(42L, ok.createdAt)

        assertEquals(BackupFile.Opened.WrongPassphrase, BackupFile.open(file, "wrong horse".toCharArray()))
        assertEquals(BackupFile.Opened.NotABackup, BackupFile.open("hello", "correct horse".toCharArray()))
    }
}
