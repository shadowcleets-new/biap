package com.sc.biap.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InviteLinkTest {
    @Test fun onlyOurInviteLinksCount() {
        assertTrue(InviteLink.matches("https", "biap-67a71.web.app", "/invite"))
        assertTrue(InviteLink.matches("biap", "invite", ""))
        assertFalse(InviteLink.matches("https", "evil.web.app", "/invite"))
        assertFalse(InviteLink.matches("https", "biap-67a71.web.app", "/invitexyz"))
        assertFalse(InviteLink.matches("http", "biap-67a71.web.app", "/invite"))
        assertFalse(InviteLink.matches("biap", "open", "/add"))
    }

    @Test fun everyInviteCarriesTheLink() {
        val staff = InviteStore.Invite("phone:+919876543210", AccessLevel.STAFF, "Kal")
        assertTrue(InviteStore.messageFor(staff).contains(InviteLink.URL))
        assertTrue(InviteStore.buyerMessageFor(staff.copy(buyerShopName = "Sharma"), "Sangeet").contains(InviteLink.URL))
    }
}
