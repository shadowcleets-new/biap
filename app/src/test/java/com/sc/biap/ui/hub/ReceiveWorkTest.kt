package com.sc.biap.ui.hub

import com.sc.biap.data.WorkKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Taking work back: every size is recorded, and a failure is never silent. */
class ReceiveWorkTest {
    private val pieces = linkedMapOf("s" to 5, "m" to 10, "l" to 5)

    @Test
    fun `every size is taken back with its own count`() = runBlocking {
        val seen = mutableListOf<Pair<String, Int>>()
        assertNull(
            receiveEach(pieces) { row, quantity ->
                seen += row to quantity
                null
            }
        )
        assertEquals(listOf("s" to 5, "m" to 10, "l" to 5), seen)
    }

    @Test
    fun `a failure part way says how much arrived and stops`() = runBlocking {
        val seen = mutableListOf<String>()
        val problem = receiveEach(pieces) { row, _ ->
            seen += row
            if (row == "m") "Could not record that" else null
        }
        assertEquals("Only 5 of 20 pieces were received. Try again for the rest.", problem)
        assertEquals(listOf("s", "m"), seen)
    }

    @Test
    fun `a failure at once gives its own reason`() = runBlocking {
        assertEquals("That job is gone", receiveEach(pieces) { _, _ -> "That job is gone" })
    }

    @Test
    fun `success is said in words that fit the work`() {
        assertEquals("1 piece is now in stock", receivedText(WorkKind.PRODUCTION, 1))
        assertEquals("20 pieces are now in stock", receivedText(WorkKind.ALTERATION, 20))
        assertEquals("Sample received. Approve or reject it at the top of the list.", receivedText(WorkKind.SAMPLE, 1))
    }
}
