/**
 * @file Matching.kt
 * @description The pure half of the visual scan: where to look in a photo, how a crop is
 *   scored against the catalogue, and which garments a photo is decided to contain.
 *
 * HOW A PHOTO IS READ
 *   The photo is searched with square windows at three sizes plus the whole frame, so a
 *   photo of five packs side by side gives each pack a window that holds it alone. Each
 *   window's fingerprint is compared with every reference fingerprint (catalogue photos,
 *   archived designs included, plus scans people confirmed). A design's score is its best
 *   reference. Windows are then taken best-first; a window is kept when it clears [ASK], is
 *   not mostly the same area as a garment already kept, and names a design not already found.
 *
 * THE PROMISE
 *   A garment is marked sure only when it scores high AND clearly beats the runner-up.
 *   Everything else is shown as a choice, never opened on a guess. The thresholds come from
 *   the practice exam on the owner's photos (2026-12-01) and move as the exam grows.
 *
 * [TABLE OF CONTENTS]
 * 1. TYPES
 * 2. MATCHING
 */
package com.sc.biap.scan

// #region 1. Types
/** One reference fingerprint for a design. [learned] marks one taught by a confirmed scan. */
class Print(val key: String, val designId: String, val vector: FloatArray, val learned: Boolean = false)

data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val area get() = width.toLong() * height

    fun iou(o: Box): Float {
        val w = (minOf(right, o.right) - maxOf(left, o.left)).coerceAtLeast(0)
        val h = (minOf(bottom, o.bottom) - maxOf(top, o.top)).coerceAtLeast(0)
        val inter = w.toLong() * h
        return inter.toFloat() / (area + o.area - inter)
    }
}

data class Candidate(val designId: String, val score: Float)

/** A garment found in a photo: where, its best designs (best first), and its fingerprint. */
class Found(val box: Box, val candidates: List<Candidate>, val vector: FloatArray) {
    val top get() = candidates.first()
    val gap get() = top.score - (candidates.getOrNull(1)?.score ?: 0f)
    val sure get() = top.score >= Matching.SURE && gap >= Matching.SURE_GAP
}
// #endregion

// #region 2. Matching
object Matching {
    /**
     * Below this, a window is not treated as any catalogue design. 2026-12-03 exam: photos of
     * designs not in the catalogue all scored 0.41+, so this cut filters nothing out and only
     * hid a correct rank-1 match at 0.399. [SURE_GAP] is what keeps wrong designs from opening.
     */
    const val ASK = 0.38f

    /** Sure needs both: a high score and a clear lead over the runner-up. */
    const val SURE = 0.44f
    const val SURE_GAP = 0.12f

    /** Two windows sharing more than this much area are the same garment. */
    private const val SAME_GARMENT = 0.25f
    private val SCALES = floatArrayOf(0.8f, 0.6f, 0.45f)
    private const val CENTRE = 0.7f

    /** The whole frame, then square windows at each scale, half-overlapping. */
    fun windows(width: Int, height: Int): List<Box> = buildList {
        add(Box(0, 0, width, height))
        val shorter = minOf(width, height)
        for (scale in SCALES) {
            val side = (shorter * scale).toInt()
            if (side < 32) continue
            val step = side / 2
            var y = 0
            while (y + side <= height) {
                var x = 0
                while (x + side <= width) {
                    add(Box(x, y, x + side, y + side))
                    x += step
                }
                y += step
            }
        }
    }

    /** The middle of the frame, where a garment photographed with some room around it sits. */
    fun centre(width: Int, height: Int): Box {
        val w = (width * CENTRE).toInt()
        val h = (height * CENTRE).toInt()
        return Box((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
    }

    /** Every design that has a print, best score first. Vectors are L2-normalised, so a dot product is the cosine. */
    fun rank(query: FloatArray, prints: List<Print>): List<Candidate> {
        val best = HashMap<String, Float>()
        for (p in prints) {
            if (p.vector.size != query.size) continue
            val s = dot(query, p.vector)
            if (s > (best[p.designId] ?: -2f)) best[p.designId] = s
        }
        return best.map { Candidate(it.key, it.value) }.sortedByDescending { it.score }
    }

    /** Keep the best window per garment: distinct designs, distinct areas, above [ASK]. */
    fun pick(windows: List<Triple<Box, List<Candidate>, FloatArray>>, keepTop: Int = 3): List<Found> {
        val kept = mutableListOf<Found>()
        for ((box, ranked, vector) in windows.filter { it.second.isNotEmpty() }.sortedByDescending { it.second.first().score }) {
            val top = ranked.first()
            if (top.score < ASK) break
            if (kept.any { it.top.designId == top.designId || it.box.iou(box) > SAME_GARMENT }) continue
            kept += Found(box, ranked.take(keepTop), vector)
        }
        return kept
    }

    fun dot(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }
}
// #endregion
