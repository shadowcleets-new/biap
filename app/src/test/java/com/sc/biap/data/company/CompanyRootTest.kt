package com.sc.biap.data.company

import org.junit.Assert.assertEquals
import org.junit.Test

class CompanyRootTest {
    @Test fun beforeTheMoveEverythingIsTopLevel() {
        val p = CompanyRoot.prefixFor(null)
        assertEquals("", p)
        assertEquals("designs/d1", CompanyRoot.path("designs/d1", p))
        assertEquals("company/main", CompanyRoot.companyDoc(p))
        assertEquals("designs/d1", CompanyRoot.relative("designs/d1", p))
    }

    @Test fun afterTheMoveEverythingIsUnderTheCompany() {
        val p = CompanyRoot.prefixFor("companies/main")
        assertEquals("companies/main/", p)
        assertEquals("companies/main/members/u1", CompanyRoot.path("members/u1", p))
        assertEquals("companies/main", CompanyRoot.companyDoc(p))
        assertEquals("designs/d1", CompanyRoot.relative("companies/main/designs/d1", p))
    }

    @Test fun aBlankMovedToCountsAsNotMoved() {
        assertEquals("", CompanyRoot.prefixFor("  "))
    }

    @Test fun aBuyerShopIsItsOwnCompany() {
        assertEquals("companies/s1/", CompanyRoot.prefixFor("companies/main", "s1"))
        assertEquals("companies/s1", CompanyRoot.companyDoc("companies/s1/"))
        assertEquals("s1", CompanyRoot.idFor("companies/s1/"))
        assertEquals("companies/main/", CompanyRoot.prefixFor("companies/main", null))
    }
}
