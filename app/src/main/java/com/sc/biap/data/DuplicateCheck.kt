/**
 * @file DuplicateCheck.kt
 * @description Whether a design looks like one already in the catalogue, by name and by photo
 *   score. Pure; it only reports.
 */
package com.sc.biap.data

import java.text.Normalizer

/**
 * [STRONG] is the same name written differently and is worth a warning on its own.
 * [WEAK] is only close (one letter off, or the same words in another order), so it needs
 * something else, such as a similar photo, before anyone is interrupted.
 */
enum class NameMatch { STRONG, WEAK }

data class NameHit(val design: Design, val match: NameMatch)

/**
 * Photo scores (0 to 1) set from this phone's own measurements. [dup] is the score at which a
 * photo alone is worth asking about; null when different designs score too close to the same
 * one, so a photo never asks on its own. [similar] is the lower score: enough together with a
 * close name, and the least a design needs to be listed.
 */
data class PhotoThresholds(val dup: Float?, val similar: Float)

/**
 * [prompt] is worth asking about; [similar] is only listed for the person to open if they like.
 * [notCompared] designs had no photo on this phone.
 */
data class Lookalikes(val prompt: List<Design> = emptyList(), val similar: List<Design> = emptyList(), val notCompared: Int = 0) {
    /**
     * A result that took a while, against what was answered meanwhile. Designs [keptApart] are
     * gone. [prompt] stays only if it holds something not in [asked], and then without what was
     * asked and has since been closed (not in [open]).
     */
    fun afterAnswers(keptApart: Set<String>, asked: Set<String>, open: Set<String>): Lookalikes {
        val left = prompt.filterNot { it.id in keptApart || (it.id in asked && it.id !in open) }
        return copy(
            prompt = if (left.any { it.id !in asked }) left else emptyList(),
            similar = similar.filterNot { it.id in keptApart }
        )
    }
}

/** Two saved designs that may be one. [score] is the photo score, when there is one. */
data class DuplicatePair(val first: Design, val second: Design, val name: NameMatch?, val score: Float?)

object DuplicateCheck {
    /** Shorter names are too close to each other for one letter to mean a typing slip. */
    private const val MIN_TYPO_LENGTH = 6
    private const val MAX_SHOWN = 3

    /** Before the thresholds are set, the list of existing duplicates shows this many closest photos. */
    private const val UNSET_PAIRS = 5

    // Unlike matchKey (karigar names), vowel marks are kept: without them different Hindi
    // names collapse into the same consonants.
    private val SEPARATORS = Regex("""[^\p{L}\p{M}\p{N}]+""")
    private val NUMBERS = Regex("""\p{N}+""")

    /**
     * Every design whose name matches, strong matches first. Pass all designs, archived and
     * binned ones included. [excludeIds] is for the design being edited, or the one a colour copy came from.
     */
    fun byName(name: String, designs: List<Design>, excludeIds: Set<String> = emptySet()): List<NameHit> = designs
        .filterNot { it.id in excludeIds }
        .mapNotNull { design -> nameMatch(name, design.name)?.let { NameHit(design, it) } }
        .sortedBy { it.match }

    /**
     * At most [MAX_SHOWN] of each. A same name always prompts. A photo prompts only once
     * [thresholds] allow it: on its own at [PhotoThresholds.dup], or with a close name at
     * [PhotoThresholds.similar]. [scores] is each design's best photo score.
     */
    fun lookalikes(
        name: String,
        designs: List<Design>,
        scores: Map<String, Float> = emptyMap(),
        thresholds: PhotoThresholds? = null,
        excludeIds: Set<String> = emptySet()
    ): Lookalikes {
        val pool = designs.filterNot { it.id in excludeIds }
        val hits = byName(name, pool).associate { it.design.id to it.match }
        val score = { design: Design -> scores[design.id] ?: -1f }
        val sameName = pool.filter { hits[it.id] == NameMatch.STRONG }.sortedByDescending(score)
        val dup = thresholds?.dup
        val samePhoto = if (thresholds == null) {
            emptyList()
        } else {
            pool.filter { (dup != null && score(it) >= dup) || (hits[it.id] == NameMatch.WEAK && score(it) >= thresholds.similar) }
                .sortedByDescending(score)
        }
        val prompt = (sameName + samePhoto).distinctBy { it.id }.take(MAX_SHOWN)
        val asked = prompt.map { it.id }.toSet()
        val similar = pool
            .filter { it.id !in asked && it.id in scores && (thresholds == null || score(it) >= thresholds.similar) }
            .sortedByDescending(score)
            .take(MAX_SHOWN)
        return Lookalikes(prompt, similar)
    }

