package com.sc.biap.data.company

import org.junit.Assert.assertEquals
import org.junit.Test

class RequestLinesTest {
    private fun line(quantity: Any?, size: Any? = "L", design: Any? = "d1") = mapOf("designId" to design, "size" to size, "quantity" to quantity, "name" to "Green")

    @Test
    fun `lines another app could have written are dropped or capped`() {
        val cleaned = Requests.cleanLines(
            listOf(
                line(2),
                line(3),
                line(Int.MAX_VALUE),
                line(-5),
                line(0),
                line("7"),
                line(1, size = 4),
                line(1, design = "a/b"),
                line(900, size = "M"),
                line(900, size = "M"),
                "nonsense"
            )
        )

        assertEquals(listOf("L" to 5, "M" to 999), cleaned.map { it.size to it.quantity })
        assertEquals(emptyList<RequestLine>(), Requests.cleanLines("not a list"))
    }
}
