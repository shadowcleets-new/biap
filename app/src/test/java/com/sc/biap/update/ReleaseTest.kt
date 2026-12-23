package com.sc.biap.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    private val good = mapOf<String, Any>(
        "versionCode" to 4L,
        "versionName" to "1.3",
        "url" to "https://example.com/v1.3/BIAP.apk",
        "sizeBytes" to 10L,
        "sha256" to "a".repeat(64)
    )

    @Test fun readsAGoodRecord() {
        val r = Release.from(good, allowHttp = false)!!
        assertEquals(4L, r.versionCode)
        assertEquals("1.3", r.versionName)
    }

    @Test fun refusesAnythingItCannotTrust() {
        assertNull(Release.from(null, false))
        assertNull(Release.from(good - "sha256", false))
        assertNull(Release.from(good + ("sha256" to "abc"), false))
        assertNull(Release.from(good + ("url" to "http://example.com/a.apk"), false))
        assertNull(Release.from(good + ("sizeBytes" to 0L), false))
    }

    @Test fun offeredOnlyWhenNewer() {
        val r = Release.from(good, false)!!
        assertTrue(r.isNewerThan(installed = 3))
        assertFalse(r.isNewerThan(installed = 4))
        assertFalse(r.isNewerThan(installed = 5))
    }
}
