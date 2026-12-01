/**
 * @file AccessLevelTest.kt
 * @description The assignment matrix.
 */
package com.sc.biap.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The assignment matrix. This mirrors firestore.rules, which is the real enforcement -
 * these tests exist so the app cannot silently drift away from what the server allows and
 * start offering changes that bounce.
 */
class AccessLevelTest {

    private val everyLevel = AccessLevel.entries

    @Test
    fun `super admin may set any level for anyone`() {
        for (target in everyLevel) {
            for (next in everyLevel) {
                assertTrue(
                    "OWNER should be able to move $target to $next",
                    AccessLevel.OWNER.canAssign(target, next)
                )
            }
        }
    }

    private val belowAdmin = listOf(
        AccessLevel.MANAGER,
        AccessLevel.ACCOUNTANT,
        AccessLevel.STAFF,
        AccessLevel.VIEWER
    )

    @Test
    fun `the hierarchy is Super Admin, Admin, then Manager and Accountant as peers, then Support Staff`() {
        assertTrue(AccessLevel.OWNER.tier < AccessLevel.ADMIN.tier)
        assertTrue(AccessLevel.ADMIN.tier < AccessLevel.MANAGER.tier)
        // Peers: neither outranks the other, whatever order they are declared in.
        assertEquals(AccessLevel.MANAGER.tier, AccessLevel.ACCOUNTANT.tier)
        assertTrue(AccessLevel.MANAGER.tier < AccessLevel.STAFF.tier)
        assertTrue(AccessLevel.ACCOUNTANT.tier < AccessLevel.STAFF.tier)
        // Viewer is the fail-closed floor, below everything.
        assertTrue(AccessLevel.STAFF.tier < AccessLevel.VIEWER.tier)
    }

    @Test
    fun `only the top two can manage access`() {
        assertTrue(AccessLevel.OWNER.canManageAccess)
        assertTrue(AccessLevel.ADMIN.canManageAccess)
        belowAdmin.forEach { assertFalse("${'$'}it must not manage access", it.canManageAccess) }
    }

    @Test
    fun `admin cannot create another admin or a super admin`() {
        for (target in belowAdmin) {
            assertFalse(AccessLevel.ADMIN.canAssign(target, AccessLevel.ADMIN))
            assertFalse(AccessLevel.ADMIN.canAssign(target, AccessLevel.OWNER))
        }
    }

    @Test
    fun `admin cannot touch a peer or a superior`() {
        for (next in everyLevel) {
            assertFalse(AccessLevel.ADMIN.canAssign(AccessLevel.ADMIN, next))
            assertFalse(AccessLevel.ADMIN.canAssign(AccessLevel.OWNER, next))
        }
    }

    @Test
    fun `admin may grade everyone below admin, including the new levels`() {
        for (target in belowAdmin) {
            for (next in belowAdmin) {
                assertTrue(AccessLevel.ADMIN.canAssign(target, next))
            }
        }
    }

    @Test
    fun `nobody below admin may assign anything`() {
        for (actor in belowAdmin) {
            assertFalse(actor.canManageAccess)
            for (target in everyLevel) {
                for (next in everyLevel) {
                    assertFalse(actor.canAssign(target, next))
                }
            }
        }
    }

    @Test
    fun `an unreadable or unknown role falls back to the most restricted level`() {
        assertEquals(AccessLevel.VIEWER, AccessLevel.DEFAULT)
        assertEquals(AccessLevel.VIEWER, AccessLevel.fromName(null))
        assertEquals(AccessLevel.VIEWER, AccessLevel.fromName(""))
        assertEquals(AccessLevel.VIEWER, AccessLevel.fromName("root"))
        // Never silently upgrades on a typo or a renamed level.
        assertEquals(AccessLevel.VIEWER, AccessLevel.fromName("superadmin"))
    }

    @Test
    fun `role names survive reordering because they are stored by name`() {
        assertEquals(AccessLevel.OWNER, AccessLevel.fromName("SUPER_ADMIN"))
        assertEquals(AccessLevel.ADMIN, AccessLevel.fromName("admin"))
        assertEquals(AccessLevel.MANAGER, AccessLevel.fromName(" Manager "))
        assertEquals(AccessLevel.ACCOUNTANT, AccessLevel.fromName("ACCOUNTANT"))
        assertEquals(AccessLevel.STAFF, AccessLevel.fromName("support_staff"))
        assertEquals(AccessLevel.STAFF, AccessLevel.fromName("STAFF"))
        // Anything unrecognised must fail closed, not guess.
        assertEquals(AccessLevel.VIEWER, AccessLevel.fromName("SUPERVISOR"))
    }
}

class AccessLevelPermissionsTest {
    @org.junit.Test fun permissionsMatchTheAgreedTable() {
        val prices = AccessLevel.entries.filter { it.canSeePrices }.toSet()
        val workshop = AccessLevel.entries.filter { it.canSeeWorkshop }.toSet()
        val share = AccessLevel.entries.filter { it.canShare }.toSet()
        val edit = AccessLevel.entries.filter { it.canEditCatalogue }.toSet()
        org.junit.Assert.assertEquals(setOf(AccessLevel.OWNER, AccessLevel.ADMIN, AccessLevel.MANAGER, AccessLevel.ACCOUNTANT), prices)
        org.junit.Assert.assertEquals(setOf(AccessLevel.OWNER, AccessLevel.ADMIN, AccessLevel.MANAGER), workshop)
        org.junit.Assert.assertEquals(setOf(AccessLevel.OWNER, AccessLevel.ADMIN, AccessLevel.MANAGER), share)
        org.junit.Assert.assertEquals(setOf(AccessLevel.OWNER, AccessLevel.ADMIN, AccessLevel.MANAGER, AccessLevel.STAFF), edit)
        org.junit.Assert.assertEquals(AccessLevel.OWNER, AccessLevel.fromName("SUPER_ADMIN"))
        org.junit.Assert.assertEquals(AccessLevel.VIEWER, AccessLevel.fromName(null))
    }
}
