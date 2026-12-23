package com.sc.biap.util

import org.junit.Assert.assertEquals
import org.junit.Test

class CompanyMediaFolderTest {
    @Test
    fun mainKeepsItsFolderAndAShopGetsItsOwn() {
        assertEquals("media", DriveImageStore.mediaFolder(""))
        assertEquals("media", DriveImageStore.mediaFolder("companies/main/"))
        assertEquals("companies/shopA/media", DriveImageStore.mediaFolder("companies/shopA/"))
    }
}
