package com.sc.biap.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateScoresTest {
    private fun print(design: String, x: Float, y: Float) = Print("$design $x $y", design, floatArrayOf(x, y))

    @Test
    fun eachDesignKeepsItsBestScoreOverAllPhotos() {
        val best = DuplicateScores.best(
            listOf(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)),
            listOf(print("a", 0.6f, 0.8f), print("b", 1f, 0f))
        )
        assertEquals(0.8f, best.getValue("a"), 0.001f)
        assertEquals(1f, best.getValue("b"), 0.001f)
    }

    @Test
    fun pairsNeverCompareADesignWithItself() {
        val pairs = DuplicateScores.pairs(listOf(print("a", 1f, 0f), print("a", 0f, 1f), print("b", 0.6f, 0.8f)))
        assertEquals(setOf("a|b"), pairs.keys)
        assertEquals(0.8f, pairs.getValue("a|b"), 0.001f)
    }

    @Test
    fun noThresholdsFromTooFewScores() {
        assertNull(DuplicateScores.calibrate(List(9) { 0.9f }, List(40) { 0.5f }))
        assertNull(DuplicateScores.calibrate(List(20) { 0.9f }, List(9) { 0.5f }))
    }

    @Test
    fun aboutOneDifferentDesignInTenIsAskedAbout() {
        // 0.40, 0.41 ... 0.59
        val others = List(20) { 0.40f + it * 0.01f }
        val found = DuplicateScores.calibrate(List(20) { 0.80f }, others)
        assertNotNull(found)
        assertEquals(2, found!!.wrong)
        assertEquals(20, found.caught)
        assertTrue(found.thresholds.similar < found.thresholds.dup!!)
    }

    @Test
    fun overlappingScoresNeverAskByPhoto() {
        val found = DuplicateScores.calibrate(List(20) { 0.45f }, List(20) { 0.40f + it * 0.01f })
        assertNull(found!!.thresholds.dup)
    }
}
