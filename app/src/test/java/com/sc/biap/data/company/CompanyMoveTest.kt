package com.sc.biap.data.company

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanyMoveTest {
    @Test fun finishesOnlyWhenEveryCollectionMatches() {
        val ok = listOf(CompanyMove.Count("designs", 50, 50), CompanyMove.Count("history", 900, 900))
        assertTrue(CompanyMove.allMatch(ok))
        assertFalse(CompanyMove.allMatch(ok + CompanyMove.Count("orders", 12, 11)))
    }

    @Test fun nothingCheckedIsNotAMatch() {
        assertFalse(CompanyMove.allMatch(emptyList()))
    }

    @Test fun copiesEveryCollectionTheSyncUses() {
        val synced = CompanyDocs.readable(Caps(true, true, true, true)).toSet() + "history"
        assertTrue(CompanyMove.COLLECTIONS.containsAll(synced))
        assertTrue(CompanyMove.COLLECTIONS.containsAll(listOf("members", "audit")))
    }
}
