package com.sc.biap.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchingTest {
    private fun unit(vararg v: Float): FloatArray {
        val n = kotlin.math.sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
        return FloatArray(v.size) { v[it] / n }
    }

    @Test fun windowsStartWithTheWholeFrameAndStayInside() {
        val w = Matching.windows(1000, 500)
        assertEquals(Box(0, 0, 1000, 500), w.first())
        assertTrue(w.all { it.left >= 0 && it.top >= 0 && it.right <= 1000 && it.bottom <= 500 })
        assertTrue(w.size > 10)
    }

    @Test fun rankTakesEachDesignsBestPrint() {
        val prints = listOf(
            Print("a1", "A", unit(1f, 0f)),
            Print("a2", "A", unit(0.6f, 0.8f)),
            Print("b1", "B", unit(0f, 1f))
        )
        val r = Matching.rank(unit(1f, 0.1f), prints)
        assertEquals("A", r[0].designId)
        assertEquals(2, r.size)
    }

    @Test fun pickKeepsSeparateGarmentsAndDropsOverlapsAndWeakOnes() {
        val v = FloatArray(2)
        val left = Box(0, 0, 100, 100)
        val right = Box(200, 0, 300, 100)
        val found = Matching.pick(
            listOf(
                Triple(left, listOf(Candidate("A", 0.7f), Candidate("B", 0.3f)), v),
                Triple(Box(10, 10, 100, 100), listOf(Candidate("C", 0.6f)), v), // same area as A
                Triple(right, listOf(Candidate("B", 0.5f), Candidate("C", 0.45f)), v),
                Triple(Box(400, 0, 500, 100), listOf(Candidate("D", 0.2f)), v) // too weak
            )
        )
        assertEquals(listOf("A", "B"), found.map { it.top.designId })
        assertTrue(found[0].sure)
        assertFalse(found[1].sure) // close runner-up: offered as a choice
    }
}
