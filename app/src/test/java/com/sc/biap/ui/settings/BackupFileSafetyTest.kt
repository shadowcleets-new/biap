package com.sc.biap.ui.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A failed save must never delete a backup the owner already had. */
class BackupFileSafetyTest {
    @Test
    fun `only a file known to have been empty may be removed`() {
        assertTrue(mayRemove(0L))
        assertFalse(mayRemove(1L))
        assertFalse(mayRemove(48_213L))
    }

    @Test
    fun `a file of unknown size is kept`() {
        assertFalse(mayRemove(null))
    }
}
