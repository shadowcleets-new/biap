package com.sc.biap.ui.profile

import com.sc.biap.data.AccessLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the role-change question says someone loses. */
class RoleLossTest {
    @Test
    fun `a lower role names exactly what goes`() {
        assertEquals(
            "They can no longer see prices, use the workshop or share catalogues or print labels. You can change their role again later.",
            AccessLevel.MANAGER.lossText(AccessLevel.STAFF, shop = false)
        )
        assertEquals(listOf("see prices", "share catalogues or print labels"), AccessLevel.MANAGER.loses(AccessLevel.STAFF, shop = true))
    }

    @Test
    fun `a role that takes nothing away is not asked about`() {
        assertTrue(AccessLevel.STAFF.loses(AccessLevel.MANAGER, shop = false).isEmpty())
        assertTrue(AccessLevel.OWNER.loses(AccessLevel.OWNER, shop = false).isEmpty())
    }

    @Test
    fun `a new role reads as a sentence`() {
        assertEquals(listOf("an Owner", "an Admin", "a Manager", "an Accountant", "Staff", "a Viewer"), AccessLevel.entries.map { it.withArticle() })
    }

    @Test
    fun `stepping down from Owner is asked about`() {
        assertEquals(listOf("appoint Owners and Admins"), AccessLevel.OWNER.loses(AccessLevel.ADMIN, shop = false))
    }
}