    /** [shown] as the catalogue has them now, so a sync since the check is seen. Gone ones are dropped. */
    fun current(shown: List<Design>, designs: List<Design>): List<Design> {
        val byId = designs.associateBy { it.id }
        return shown.mapNotNull { byId[it.id] }
    }

    /** One key for two designs, whichever way round. */
    fun pairKey(first: String, second: String): String = if (first < second) "$first|$second" else "$second|$first"

    /**
     * Saved designs that may be the same one, same names first, then closest photos. [scores] is
     * keyed by [pairKey]. [apart] holds the keys of pairs a person said are different.
     */
    fun pairs(designs: List<Design>, scores: Map<String, Float>, thresholds: PhotoThresholds?, apart: Set<String> = emptySet()): List<DuplicatePair> {
        val byId = designs.associateBy { it.id }
        val closest = scores.entries
            // Kept-apart pairs are dropped after the cut, so answering one never brings in a less alike pair.
            .filter { (_, value) -> thresholds == null || value >= (thresholds.dup ?: thresholds.similar) }
            .sortedByDescending { it.value }
            .let { if (thresholds == null) it.take(UNSET_PAIRS) else it }
            .map { it.key }
            .toSet()
        val names = HashMap<String, NameMatch>()
        designs.forEachIndexed { i, first ->
            for (j in i + 1 until designs.size) {
                val match = nameMatch(first.name, designs[j].name) ?: continue
                names[pairKey(first.id, designs[j].id)] = match
            }
        }
        return (names.keys + closest)
            .filterNot { it in apart }
            .mapNotNull { key ->
                val first = byId[key.substringBefore('|')] ?: return@mapNotNull null
                val second = byId[key.substringAfter('|')] ?: return@mapNotNull null
                DuplicatePair(first, second, names[key], scores[key])
            }
            .sortedWith(compareBy<DuplicatePair> { it.name != NameMatch.STRONG }.thenByDescending { it.score ?: -1f }.thenBy { it.first.name })
    }

    fun nameMatch(first: String, second: String): NameMatch? {
        val a = words(first)
        val b = words(second)
        if (a.isEmpty() || b.isEmpty()) return null
        // "Locket 12" and "Locket 13" are two designs, however close the spelling.
        if (numbers(a) != numbers(b)) return null
        val joinedA = a.joinToString("")
        val joinedB = b.joinToString("")
        return when {
            joinedA == joinedB -> NameMatch.STRONG
            a.sorted() == b.sorted() -> NameMatch.WEAK
            minOf(joinedA.length, joinedB.length) >= MIN_TYPO_LENGTH && oneLetterApart(joinedA, joinedB) -> NameMatch.WEAK
            else -> null
        }
    }

    private fun words(name: String): List<String> = Normalizer.normalize(name, Normalizer.Form.NFC)
        .lowercase()
        .split(SEPARATORS)
        .filter { it.isNotEmpty() }

    private fun numbers(words: List<String>): List<String> = words.flatMap { word -> NUMBERS.findAll(word).map { it.value } }

    /** One letter changed, added or missing. The two are already known to differ. */
    private fun oneLetterApart(a: String, b: String): Boolean {
        val (short, long) = if (a.length <= b.length) a to b else b to a
        if (long.length - short.length > 1) return false
        val at = short.commonPrefixWith(long).length
        val skip = if (short.length == long.length) 1 else 0
        return short.substring(minOf(at + skip, short.length)) == long.substring(minOf(at + 1, long.length))
    }
}
