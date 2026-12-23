/**
 * @file DuplicateCheckTest.kt
 * @description Tests for DuplicateCheck.
 */
package com.sc.biap.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DuplicateCheckTest {
    private fun match(a: String, b: String = "Block Locket"): NameMatch? {
        val result = DuplicateCheck.nameMatch(a, b)
        assertEquals("same either way round: '$a' / '$b'", result, DuplicateCheck.nameMatch(b, a))
        return result
    }

    private fun assertAll(expected: NameMatch?, vararg names: String) = names.forEach { assertEquals(it, expected, match(it)) }

    private fun design(id: String, name: String, archivedAt: Long = 0L) = Design(id = id, name = name, category = "Kurti", archivedAt = archivedAt)

    @Test fun `the same name written differently is a strong match`() {
        assertAll(
            NameMatch.STRONG,
            "Block Locket", "block locket", "BLOCK LOCKET", "  Block   Locket ", "Block-Locket",
            "Block_Locket", "Block Locket.", "(Block) Locket!", "BlockLocket", "Blocklocket", "Block\nLocket"
        )
    }

    @Test fun `one letter different is a weak match`() {
        assertAll(NameMatch.WEAK, "Blok Locket", "Block Lockets", "Block Loket", "Black Locket", "Bloch Locket", "xBlock Locket", "Blok-locket")
    }

    @Test fun `the same words in another order is a weak match`() {
        assertAll(NameMatch.WEAK, "Locket Block", "locket, block")
    }

    @Test fun `different names do not match`() {
        assertAll(
            null,
            "Block Print Locket", "Block", "Locket", "Blk Lkt", "Block Pocket Set", "Blcok Locket",
            "Block Locket (copy)", "Block Locket Blue", "Green Patti"
        )
    }

    @Test fun `a number that differs means a different design`() {
        assertAll(null, "Block Locket 2", "Block Locket 1")
        assertEquals(null, match("Locket 12", "Locket 13"))
        assertEquals(null, match("Locket 12", "Locket 1"))
        assertEquals(null, match("Locket 12", "Locket 21"))
        assertEquals(null, match("Locket 12", "Locket 1 2"))
        assertEquals(null, match("Set 1 of 2", "Set 2 of 1"))
        assertEquals(null, match("Block Locket 5", "Block Locket 6"))
    }

    @Test fun `numbered names match when the numbers agree`() {
        assertEquals(NameMatch.STRONG, match("Locket 12", "locket-12"))
        assertEquals(NameMatch.STRONG, match("Locket12", "Locket 12"))
        assertEquals(NameMatch.STRONG, match("Locket #12", "Locket 12"))
        assertEquals(NameMatch.WEAK, match("Lockt 12", "Locket 12"))
        assertEquals(NameMatch.WEAK, match("12 Locket", "Locket 12"))
    }

    @Test fun `short names need more than one letter's likeness`() {
        assertEquals(null, match("Rani", "Rain"))
        assertEquals(null, match("Meera", "Heera"))
        assertEquals(null, match("Noor", "Noors"))
        assertEquals(NameMatch.WEAK, match("Meenaa", "Meenal"))
    }

    @Test fun `Hindi names keep their vowel marks`() {
        assertEquals(null, match("काला", "कली"))
        assertEquals(NameMatch.STRONG, match("नीला  फूल", "नीला-फूल"))
    }

    @Test fun `a blank name matches nothing`() {
        assertEquals(null, match("", ""))
        assertEquals(null, match("  - ", "Block Locket"))
        assertEquals(null, match("!!!", "???"))
    }

    @Test fun `all designs are searched, archived included, strong matches first`() {
        val designs = listOf(
            design("weak", "Blok Locket"),
            design("other", "Green Patti"),
            design("archived", "block locket", archivedAt = 5),
            design("active", "BlockLocket")
        )
        val hits = DuplicateCheck.byName("Block Locket", designs)
        assertEquals(listOf("archived", "active", "weak"), hits.map { it.design.id })
        assertEquals(listOf(NameMatch.STRONG, NameMatch.STRONG, NameMatch.WEAK), hits.map { it.match })
    }

    @Test fun `the design being edited is left out`() {
        val designs = listOf(design("self", "Block Locket"), design("twin", "Block Locket"))
        assertEquals(listOf("twin"), DuplicateCheck.byName("Block Locket", designs, excludeIds = setOf("self")).map { it.design.id })
    }

    @Test
    fun onlyStrongMatchesInterrupt() {
        val designs = listOf("Block Locket", "Black Locket", "block-locket", "BlockLocket", "Block  Locket!")
            .mapIndexed { i, name -> com.sc.biap.data.Design("$i", name, "") }
        assertEquals(listOf("0", "2", "3"), DuplicateCheck.lookalikes("Block Locket", designs).prompt.map { it.id })
        assertEquals(listOf("3", "4"), DuplicateCheck.lookalikes("Block Locket", designs, excludeIds = setOf("0", "2")).prompt.map { it.id })
    }

    private val catalogue = listOf(design("a", "Green Patti"), design("b", "Blok Locket", archivedAt = 5), design("c", "Rose Jaal"))
    private val set = PhotoThresholds(dup = 0.7f, similar = 0.5f)

    @Test fun `photos never ask before the thresholds are set`() {
        val found = DuplicateCheck.lookalikes("Block Locket", catalogue, mapOf("a" to 0.99f, "b" to 0.9f, "c" to 0.2f))
        assertEquals(emptyList<String>(), found.prompt.map { it.id })
        assertEquals(listOf("a", "b", "c"), found.similar.map { it.id })
    }

    @Test fun `a high photo score asks, a middling one only with a close name`() {
        val found = DuplicateCheck.lookalikes("Block Locket", catalogue, mapOf("a" to 0.8f, "b" to 0.55f, "c" to 0.55f), set)
        assertEquals(listOf("a", "b"), found.prompt.map { it.id })
        assertEquals(listOf("c"), found.similar.map { it.id })
        assertEquals(emptyList<String>(), DuplicateCheck.lookalikes("Block Locket", catalogue, mapOf("b" to 0.4f), set).prompt.map { it.id })
    }

    @Test fun `overlapping thresholds only list, and excluded designs are nowhere`() {
        val overlap = PhotoThresholds(dup = null, similar = 0.5f)
        val found = DuplicateCheck.lookalikes("Block Locket", catalogue, mapOf("a" to 0.99f, "b" to 0.9f, "c" to 0.2f), overlap, setOf("a"))
        // "a" is left out; "b" has a close name and a similar photo, which still asks.
        assertEquals(listOf("b"), found.prompt.map { it.id })
        assertEquals(emptyList<String>(), found.similar.map { it.id })
        val photoOnly = DuplicateCheck.lookalikes("Unrelated", catalogue, mapOf("a" to 0.99f), overlap)
        assertEquals(emptyList<String>(), photoOnly.prompt.map { it.id })
        assertEquals(listOf("a"), photoOnly.similar.map { it.id })
    }

    @Test fun `what was found earlier is shown as the catalogue has it now`() {
        val changed = design("a", "Green Patti 2")
        assertEquals(listOf(changed), DuplicateCheck.current(catalogue.take(2), listOf(changed)))
    }

    @Test fun `a slow result respects what was answered meanwhile`() {
        val (a, b, c) = catalogue
        val found = Lookalikes(prompt = listOf(a, b), similar = listOf(c))
        // "a" was kept apart while comparing.
        val kept = found.afterAnswers(keptApart = setOf("a", "c"), asked = setOf("a"), open = emptySet())
        assertEquals(listOf("b"), kept.prompt.map { it.id })
        assertEquals(emptyList<Design>(), kept.similar)
        // Closed without an answer: not raised again, but a new match is, without it.
        assertEquals(listOf("b"), found.afterAnswers(emptySet(), setOf("a"), emptySet()).prompt.map { it.id })
        assertEquals(listOf("a", "b"), found.afterAnswers(emptySet(), setOf("a"), setOf("a")).prompt.map { it.id })
        assertEquals(emptyList<Design>(), found.afterAnswers(emptySet(), setOf("a", "b"), emptySet()).prompt)
    }

    @Test fun `keeping a close pair apart brings in no further one`() {
        val designs = (0..6).map { design("$it", "Design $it") }
        val scores = (1..6).associate { DuplicateCheck.pairKey("0", "$it") to 0.9f - it / 100f }
        val shown = DuplicateCheck.pairs(designs, scores, null).map { DuplicateCheck.pairKey(it.first.id, it.second.id) }
        assertEquals(5, shown.size)
        assertEquals(emptyList<DuplicatePair>(), DuplicateCheck.pairs(designs, scores, null, shown.toSet()))
    }

    @Test fun `saved duplicates are listed by name and photo until kept apart`() {
        val designs = catalogue + design("d", "green-patti")
        val scores = mapOf(DuplicateCheck.pairKey("c", "b") to 0.8f, DuplicateCheck.pairKey("a", "c") to 0.3f)
        val pairs = DuplicateCheck.pairs(designs, scores, set)
        assertEquals(listOf("a|d", "b|c"), pairs.map { DuplicateCheck.pairKey(it.first.id, it.second.id) })
        assertEquals(listOf(NameMatch.STRONG, null), pairs.map { it.name })
        assertEquals(listOf("b|c"), DuplicateCheck.pairs(designs, scores, set, setOf("a|d")).map { DuplicateCheck.pairKey(it.first.id, it.second.id) })
        assertEquals("unset shows the closest", 3, DuplicateCheck.pairs(designs, scores, null).size)
    }
}
