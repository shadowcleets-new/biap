package com.sc.biap.data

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
}
