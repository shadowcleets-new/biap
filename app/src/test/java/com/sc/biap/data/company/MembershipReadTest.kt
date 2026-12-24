package com.sc.biap.data.company

import com.sc.biap.data.AccessLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class MembershipReadTest {
    @Test
    fun cacheMissIsNotNonMembership() = assertEquals(Read.CANNOT_CHECK, readOf(exists = false, fromCache = true, pending = false))

    @Test
    fun cachedMemberOpensOffline() = assertEquals(Read.MEMBER, readOf(exists = true, fromCache = true, pending = false))

    @Test
    fun onlyServerAbsenceLooksUpInvites() = assertEquals(Read.LOOK_UP, readOf(exists = false, fromCache = false, pending = false))

    @Test
    fun ownUnconfirmedWriteWaits() = assertEquals(Read.WAIT, readOf(exists = true, fromCache = true, pending = true))

    @Test
    fun lookupOvertakenByARecordIsDropped() {
        val member = MemberState.Member("u", AccessLevel.DEFAULT, STATUS_ACTIVE, "A")
        assertEquals(member, afterLookup(member, MemberState.Outsider(true, null), startedAt = 1, now = 2))
    }

    @Test
    fun currentLookupIsShown() {
        val found = MemberState.Outsider(true, null)
        assertEquals(found, afterLookup(MemberState.Unknown, found, startedAt = 2, now = 2))
    }
}
