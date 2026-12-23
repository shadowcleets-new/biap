package com.sc.biap.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InviteStoreTest {
    private val staff = InviteStore.Invite("phone:+919876543210", AccessLevel.STAFF, "Kal")
    private val buyer = InviteStore.Invite("email:a@b.com", AccessLevel.OWNER, "Kal", kind = "buyer", buyerShopName = "Sharma")

    @Test fun everyInviteSaysWhereToGetTheApp() {
        assertTrue(InviteStore.messageFor(staff).contains(InviteStore.DOWNLOAD_LINK))
        assertTrue(InviteStore.buyerMessageFor(buyer, "Sangeet").contains(InviteStore.DOWNLOAD_LINK))
        assertTrue(InviteStore.DOWNLOAD_LINK.endsWith("/BIAP.apk"))
    }

    @Test fun aShopsInviteNamesTheShop() {
        assertTrue(InviteStore.messageFor(staff.copy(companyName = "Sharma")).contains("Sharma on BIAP as Staff"))
    }

    @Test fun aShopOffersNoSecondOwner() {
        assertFalse(AccessLevel.OWNER.canOffer(AccessLevel.STAFF, AccessLevel.OWNER, shop = true))
        assertTrue(AccessLevel.OWNER.canOffer(AccessLevel.STAFF, AccessLevel.ADMIN, shop = true))
        assertTrue(AccessLevel.OWNER.canOffer(AccessLevel.STAFF, AccessLevel.OWNER, shop = false))
    }

    @Test
    fun `a shop invite is filed under its shop and key`() {
        assertEquals("shopA_phone:+919876543210", InviteStore.shopInviteId("shopA", "phone:+919876543210"))
    }

    @Test
    fun `each company keeps its own settings and agreed versions`() {
        assertEquals("house_sizes", CompanyPrefs.scoped("house_sizes", null))
        assertEquals("house_sizes", CompanyPrefs.scoped("house_sizes", "main"))
        assertEquals("house_sizes@shopA", CompanyPrefs.scoped("house_sizes", "shopA"))
        assertEquals("u.base.json", com.sc.biap.data.company.CompanySync.baseName("u", "main"))
        assertEquals("u@shopA.base.json", com.sc.biap.data.company.CompanySync.baseName("u", "shopA"))
    }
}
